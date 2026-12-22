package top.yogiczy.mytv.tv.ui.screensold.channelline

import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.utils.Configs.LineSortPolicy

/**
 * 线路排序策略的落地实现。
 *
 * 两种模式（用户可在「设置 → 播放器 → 线路排序」切换）：
 *
 * 1. [LineSortPolicy.QUALITY]（默认）：清晰度从高到低，同清晰度低延迟在前。
 *    网页线路（webview://）给「最高清晰度 + 起播偏慢」的折算：
 *    排在最高清晰度的低延迟线路之后、高延迟线路之前，
 *    例如 1080p低延迟 → 网页 → 1080p高延迟 → 720p低延迟。
 *
 * 2. [LineSortPolicy.LATENCY]：不看清晰度，纯按延迟从低到高；
 *    网页线路没有可靠的起播延迟（页面脚本 + 拉流，通常 5~40s），
 *    按「最后再试」处理，统一排在所有可测线路之后。
 *
 * 同一排序位上的相对顺序保持源顺序（稳定排序），避免每次进频道都跳来跳去。
 */
object ChannelLineSorter {

    /** 网页线路在「画质优先」里的折算延迟：低于它就排前面，高于它就排后面 */
    private const val WEBVIEW_LATENCY_IN_QUALITY_MS = 1_500L

    /** 没有探测数据、也不是网页线路时的折算延迟（保守当慢线） */
    private const val UNKNOWN_LATENCY_MS = 3_000L

    /** 延迟优先模式里，网页线路固定排最后 */
    private const val WEBVIEW_LATENCY_IN_LATENCY_MS = 1_000_000L

    /** 画质优先且没有任何实测数据时，网页线路排到「未知延迟直连」之后 */
    private const val WEBVIEW_LATENCY_UNMEASURED_MS = 3_500L

    private fun isWebView(line: ChannelLine): Boolean = line.url.startsWith("webview://")

    /** 排序用的延迟折算值（毫秒，越小越靠前） */
    fun latencyKey(line: ChannelLine, policy: LineSortPolicy, lines: List<ChannelLine>): Long {
        if (isWebView(line)) {
            if (policy == LineSortPolicy.LATENCY) return WEBVIEW_LATENCY_IN_LATENCY_MS
            // 画质优先：有实测「低延迟」直连线路时，网页排在它们之后、慢线之前；
            // 没有任何实测数据时不要把网页顶到最前（它起播最慢），排到未知直连之后。
            val hasMeasuredFast = lines.any {
                !isWebView(it) && LineQualityCache.latencyOf(it.url) in 1..WEBVIEW_LATENCY_IN_QUALITY_MS
            }
            return if (hasMeasuredFast) WEBVIEW_LATENCY_IN_QUALITY_MS else WEBVIEW_LATENCY_UNMEASURED_MS
        }
        val measured = LineQualityCache.latencyOf(line.url)
        return if (measured > 0) measured else UNKNOWN_LATENCY_MS
    }

    /** 排序用的清晰度折算值：网页线路跟最高清晰度同档 */
    fun tierKey(line: ChannelLine, lines: List<ChannelLine>): Int {
        val tier = LineQualityCache.effectiveTier(line)
        if (!isWebView(line)) return tier
        val maxStraightTier = lines.asSequence()
            .filterNot { isWebView(it) }
            .maxOfOrNull { LineQualityCache.effectiveTier(it) } ?: 0
        return maxStraightTier
    }

    fun sort(lines: List<ChannelLine>, policy: LineSortPolicy): List<ChannelLine> {
        if (lines.size <= 1) return lines
        val indexed = lines.mapIndexed { index, line -> index to line }
        val comparator = when (policy) {
            LineSortPolicy.QUALITY -> compareByDescending<Pair<Int, ChannelLine>> {
                tierKey(it.second, lines)
            }.thenBy { latencyKey(it.second, policy, lines) }
                .thenBy { it.first }
            LineSortPolicy.LATENCY -> compareBy<Pair<Int, ChannelLine>> {
                latencyKey(it.second, policy, lines)
            }.thenByDescending { LineQualityCache.effectiveTier(it.second) }
                .thenBy { it.first }
        }
        return indexed.sortedWith(comparator).map { it.second }
    }

    /**
     * 从候选下标里挑一个最适合先播的（默认线路）。
     *
     * [candidates] 是「已知可播」的线路下标；没有探测数据时按上面的策略惰性排序，
     * 保证和浮层里的自动排序口径一致。
     */
    fun bestIndex(
        lines: List<ChannelLine>,
        candidates: List<Int>,
        policy: LineSortPolicy,
    ): Int? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()
        val candidateLines = candidates.map { lines[it] }
        val ordered = sort(candidateLines, policy)
        val bestLine = ordered.firstOrNull() ?: return candidates.first()
        return candidates[candidateLines.indexOf(bestLine)]
    }
}
