package top.yogiczy.mytv.tv.ui.screensold.channelline

import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import java.util.concurrent.ConcurrentHashMap

/**
 * 线路质量缓存（进程内）。
 *
 * 前台/后台探测都会写入这里：清晰度用于「1080 > 720 > 480」分层，
 * 连续成功次数用于「稳定才切换」，失败项进入 10 分钟冷却，避免反复踩同一条坏线。
 */
object LineQualityCache {

    private const val TTL_MS = 30 * 60 * 1000L
    private const val FAIL_COOLDOWN_MS = 10 * 60 * 1000L
    private const val STABLE_REQUIRED = 2

    data class Entry(
        val url: String,
        val height: Int,
        val latencyMs: Long,
        val ok: Boolean,
        val at: Long,
        val stableCount: Int,
        val failUntil: Long,
    )

    private val map = ConcurrentHashMap<String, Entry>()

    fun record(line: ChannelLine, quality: LineQuality): Entry {
        val now = System.currentTimeMillis()
        if (!quality.ok) {
            val entry = Entry(
                url = line.url,
                height = 0,
                latencyMs = -1L,
                ok = false,
                at = now,
                stableCount = 0,
                failUntil = now + FAIL_COOLDOWN_MS,
            )
            map[line.url] = entry
            return entry
        }

        val old = map[line.url]
        val height = maxOf(quality.height, old?.height ?: 0)
        val entry = Entry(
            url = line.url,
            height = height,
            latencyMs = quality.latencyMs,
            ok = true,
            at = now,
            stableCount = ((old?.stableCount ?: 0) + 1).coerceAtMost(5),
            failUntil = 0L,
        )
        map[line.url] = entry
        return entry
    }

    fun markFailure(url: String) {
        val now = System.currentTimeMillis()
        val old = map[url]
        map[url] = Entry(
            url = url,
            height = old?.height ?: 0,
            latencyMs = -1L,
            ok = false,
            at = now,
            stableCount = 0,
            failUntil = now + FAIL_COOLDOWN_MS,
        )
    }

    fun get(url: String): Entry? {
        val entry = map[url] ?: return null
        if (entry.failUntil > System.currentTimeMillis()) return null
        if (System.currentTimeMillis() - entry.at > TTL_MS) return null
        return entry
    }

    fun isCooling(url: String): Boolean {
        val entry = map[url] ?: return false
        return entry.failUntil > System.currentTimeMillis()
    }

    /** 1080 → 3，720 → 2，480 → 1，未知 → 0 */
    fun tier(height: Int): Int = when {
        height >= 1080 -> 3
        height >= 720 -> 2
        height >= 480 -> 1
        else -> 0
    }

    /** 探测拿不到高度时，用线路名/URL 里的 1080/720/480 做兜底 */
    fun heuristicTier(line: ChannelLine): Int {
        val text = "${line.name.orEmpty()} ${line.url}".lowercase()
        return when {
            text.contains("1080") || text.contains("4k") || text.contains("2160") -> 3
            text.contains("720") -> 2
            text.contains("480") -> 1
            else -> 0
        }
    }

    fun effectiveHeight(line: ChannelLine): Int {
        val entry = get(line.url)
        if (entry != null && entry.height > 0) return entry.height

        val text = "${line.name.orEmpty()} ${line.url}".lowercase()
        return when {
            text.contains("4k") || text.contains("2160") -> 2160
            text.contains("1080") -> 1080
            text.contains("720") -> 720
            text.contains("480") -> 480
            else -> 0
        }
    }

    fun effectiveTier(line: ChannelLine): Int = tier(effectiveHeight(line))

    fun latencyOf(url: String): Long = get(url)?.latencyMs ?: -1L

    fun stableCount(url: String): Int = get(url)?.stableCount ?: 0

    /**
     * 找一个比当前线路更清晰、且已连续稳定的候选。
     *
     * 规则：候选 tier 至少比当前高一档；未知清晰度（tier=0）的当前线路要求候选到 720 以上；
     * 候选必须连续成功 [STABLE_REQUIRED] 次且不在失败冷却中。
     */
    fun bestCandidate(
        lines: List<ChannelLine>,
        currentUrl: String,
        currentTier: Int,
    ): ChannelLine? {
        val minTier = if (currentTier <= 0) 2 else currentTier + 1

        return lines
            .asSequence()
            .filter { it.url != currentUrl }
            .filterNot { it.url.startsWith("webview://") }
            .filterNot { isCooling(it.url) }
            .filter { line ->
                val entry = get(line.url) ?: return@filter false
                entry.ok && entry.stableCount >= STABLE_REQUIRED
            }
            .filter { effectiveTier(it) >= minTier }
            .sortedWith(
                compareByDescending<ChannelLine> { effectiveTier(it) }
                    .thenBy { latencyOf(it.url).let { ms -> if (ms < 0) Long.MAX_VALUE else ms } }
            )
            .firstOrNull()
    }

    /**
     * 「延迟优先」模式的换线候选：不看清晰度，只挑稳定且明显更快的那条。
     *
     * 明显更快 = 有实测延迟，且比当前低 30% 以上（或当前没有数据）。
     * 返回 null 表示没有值得切换的线路。
     */
    fun fastestCandidate(
        lines: List<ChannelLine>,
        currentUrl: String,
        currentLatencyMs: Long,
    ): ChannelLine? {
        val best = lines
            .asSequence()
            .filter { it.url != currentUrl }
            .filterNot { it.url.startsWith("webview://") }
            .filterNot { isCooling(it.url) }
            .mapNotNull { line ->
                val entry = get(line.url) ?: return@mapNotNull null
                if (!entry.ok || entry.stableCount < STABLE_REQUIRED) return@mapNotNull null
                if (entry.latencyMs <= 0) return@mapNotNull null
                entry.latencyMs to line
            }
            .minByOrNull { it.first }
            ?: return null

        val (bestLatency, bestLine) = best
        val threshold = if (currentLatencyMs > 0) currentLatencyMs * 7 / 10 else Long.MAX_VALUE
        return if (bestLatency < threshold) bestLine else null
    }

    /** 线路浮层用：返回可展示的质量描述，没有探测过就返回 null */
    fun labelOf(line: ChannelLine): String? {
        val entry = get(line.url) ?: return null
        if (!entry.ok) return null
        val height = if (entry.height > 0) "${entry.height}p" else null
        val latency = entry.latencyMs.takeIf { it > 0 }?.let { "${it}ms" }
        return listOfNotNull(height, latency).joinToString(" · ").ifBlank { null }
    }

    fun clear() = map.clear()
}
