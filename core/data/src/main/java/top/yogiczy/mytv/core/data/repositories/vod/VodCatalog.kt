package top.yogiczy.mytv.core.data.repositories.vod

import java.io.File
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.utils.Globals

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
    private const val ANIME_TAG_ALL = "全部"
    private const val ANIME_TAG_TODAY = "今日"

    /** 目录缓存时长；由设置页写入，0 表示关闭缓存 */
    @Volatile
    var cacheTtlMs: Long = 60L * 60L * 1000L

    private data class CacheEntry(val at: Long, val value: Any)
    private val cache = mutableMapOf<String, CacheEntry>()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    private data class DiskItems(val at: Long, val items: List<VodItem> = emptyList())

    private suspend fun readDiskItems(key: String): DiskItems? = withContext(Dispatchers.IO) {
        runCatching {
            val file = diskFile(key)
            if (!file.exists()) return@runCatching null
            json.decodeFromString<DiskItems>(file.readText())
        }.getOrNull()
    }

    private suspend fun writeDiskItems(key: String, value: DiskItems) = withContext(Dispatchers.IO) {
        runCatching {
            val file = diskFile(key)
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(DiskItems.serializer(), value))
        }
    }

    private fun diskFile(key: String): File =
        File(Globals.cacheDir, "vod_catalog/${key.hashCode().toUInt().toString(16)}.json")

    fun clearCache() {
        cache.clear()
        runCatching { File(Globals.cacheDir, "vod_catalog").deleteRecursively() }
    }

    private suspend fun <T> cached(key: String, load: suspend () -> T): T {
        val ttl = cacheTtlMs
        if (ttl <= 0L) return load()
        val now = System.currentTimeMillis()
        cache[key]?.let { hit ->
            if (now - hit.at <= ttl) {
                @Suppress("UNCHECKED_CAST")
                return hit.value as T
            }
            cache.remove(key)
        }
        val value = load()
        if (value !is Collection<*> || value.isNotEmpty()) {
            cache[key] = CacheEntry(now, value as Any)
        }
        return value
    }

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
    ): List<VodItem> = cached("recommend:$type:$start:$count:$tag:$sort") {
        when (type) {
            VodType.ANIME -> animeList(start, count, tag, sort)
            else -> DoubanRepository.recommend(type, start, count, tag, sort)
        }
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
            return fresh
        }
        // 采集站临时失败时继续展示上一次成功的结果，避免首页整行转圈后变空。
        return disk?.items.orEmpty()
    }

    /** 详情：番剧新 id 带 `bgm:` 前缀走 Bangumi；站点推荐 id 先回目录按标题匹配 */
    suspend fun detail(id: String, type: VodType): VodDetail = cached("detail:$type:$id") {
        if (id.startsWith("site:")) {
            val title = id.removePrefix("site:")
            val hit = runCatching { search(title, type) }.getOrDefault(emptyList()).firstOrNull()
                ?: runCatching { search(title, VodType.ANIME) }.getOrDefault(emptyList()).firstOrNull()
                ?: throw IllegalStateException("站点推荐「$title」在目录中没有匹配项，可直接在详情页搜索片源")
            detail(hit.id, hit.type)
        } else {
            when {
                type == VodType.ANIME && id.startsWith(BangumiRepository.ID_PREFIX) ->
                    BangumiRepository.detail(id)
                else -> DoubanRepository.detail(id, type)
            }
        }
    }

    /** 搜索：番剧走 Bangumi，其余沿用豆瓣 */
    suspend fun search(keyword: String, type: VodType): List<VodItem> =
        cached("search:$type:$keyword") {
            when (type) {
                VodType.ANIME -> BangumiRepository.search(keyword)
                else -> DoubanRepository.search(keyword)
            }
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
        if (tag == "更早") return animeByYear(tag, start, count, if (sort == "rank") "rank" else "heat")
        if (tag.length == 4 && tag.all { it.isDigit() }) {
            return animeByYear(tag, start, count, if (sort == "rank") "rank" else "heat")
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
