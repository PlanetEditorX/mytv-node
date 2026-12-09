package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import top.yogiczy.mytv.tv.ui.utils.Configs

/**
 * 按地址正则指定流类型。
 *
 * Media3 用 `Util.inferContentType` 按 URL 后缀猜容器：地址不带 `.m3u8`（或者后缀是假的，
 * 比如 `/live/123` 实际是 HLS、`/xx.m3u8` 实际是裸 TS）时，猜错就会报到
 * 「None of the available extractors could read the stream」或者一直转圈。
 *
 * 这里给用户一个开关口子：一行一条规则，形如
 * ```
 * hls ^http://example\.com/live/\d+$
 * ts  ^http://example\.com/ts/
 * ```
 * 第一条命中的规则生效，让 Media3 跳过猜测、直接按指定容器解析。
 *
 * 解析结果按原文缓存：规则串只在设置里改动时才会变，每次换台重新编译正则是浪费。
 */
object MediaStreamRules {

    enum class Kind(val label: String) {
        /** HLS（m3u8，含 302 之后才是清单的地址） */
        HLS("HLS"),

        /** 裸 MPEG-TS / 渐进式媒体 */
        TS("TS"),
    }

    data class Rule(val kind: Kind, val pattern: Regex, val line: String)

    @Volatile
    private var cachedRaw: String? = null

    @Volatile
    private var cachedRules: List<Rule> = emptyList()

    /** 解析规则串；坏正则跳过，不让一行手滑的规则把播放整体搞挂 */
    fun parse(raw: String): List<Rule> {
        if (raw == cachedRaw) return cachedRules

        val rules = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val sep = line.indexOfFirst { it.isWhitespace() }
                if (sep <= 0) return@mapNotNull null

                val kind = when (line.substring(0, sep).lowercase()) {
                    "hls", "m3u8" -> Kind.HLS
                    "ts", "mpegts" -> Kind.TS
                    else -> return@mapNotNull null
                }
                val body = line.substring(sep).trim()
                if (body.isEmpty()) return@mapNotNull null

                val regex = runCatching { Regex(body) }.getOrNull() ?: return@mapNotNull null
                Rule(kind, regex, line)
            }
            .toList()

        cachedRules = rules
        cachedRaw = raw
        return rules
    }

    /** 取第一条命中的规则，没有就返回 null（交回 Media3 自己猜） */
    fun match(url: String, raw: String = Configs.mediaStreamRules): Kind? {
        if (raw.isBlank()) return null
        return parse(raw).firstOrNull { it.pattern.containsMatchIn(url) }?.kind
    }

    /** 设置页回显用：有效规则条数（注释与坏行不算） */
    fun validRuleCount(raw: String = Configs.mediaStreamRules): Int =
        if (raw.isBlank()) 0 else parse(raw).size
}
