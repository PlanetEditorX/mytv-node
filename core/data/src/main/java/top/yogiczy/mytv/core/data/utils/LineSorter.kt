package top.yogiczy.mytv.core.data.utils

import top.yogiczy.mytv.core.data.entities.channel.ChannelLine

/**
 * 线路排序策略（TV / 手机共用口径）。
 *
 * - [QUALITY]（默认）：清晰度从高到低，同清晰度低延迟在前；
 *   网页线路按「最高清晰度 + 起播偏慢」折算，排在最高清晰度的低延迟线路之后。
 * - [LATENCY]：不看清晰度，按延迟从低到高；网页线路没有可测首包延迟，排最后。
 */
enum class LineSortPolicy(val value: Int, val label: String) {
    QUALITY(0, "画质优先"),
    LATENCY(1, "延迟优先");

    companion object {
        fun fromValue(value: Int): LineSortPolicy =
            entries.firstOrNull { it.value == value } ?: QUALITY
    }
}

/**
 * 线路排序（纯逻辑，无 Android 依赖）。
 *
 * 清晰度与延迟由调用方注入：TV 用后台探测缓存，手机用启发式或轻量探测缓存。
 * 同一排序位保持源顺序（稳定排序），避免每次进频道顺序乱跳。
 */
object LineSorter {

    /** 画质优先里网页线路的折算延迟：低于它的直连线路排在网页前，高于它的排在网页后 */
    private const val WEBVIEW_LATENCY_IN_QUALITY_MS = 1_500L

    /** 画质优先且没有任何实测数据时，网页线路排到「未知延迟直连」之后 */
    private const val WEBVIEW_LATENCY_UNMEASURED_MS = 3_500L

    /** 延迟优先模式里，网页线路固定排最后 */
    private const val WEBVIEW_LATENCY_LAST_MS = 1_000_000L

    /** 没有探测数据、也不是网页线路时的折算延迟（保守当慢线） */
    private const val UNKNOWN_LATENCY_MS = 3_000L

    fun isWebView(line: ChannelLine): Boolean = line.url.startsWith("webview://")

    private fun latencyKey(
        line: ChannelLine,
        policy: LineSortPolicy,
        lines: List<ChannelLine>,
        latencyOf: (ChannelLine) -> Long,
    ): Long {
        if (isWebView(line)) {
            if (policy == LineSortPolicy.LATENCY) return WEBVIEW_LATENCY_LAST_MS
            val hasMeasuredFast = lines.any {
                !isWebView(it) && latencyOf(it) in 1..WEBVIEW_LATENCY_IN_QUALITY_MS
            }
            return if (hasMeasuredFast) WEBVIEW_LATENCY_IN_QUALITY_MS else WEBVIEW_LATENCY_UNMEASURED_MS
        }
        val measured = latencyOf(line)
        return if (measured > 0) measured else UNKNOWN_LATENCY_MS
    }

    /** 网页线路跟「最高清晰度」同档，保证它不会被塞到 720p 后面 */
    private fun tierKey(
        line: ChannelLine,
        lines: List<ChannelLine>,
        tierOf: (ChannelLine) -> Int,
    ): Int {
        val tier = tierOf(line)
        if (!isWebView(line)) return tier
        return lines.asSequence()
            .filterNot { isWebView(it) }
            .maxOfOrNull { tierOf(it) } ?: 0
    }

    fun sort(
        lines: List<ChannelLine>,
        policy: LineSortPolicy,
        latencyOf: (ChannelLine) -> Long,
        tierOf: (ChannelLine) -> Int,
    ): List<ChannelLine> {
        if (lines.size <= 1) return lines
        val indexed = lines.mapIndexed { index, line -> index to line }
        val comparator = when (policy) {
            LineSortPolicy.QUALITY -> compareByDescending<Pair<Int, ChannelLine>> {
                tierKey(it.second, lines, tierOf)
            }.thenBy { latencyKey(it.second, policy, lines, latencyOf) }
                .thenBy { it.first }
            LineSortPolicy.LATENCY -> compareBy<Pair<Int, ChannelLine>> {
                latencyKey(it.second, policy, lines, latencyOf)
            }.thenByDescending { tierOf(it.second) }
                .thenBy { it.first }
        }
        return indexed.sortedWith(comparator).map { it.second }
    }

    /**
     * 从候选下标中挑一条最适合先播的线路。
     *
     * [candidates] 通常已过滤掉不可播的线路（例如手机版过滤 webview）。
     */
    fun bestIndex(
        lines: List<ChannelLine>,
        candidates: List<Int>,
        policy: LineSortPolicy,
        latencyOf: (ChannelLine) -> Long,
        tierOf: (ChannelLine) -> Int,
    ): Int? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()
        val candidateLines = candidates.map { lines[it] }
        val ordered = sort(candidateLines, policy, latencyOf, tierOf)
        val bestLine = ordered.firstOrNull() ?: return candidates.first()
        return candidates[candidateLines.indexOf(bestLine)]
    }

    /** 从名称/URL 里猜清晰度：1080/720/480（探测不到高度时的兜底） */
    fun heuristicHeight(line: ChannelLine): Int {
        val text = "${line.name.orEmpty()} ${line.url}".lowercase()
        return when {
            text.contains("4k") || text.contains("2160") -> 2160
            text.contains("1080") -> 1080
            text.contains("720") -> 720
            text.contains("480") -> 480
            else -> 0
        }
    }

    /** 1080 → 3，720 → 2，480 → 1，未知 → 0 */
    fun tierOfHeight(height: Int): Int = when {
        height >= 1080 -> 3
        height >= 720 -> 2
        height >= 480 -> 1
        else -> 0
    }
}
