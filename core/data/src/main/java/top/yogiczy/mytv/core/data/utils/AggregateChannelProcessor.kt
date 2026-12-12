package top.yogiczy.mytv.core.data.utils

import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList

/**
 * 聚合模式的频道合并与分组重建。
 *
 * 聚合模式与普通模式的核心差别：
 *  - 普通模式只用一个直播源、沿用源自带分组；
 *  - 聚合模式把多个直播源的频道**按标准频道名合并线路**，只保留用户勾选的频道，
 *    并且**丢掉源自带分组**，重建为固定的「央视 / 卫视 / 其他」三组。
 *
 * 这里刻意做成不依赖 Android/Compose 的纯函数，方便单独推演与测试。
 */
object AggregateChannelProcessor {

    /** 分组的固定顺序：央视 → 卫视 → 其他 */
    val groupOrder = listOf("央视", "卫视", "其他")

    /**
     * 合并多个直播源的频道表，并重建成三组。
     *
     * @param sourceLists 每个参与聚合的源抓到的频道表
     * @param selectedChannels 用户勾选显示的标准频道名；空集合表示不显示任何频道
     * @param groupOf 标准频道名 → 分组名（央视/卫视/其他）；由调用方提供，避免 utils 反向依赖 TV 层的 Configs
     */
    fun merge(
        sourceLists: List<ChannelGroupList>,
        selectedChannels: Set<String>,
        groupOf: (String) -> String,
    ): ChannelGroupList {
        if (sourceLists.isEmpty() || selectedChannels.isEmpty()) return ChannelGroupList()

        // 1) 跨源按标准频道名合并线路：同一台在不同源里的多条线路全部收进来
        val byName = LinkedHashMap<String, Channel>()
        val allChannels: Sequence<Channel> = sourceLists
            .flatMap { groupList: ChannelGroupList -> groupList.channelList.toList() }
            .asSequence()
        allChannels.forEach { channel ->
                val key = channel.standardName.ifBlank { channel.name }
                if (key.isBlank()) return@forEach
                val existing = byName[key]
                if (existing == null) {
                    byName[key] = channel.copy(
                        // 显示名走标准台名（CCTV-1 综合），键仍是 CCTV1：
                        // 键要稳（合并 / 清单 / 节目单索引都用它），显示要规范。
                        name = ChannelAlias.standardDisplayName(key),
                        standardName = key,
                        epgName = channel.epgName.ifBlank { key },
                    )
                } else {
                    val mergedLines: List<top.yogiczy.mytv.core.data.entities.channel.ChannelLine> =
                        (existing.lineList.toList() + channel.lineList.toList())
                            .distinctBy { line: top.yogiczy.mytv.core.data.entities.channel.ChannelLine -> line.url }
                    byName[key] = existing.copy(
                        lineList = ChannelLineList(mergedLines),
                        logo = existing.logo ?: channel.logo,
                    )
                }
            }

        // 2) 只保留勾选的频道；名称统一成标准台名，保证 epgName 与预设清单一致
        val selected = byName.values
            .filter { it.standardName in selectedChannels }
            .map { it.copy(name = ChannelAlias.standardDisplayName(it.standardName)) }

        // 3) 丢掉源分组，按固定三组重建；组内按标准名排序，方便遥控器顺序浏览
        val groups = groupOrder.mapNotNull { groupName ->
            val channels = selected
                .filter { groupOf(it.standardName) == groupName }
                .sortedBy { it.standardName }
            if (channels.isEmpty()) null
            else ChannelGroup(name = groupName, channelList = ChannelList(channels))
        }

        return ChannelGroupList(groups).withMetadata()
    }
}
