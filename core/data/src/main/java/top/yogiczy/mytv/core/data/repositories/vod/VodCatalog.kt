package top.yogiczy.mytv.core.data.repositories.vod

import java.io.File
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger

/**
 * 影视目录门面：按条目类型路由到不同目录源。
 *
 * - 番剧（[VodType.ANIME]）→ Bangumi：新番时间表 / 排行榜 / 搜索 / 详情；
 * - 电视剧 / 电影 → 豆瓣推荐（沿用原实现，未改动）。
 *
 * 这样 UI 只认一个入口；以后要接更多目录源（TMDB、Bangumi 榜单分页等）
 * 也只在 [recommend] / [detail] 里加分支，页面不用再改 import。
 */
object VodCatalog {
    private val log = Logger.create("VodCatalog")

    private const val ANIME_TAG_ALL = "全部"
    private const val ANIME_TAG_TODAY = "今日"

    /** 目录缓存时长；由设置页写入，0 表示关闭缓存 */
    @Volatile
    var cacheTtlMs: Long = 60L * 60L * 1000L

    /** 磁盘缓存上限与清理目标：超过上限后按最近最少使用删到目标以下 */
    private const val CACHE_LIMIT_BYTES = 200L * 1024L * 1024L
    private const val CACHE_TRIM_TARGET_BYTES = 150L * 1024L * 1024L

    /** 电视剧/电影可用的点播源；由 MainActivity 注入（用户源 + 内置源）。 */
    @Volatile
    var cmsSourcesProvider: () -> List<VodSource> = { BUILTIN_VOD_CMS_SOURCES }

    data class CatalogCategory(val id: String = "", val name: String = "")

    private const val CMS_PAGE_SIZE = 20

    private data class CacheEntry(val at: Long, val value: Any)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, CacheEntry>()

    /** 过期条目的后台刷新协程；同时保证同一个 key 不会并发刷新 */
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 冷缓存首次加载的并发合并：预取与首页同时请求同一个 key 时只发一次网络 */
    private val loading = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Any?>>()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    private data class DiskItems(val at: Long, val items: List<VodItem> = emptyList())

    @Serializable
    private data class DiskDetail(val at: Long, val detail: VodDetail? = null)

    private suspend fun readDiskDetail(key: String): DiskDetail? = withContext(Dispatchers.IO) {
        runCatching {
            val file = diskFile(key)
            if (!file.exists()) return@runCatching null
            json.decodeFromString<DiskDetail>(file.readText()).also {
                // 命中即刷新访问时间，供 LRU 淘汰使用
                file.setLastModified(System.currentTimeMillis())
            }
        }.getOrNull()
    }

