package top.yogiczy.mytv.tv.ui.screensold.channelline

import top.yogiczy.mytv.core.data.entities.channel.Channel

/**
 * 「当前频道所有线路都失败」后的频道级兜底策略（纯逻辑，便于单测）。
 */
object AllLinesFailPolicy {

    /** 频道本轮去重键：优先标准名，避免同名频道重复尝试。 */
    fun channelKey(channel: Channel): String =
        channel.standardName.ifBlank { channel.name }

    /**
     * 从当前频道之后按列表顺序找下一个本轮还没失败过的频道（循环一圈）。
     * 当前频道应已加入 failedKeys；全部频道都失败时返回 null。
     */
    fun nextChannel(
        channels: List<Channel>,
        currentKey: String,
        failedKeys: Set<String>,
    ): Channel? {
        if (channels.isEmpty()) return null
        val currentIdx = channels.indexOfFirst { channelKey(it) == currentKey }
        val start = if (currentIdx >= 0) currentIdx else -1
        for (step in 1..channels.size) {
            val idx = (start + step).mod(channels.size)
            val candidate = channels[idx]
            if (channelKey(candidate) !in failedKeys) return candidate
        }
        return null
    }
}
