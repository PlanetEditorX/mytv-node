package top.yogiczy.mytv.core.data.utils

import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourcePriority

/**
 * 线路排序。
 *
 * 三种来源的优先级从高到低：
 *  1. 用户手动顺序（含自动排序算出的顺序）——[order] 非空时按它排；
 *  2. 直播源优先级——按 [sourcePriority] 排，源内保持原顺序；
 *  3. 合并时的原始顺序。
 *
 * 使用稳定排序（Kotlin sortedBy 底层是 TimSort），未命中的线路保持原有相对顺序。
 */
object ChannelLineOrdering {

    fun reorder(
        lines: List<ChannelLine>,
        order: List<String>?,
        sourcePriority: IptvSourcePriority,
    ): List<ChannelLine> {
        if (order != null && order.isNotEmpty()) {
            val rank = order.withIndex().associate { (i, url) -> url to i }
            return lines.sortedBy { rank[it.url] ?: Int.MAX_VALUE }
        }
        if (sourcePriority.names.isNotEmpty()) {
            return lines.sortedBy { sourcePriority.rankOf(it.sourceName) }
        }
        return lines
    }

    fun reorderChannel(
        channel: Channel,
        order: List<String>?,
        sourcePriority: IptvSourcePriority,
    ): Channel {
        val newLines = reorder(channel.lineList, order, sourcePriority)
        if (newLines.size == channel.lineList.size && newLines.indices.all { newLines[it] == channel.lineList[it] }) {
            return channel
        }
        return channel.copy(lineList = ChannelLineList(newLines))
    }

    fun reorderGroupList(
        groupList: ChannelGroupList,
        orderOf: (String) -> List<String>?,
        sourcePriority: IptvSourcePriority,
    ): ChannelGroupList {
        return ChannelGroupList(
            groupList.map { group ->
                group.copy(
                    channelList = ChannelList(
                        group.channelList.map { channel ->
                            reorderChannel(
                                channel,
                                orderOf(channel.standardName.ifBlank { channel.name }),
                                sourcePriority,
                            )
                        }
                    )
                )
            }
        ).withMetadata()
    }
}
