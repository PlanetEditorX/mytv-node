package top.yogiczy.mytv.core.data.utils

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.repositories.iptv.parser.IptvParser
import top.yogiczy.mytv.core.data.repositories.iptv.parser.IptvParser.ChannelItem

/**
 * TVBox 配置抽取器。
 *
 * 目标：把一份 TVBox 配置（单仓 / 多仓，可嵌套）里的「直播线路」展开成可直接上屏的频道，
 * 让 TVBox 配置能作为一种直播源参与聚合、排序。
 *
 * 支持的嵌套形态：
 * - 单仓：顶层含 `lives` 数组；取 `type in (0,3)` 且 `url` 为 http(s) 的条目，
 *   拉取该 url（m3u/txt）后用现有 [IptvParser] 解析。
 * - 多仓：顶层含 `urls` 数组（或顶层直接是数组），每项 `{name,url}` 指向子配置，递归展开。
 * - 支持「多仓 → 多仓 → 单仓 → lives」最多 3 层；同一 url 只拉一次。
 * - 其余（type=1 的 json、spider/`clan://`/`js:` 等需专用爬虫的线路）跳过并记录日志，
 *   不会阻断其它线路。
 */
object TvBoxExtractor {

    private val log = Logger.create("TvBoxExtractor")
    private val json = Json { ignoreUnknownKeys = true }

    private const val MAX_DEPTH = 3

    /** 粗略判断一段文本是否是 TVBox 配置（避免把普通 m3u/txt 误判）。 */
    fun looksLikeConfig(raw: String): Boolean {
        val text = raw.trimStart().removePrefix("\uFEFF")
        if (text.startsWith("[")) return true
        if (!text.startsWith("{")) return false
        return hasKey(text, "lives") || hasKey(text, "urls")
    }

    private fun hasKey(text: String, key: String): Boolean =
        text.contains("\"$key\"") || text.contains("\"$key\":")

    /** 从配置文本展开所有可用直播线路为频道条目。 */
    suspend fun loadChannels(raw: String): List<ChannelItem> {
        val out = mutableListOf<ChannelItem>()
        val seen = mutableSetOf<String>()
        collect(raw, 0, seen, out)
        log.i("TVBox 配置展开完成：${out.size} 个频道条目")
        return out
    }

    private suspend fun collect(
        raw: String,
        depth: Int,
        seen: MutableSet<String>,
        out: MutableList<ChannelItem>,
    ) {
        if (depth > MAX_DEPTH) return
        val element = parse(raw)
        if (element == null) {
            log.e("TVBox 配置解析失败：不是合法 JSON")
            return
        }

        if (element is JsonArray) {
            fetchChildren(element, depth, seen, out)
            return
        }
        if (element !is JsonObject) return

        val lives = runCatching { element["lives"]?.jsonArray }.getOrNull()
        if (lives != null) {
            loadLives(lives, seen, out)
            return
        }
        val urls = runCatching { element["urls"]?.jsonArray }.getOrNull()
        if (urls != null) fetchChildren(urls, depth, seen, out)
    }

    private fun parse(raw: String): JsonElement? {
        return runCatching { json.parseToJsonElement(raw) }.getOrNull()
            ?: runCatching {
                json.parseToJsonElement(raw.trim().removePrefix("\uFEFF"))
            }.getOrNull()
    }

    /** 多仓：遍历 {name,url} 子配置，拉取后递归。 */
    private suspend fun fetchChildren(
        children: JsonArray,
        depth: Int,
        seen: MutableSet<String>,
        out: MutableList<ChannelItem>,
    ) {
        children.forEach { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val name = obj.string("name").orEmpty()
            val url = obj.string("url")?.trim().orEmpty()
            if (url.isBlank() || !isHttp(url)) {
                log.d("跳过多仓子项「$name」：非 http 地址")
                return@forEach
            }
            if (!seen.add(url)) return@forEach
            val data = fetch(url, obj.string("ua"))
            if (data.isBlank()) return@forEach
            if (looksLikeConfig(data)) {
                collect(data, depth + 1, seen, out)
            } else {
                // 少数多仓子项直接指向播放列表
                parsePlaylist(name, url, data, out)
            }
        }
    }

    /** 单仓：lives 数组。 */
    private suspend fun loadLives(
        lives: JsonArray,
        seen: MutableSet<String>,
        out: MutableList<ChannelItem>,
    ) {
        lives.forEach { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val name = obj.string("name").orEmpty()
            val type = obj.int("type") ?: 0
            val url = obj.string("url")?.trim().orEmpty()

            if (type != 0 && type != 3) {
                log.d("跳过 TVBox 线路「$name」：type=$type 需专用爬虫")
                return@forEach
            }
            if (url.isBlank() || !isHttp(url)) {
                log.d("跳过 TVBox 线路「$name」：非 http 地址")
                return@forEach
            }
            if (!seen.add(url)) return@forEach

            val data = fetch(url, obj.string("ua"))
            if (data.isBlank()) return@forEach
            parsePlaylist(name, url, data, out)
        }
    }

    private suspend fun parsePlaylist(
        name: String,
        url: String,
        data: String,
        out: MutableList<ChannelItem>,
    ) {
        val parser = IptvParser.instances.firstOrNull { it.isSupport(url, data) }
        if (parser == null) {
            log.d("跳过线路「$name」：无匹配解析器")
            return
        }
        val items = runCatching { parser.parse(data) }
            .getOrElse { ex ->
                log.e("解析线路「$name」失败", ex)
                emptyList()
            }
        val groupName = name.ifBlank { "TVBox" }
        out += items.map { it.copy(groupName = groupName) }
    }

    private suspend fun fetch(url: String, ua: String?): String {
        return runCatching {
            val userAgent = ua?.trim().orEmpty()
            if (userAgent.isBlank()) {
                url.request { body -> body.string() } ?: ""
            } else {
                url.request({ it.header("User-Agent", userAgent) }) { body -> body.string() } ?: ""
            }
        }.getOrElse { ex ->
            log.e("拉取 TVBox 线路失败：$url", ex)
            ""
        }
    }

    private fun isHttp(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun JsonObject.int(key: String): Int? =
        runCatching { this[key]?.jsonPrimitive?.intOrNull }.getOrNull()
}
