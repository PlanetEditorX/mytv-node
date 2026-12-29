package top.yogiczy.mytv.core.data.repositories.vod

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.File

/**
 * 从 TVBox 配置里抽取点播采集站（sites）。
 *
 * 只认 type 0/1（CMS 接口）且 api 为 http(s) 的条目；type 3 是 Spider，需要专门的
 * 爬虫运行时，跳过但不影响其它站点。多仓（urls）最多展开 3 层，同一地址只拉一次。
 *
 * 配置原文按 URL 缓存在应用缓存目录，默认 6 小时，避免每次进详情页都重新拉配置。
 */
object TvBoxVodRepository {

    private val log = Logger.create("TvBoxVodRepository")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private const val MAX_DEPTH = 3
    private const val DEFAULT_CACHE_TIME = 6 * 60 * 60 * 1000L
    private const val DEFAULT_UA = "okhttp/3.8.1"

    data class Site(
        val name: String,
        val api: String,
        val searchable: Boolean,
        val ua: String,
        /** 采集协议，见 [VodSource.apiKind] */
        val apiKind: String = "cms",
    )

    /** TVBox 配置里的直播源（`lives`）：远程 m3u/txt 地址，或内联 channels 生成的本地 M3U 内容 */
    data class LiveSource(
        val name: String,
        val url: String = "",
        val isLocal: Boolean = false,
        val content: String? = null,
    )

    suspend fun loadSites(
        source: VodSource,
        cacheTime: Long = DEFAULT_CACHE_TIME,
    ): List<Site> = withContext(Dispatchers.IO) {
        if (source.directApi.isNotBlank()) {
            return@withContext listOf(
                Site(
                    name = source.name.ifBlank { "内置采集" },
                    api = source.directApi,
                    searchable = true,
                    ua = source.userAgent ?: DEFAULT_UA,
                    apiKind = source.apiKind,
                ),
            )
        }

        val raw = fetchRaw(source, cacheTime)
        if (raw.isBlank()) return@withContext emptyList()

        val element = parse(raw) ?: run {
            log.e("点播配置不是合法 JSON：${source.name}")
            return@withContext emptyList()
        }

        val out = mutableListOf<Site>()
        val seenUrls = mutableSetOf<String>()
        collect(element, 0, source, seenUrls, out)

        val dedup = out.distinctBy { it.api }
        log.i("点播配置（${source.name}）解析出 ${dedup.size} 个采集站")
        dedup
    }

    /** 解析 TVBox 配置里的直播源（lives）：支持 url 形式与内联 group/channels 形式，并展开多仓 urls */
    suspend fun loadLives(
        source: VodSource,
        cacheTime: Long = DEFAULT_CACHE_TIME,
    ): List<LiveSource> = withContext(Dispatchers.IO) {
        if (source.directApi.isNotBlank()) return@withContext emptyList()
        val raw = fetchRaw(source, cacheTime)
        if (raw.isBlank()) return@withContext emptyList()
        val element = parse(raw) ?: run {
            log.e("点播配置不是合法 JSON：${source.name}")
            return@withContext emptyList()
        }
        val out = mutableListOf<LiveSource>()
        val seenUrls = mutableSetOf<String>()
        collectLives(element, 0, source, seenUrls, out)
        val result = out.distinctBy { live ->
            if (live.isLocal) "local:${live.name}:${live.content.hashCode()}" else live.url
        }
        log.i("点播配置（${source.name}）解析出 ${result.size} 个直播源")
        result
    }

    private suspend fun collectLives(
        element: JsonElement,
        depth: Int,
        source: VodSource,
        seenUrls: MutableSet<String>,
        out: MutableList<LiveSource>,
    ) {
        if (depth > MAX_DEPTH) return
        if (element is JsonArray) {
            element.forEach { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
                val url = obj.string("url")
                if (url.isNullOrBlank() || !seenUrls.add(url)) return@forEach
                val child = fetch(url, source.userAgent) ?: return@forEach
                parse(child)?.let { collectLives(it, depth + 1, source, seenUrls, out) }
            }
            return
        }
        val obj = element as? JsonObject ?: return
        runCatching { obj["lives"]?.jsonArray }.getOrNull()?.forEach { el ->
            val live = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            parseLiveEntry(live, source, seenUrls, out)
        }
        runCatching { obj["urls"]?.jsonArray }.getOrNull()?.forEach { el ->
            val child = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val url = child.string("url") ?: return@forEach
            if (url.isBlank() || !seenUrls.add(url)) return@forEach
            val childRaw = fetch(url, source.userAgent) ?: return@forEach
            parse(raw = childRaw)?.let { collectLives(it, depth + 1, source, seenUrls, out) }
        }
    }

