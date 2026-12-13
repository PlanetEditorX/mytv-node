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
     * 自然序键：把频道名里的第一段数字左补零到 4 位。
     *
     * 纯字符串排序是字典序，CCTV10 会排在 CCTV2 前面（遥控器上就成了 1、10、11…2），
     * 补零后字符串比较等价于数值比较：CCTV0002 < CCTV0010。
     * 「CCTV5+」补零后是 CCTV0005+，正好落在 CCTV5 之后、CCTV6 之前。
     */
    fun naturalOrderKey(name: String): String {
        val digits = Regex("\\d+").find(name) ?: return name
        val number = digits.value.padStart(4, '0')
        return name.substring(0, digits.range.first) + number + name.substring(digits.range.last + 1)
    }

    /**
     * 合并多个直播源的频道表，并重建成三组。
     *
     * @param sourceLists 每个参与聚合的源抓到的频道表
     * @param selectedChannels 用户勾选显示的标准频道名；空集合表示不显示任何频道
     * @param groupOf 标准频道名 → 分组名（央视/卫视/其他）；由调用方提供，避免 utils 反向依赖 TV 层的 Configs
     * @param presetOrder 推荐排列顺序（预设清单顺序）；不在其中的频道按自然序排在后面
     */
    fun merge(
        sourceLists: List<ChannelGroupList>,
        selectedChannels: Set<String>,
        groupOf: (String) -> String,
        presetOrder: List<String> = emptyList(),
        sourceNames: List<String> = emptyList(),
    ): ChannelGroupList {
        if (sourceLists.isEmpty() || selectedChannels.isEmpty()) return ChannelGroupList()

        // 1) 跨源按标准频道名合并线路：同一台在不同源里的多条线路全部收进来
        val byName = LinkedHashMap<String, Channel>()
        sourceLists.forEachIndexed { sourceIdx, groupList ->
            val sourceName = sourceNames.getOrNull(sourceIdx)
            for (rawChannel in groupList.channelList) {
                val channel = if (sourceName.isNullOrBlank()) rawChannel else rawChannel.copy(
                    lineList = ChannelLineList(
                        rawChannel.lineList.map { it.copy(sourceName = it.sourceName ?: sourceName) }
                    )
                )
                val key = channel.standardName.ifBlank { channel.name }
                if (key.isBlank()) continue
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
        }

        // 2) 只保留勾选的频道；名称统一成标准台名，保证 epgName 与预设清单一致
        val selected = byName.values
            .filter { it.standardName in selectedChannels }
            .map { it.copy(name = ChannelAlias.standardDisplayName(it.standardName)) }

        // 3) 丢掉源分组，按固定三组重建；组内先按推荐顺序、再按自然序，方便遥控器顺序浏览
        val orderIndex = presetOrder.withIndex().associate { (i, name) -> name to i }
        val comparator = Comparator<Channel> { a, b ->
            val ia = orderIndex[a.standardName] ?: Int.MAX_VALUE
            val ib = orderIndex[b.standardName] ?: Int.MAX_VALUE
            if (ia != ib) ia.compareTo(ib)
            else naturalOrderKey(a.standardName).compareTo(naturalOrderKey(b.standardName))
        }
        val groups = groupOrder.mapNotNull { groupName ->
            val channels = selected
                .filter { groupOf(it.standardName) == groupName }
                .sortedWith(comparator)
            if (channels.isEmpty()) null
            else ChannelGroup(name = groupName, channelList = ChannelList(channels))
        }

        return ChannelGroupList(groups).withMetadata()
    }
}
