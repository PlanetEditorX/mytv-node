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

    /** 低分辨率兜底档：480（tier 1）~ 720（tier 2），仅在预览/高清线路都失效后启用 */
    const val LOW_RES_TIER_MIN = 1
    const val LOW_RES_TIER_MAX = 2

    /**
     * 挑选可后台预播的候选线路下标。
     *
     * 条件：清晰度档位高于当前、至少 1080 档、非网页线路、不在失败冷却中。
     * 排序：清晰度优先，其次延迟低在前。没有候选返回 null。
     */
    fun pickCandidate(
        lines: List<ChannelLine>,
        currentIdx: Int,
        preferredUrls: Set<String> = emptySet(),
    ): Int? {
        if (currentIdx !in lines.indices) return null
        val currentTier = LineQualityCache.effectiveTier(lines[currentIdx])
        return lines.indices
            .asSequence()
            .filter { it != currentIdx }
            .filterNot { lines[it].url.startsWith("webview://") }
            .filterNot { LineQualityCache.isCooling(lines[it].url) }
            .filter { idx ->
                val line = lines[idx]
                val tier = LineQualityCache.effectiveTier(line)
                when {
                    // 明确标注 1080 的线路必须高于当前档位
                    tier >= TARGET_TIER -> tier > currentTier
                    // URL/名称没写清晰度的外部源（很多 CDN 就是裸 ID/ts 地址）也可能实际是 1080：
                    // 当前还是低档/未知预览档时允许作为候选，由探针实测高度把关；
                    // 本机聚合预览源本身不算候选。
                    tier == 0 && currentTier < TARGET_TIER && !isLocalPreview(line) -> true
                    else -> false
                }
            }
            .sortedWith(
                // 曾经在这个频道成功播放过的线路优先试，避免先踩一堆坏线才轮到稳定源
                compareByDescending<Int> { lines[it].url in preferredUrls }
                    .thenByDescending { LineQualityCache.effectiveTier(lines[it]) }
                    .thenBy {
                        LineQualityCache.latencyOf(lines[it].url).let { ms ->
                            if (ms < 0) Long.MAX_VALUE else ms
                        }
                    }
            )
            .firstOrNull()
    }

    /** 本机聚合服务返回的预览线路（127.0.0.1 / localhost），不作为高清候选。 */
    private fun isLocalPreview(line: ChannelLine): Boolean {
        val url = line.url
        return url.startsWith("http://127.0.0.1") ||
            url.startsWith("https://127.0.0.1") ||
            url.startsWith("http://localhost") ||
            url.startsWith("https://localhost")
    }

    /** 是否为 720/480 这类低分辨率兜底线路（网页线路不算）。 */
    fun isLowResFallback(line: ChannelLine): Boolean {
        if (line.url.startsWith("webview://")) return false
        val tier = LineQualityCache.effectiveTier(line)
        return tier in LOW_RES_TIER_MIN..LOW_RES_TIER_MAX
    }

    /**
     * 自动换线候选池（低分辨率兜底分档）。
     *
     * `holdLowRes = true` 时，只要还有未试过的非低清线路（预览源 / 1080 源），
     * 就只在这些线路里换，不把 720/480 提前推上来；等它们都失败一轮后，
     * 再把低清兜底线路按清晰度降序、延迟升序排在后面依次尝试。
     * `holdLowRes = false` 时保持原有列表顺序。
     */
    fun autoSwitchCandidatePool(
        lines: List<ChannelLine>,
        tried: Set<Int>,
        holdLowRes: Boolean,
    ): List<Int> {
        val candidates = lines.indices
            .filter { !lines[it].url.startsWith("webview://") }
            .ifEmpty { lines.indices.toList() }
        if (!holdLowRes) return candidates

        val preferred = candidates.filterNot { isLowResFallback(lines[it]) }
        val lowRes = candidates.filter { isLowResFallback(lines[it]) }
        if (preferred.isEmpty() || lowRes.isEmpty()) return candidates

        val hasUntriedPreferred = preferred.any { it !in tried }
        if (hasUntriedPreferred) return preferred

        val sortedLowRes = lowRes.sortedWith(
            compareByDescending<Int> { LineQualityCache.effectiveTier(lines[it]) }
                .thenBy {
                    LineQualityCache.latencyOf(lines[it].url).let { ms ->
                        if (ms < 0) Long.MAX_VALUE else ms
                    }
                }
        )
        return preferred + sortedLowRes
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
