package top.yogiczy.mytv.core.data.repositories.vod

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yogiczy.mytv.core.data.network.TrustAllSSLSocketFactory
import top.yogiczy.mytv.core.data.network.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.entities.vod.VodCmsCategory
import top.yogiczy.mytv.core.data.entities.vod.VodCmsItem
import top.yogiczy.mytv.core.data.entities.vod.VodEpisode
import top.yogiczy.mytv.core.data.entities.vod.VodPlayLine
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.vodSearchTitleVariants
import top.yogiczy.mytv.core.data.network.GirigiriTransport
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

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

    /**
     * 采集站共享客户端：复用连接池/TLS 会话，避免每个请求都新建 OkHttpClient（每次重新握手）。
     * 超时比旧实现收紧：单请求 7s，总站超时 9s 才能保证详情页 10s 内出候选。
     */
    private val cmsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .sslSocketFactory(
                TrustAllSSLSocketFactory.sslSocketFactory,
                TrustAllSSLSocketFactory.trustManager,
            )
            .hostnameVerifier { _, _ -> true }
            .followRedirects(true)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .connectionPool(ConnectionPool(24, 2, TimeUnit.MINUTES))
            .build()
    }

    /** 站点失败原因（写日志用）：TIMEOUT / TLS / HTTP_403 / PARSE_JSON / PARSE_EMPTY / DNS / CONNECT / NETWORK */
    private fun classifyFailure(e: Throwable): String = when {
        e is CancellationException -> "CANCELLED"
        e is SocketTimeoutException || e is InterruptedIOException ||
            e.message?.contains("timeout", true) == true -> "TIMEOUT"
        e is SSLException || e.cause is SSLException ||
            e.message?.contains("SSL", true) == true ||
            e.message?.contains("handshake", true) == true -> "TLS"
        e is UnknownHostException || e.cause is UnknownHostException -> "DNS"
        e is ConnectException || e.cause is ConnectException -> "CONNECT"
        else -> "NETWORK"
    }

    private data class CmsFetch(
        val items: List<VodCmsItem> = emptyList(),
        val categories: List<VodCmsCategory> = emptyList(),
        val reason: String? = null,
        val detail: String = "",
        val ms: Long = 0,
    )

    private data class ParsedFeed(
        val items: List<VodCmsItem>,
        val categories: List<VodCmsCategory> = emptyList(),
        val reason: String? = null,
        val detail: String = "",
    )

    /** 详情页搜索需要的摘要：站点无结果时 [reason] 指明失败原因（NO_MATCH=正常返回空） */
    data class CmsSearchOutcome(
        val items: List<VodCmsItem>,
        val reason: String? = null,
        val detail: String = "",
        val ms: Long = 0,
    )

    suspend fun search(site: TvBoxVodRepository.Site, keyword: String): List<VodCmsItem> =
        searchDetailed(site, keyword).items

    suspend fun searchDetailed(
        site: TvBoxVodRepository.Site,
        keyword: String,
    ): CmsSearchOutcome {
        if (keyword.isBlank()) return CmsSearchOutcome(emptyList(), "EMPTY_KEYWORD")
        // izuko-tv 的 rule 源：search/detail 是两套独立路径，响应包在 info 里。
        if (site.apiKind == "girigiri") return girigiriSearchDetailed(site, keyword)

        val started = System.currentTimeMillis()
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val detailUrl = buildUrl(site.api, "ac=detail&wd=$encoded")
        val detail = requestItems(site, "ac=detail&wd=$encoded")
        if (detail.items.isNotEmpty()) {
            return CmsSearchOutcome(detail.items, null, "", System.currentTimeMillis() - started)
        }
        // 网络/TLS/超时/HTTP 错误：换 ac=list 只会再拖一个超时，直接判失败
        val detailFailed = detail.reason != null && !isRetryableReason(detail.reason)
        if (detailFailed) {
            val ms = System.currentTimeMillis() - started
            return CmsSearchOutcome(emptyList(), detail.reason, detail.detail, ms)
        }

        // 正常空结果或返回格式缺 list 字段：少数站点不认 ac=detail，退回 ac=list 再试一次
        val list = requestItems(site, "ac=list&wd=$encoded")
        if (list.items.isNotEmpty()) {
            val items = list.items.map { item ->
                if (item.playable || item.vodId.isBlank()) item
                else detail(site, item.vodId) ?: item
            }
            return CmsSearchOutcome(items, null, "", System.currentTimeMillis() - started)
        }
        val reason = when {
            list.reason != null && !isRetryableReason(list.reason) -> list.reason
            detail.reason != null && !isRetryableReason(detail.reason) -> detail.reason
            list.reason != null -> list.reason
            detail.reason != null -> detail.reason
            else -> "NO_MATCH"
        }
        return CmsSearchOutcome(
            items = emptyList(),
            reason = reason,
            detail = list.detail.ifBlank { detail.detail }.ifBlank { "url=$detailUrl" },
            ms = System.currentTimeMillis() - started,
        )
    }

    private fun isRetryableReason(reason: String): Boolean =
        reason == "NO_MATCH" || reason == "PARSE_JSON" || reason == "PARSE_EMPTY"

    suspend fun detail(site: TvBoxVodRepository.Site, vodId: String): VodCmsItem? {
        if (vodId.isBlank()) return null
        if (site.apiKind == "girigiri") return girigiriDetail(site, vodId)
        val fetch = requestItems(site, "ac=detail&ids=$vodId")
        if (fetch.reason != null) {
            log.w("站点详情失败 ${site.name} reason=${fetch.reason} ids=$vodId ms=${fetch.ms} detail=${fetch.detail}")
        }
        return fetch.items.firstOrNull()
    }

    /**
     * izuko-tv 内置「girigiri 愛動漫」rule 源。
     *
     * 搜索：`{api}/get_list?vod_name={keyword}&limit=20&offset=0`
     * 详情：`{api}/get_detail?vod_id={id}`，`info` 里是苹果 CMS 同构的
     * `vod_play_from` / `vod_play_url`，可直接复用 [parseLines]。
     */
    /**
     * girigiri 优先走 Conscrypt/代理传输；失败再退回系统 OkHttp。
     * 两句都记日志，便于区分网络与解析问题；都失败时抛出最后一次异常供上方归类原因。
     */
    private suspend fun girigiriTextOrThrow(url: String, ua: String): String {
        var last: Throwable? = null
        runCatching {
            GirigiriTransport.requestText(url, mapOf("User-Agent" to ua))
        }.onSuccess { if (it.isNotBlank()) return it }
            .onFailure { last = it; log.e("girigiri Conscrypt/代理请求失败：$url", it) }

        runCatching {
            url.request({ it.header("User-Agent", ua) }) { body -> body.string() }
        }.onSuccess { if (!it.isNullOrBlank()) return it }
            .onFailure { last = it; log.e("girigiri 直连失败：$url", it) }

        throw last ?: IOException("girigiri 响应为空")
    }

    private suspend fun girigiriSearchDetailed(
        site: TvBoxVodRepository.Site,
        keyword: String,
    ): CmsSearchOutcome = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val url = "${site.api.trimEnd('/')}/get_list?vod_name=$encoded&limit=20&offset=0"
        val raw = try {
            girigiriTextOrThrow(url, site.ua)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return@withContext CmsSearchOutcome(
                emptyList(),
                classifyFailure(e),
                "${e.javaClass.simpleName}: ${e.message?.take(160)}",
                System.currentTimeMillis() - started,
            )
        }
        val parsed = runCatching {
            val root = json.parseToJsonElement(raw.trimStart().removePrefix("\uFEFF")).jsonObject
            val arr = root["info"]?.jsonObject?.get("rows")?.jsonArray
                ?: return@runCatching CmsSearchOutcome(
                    emptyList(), "PARSE_JSON", "缺少 info.rows：${raw.take(80)}",
                    System.currentTimeMillis() - started,
                )
            val items = arr.mapNotNull { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                val name = obj.string("vod_name") ?: return@mapNotNull null
                VodCmsItem(
                    vodId = obj.string("vod_id").orEmpty(),
                    name = name,
                    year = obj.string("vod_year").orEmpty(),
                    pic = obj.string("vod_pic").orEmpty(),
                    remarks = obj.string("vod_remarks").orEmpty(),
                )
            }
            CmsSearchOutcome(
                items = items,
                reason = if (items.isEmpty()) "NO_MATCH" else null,
                ms = System.currentTimeMillis() - started,
            )
        }.getOrElse { e ->
            CmsSearchOutcome(
                emptyList(), "PARSE_JSON", "${e.javaClass.simpleName}: ${e.message?.take(120)}",
                System.currentTimeMillis() - started,
            )
        }
        parsed
    }

    private suspend fun girigiriDetail(
        site: TvBoxVodRepository.Site,
        vodId: String,
    ): VodCmsItem? = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val url = "${site.api.trimEnd('/')}/get_detail?vod_id=$vodId"
        val raw = try {
            girigiriTextOrThrow(url, site.ua)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.w("girigiri 详情失败 reason=${classifyFailure(e)} ids=$vodId ms=${System.currentTimeMillis() - started} detail=${e.message?.take(120)}")
            return@withContext null
        }

        val item = runCatching {
            val info = json.parseToJsonElement(raw.trimStart().removePrefix("\uFEFF"))
                .jsonObject["info"]?.jsonObject ?: return@runCatching null
            VodCmsItem(
                vodId = info.string("vod_id").orEmpty(),
                name = info.string("vod_name").orEmpty(),
                year = info.string("vod_year").orEmpty(),
                pic = info.string("vod_pic").orEmpty(),
                remarks = info.string("vod_remarks").orEmpty(),
                lines = parseLines(
                    from = info.string("vod_play_from").orEmpty(),
                    urls = info.string("vod_play_url").orEmpty(),
                ),
            )
        }.getOrElse { e ->
            log.w("girigiri 详情解析失败 reason=PARSE_JSON ids=$vodId detail=${e.message?.take(120)}")
            null
        }
        if (item == null) {
            log.w("girigiri 详情为空 reason=PARSE_EMPTY ids=$vodId raw=${raw.take(80)}")
        }
        item
    }

    private suspend fun requestItems(
        site: TvBoxVodRepository.Site,
        params: String,
    ): CmsFetch = withContext(Dispatchers.IO) {
        val url = buildUrl(site.api, params)
        val started = System.currentTimeMillis()
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", site.ua)
                .header("Referer", site.api)
                .build()
            cmsClient.newCall(request).await().use { response ->
                val ms = System.currentTimeMillis() - started
                val code = response.code
                val raw = response.body?.string().orEmpty()
                if (code !in 200..299) {
                    val reason = if (code == 403) "HTTP_403" else "HTTP_$code"
                    CmsFetch(
                        reason = reason,
                        detail = "HTTP $code ${response.message} body=${raw.take(100).replace('\n', ' ')}",
                        ms = ms,
                    )
                } else {
                    val parsed = parseItems(raw)
                    CmsFetch(
                        items = parsed.items,
                        categories = parsed.categories,
                        reason = parsed.reason,
                        detail = parsed.detail,
                        ms = ms,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            CmsFetch(
                reason = classifyFailure(e),
                detail = "${e.javaClass.simpleName}: ${e.message?.take(160)}",
                ms = System.currentTimeMillis() - started,
            )
        }
    }

    private fun parseItems(raw: String): ParsedFeed {
        val root = runCatching {
            json.parseToJsonElement(raw.trimStart().removePrefix("\uFEFF"))
        }.getOrNull() as? JsonObject ?: return ParsedFeed(
            items = emptyList(),
            reason = "PARSE_JSON",
            detail = "非 JSON 响应：${raw.take(100).replace('\n', ' ')}",
        )

        val array = runCatching { root["list"]?.jsonArray }.getOrNull()
            ?: runCatching { root["data"]?.jsonArray }.getOrNull()
            ?: return ParsedFeed(
                items = emptyList(),
                reason = "PARSE_JSON",
                detail = "缺少 list/data 字段：${raw.take(100).replace('\n', ' ')}",
            )

        val items = array.mapNotNull { el ->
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
                typeId = obj.string("type_id").orEmpty(),
                typeName = obj.string("type_name").orEmpty(),
                className = obj.string("vod_class").orEmpty(),
                score = obj.string("vod_score").orEmpty(),
                content = obj.string("vod_content").orEmpty(),
                area = obj.string("vod_area").orEmpty(),
                lang = obj.string("vod_lang").orEmpty(),
                actors = obj.string("vod_actor").orEmpty(),
                directors = obj.string("vod_director").orEmpty(),
            )
        }
        if (array.isNotEmpty() && items.isEmpty()) {
            return ParsedFeed(
                items = emptyList(),
                reason = "PARSE_EMPTY",
                detail = "list 有 ${array.size} 条但均无 vod_name：${raw.take(100).replace('\n', ' ')}",
            )
        }
        val categories = runCatching { root["class"]?.jsonArray }.getOrNull()
            ?.mapNotNull { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                val id = obj.string("type_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                VodCmsCategory(
                    id = id,
                    name = obj.string("type_name").orEmpty().ifBlank { "分类$id" },
                    parentId = obj.string("type_pid").orEmpty(),
                )
            }
            .orEmpty()
        return ParsedFeed(items, categories)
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

    /**
     * 站点推荐：拉取一个采集源首页最新的一页内容（TVBox 的 homeContent 等价物）。
     * 仅用于首页展示；点击后仍用标题回到详情页的多源匹配流程。
     */
    suspend fun latest(source: VodSource, limit: Int = 20): List<VodCmsItem> = withContext(Dispatchers.IO) {
        val site = runCatching {
            withTimeoutOrNull(2_000L) { TvBoxVodRepository.loadSites(source) }
        }.getOrNull().orEmpty().firstOrNull { it.searchable } ?: return@withContext emptyList()

        requestItems(site, "ac=detail&pg=1").items.take(limit.coerceAtLeast(1))
    }

    /** 采集站分类（`ac=list` 的 `class` 字段）。 */
    suspend fun categories(site: TvBoxVodRepository.Site): List<VodCmsCategory> =
        withContext(Dispatchers.IO) {
            val fetch = requestItems(site, "ac=list&pg=1")
            if (fetch.categories.isNotEmpty()) return@withContext fetch.categories
            requestItems(site, "ac=detail&pg=1").categories
        }

    /** 按采集站分类浏览；[filter] 为站点的 `f=` 筛选值，没有就传空。 */
    suspend fun browse(
        site: TvBoxVodRepository.Site,
        typeId: String,
        page: Int,
        filter: String = "",
        sort: String = "recommend",
    ): List<VodCmsItem> = withContext(Dispatchers.IO) {
        val params = buildString {
            append("ac=detail&pg=").append(page.coerceAtLeast(1))
            if (typeId.isNotBlank()) append("&t=").append(typeId)
            if (filter.isNotBlank()) append("&f=").append(filter)
            when (sort) {
                "rank" -> append("&by=score")
                "time" -> append("&by=time")
            }
        }
        requestItems(site, params).items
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
    /** 用户自定义 TVBox 配置拉取慢时不能拖死详情页：最多等 2s，超时只用内置直连源 */
    private const val SOURCE_CONFIG_TIMEOUT_MS = 2_000L
    private const val SITE_TIMEOUT_MS = 7_000L
    /** 详情页从进入搜索到出候选的硬上限（加上配置 2s 仍 <10s） */
    private const val TOTAL_TIMEOUT_MS = 7_500L
    /** 22 个采集站里设备侧有 4-5 个会 TLS 重置、每次卡 1-6 秒；并发给到 12 免得它们占着名额拖慢命中站 */
    private const val SEARCH_CONCURRENCY = 12
    private const val MAX_RESULTS = 5
    private const val MIN_SCORE = 55
    private const val MAX_TITLES = 8
    private const val CACHE_TTL_MS = 10 * 60 * 1000L

    private data class CachedResults(val results: List<VodPlayResult>, val at: Long)

    private val cache = java.util.concurrent.ConcurrentHashMap<String, CachedResults>()

    /** 切换/删除点播源后调用：旧匹配结果指向的采集站可能已经不可用 */
    fun clearCache() {
        cache.clear()
    }

    private data class SiteWithSource(
        val sourceName: String,
        val site: TvBoxVodRepository.Site,
        val sourceRank: Int,
    )

    /** 单源入口：保留给只关心「能播就行」的调用方 */
    suspend fun resolve(
        sources: List<top.yogiczy.mytv.core.data.entities.vod.VodSource>,
        title: String,
        year: String,
        onStage: (String) -> Unit = {},
    ): VodPlayResult? = resolveAll(sources, title, year, emptyList(), onStage).firstOrNull()

    /**
     * 多源打分：返回按匹配度排序的候选列表（最多 5 个），供详情页「换源」与播放失败兜底。
     *
     * 分数 = 标题精确度 + 年份 + 直链线路比例 + 线路数量 + 源顺序；
     * 站点响应差异很大，先到的高分结果会额外等 3 秒收集其它站点，再按分数排序。
     *
     * [extraTitles]：同一部片子的其它写法（Bangumi 的日文原名 / 别名）。主标题在
     * 某个采集站命中不到（分数 < [MIN_SCORE]）时才会用它再搜一轮，避免每次都多打请求。
     */
    suspend fun resolveAll(
        sources: List<top.yogiczy.mytv.core.data.entities.vod.VodSource>,
        title: String,
        year: String,
        extraTitles: List<String> = emptyList(),
        onStage: (String) -> Unit = {},
        onProgress: (done: Int, total: Int, found: Int) -> Unit = { _, _, _ -> },
    ): List<VodPlayResult> {
        if (sources.isEmpty() || title.isBlank()) return emptyList()

        // 主标题先展开变体（原标题 / 去空白 / 去季数后缀），再接 Bangumi 原名、别名。
        // 采集站按整串 wd 匹配，带空格的「葬送的芙莉莲 第二季」几乎全军覆没，去空格的变体才命中；
        // 只有主标题及其变体都不中时才轮到日文原名/别名，不浪费请求。
        val titles = (vodSearchTitleVariants(title) + extraTitles.flatMap { vodSearchTitleVariants(it) })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_TITLES)

        val cacheKey = titles.joinToString("|") + "|" + year
        cache[cacheKey]?.let { cached ->
            if (System.currentTimeMillis() - cached.at < CACHE_TTL_MS) {
                log.i("命中点播匹配缓存：$title（${cached.results.size} 个候选）")
                return cached.results
            }
            cache.remove(cacheKey)
        }

        val candidates = buildCandidates(sources, onStage)
        if (candidates.isEmpty()) {
            log.e("没有可搜索的采集站")
            return emptyList()
        }

        onStage("搜索 ${candidates.size} 个采集站…")
        onProgress(0, candidates.size, 0)

        // 12 并发 + 共享 OkHttp 连接池：比旧版每请求新建 client 少一半轮次与 TLS 握手；
        // 并发高于 8 是为了不让 TLS 重置/慢站在 7 秒窗口里占住名额，把命中站拖到超时。
        val gate = Semaphore(SEARCH_CONCURRENCY)
        val startedAt = System.currentTimeMillis()
        val ranked = coroutineScope {
            val tasks = candidates.map { candidate ->
                async {
                    try {
                        // Pair 包一层：trySite 正常返回 null（未命中）与 withTimeoutOrNull 超时(null) 区分开
                        val done = withTimeoutOrNull(SITE_TIMEOUT_MS) {
                            gate.withPermit { trySite(candidate, titles, year) to true }
                        }
                        if (done == null) {
                            log.w("站点超时 ${candidate.site.name} reason=TIMEOUT ms=${System.currentTimeMillis() - startedAt}")
                            null
                        } else {
                            done.first
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        log.e("站点搜索异常 ${candidate.site.name} reason=${classifySiteFailure(e)} ms=${System.currentTimeMillis() - startedAt}", e)
                        null
                    }
                }
            }

            val deadline = startedAt + TOTAL_TIMEOUT_MS
            val collected = mutableListOf<Scored>()
            val consumed = BooleanArray(tasks.size)

            while (true) {
                tasks.forEachIndexed { index, task ->
                    if (consumed[index] || !task.isCompleted) return@forEachIndexed
                    consumed[index] = true
                    runCatching { task.getCompleted() }.getOrNull()?.let { collected += it }
                }
                onProgress(consumed.count { it }, tasks.size, collected.size)

                val validCount = collected.count { it.score >= MIN_SCORE }
                // 结果上限 5 个；凑够即返回，不再等慢站
                if (validCount >= MAX_RESULTS) break
                if (consumed.all { it }) break
                if (System.currentTimeMillis() >= deadline) break

                delay(100)
            }

            // 没等完就被打断的站点（候选已满或总超时）也要留痕，否则日志里查不到这些站的去向
            val unfinished = tasks.indices.filter { !consumed[it] }
            if (unfinished.isNotEmpty()) {
                log.i(
                    "提前结束：已有 ${collected.count { it.score >= MIN_SCORE }} 个候选（上限 $MAX_RESULTS），" +
                        "未等完站点 ${unfinished.size}：${unfinished.joinToString { candidates[it].site.name }}"
                )
            }
            tasks.forEach { it.cancel() }

            val out = collected
                .filter { it.score >= MIN_SCORE }
                .sortedWith(
                    compareByDescending<Scored> { it.score }
                        .thenByDescending { it.directRatio }
                        .thenBy { it.sourceRank }
                )
                .distinctBy { "${it.result.siteName}|${it.result.vodId}" }
                .take(MAX_RESULTS)
                .map { it.result }
            log.i(
                "匹配完成 用时=${System.currentTimeMillis() - startedAt}ms 候选=${out.size}/${candidates.size}：" +
                    out.joinToString { "${it.siteName}(${it.sourceName})" }
            )
            out
        }

        if (ranked.isNotEmpty()) {
            cache[cacheKey] = CachedResults(ranked, System.currentTimeMillis())
        }
        return ranked
    }

    /** 读取源的站点清单，按 API 去重并排序（girigiri 优先），供 resolveAll / resolveStreaming 共用 */
    private suspend fun buildCandidates(
        sources: List<top.yogiczy.mytv.core.data.entities.vod.VodSource>,
        onStage: (String) -> Unit,
    ): List<SiteWithSource> {
        onStage("读取 ${sources.size} 个点播源…")
        val loadedBySource = coroutineScope {
            sources.mapIndexed { sourceIndex, source ->
                async {
                    val loaded = runCatching {
                        withTimeoutOrNull(SOURCE_CONFIG_TIMEOUT_MS) {
                            TvBoxVodRepository.loadSites(source)
                        }
                    }.getOrNull().orEmpty()
                    loaded.filter { it.searchable }.map {
                        SiteWithSource(source.name, it, sourceIndex)
                    }
                }
            }.awaitAll()
        }
        val sites = mutableListOf<SiteWithSource>()
        loadedBySource.forEach { sites += it }
        val candidates = sites
            .distinctBy { "${it.site.apiKind}::${it.site.api}" }
            .take(MAX_SITES)
            .sortedBy { if (it.site.apiKind == "girigiri") 0 else 1 }
        log.i("候选采集站 ${candidates.size}：${candidates.joinToString { it.site.name }}")
        return candidates
    }

    /**
     * 流式多源搜索：任一源命中就通过 [onResult] 立刻回调，其余源继续在后台探测。
     *
     * 详情页据此先出集数，用户点集时用已就绪（且记忆优先）的源播放；离开页面协程取消，
     * 已探测到的结果仍留在 [cache] 里，短时间内再进来可直接复用。
     */
    suspend fun resolveStreaming(
        sources: List<top.yogiczy.mytv.core.data.entities.vod.VodSource>,
        title: String,
        year: String,
        type: top.yogiczy.mytv.core.data.entities.vod.VodType,
        extraTitles: List<String> = emptyList(),
        onStage: (String) -> Unit = {},
        onProgress: (done: Int, total: Int, found: Int) -> Unit = { _, _, _ -> },
        onResult: (VodPlayResult) -> Unit = {},
    ): List<VodPlayResult> {
        if (sources.isEmpty() || title.isBlank()) return emptyList()
        val titles = (vodSearchTitleVariants(title) + extraTitles.flatMap { vodSearchTitleVariants(it) })
            .map { it.trim() }.filter { it.isNotBlank() }.distinct().take(MAX_TITLES)
        val cacheKey = titles.joinToString("|") + "|" + year
        cache[cacheKey]?.let { cached ->
            if (System.currentTimeMillis() - cached.at < CACHE_TTL_MS) {
                val ordered = VodSourceMemory.sort(title, type, cached.results)
                ordered.forEach(onResult)
                return ordered
            }
            cache.remove(cacheKey)
        }
        val candidates = buildCandidates(sources, onStage)
        if (candidates.isEmpty()) {
            log.e("没有可搜索的采集站")
            return emptyList()
        }
        onStage("搜索 ${candidates.size} 个采集站…")
        onProgress(0, candidates.size, 0)
        val gate = Semaphore(SEARCH_CONCURRENCY)
        val startedAt = System.currentTimeMillis()
        // 已命中结果：每来一个就写一次缓存，离开页面取消后下次还能直接用
        val partial = mutableListOf<VodPlayResult>()
        val collected = coroutineScope {
            val tasks = candidates.map { candidate ->
                async {
                    try {
                        withTimeoutOrNull(SITE_TIMEOUT_MS) {
                            gate.withPermit { trySite(candidate, titles, year) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        log.e("站点搜索异常 ${candidate.site.name}", e)
                        null
                    }
                }
            }
            val hits = mutableListOf<Scored>()
            val seen = mutableSetOf<String>()
            val consumed = BooleanArray(tasks.size)
            while (!consumed.all { it }) {
                tasks.forEachIndexed { index, task ->
                    if (consumed[index] || !task.isCompleted) return@forEachIndexed
                    consumed[index] = true
                    runCatching { task.getCompleted() }.getOrNull()?.let { scored ->
                        if (scored.score >= MIN_SCORE &&
                            seen.add("${scored.result.siteName}|${scored.result.vodId}")
                        ) {
                            hits += scored
                            partial += scored.result
                            cache[cacheKey] = CachedResults(
                                VodSourceMemory.sort(title, type, partial.toList()),
                                System.currentTimeMillis(),
                            )
                            // 不排序、直接追加：首源命中就让详情页出集数
                            onResult(scored.result)
                        }
                    }
                }
                onProgress(consumed.count { it }, tasks.size, hits.size)
                delay(100)
            }
            hits.sortedWith(
                compareByDescending<Scored> { it.score }
                    .thenByDescending { it.directRatio }
                    .thenBy { it.sourceRank },
            ).take(MAX_RESULTS)
        }
        val ordered = VodSourceMemory.sort(
            title,
            type,
            collected.map { it.result },
        )
        log.i(
            "流式匹配完成 用时=${System.currentTimeMillis() - startedAt}ms 候选=${ordered.size}/${candidates.size}"
        )
        if (ordered.isNotEmpty()) cache[cacheKey] = CachedResults(ordered, System.currentTimeMillis())
        return ordered
    }

    private data class Scored(
        val score: Int,
        val directRatio: Int,
        val sourceRank: Int,
        val result: VodPlayResult,
    )

    private val cmsProbeCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Long>>()

    /** 检测一个 CMS 采集接口是否可用（取第一页，5 分钟缓存） */
    suspend fun probeCms(api: String, apiKind: String = "cms"): Boolean = withContext(Dispatchers.IO) {
        if (api.isBlank()) return@withContext false
        val probeKey = "$apiKind::$api"
        cmsProbeCache[probeKey]?.let { (ok, at) ->
            if (System.currentTimeMillis() - at < PROBE_TTL_MS) return@withContext ok
        }
        val url = if (apiKind == "girigiri") {
            "${api.trimEnd('/')}/get_list?vod_name=&limit=1&offset=0"
        } else {
            VodCmsRepository.buildUrl(api, "ac=detail&pg=1")
        }
        if (apiKind == "girigiri") {
            // 失败时可能要把 Conscrypt / 代理 / 直连依次试一遍，别让「检测」页干等
            val viaConscrypt = withTimeoutOrNull(6_000L) {
                runCatching {
                    GirigiriTransport.requestText(url, mapOf("User-Agent" to PROBE_UA)).contains("\"code\"")
                }.getOrDefault(false)
            } ?: false
            if (viaConscrypt) {
                cmsProbeCache[probeKey] = true to System.currentTimeMillis()
                return@withContext true
            }
        }
        val ok = runCatching {
            val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 4_000
                readTimeout = 4_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", PROBE_UA)
            }
            try {
                val code = connection.responseCode
                if (code !in 200..399) {
                    false
                } else {
                    val buffer = ByteArray(8192)
                    val read = connection.inputStream.use { it.read(buffer) }
                    val body = if (read > 0) String(buffer, 0, read, Charsets.UTF_8) else ""
                    if (apiKind == "girigiri") body.contains("\"code\"") else body.contains("vod_")
                }
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
        cmsProbeCache[probeKey] = ok to System.currentTimeMillis()
        ok
    }

    suspend fun probeCmsList(apis: List<String>): List<Boolean> = coroutineScope {
        apis.map { api -> async { probeCms(api) } }.awaitAll()
    }

    /** 带采集协议（apiKind）的批量检测：内置源里的 girigiri 必须按 girigiri 协议探 */
    suspend fun probeCmsSources(apis: List<Pair<String, String>>): List<Boolean> = coroutineScope {
        apis.map { (api, apiKind) -> async { probeCms(api, apiKind) } }.awaitAll()
    }

    private val probeCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private const val PROBE_TTL_MS = 5 * 60 * 1000L
    private const val PROBE_TIMEOUT_MS = 3_500
    private const val PROBE_UA =
        "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

    /** 探测每个候选的第一集是否能拿到媒体数据；只做轻量 HTTP 预检，不启动播放器。 */
    suspend fun probeResults(results: List<VodPlayResult>): List<Boolean> = coroutineScope {
        results.map { result ->
            async {
                val url = result.lines.firstOrNull()
                    ?.episodes?.firstOrNull { it.url.isNotBlank() }?.url.orEmpty()
                probe(url)
            }
        }.awaitAll()
    }

    private suspend fun probe(url: String): Boolean = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext false
        probeCache[url]?.let { (ok, at) ->
            if (System.currentTimeMillis() - at < PROBE_TTL_MS) return@withContext ok
        }

        val ok = runCatching {
            val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = PROBE_TIMEOUT_MS
                readTimeout = PROBE_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=0-4095")
                setRequestProperty("User-Agent", PROBE_UA)
            }
            try {
                val code = connection.responseCode
                if (code !in 200..399) {
                    false
                } else {
                    val buffer = ByteArray(2048)
                    val read = connection.inputStream.use { it.read(buffer) }
                    val text = if (read > 0) String(buffer, 0, read, Charsets.UTF_8) else ""
                    val type = connection.contentType.orEmpty()
                    when {
                        type.contains("mpegurl", true) || text.contains("#EXTM3U") -> true
                        type.contains("text/html", true) || type.contains("json", true) ->
                            text.contains(".m3u8", true) || text.contains(".mp4", true)
                        read > 0 -> true
                        else -> false
                    }
                }
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)

        probeCache[url] = ok to System.currentTimeMillis()
        ok
    }

    private fun isTitleRetryable(reason: String): Boolean =
        reason == "NO_MATCH" || reason == "PARSE_JSON" || reason == "PARSE_EMPTY"

    private fun classifySiteFailure(e: Throwable): String = when {
        e is CancellationException -> "CANCELLED"
        e is java.net.SocketTimeoutException || e is InterruptedIOException ||
            e.message?.contains("timeout", true) == true -> "TIMEOUT"
        e is SSLException || e.cause is SSLException ||
            e.message?.contains("SSL", true) == true ||
            e.message?.contains("handshake", true) == true -> "TLS"
        e is UnknownHostException || e.cause is UnknownHostException -> "DNS"
        e is ConnectException || e.cause is ConnectException -> "CONNECT"
        else -> "NETWORK"
    }

    private suspend fun trySite(
        candidate: SiteWithSource,
        titles: List<String>,
        year: String,
    ): Scored? {
        val started = System.currentTimeMillis()
        val site = candidate.site
        // 主标题优先；只有主标题正常返回空/解析失败时才退到原名/别名再搜，
        // 网络类失败（超时/TLS/403）直接判站点失败，不再把 4 个标题各拖一遍超时。
        var best: Pair<VodCmsItem, Int>? = null
        var lastReason: String? = null
        var lastDetail = ""
        var attempts = 0

        for (query in titles) {
            attempts++
            val outcome = try {
                VodCmsRepository.searchDetailed(site, query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val reason = classifySiteFailure(e)
                lastReason = reason
                lastDetail = "${e.javaClass.simpleName}: ${e.message?.take(120)}"
                break
            }
            if (outcome.items.isEmpty()) {
                lastReason = outcome.reason ?: "NO_MATCH"
                lastDetail = outcome.detail
                if (!isTitleRetryable(lastReason)) break
                continue
            }
            val found = outcome.items
                .map { item -> item to score(query, year, item) }
                .filter { it.second >= MIN_SCORE }
                .maxByOrNull { it.second }
            val current = best
            if (found != null && (current == null || found.second > current.second)) {
                best = found
            }
            // 完全同名已经够好，不再为其它标题多发请求
            val updated = best
            if (updated != null && updated.second >= 100) break
        }

        val bestPair = best
        if (bestPair == null) {
            log.w(
                "站点未命中 ${site.name} reason=${lastReason ?: "NO_MATCH"} " +
                    "attempts=$attempts ms=${System.currentTimeMillis() - started} " +
                    "detail=${lastDetail.replace('\n', ' ').take(120)}"
            )
            return null
        }
        val bestScore = bestPair.second
        var item = bestPair.first
        if (!item.playable && item.vodId.isNotBlank()) {
            item = VodCmsRepository.detail(site, item.vodId) ?: item
        }

        val lines = item.lines.filter { it.episodes.isNotEmpty() }
        if (lines.isEmpty()) {
            log.w(
                "站点未命中 ${site.name} reason=NO_PLAYABLE score=$bestScore " +
                    "attempts=$attempts ms=${System.currentTimeMillis() - started} name=${item.name}"
            )
            return null
        }

        // 直链比例：全是 m3u8/mp4 的源优先，分享页线路（需要网页解析）排后面
        val episodes = lines.flatMap { it.episodes }
        val directCount = episodes.count {
            it.url.contains(".m3u8", ignoreCase = true) || it.url.contains(".mp4", ignoreCase = true)
        }
        val directRatio = if (episodes.isEmpty()) 0 else directCount * 100 / episodes.size

        log.i(
            "站点命中 ${site.name} score=$bestScore lines=${lines.size} direct=$directRatio% " +
                "attempts=$attempts ms=${System.currentTimeMillis() - started} vodId=${item.vodId}"
        )
        return Scored(
            score = bestScore,
            directRatio = directRatio,
            // girigiri 在分数打平时优先入选：开了代理还把它挤掉的话，详情页就看不到它的线路
            sourceRank = if (site.apiKind == "girigiri") -1 else candidate.sourceRank,
            result = VodPlayResult(
                sourceName = candidate.sourceName,
                siteName = site.name,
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

        if (score > 0 && year.isNotBlank()) {
            val queryYear = year.toIntOrNull()
            val itemYear = item.year.toIntOrNull()
            score += when {
                queryYear != null && itemYear != null -> when (kotlin.math.abs(queryYear - itemYear)) {
                    0 -> 2
                    1 -> 1
                    else -> 0
                }
                // 采集站有的只填了年份字符串的一部分，退回包含判断
                item.year.contains(year) -> 2
                else -> 0
            }
        }
        return score
    }

    /** 分集/续作的中文数字统一成 ASCII：`第二季` 与 `第2季` 归一，避免因写法不同漏配 */
    private val seasonCnRegex = Regex("第([一二三四五六七八九十]+)季")

    private fun cnSeasonNumber(text: String): Int {
        if (text == "十") return 10
        val ten = text.indexOf('十')
        if (ten >= 0) {
            val high = if (ten == 0) 1 else cnDigit(text[0])
            val low = if (ten == text.lastIndex) 0 else cnDigit(text.last())
            return high * 10 + low
        }
        return cnDigit(text.firstOrNull())
    }

    private fun cnDigit(ch: Char?): Int = when (ch) {
        '一' -> 1
        '二' -> 2
        '三' -> 3
        '四' -> 4
        '五' -> 5
        '六' -> 6
        '七' -> 7
        '八' -> 8
        '九' -> 9
        else -> 0
    }

    private fun normalize(text: String): String {
        val builder = StringBuilder(text.length)
        text.lowercase().forEach { ch ->
            if (ch.isLetterOrDigit()) builder.append(ch)
        }
        return seasonCnRegex.replace(builder.toString()) { match ->
            val n = cnSeasonNumber(match.groupValues[1])
            if (n > 0) "第${n}季" else match.value
        }
    }
}
