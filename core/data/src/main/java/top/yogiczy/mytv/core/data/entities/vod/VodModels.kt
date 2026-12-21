package top.yogiczy.mytv.core.data.entities.vod

import kotlinx.serialization.Serializable

enum class VodType(val label: String) {
    TV("电视剧"),
    MOVIE("电影"),
    ANIME("番剧"),
    ;

    companion object {
        fun fromKey(key: String): VodType =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: TV
    }
}

@Serializable
data class VodItem(
    val id: String = "",
    val title: String = "",
    val poster: String = "",
    val year: String = "",
    val rating: String = "",
    val subtitle: String = "",
    val type: VodType = VodType.TV,
    /** 放送星期：1=周一 … 7=周日；0 表示未知（豆瓣来源或无放送日） */
    val weekday: Int = 0,
    /** 新番时间表的本地播出时刻，如 `22:30`；空串表示未知 */
    val airTime: String = "",
    /** 当前播出到第几话；0 表示未知 */
    val airEpisode: Int = 0,
) {
    val key: String get() = "${type.name}:$id"
}

@Serializable
data class VodDetail(
    val item: VodItem = VodItem(),
    val intro: String = "",
    val directors: List<String> = emptyList(),
    val actors: List<String> = emptyList(),
    val episodesCount: Int = 0,
    /** 评分来源展示名（豆瓣 / Bangumi） */
    val ratingSource: String = "豆瓣",
    /** 播放源匹配时依次尝试的标题（中文名 / 原名 / 别名） */
    val searchTitles: List<String> = emptyList(),
    /** 点播源原生详情直接带的播放线路；非空时详情页不再按标题搜索 */
    val playResults: List<VodPlayResult> = emptyList(),
)