    private fun parseLiveEntry(
        entry: JsonObject,
        source: VodSource,
        seenUrls: MutableSet<String>,
        out: MutableList<LiveSource>,
    ) {
        val name = entry.string("name")?.trim().orEmpty().ifBlank { null }
            ?: entry.string("group")?.trim().orEmpty().ifBlank { null }
            ?: source.name.ifBlank { "TVBox 直播" }
        val url = entry.string("url")?.trim().orEmpty()
        if (url.isNotBlank() && isHttp(url) && seenUrls.add(url)) {
            out += LiveSource(name = name, url = url)
        }
        val channels = runCatching { entry["channels"]?.jsonArray }.getOrNull() ?: return
        val m3u = StringBuilder()
        var count = 0
        channels.forEach { el ->
            val channel = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val channelName = channel.string("name")?.trim().orEmpty()
            if (channelName.isEmpty()) return@forEach
            val urls = mutableListOf<String>()
            runCatching { channel["urls"]?.jsonArray }.getOrNull()?.forEach { u ->
                runCatching { u.jsonPrimitive.content.trim() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { urls += it }
            }
            channel.string("url")?.trim()?.takeIf { it.isNotEmpty() }?.let { urls += it }
            urls.forEach { channelUrl ->
                m3u.append("#EXTINF:-1 tvg-name=\"")
                    .append(channelName.replace("\"", ""))
                    .append("\",")
                    .append(channelName)
                    .append("\n")
                    .append(channelUrl)
                    .append("\n")
                count++
            }
        }
        if (count > 0) {
            out += LiveSource(
                name = name,
                isLocal = true,
                content = "#EXTM3U\n$m3u",
            )
        }
    }

    private suspend fun collect(
        element: JsonElement,
        depth: Int,
        source: VodSource,
        seenUrls: MutableSet<String>,
        out: MutableList<Site>,
    ) {
        if (depth > MAX_DEPTH) return

        if (element is JsonArray) {
            element.forEach { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
                val url = obj.string("url")
                if (url.isNullOrBlank() || !seenUrls.add(url)) return@forEach
                val child = fetch(url, source.userAgent) ?: return@forEach
                parse(child)?.let { collect(it, depth + 1, source, seenUrls, out) }
            }
            return
        }

        val obj = element as? JsonObject ?: return
        val sites = runCatching { obj["sites"]?.jsonArray }.getOrNull()
        if (sites != null) {
            sites.forEach { el ->
                val site = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
                val api = site.string("api")?.trim().orEmpty()
                if (api.isEmpty() || !isHttp(api)) return@forEach
                val type = site.string("type")?.trim().orEmpty()
                if (type != "0" && type != "1") return@forEach

                out += Site(
                    name = site.string("name")?.ifBlank { null }
                        ?: site.string("key")?.ifBlank { null }
                        ?: api,
                    api = api,
                    searchable = site.string("searchable")?.trim() != "0",
                    ua = source.userAgent ?: DEFAULT_UA,
                )
            }
            return
        }

        val urls = runCatching { obj["urls"]?.jsonArray }.getOrNull() ?: return
        urls.forEach { el ->
            val child = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val url = child.string("url") ?: return@forEach
            if (url.isBlank() || !seenUrls.add(url)) return@forEach
            val childRaw = fetch(url, source.userAgent) ?: return@forEach
            parse(childRaw)?.let { collect(it, depth + 1, source, seenUrls, out) }
        }
    }

    private suspend fun fetchRaw(source: VodSource, cacheTime: Long): String {
        if (source.isLocal) {
            return runCatching { File(source.url).readText() }.getOrDefault("")
        }

        val cacheFile = cacheFile(source.url)
        val fresh = cacheTime <= 0 || System.currentTimeMillis() - cacheFile.lastModified() < cacheTime
        if (cacheFile.exists() && fresh) {
            return runCatching { cacheFile.readText() }.getOrDefault("")
        }

        val raw = fetch(source.url, source.userAgent)
        if (!raw.isNullOrBlank()) {
            runCatching {
                cacheFile.parentFile?.mkdirs()
                cacheFile.writeText(raw)
            }
            return raw
        }
        // 远程配置拉取失败/超时：退回旧缓存而不是空列表，避免详情页搜索前白等后啥源都没有
        return if (cacheFile.exists()) {
            runCatching { cacheFile.readText() }.getOrDefault("")
        } else {
            ""
        }
    }

    private suspend fun fetch(url: String, ua: String?): String? {
        return runCatching {
            url.request({
                it.header("User-Agent", ua ?: DEFAULT_UA)
                    .header("Referer", url)
            }) { body -> body.string() }
        }.onFailure { log.e("拉取点播配置失败：$url", it) }.getOrNull()
    }

    private fun parse(raw: String): JsonElement? = runCatching {
        json.parseToJsonElement(raw.trimStart().removePrefix("\uFEFF"))
    }.getOrNull()

    private fun cacheFile(url: String): File {
        val name = "vod_source_${url.hashCode().toUInt().toString(16)}.json"
        return File(Globals.cacheDir, "vod_source_cache/$name")
    }

    /** 清空配置缓存（管理台换源/删源后调用） */
    fun clearCache() {
        runCatching {
            File(Globals.cacheDir, "vod_source_cache").deleteRecursively()
        }
    }

    private fun isHttp(url: String) = url.startsWith("http://") || url.startsWith("https://")

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull()
}
