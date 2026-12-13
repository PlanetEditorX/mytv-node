package top.yogiczy.mytv.core.data.utils

import kotlinx.serialization.json.Json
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
 * 目标：把一份 TVBox 配置（单仓 / 多仓）里的「直播线路」展开成可直接上屏的频道，
 * 让 TVBox 配置能作为一种直播源参与聚合、排序。
 *
 * 支持范围（MVP）：
 * - 单仓配置：顶层含 `lives` 数组；只取 `type in (0,3)` 且 `url` 为 http(s) 的条目，
 *   拉取该 url（m3u/txt）后用现有 [IptvParser] 解析。
 * - 多仓配置：顶层含 `urls` 数组，递归拉取每个子配置（深度 1）再按单仓处理。
 * - 其余（type=1 的 json、spider/`clan://`/`js:` 等需专用爬虫的线路）跳过并记录日志，
 *   不会阻断其它线路。
 */
object TvBoxExtractor {

    private val log = Logger.create("TvBoxExtractor")
    private val json = Json { ignoreUnknownKeys = true }

    /** 粗略判断一段文本是否是 TVBox 配置（避免把普通 m3u/txt 误判）。 */
    fun looksLikeConfig(raw: String): Boolean {
        val text = raw.trimStart().removePrefix("\uFEFF")
        if (!text.startsWith("{")) return false
        return hasKey(text, "lives") || hasKey(text, "urls")
    }

    private fun hasKey(text: String, key: String): Boolean =
        text.contains("\"$key\"") || text.contains("\"$key\":")

    /**
     * 从配置文本展开所有可用直播线路为频道条目。
     * @param raw 配置原始文本
     * @param depth 多仓递归深度保护
     */
    suspend fun loadChannels(raw: String, depth: Int = 0): List<ChannelItem> {
        if (depth > 1) return emptyList()

        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: runCatching {
                // 有些配置文本带 BOM / 前后空白
                json.parseToJsonElement(raw.trim().removePrefix("\uFEFF")).jsonObject
            }.getOrNull()
        if (root == null) {
            log.e("TVBox 配置解析失败：不是合法 JSON 对象")
            return emptyList()
        }

        val result = mutableListOf<ChannelItem>()

        // 多仓：urls 数组，逐个拉取子配置
        val urls = runCatching { root["urls"]?.jsonArray }.getOrNull()
        if (urls != null && root["lives"] == null) {
            urls.forEach { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
                val url = obj.string("url") ?: return@forEach
                if (!isHttp(url)) {
                    log.d("跳过多仓子配置（非 http）：$url")
                    return@forEach
                }
                val sub = runCatching { url.request { body -> body.string() } ?: "" }
                    .getOrElse { ex ->
                        log.e("拉取多仓子配置失败：$url", ex)
                        ""
                    }
                if (sub.isNotBlank() && looksLikeConfig(sub)) {
                    result += loadChannels(sub, depth + 1)
                }
            }
            return result
        }

        // 单仓：lives 数组
        val lives = runCatching { root["lives"]?.jsonArray }.getOrNull()
        if (lives == null) {
            log.e("TVBox 配置缺少 lives 字段")
            return result
        }

        lives.forEach { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val name = obj.string("name").orEmpty()
            val type = obj.int("type") ?: 0
            val url = obj.string("url")?.trim().orEmpty()

            if (type != 0 && type != 3) {
                log.d("跳过 TVBox 线路「$name」：type=$type 需专用爬虫")
                return@forEach
            }
            if (url.isBlank()) return@forEach
            if (!isHttp(url)) {
                log.d("跳过 TVBox 线路「$name」：非 http 地址（可能是 spider/clan）：$url")
                return@forEach
            }

            val data = runCatching { url.request { body -> body.string() } ?: "" }
                .getOrElse { ex ->
                    log.e("拉取 TVBox 线路「$name」失败：$url", ex)
                    ""
                }
            if (data.isBlank()) return@forEach

            val parser = IptvParser.instances.firstOrNull { it.isSupport(url, data) }
            if (parser == null) {
                log.d("跳过 TVBox 线路「$name」：无匹配解析器")
                return@forEach
            }

            val items = runCatching { parser.parse(data) }
                .getOrElse { ex ->
                    log.e("解析 TVBox 线路「$name」失败", ex)
                    emptyList()
                }
            // 用线路名作为分组名，避免多线路下分组爆炸；保留频道名不变以便聚合合并
            val groupName = name.ifBlank { "TVBox" }
            result += items.map { it.copy(groupName = groupName) }
        }

        log.i("TVBox 配置展开完成：${lives.size} 条线路，${result.size} 个频道条目")
        return result
    }

    private fun isHttp(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun JsonObject.int(key: String): Int? =
        runCatching { this[key]?.jsonPrimitive?.intOrNull }.getOrNull()
}
