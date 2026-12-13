package top.yogiczy.mytv.core.data.repositories.vod

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.entities.vod.VodCmsItem
import top.yogiczy.mytv.core.data.entities.vod.VodEpisode
import top.yogiczy.mytv.core.data.entities.vod.VodPlayLine
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.utils.Logger
import java.net.URLEncoder

/**
 * TVBox CMS（苹果 CMS / 资源采集站）接口。
 *
 * 请求形如 `api?ac=detail&wd=关键词`、`api?ac=detail&ids=123`，响应是 JSON：
 * `{ list: [ { vod_id, vod_name, vod_play_from, vod_play_url, ... } ] }`。
 * `vod_play_from` 用 `$$$` 分隔线路名，`vod_play_url` 用 `$$$` 分隔线路、每集用 `#` 分隔、
 * 每集是 `名称$地址`。
 */
object VodCmsRepository {

    private val log = Logger.create("VodCmsRepository")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun search(site: TvBoxVodRepository.Site, keyword: String): List<VodCmsItem> {
        if (keyword.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val detailItems = requestItems(site, "ac=detail&wd=$encoded")
        if (detailItems.isNotEmpty()) return detailItems

        // 少数站点不认 ac=detail 搜索，退回 ac=list 拿 id 再逐个查详情
        val listItems = requestItems(site, "ac=list&wd=$encoded")
        return listItems.map { item ->
            if (item.playable || item.vodId.isBlank()) item
            else detail(site, item.vodId) ?: item
        }
    }

    suspend fun detail(site: TvBoxVodRepository.Site, vodId: String): VodCmsItem? {
        if (vodId.isBlank()) return null
        return requestItems(site, "ac=detail&ids=$vodId").firstOrNull()
    }

    private suspend fun requestItems(
        site: TvBoxVodRepository.Site,
        params: String,
    ): List<VodCmsItem> = withContext(Dispatchers.IO) {
        val url = buildUrl(site.api, params)
        runCatching {
            val raw = url.request({
                it.header("User-Agent", site.ua)
                    .header("Referer", site.api)
            }) { body -> body.string() } ?: return@runCatching emptyList()

            parseItems(raw).also { items ->
                if (items.isEmpty()) log.d("CMS 无结果：${site.name} $url")
            }
        }.onFailure {
            log.e("CMS 请求失败：${site.name} ${buildUrl(site.api, params)}", it)
        }.getOrDefault(emptyList())
    }

    private fun parseItems(raw: String): List<VodCmsItem> {
        val root = runCatching {
            json.parseToJsonElement(raw.trimStart().removePrefix("\uFEFF"))
        }.getOrNull() as? JsonObject ?: return emptyList()

        val array = runCatching { root["list"]?.jsonArray }.getOrNull()
            ?: runCatching { root["data"]?.jsonArray }.getOrNull()
            ?: return emptyList()

        return array.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val name = obj.string("vod_name") ?: return@mapNotNull null
            VodCmsItem(
                vodId = obj.string("vod_id").orEmpty(),
                name = name,
                year = obj.string("vod_year").orEmpty(),
                pic = obj.string("vod_pic").orEmpty(),
                remarks = obj.string("vod_remarks").orEmpty(),
                lines = parseLines(
                    from = obj.string("vod_play_from").orEmpty(),
                    urls = obj.string("vod_play_url").orEmpty(),
                ),
            )
        }
    }

    fun parseLines(from: String, urls: String): List<VodPlayLine> {
        if (urls.isBlank()) return emptyList()

        val flags = from.split("$$$")
        val groups = urls.split("$$$")

        return groups.mapIndexedNotNull { groupIndex, group ->
            val episodes = group.split("#").mapIndexedNotNull { index, raw ->
                val entry = raw.trim()
                if (entry.isEmpty()) return@mapIndexedNotNull null

                val sep = entry.indexOf('$')
                val epName: String
                val epUrl: String
                if (sep > 0) {
                    epName = entry.substring(0, sep).trim()
                    epUrl = entry.substring(sep + 1).trim()
                } else {
                    epName = "第${index + 1}集"
                    epUrl = entry
                }

                if (!epUrl.startsWith("http://") && !epUrl.startsWith("https://")) {
                    return@mapIndexedNotNull null
                }

                VodEpisode(
                    name = epName.ifBlank { "第${index + 1}集" },
                    url = epUrl,
                    index = index,
                )
            }

            if (episodes.isEmpty()) return@mapIndexedNotNull null

            val flag = flags.getOrNull(groupIndex)?.trim().orEmpty()
            VodPlayLine(
                name = flag.ifBlank { "线路${groupIndex + 1}" },
                episodes = episodes,
            )
        }.sortedByDescending { line ->
            // 采集站的第一条线路经常是「分享页」而不是直链；把 m3u8/mp4 直链线路排前面，
            // 详情页默认选中第一条，用户就不用先踩一次播放失败。
            val direct = line.episodes.count { it.url.contains(".m3u8") || it.url.contains(".mp4") }
            when {
                direct == line.episodes.size -> 2
                direct > 0 -> 1
                else -> 0
            }
        }
    }

