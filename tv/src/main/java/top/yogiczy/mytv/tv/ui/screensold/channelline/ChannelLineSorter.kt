package top.yogiczy.mytv.tv.ui.screensold.channelline

import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.utils.LineSorter
import top.yogiczy.mytv.tv.ui.utils.Configs.LineSortPolicy

/**
 * TV 侧线路排序入口：口径与手机版共用 [LineSorter]，
 * 这里只负责把「清晰度/延迟」接到进程内的探测缓存 [LineQualityCache]。
 *
 * 规则见 [LineSorter]：画质优先（默认）清晰度优先、同档低延迟在前，
 * 网页线路折算为「最高清晰度 + 起播偏慢」；延迟优先纯按延迟，网页线路最后。
 */
object ChannelLineSorter {

    private fun core(policy: LineSortPolicy): top.yogiczy.mytv.core.data.utils.LineSortPolicy =
        top.yogiczy.mytv.core.data.utils.LineSortPolicy.fromValue(policy.value)

    private fun latencyOf(line: ChannelLine): Long = LineQualityCache.latencyOf(line.url)

    private fun tierOf(line: ChannelLine): Int = LineQualityCache.effectiveTier(line)

    fun sort(lines: List<ChannelLine>, policy: LineSortPolicy): List<ChannelLine> =
        LineSorter.sort(lines, core(policy), ::latencyOf, ::tierOf)

    fun bestIndex(
        lines: List<ChannelLine>,
        candidates: List<Int>,
        policy: LineSortPolicy,
    ): Int? = LineSorter.bestIndex(lines, candidates, core(policy), ::latencyOf, ::tierOf)
}