    private suspend fun writeDiskDetail(key: String, value: DiskDetail) =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = diskFile(key)
                file.parentFile?.mkdirs()
                file.writeText(json.encodeToString(DiskDetail.serializer(), value))
            }
            trimDiskCache()
        }

    private suspend fun readDiskItems(key: String): DiskItems? = withContext(Dispatchers.IO) {
        runCatching {
            val file = diskFile(key)
            if (!file.exists()) return@runCatching null
            json.decodeFromString<DiskItems>(file.readText()).also {
                file.setLastModified(System.currentTimeMillis())
            }
        }.getOrNull()
    }

    private suspend fun writeDiskItems(key: String, value: DiskItems) = withContext(Dispatchers.IO) {
        val ok = runCatching {
            val file = diskFile(key)
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(DiskItems.serializer(), value))
        }
        if (ok.isFailure) {
            log.w("点播磁盘缓存写入失败：$key", ok.exceptionOrNull())
        } else {
            trimDiskCache()
        }
    }


    /** 超过上限按最近最少使用删除，避免点播缓存长期只增不减 */
    private suspend fun trimDiskCache() = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(Globals.cacheDir, "vod_catalog")
            val files = dir.listFiles()?.filter { it.isFile } ?: return@runCatching
            var total = files.sumOf { it.length() }
            if (total <= CACHE_LIMIT_BYTES) return@runCatching
            files.sortedBy { it.lastModified() }.forEach { file ->
                if (total <= CACHE_TRIM_TARGET_BYTES) return@forEach
                val size = file.length()
                if (file.delete()) total -= size
            }
            log.d("点播缓存清理完成，剩余 " + (total / 1024 / 1024) + " MB")
        }
    }
    private fun diskFile(key: String): File =
        File(Globals.cacheDir, "vod_catalog/${key.hashCode().toUInt().toString(16)}.json")

    fun clearCache() {
        cache.clear()
        runCatching { File(Globals.cacheDir, "vod_catalog").deleteRecursively() }
    }

    /**
     * 目录缓存。
     *
     * 过期后不再让 UI 干等：先把旧值交出去，后台静默刷新（stale-while-revalidate）。
     * 这样回主页/切分类不会每次都转圈，最多看到上一次的内容再悄悄换新。
     */
    private suspend fun <T> cached(key: String, load: suspend () -> T): T {
        val ttl = cacheTtlMs
        if (ttl <= 0L) return load()
        val now = System.currentTimeMillis()

        cache[key]?.let { hit ->
            if (now - hit.at <= ttl) {
                @Suppress("UNCHECKED_CAST")
                return hit.value as T
            }
            // 已过期：先回旧值，后台刷新一次
            startRefresh(key, load)
            @Suppress("UNCHECKED_CAST")
            return hit.value as T
        }

        val value = loadOnce(key, load)
        store(key, value)
        return value
    }

    /**
     * 同一个 key 的首次加载合并为一次；其它等待方复用结果。
     * 避免启动预取与首页 shelf 同时 miss 时重复请求采集站。
     */
    private suspend fun <T> loadOnce(key: String, load: suspend () -> T): T {
        while (true) {
            val existing = loading[key]
            if (existing != null) {
                @Suppress("UNCHECKED_CAST")
                return existing.await() as T
            }
            val deferred = CompletableDeferred<Any?>()
            if (loading.putIfAbsent(key, deferred) == null) {
                try {
                    val value = load()
                    deferred.complete(value)
                    return value
                } catch (t: Throwable) {
                    deferred.completeExceptionally(t)
                    throw t
                } finally {
                    loading.remove(key, deferred)
                }
            }
        }
    }

    private fun <T> startRefresh(key: String, load: suspend () -> T) {
        // refreshing 是 ConcurrentHashMap.newKeySet，add 原子；重复点击只刷新一次
        if (!refreshing.add(key)) return
        refreshScope.launch {
            try {
                store(key, load())
            } catch (_: Exception) {
                // 后台刷新失败就继续用旧值，下一次访问再试
            } finally {
                refreshing.remove(key)
            }
        }
    }

    private fun <T> store(key: String, value: T) {
        if (value !is Collection<*> || value.isNotEmpty()) {
            cache[key] = CacheEntry(System.currentTimeMillis(), value as Any)
        }
    }

    /**
     * 同步取内存快照，给 UI 首帧用（不触发网络）。
     *
     * 返回 null 表示还没有任何缓存：这时才值得显示「首次加载中…」。
     */
    fun peekItems(key: String): List<VodItem>? = runCatching {
        @Suppress("UNCHECKED_CAST")
        (cache[key]?.value as? List<VodItem>)?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun recommendKey(
        type: VodType,
        start: Int = 0,
        count: Int = 30,
        tag: String = "",
        sort: String = "recommend",
    ): String = "recommend:$type:$start:$count:$tag:$sort"

    /** 与番剧列表筛选条共用：全部 / 今日 / 周一 … 周日 */
    val ANIME_WEEK_FILTERS: List<String> = listOf(ANIME_TAG_ALL, ANIME_TAG_TODAY) + BangumiRepository.WEEKDAY_LABELS

    /** 设备当前星期：1=周一 … 7=周日 */
    fun todayWeekday(): Int {
        val day = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return if (day == Calendar.SUNDAY) 7 else day - 1
    }

    /**
     * 目录列表。
     *
     * 番剧：`tag` 可传 [ANIME_WEEK_FILTERS] 里的项（"全部" / "今日" / "周一"…），
     * `sort` = recommend（按星期顺序）/ rank（评分高优先）/ time（年份新优先）。
     */
    suspend fun recommend(
        type: VodType,
        start: Int = 0,
        count: Int = 30,
        tag: String = "",
        sort: String = "recommend",
    ): List<VodItem> {
        val key = recommendKey(type, start, count, tag, sort)
        val now = System.currentTimeMillis()

        // 冷启动先从磁盘拿上次的结果，App 重开后首页不再是空白转圈
        val disk = readDiskItems(key)
        if (cacheTtlMs > 0L && disk != null && disk.items.isNotEmpty() &&
            now - disk.at <= cacheTtlMs
        ) {
            cache[key] = CacheEntry(disk.at, disk.items)
            return disk.items
        }

        log.d("recommend 开始：$key")
        val fresh = cached(key) {
            if (type == VodType.ANIME) return@cached animeList(start, count, tag, sort)
            val parts = tag.split(",").map { it.trim() }
            val category = parts.getOrNull(0).orEmpty()
            val year = parts.getOrNull(1).orEmpty()
            val cms = runCatching {
                cmsRecommend(type, category, year, sort, start, count)
            }.onFailure { log.w("CMS 列表失败，回退豆瓣", it) }.getOrDefault(emptyList())
            if (cms.isNotEmpty()) cms else DoubanRepository.recommend(type, start, count, tag, sort)
        }

        if (fresh.isNotEmpty()) {
            writeDiskItems(key, DiskItems(now, fresh))
            log.d("recommend 落盘：$key size=" + fresh.size)
            return fresh
        }
        return disk?.items.orEmpty()
    }

    /**
     * 启动预取：后台补齐某档目录（默认走 [recommend] 的磁盘缓存 + [refreshing] 去重）。
     *
     * 失败只打日志不抛出，预取只是加速首屏，不能影响任何 UI 流程。
     */
    suspend fun prefetch(type: VodType, count: Int = 30) {
        val key = recommendKey(type, count = count)
        val startedAt = System.currentTimeMillis()
        try {
            val items = recommend(type, count = count)
            log.d("预取 ${type.label}/${count} -> ${items.size} 条，${System.currentTimeMillis() - startedAt}ms（$key）")
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            log.w("预取 ${type.label}/${count} 失败：${t.message}（$key）", t)
        }
    }

    /** 电视剧/电影分类列表；直接来自采集站，失败时返回空由 UI 回退静态分类。 */
    suspend fun cmsCategories(type: VodType): List<CatalogCategory> =
        cached("cms:categories:$type") {
            val found = findCmsSource(type)
            if (found == null) emptyList() else {
                VodCmsRepository.categories(found.second)
                    .filter { matchesType(it.name, type) }
                    .map { CatalogCategory(it.id, it.name) }
                    .distinctBy { it.name }
            }
        }

    private suspend fun findCmsSource(type: VodType): Pair<VodSource, TvBoxVodRepository.Site>? {
        for (source in cmsSourcesProvider().distinctBy { it.key }.take(6)) {
            val site = runCatching {
                withTimeoutOrNull(3_000L) {
                    TvBoxVodRepository.loadSites(source).firstOrNull { it.searchable }
                }
            }.getOrNull() ?: continue
            val categories = runCatching {
                withTimeoutOrNull(3_000L) {
                    if (cacheTtlMs > 0L) {
                        cached("cms:cats:${site.api}") { VodCmsRepository.categories(site) }
                    } else {
                        VodCmsRepository.categories(site)
                    }
                }
            }.getOrNull().orEmpty()
            if (categories.any { matchesType(it.name, type) }) return source to site
        }
        return null
    }

    private fun matchesType(name: String, type: VodType): Boolean = when (type) {
        VodType.TV -> name.contains("剧") && !name.contains("动漫") || name == "连续剧"
        VodType.MOVIE -> name.contains("片") || name.contains("电影")
        VodType.ANIME -> name.contains("动漫") || name.contains("番剧")
    }

    private suspend fun cmsRecommend(
        type: VodType,
        category: String,
        year: String,
        sort: String,
        start: Int,
        count: Int,
    ): List<VodItem> {
        val found = findCmsSource(type) ?: return emptyList()
        val source = found.first
        val site = found.second
        val categories = VodCmsRepository.categories(site).filter { matchesType(it.name, type) }
        val selected = categories.firstOrNull { it.name == category }
            ?: categories.firstOrNull { it.name == if (type == VodType.MOVIE) "电影片" else "连续剧" }
        // 采集站的父分类（连续剧/电影片）经常没有内容，真正可用的是它的子分类。
        val childIds = categories
            .filter { it.parentId == selected?.id && it.id != selected?.id }
            .map { it.id }
        val typeIds = when {
            selected == null -> categories.map { it.id }
            category.isBlank() || category == "全部" || selected.parentId == "0" ->
                childIds.ifEmpty { listOf(selected.id) }
            else -> listOf(selected.id)
        }.filter { it.isNotBlank() }.take(4)
        val firstPage = start / CMS_PAGE_SIZE + 1
        val offset = start % CMS_PAGE_SIZE
        val pages = if (year.isNotBlank() && year != "全部" && typeIds.size == 1) 3 else 1
        val raw = buildList {
            for (typeId in typeIds) {
                for (p in 0 until pages) {
                    addAll(
                        runCatching {
                            VodCmsRepository.browse(site, typeId, firstPage + p, sort = sort)
                        }.onFailure { log.w("CMS 分类 $typeId 第${firstPage + p}页失败", it) }
                            .getOrDefault(emptyList())
                    )
                }
            }
        }

        val filtered = raw
            .filter { year.isBlank() || year == "全部" || it.year == year }
            .distinctBy { it.vodId.ifBlank { it.name } }
        val sorted = if (sort == "rank") {
            filtered.sortedByDescending { it.score.toDoubleOrNull() ?: 0.0 }
        } else {
            filtered
        }
        return sorted.drop(offset).take(count).map { item ->
            VodItem(
                id = cmsId(source, item.vodId),
                title = item.name,
                poster = item.pic,
                year = item.year,
                rating = item.score.takeIf { it.isNotBlank() && it != "0.0" && it != "0" }.orEmpty(),
                subtitle = listOf(item.typeName, item.remarks)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                type = type,
            )
        }
    }

    private fun cmsId(source: VodSource, vodId: String): String =
        "cms:${hexEncode(source.key)}:$vodId"

    private fun cmsSourceOf(id: String): VodSource? {
        val encoded = id.removePrefix("cms:").substringBeforeLast(":").takeIf { it.isNotBlank() }
            ?: return null
        val key = runCatching { hexDecode(encoded) }.getOrNull() ?: return null
        return cmsSourcesProvider().firstOrNull { it.key == key }
    }

    private fun hexEncode(value: String): String =
        value.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }

    private fun hexDecode(value: String): String {
        require(value.length % 2 == 0)
        val bytes = ByteArray(value.length / 2)
        for (i in bytes.indices) {
            bytes[i] = value.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return String(bytes, Charsets.UTF_8)
    }

    /** 站点推荐：读取一个采集源首页最新内容，映射成可展示的目录条目。 */
    suspend fun siteRecommend(source: VodSource, limit: Int = 20): List<VodItem> {
        val key = "site:${source.key}:$limit"
        val disk = readDiskItems(key)
        val now = System.currentTimeMillis()
        if (cacheTtlMs > 0L && disk != null && disk.items.isNotEmpty() && now - disk.at <= cacheTtlMs) {
            return disk.items
        }
        val fresh = cached(key) {
            VodCmsRepository.latest(source, limit).mapNotNull { item ->
                if (item.name.isBlank()) null else VodItem(
                    id = "site:${item.name}",
                    title = item.name,
                    poster = item.pic,
                    year = item.year,
                    type = VodType.TV,
                    subtitle = source.name,
                )
            }
        }
        if (fresh.isNotEmpty()) {
            writeDiskItems(key, DiskItems(now, fresh))
            log.d("recommend 落盘：$key size=" + fresh.size)
            return fresh
        }
        // 采集站临时失败时继续展示上一次成功的结果，避免首页整行转圈后变空。
        return disk?.items.orEmpty()
    }

    /** 详情：番剧新 id 带 `bgm:` 前缀走 Bangumi；站点推荐 id 先回目录按标题匹配 */
    suspend fun detail(id: String, type: VodType): VodDetail {
        val key = "detail:$type:$id"
        val now = System.currentTimeMillis()
        val disk = readDiskDetail(key)
        if (cacheTtlMs > 0L && disk?.detail != null && now - disk.at <= cacheTtlMs) {
            cache[key] = CacheEntry(disk.at, disk.detail)
            return disk.detail
        }
        val fresh = cached(key) { loadDetail(id, type) }
        if (fresh.item.id.isNotBlank()) writeDiskDetail(key, DiskDetail(now, fresh))
        return fresh.takeIf { it.item.id.isNotBlank() } ?: disk?.detail ?: fresh
    }

    /** 同步取详情的内存快照，详情页首帧直接渲染 */
    fun peekDetail(id: String, type: VodType): VodDetail? = runCatching {
        (cache["detail:$type:$id"]?.value as? VodDetail)?.takeIf { it.item.id.isNotBlank() }
    }.getOrNull()

    /** 点播缓存目录占用（字节），设置页展示与清理用 */
    fun cacheSizeBytes(): Long = runCatching {
        File(Globals.cacheDir, "vod_catalog")
            .walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }.getOrDefault(0L)

    private suspend fun loadDetail(id: String, type: VodType): VodDetail = run {
        if (id.startsWith("site:")) {
            val title = id.removePrefix("site:")
            val hit = runCatching { search(title, type) }.getOrDefault(emptyList()).firstOrNull()
                ?: runCatching { search(title, VodType.ANIME) }.getOrDefault(emptyList()).firstOrNull()
                ?: throw IllegalStateException("站点推荐「$title」在目录中没有匹配项，可直接在详情页搜索片源")
            detail(hit.id, hit.type)
        } else if (id.startsWith("cms:")) {
            cmsDetail(id, type)
        } else {
            when {
                type == VodType.ANIME && id.startsWith(BangumiRepository.ID_PREFIX) ->
                    BangumiRepository.detail(id)
                else -> DoubanRepository.detail(id, type)
            }
        }
    }

    private suspend fun cmsDetail(id: String, type: VodType): VodDetail {
        val source = cmsSourceOf(id) ?: throw IllegalStateException("点播源已失效，请返回重新选择")
        val vodId = id.substringAfterLast(":")
        val site = TvBoxVodRepository.loadSites(source).firstOrNull { it.searchable }
            ?: throw IllegalStateException("点播源不可用：${source.name}")
        val item = VodCmsRepository.detail(site, vodId)
            ?: throw IllegalStateException("点播源没有返回详情：${source.name}")
        val episodes = item.lines.maxOfOrNull { it.episodes.size } ?: 0
        return VodDetail(
            item = VodItem(
                id = id,
                title = item.name,
                poster = item.pic,
                year = item.year,
                rating = item.score.takeIf { it.isNotBlank() && it != "0.0" && it != "0" }.orEmpty(),
                subtitle = item.remarks,
                type = type,
            ),
            intro = item.content,
            directors = item.directors.split(",", "/")
                .map { it.trim() }
                .filter { it.isNotBlank() },
            actors = item.actors.split(",", "/")
                .map { it.trim() }
                .filter { it.isNotBlank() },
            episodesCount = episodes,
            ratingSource = source.name,
            playResults = listOf(
                VodPlayResult(
                    sourceName = source.name,
                    siteName = site.name,
                    vodId = item.vodId,
                    name = item.name,
                    lines = item.lines,
                ),
            ),
        )
    }

    /** 搜索：番剧走 Bangumi，电视剧/电影优先点播源，失败再回退豆瓣 */
    suspend fun search(keyword: String, type: VodType): List<VodItem> =
        cached("search:$type:$keyword") {
            when (type) {
                VodType.ANIME -> BangumiRepository.search(keyword)
                else -> {
                    val cms = cmsSearch(keyword, type)
                    val hasRelevant = cms.any { relevanceRank(it.title, keyword) < RANK_UNMATCHED }
                    when {
                        // 采集站命中关键词：按相关度排一下即可
                        hasRelevant -> cms.sortedBy { relevanceRank(it.title, keyword) }
                        // 采集站忽略关键词、原样回最新列表：换豆瓣的搜索接口
                        else -> DoubanRepository.search(keyword).ifEmpty { cms }
                    }
                }
            }
        }

    private const val RANK_UNMATCHED = 9

    /** 采集站返回里是否有标题/拼音层面能对上关键词的条目（回退豆瓣的判定依据） */
    fun hasRelevantHits(titles: List<String>, keyword: String): Boolean =
        titles.any { relevanceRank(it, keyword) < RANK_UNMATCHED }

    /** 0 完全一致 / 1 前缀 / 2 包含 / 9 不相关（去空格与标点后比较） */
    private fun relevanceRank(title: String, keyword: String): Int {
        val key = normalizeForSearch(keyword)
        if (key.isEmpty()) return RANK_UNMATCHED
        val name = normalizeForSearch(title)
        if (name.isEmpty()) return RANK_UNMATCHED
        return when {
            name == key -> 0
            name.startsWith(key) -> 1
            name.contains(key) -> 2
            else -> RANK_UNMATCHED
        }
    }

    private fun normalizeForSearch(text: String): String =
        text.lowercase().replace(Regex("[\\s\\p{Punct}，。、·：；（）()【】《》]+"), "")

    private suspend fun cmsSearch(keyword: String, type: VodType): List<VodItem> {
        for (source in cmsSourcesProvider().distinctBy { it.key }) {
            val site = runCatching {
                TvBoxVodRepository.loadSites(source).firstOrNull { it.searchable }
            }.getOrNull() ?: continue
            val hits = runCatching { VodCmsRepository.search(site, keyword) }
                .getOrDefault(emptyList())
            if (hits.isEmpty()) continue
            return hits.map { item ->
                VodItem(
                    id = cmsId(source, item.vodId),
                    title = item.name,
                    poster = item.pic,
                    year = item.year,
                    rating = item.score.takeIf { it.isNotBlank() && it != "0.0" && it != "0" }.orEmpty(),
                    subtitle = listOf(item.typeName, item.remarks)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    type = type,
                )
            }
        }
        return emptyList()
    }

    /** 新番时间表（带播出时刻与当前话数），供番剧页/首页轮播使用 */
    suspend fun animeSchedule(): List<VodItem> =
        cached("anime:schedule") { BangumiRepository.schedule() }

    /** 番剧排行榜，支持翻页 */
    suspend fun animeRank(start: Int = 0, count: Int = 30): List<VodItem> =
        cached("anime:rank:$start:$count") {
            BangumiRepository.rank(offset = start, limit = count)
        }

    /** 按年份浏览番剧：服务端 `air_date` 过滤，不再拿当前季列表在本地筛 */
    suspend fun animeByYear(
        year: String,
        start: Int = 0,
        count: Int = 30,
        sort: String = "heat",
    ): List<VodItem> = cached("anime:year:$year:$start:$count:$sort") {
        if (year == "更早") {
            BangumiRepository.searchBefore(2018, start, count, sort)
        } else {
            BangumiRepository.searchByYear(year, start, count, sort)
        }
    }

    private suspend fun animeList(
        start: Int,
        count: Int,
        tag: String,
        sort: String,
    ): List<VodItem> {
        // 年份 / 更早：Bangumi 搜索接口真分页
        if (tag == "更早") return animeByYear(tag, start, count, if (sort == "score") "score" else "heat")
        if (tag.length == 4 && tag.all { it.isDigit() }) {
            return animeByYear(tag, start, count, if (sort == "score") "score" else "heat")
        }

        if (sort == "rank") {
            return BangumiRepository.rank(offset = start, limit = count)
        }

        val all = BangumiRepository.schedule()
        if (all.isEmpty()) return emptyList()

        val today = todayWeekday()
        val filtered = when (tag) {
            "", ANIME_TAG_ALL -> all
            ANIME_TAG_TODAY -> all.filter { it.weekday == today }
            else -> all.filter { BangumiRepository.weekdayLabelOf(it.weekday) == tag }
        }

        val sorted = when (sort) {
            "time" -> filtered.sortedWith(
                compareByDescending<VodItem> { it.year }.thenByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            )
            else -> filtered
        }
        return sorted.drop(start).take(count)
    }
}
