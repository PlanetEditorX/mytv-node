package top.yogiczy.mytv.core.data.entities.channel

import kotlinx.serialization.Serializable

/**
 * 线路手动顺序。
 *
 * key = 频道标准名（[Channel.standardName]），value = 按用户调整后的线路 url 顺序。
 * 只记录被用户（手动或自动排序）改过的频道；没记录的频道按来源优先级排序。
 */
@Serializable
data class ChannelLineOrderMap(
    val orders: Map<String, List<String>> = emptyMap(),
) {
    fun orderOf(standardName: String): List<String>? = orders[standardName]

    fun withOrder(standardName: String, order: List<String>): ChannelLineOrderMap =
        ChannelLineOrderMap(orders + (standardName to order))

    fun withoutOrder(standardName: String): ChannelLineOrderMap =
        ChannelLineOrderMap(orders - standardName)
}
