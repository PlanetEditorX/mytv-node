package top.yogiczy.mytv.core.data.entities.iptvsource

import kotlinx.serialization.Serializable

/**
 * 直播源优先级。
 *
 * names 按优先级从高到低排列；聚合合并后同名频道的线路先按这里排，
 * 再按源内原始顺序。未列入的源排在最后。
 */
@Serializable
data class IptvSourcePriority(
    val names: List<String> = emptyList(),
) {
    fun rankOf(sourceName: String?): Int {
        if (sourceName.isNullOrBlank()) return Int.MAX_VALUE
        val idx = names.indexOf(sourceName)
        return if (idx >= 0) idx else Int.MAX_VALUE
    }
}