    /** 保留站点 API 上已有参数，仅覆盖 ac/wd/ids/pg，避免出现两个 ac=。 */
    fun buildUrl(api: String, params: String): String {
        var base = api.trim().substringBefore('#')
        if (base.endsWith("?")) base = base.dropLast(1)

        val queryIndex = base.indexOf('?')
        val path = if (queryIndex >= 0) base.substring(0, queryIndex) else base
        val existing = if (queryIndex >= 0) base.substring(queryIndex + 1) else ""

        val kept = existing.split("&").filter { it.isNotEmpty() }
            .filterNot { part ->
                listOf("ac=", "wd=", "ids=", "pg=").any { part.startsWith(it) }
            }

        val query = (kept + params).joinToString("&")
        return if (query.isEmpty()) path else "$path?$query"
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull()
}

/**
 * 用豆瓣条目的标题去各 TVBox 采集站里找对应片源。
 *
 * 先顺序试少量站点（命中快），其余并发；只接受标题高度相似的条目，
 * 至少有一条能播的线路才返回。
 */
object VodPlaybackResolver {

    private val log = Logger.create("VodPlaybackResolver")

    private const val MAX_SITES = 24
    private const val SITE_TIMEOUT_MS = 12_000L
    private const val TOTAL_TIMEOUT_MS = 20_000L
    private const val MIN_SCORE = 55
    private const val CACHE_TTL_MS = 10 * 60 * 1000L

    private data class CachedResult(val result: VodPlayResult, val at: Long)

    private val cache = java.util.concurrent.ConcurrentHashMap<String, CachedResult>()

    /** 切换/删除点播源后调用：旧匹配结果指向的采集站可能已经不可用 */
    fun clearCache() {
        cache.clear()
    }

    private data class SiteWithSource(
        val sourceName: String,
        val site: TvBoxVodRepository.Site,
    )

    suspend fun resolve(
        sources: List<top.yogiczy.mytv.core.data.entities.vod.VodSource>,
        title: String,
        year: String,
        onStage: (String) -> Unit = {},
    ): VodPlayResult? {
        if (sources.isEmpty() || title.isBlank()) return null

        val cacheKey = "$title|$year"
        cache[cacheKey]?.let { cached ->
            if (System.currentTimeMillis() - cached.at < CACHE_TTL_MS) {
                log.i("命中点播匹配缓存：$title")
                return cached.result
            }
            cache.remove(cacheKey)
        }

        val sites = mutableListOf<SiteWithSource>()
        sources.forEach { source ->
            onStage("读取点播源：${source.name}")
            val loaded = runCatching { TvBoxVodRepository.loadSites(source) }
                .getOrDefault(emptyList())
            loaded.filter { it.searchable }.forEach {
                sites += SiteWithSource(source.name, it)
            }
        }

        val candidates = sites.take(MAX_SITES)
        if (candidates.isEmpty()) {
            log.e("没有可搜索的采集站")
            return null
        }

        onStage("搜索 ${candidates.size} 个采集站…")

        // 全部并发：哪个站先返回完全匹配就用哪个，慢站直接丢弃。
        // 采集站响应差异很大（有的 1s，有的直接超时），串行会白白等很久。
        return coroutineScope {
            val tasks = candidates.map { candidate ->
                async {
                    runCatching {
                        withTimeoutOrNull(SITE_TIMEOUT_MS) {
                            trySite(candidate, title, year)
                        }
                    }.getOrNull()
                }
            }

            val deadline = System.currentTimeMillis() + TOTAL_TIMEOUT_MS
            var best: Scored? = null

            while (true) {
                tasks.forEach { task ->
                    if (!task.isCompleted) return@forEach
                    val scored = runCatching { task.getCompleted() }.getOrNull()
                    if (scored != null && (best == null || scored.score > best!!.score)) {
                        best = scored
                    }
                }

                if (best != null && best!!.score >= 95) break
                if (tasks.all { it.isCompleted }) break
                if (System.currentTimeMillis() >= deadline) break

                delay(200)
            }

            tasks.forEach { it.cancel() }
            best?.takeIf { it.score >= MIN_SCORE }?.result?.also {
                cache[cacheKey] = CachedResult(it, System.currentTimeMillis())
            }
        }
    }

    private data class Scored(val score: Int, val result: VodPlayResult)

    private suspend fun trySite(
        candidate: SiteWithSource,
        title: String,
        year: String,
    ): Scored? {
        val items = VodCmsRepository.search(candidate.site, title)
        if (items.isEmpty()) return null

        val best = items
            .map { item -> item to score(title, year, item) }
            .filter { it.second >= MIN_SCORE }
            .maxByOrNull { it.second } ?: return null

        var item = best.first
        if (!item.playable && item.vodId.isNotBlank()) {
            item = VodCmsRepository.detail(candidate.site, item.vodId) ?: item
        }

        val lines = item.lines.filter { it.episodes.isNotEmpty() }
        if (lines.isEmpty()) return null

        return Scored(
            score = best.second,
            result = VodPlayResult(
                sourceName = candidate.sourceName,
                siteName = candidate.site.name,
                vodId = item.vodId,
                name = item.name,
                lines = lines,
            ),
        )
    }

    private fun score(query: String, year: String, item: VodCmsItem): Int {
        val q = normalize(query)
        val n = normalize(item.name)
        if (q.isEmpty() || n.isEmpty()) return 0

        var score = when {
            q == n -> 100
            n.startsWith(q) || q.startsWith(n) -> 82
            n.contains(q) || q.contains(n) -> 70
            else -> 0
        }

        if (score > 0 && year.isNotBlank() && item.year.contains(year)) score += 2
        return score
    }

    private fun normalize(text: String): String {
        val builder = StringBuilder(text.length)
        text.lowercase().forEach { ch ->
            if (ch.isLetterOrDigit()) builder.append(ch)
        }
        return builder.toString()
    }
}
