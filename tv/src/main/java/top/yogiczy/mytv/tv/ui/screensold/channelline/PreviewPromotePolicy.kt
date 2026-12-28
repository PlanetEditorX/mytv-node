package top.yogiczy.mytv.tv.ui.screensold.channelline

import top.yogiczy.mytv.core.data.entities.channel.ChannelLine

/**
 * 「后台预播转正」纯逻辑策略（不依赖 Android，便于单测）。
 *
 * 与旧的 HTTP 探测（[LineQualityProbe]）不同：这里挑出比当前更清晰的高清候选，
 * 由后台静音副播放器真实播放，连续稳定达标后再把副播放器转正到前台。
 */
object PreviewPromotePolicy {

    /** 目标高清档：1080（tier 3）。低分辨率兜底属于后续阶段，不在 P1。 */
    const val TARGET_TIER = 3

    /** 转正要求真实解码高度至少到 1080，避免名字写 1080 实际是低码率的源被转正。 */
    const val MIN_PROMOTE_HEIGHT = 1080

    /** 连续稳定时长门槛（毫秒） */
    const val STABLE_REQUIRED_MS = 30_000L

    /**
     * 挑选可后台预播的候选线路下标。
     *
     * 条件：清晰度档位高于当前、至少 1080 档、非网页线路、不在失败冷却中。
     * 排序：清晰度优先，其次延迟低在前。没有候选返回 null。
     */
    fun pickCandidate(lines: List<ChannelLine>, currentIdx: Int): Int? {
        if (currentIdx !in lines.indices) return null
        val currentTier = LineQualityCache.effectiveTier(lines[currentIdx])
        return lines.indices
            .asSequence()
            .filter { it != currentIdx }
            .filterNot { lines[it].url.startsWith("webview://") }
            .filterNot { LineQualityCache.isCooling(lines[it].url) }
            .filter { LineQualityCache.effectiveTier(lines[it]) >= TARGET_TIER }
            .filter { LineQualityCache.effectiveTier(lines[it]) > currentTier }
            .sortedWith(
                compareByDescending<Int> { LineQualityCache.effectiveTier(lines[it]) }
                    .thenBy {
                        LineQualityCache.latencyOf(lines[it].url).let { ms ->
                            if (ms < 0) Long.MAX_VALUE else ms
                        }
                    }
            )
            .firstOrNull()
    }
}

/**
 * 连续稳定计时器。
 *
 * `healthy` 需要调用方把「正在播 && 未缓冲 && 无错误 && 分辨率达标」等条件合在一起传入；
 * 任一拍不健康立即清零重新计时，避免「刚起来就断一下」被当成稳定。
 */
class StabilityTracker(
    private val requiredMs: Long = PreviewPromotePolicy.STABLE_REQUIRED_MS,
) {
    private var sinceMs: Long = -1L

    /** 返回是否已连续稳定达到门槛；nowMs 由调用方传入（如 SystemClock.elapsedRealtime()）。 */
    fun update(nowMs: Long, healthy: Boolean): Boolean {
        if (!healthy) {
            sinceMs = -1L
            return false
        }
        if (sinceMs < 0L) sinceMs = nowMs
        return nowMs - sinceMs >= requiredMs
    }

    fun reset() {
        sinceMs = -1L
    }
}
