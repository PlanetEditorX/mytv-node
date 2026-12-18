package top.yogiczy.mytv.core.data.repositories.vod

import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType
import java.util.Calendar

/**
 * 影视目录门面：按条目类型路由到不同目录源。
 *
 * - 番剧（[VodType.ANIME]）→ Bangumi：新番时间表 / 排行榜 / 搜索 / 详情；
 * - 电视剧 / 电影 → 豆瓣推荐（沿用原实现，未改动）。
 *
 * 这样 UI 只认一个入口；以后要接更多目录源（TMDB、Bangumi 榜单分页等）
 * 也只在 [recommend] / [detail] 里加分支，页面不用再改 import。
 */
object VodCatalog {
    private const val ANIME_TAG_ALL = "全部"
    private const val ANIME_TAG_TODAY = "今日"

    /** 与番剧列表筛选条共用：全部 / 今日 / 周一 … 周日 */
    val ANIME_WEEK_FILTERS: List<String> = listOf(ANIME_TAG_ALL, ANIME_TAG_TODAY) + BangumiRepository.WEEKDAY_LABELS

    /** 设备当前星期：1=周一 … 7=周日 */
    fun todayWeekday(): Int {
        val day = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return if (day == Calendar.SUNDAY) 7 else day - 1
    }

    /**
     * 目录列表。
     *
     * 番剧：`tag` 可传 [ANIME_WEEK_FILTERS] 里的项（"全部" / "今日" / "周一"…），
     * `sort` = recommend（按星期顺序）/ rank（评分高优先）/ time（年份新优先）。
     */
    suspend fun recommend(
        type: VodType,
        start: Int = 0,
        count: Int = 30,
        tag: String = "",
        sort: String = "recommend",
    ): List<VodItem> = when (type) {
        VodType.ANIME -> animeList(start, count, tag, sort)
        else -> DoubanRepository.recommend(type, start, count, tag, sort)
    }

    /** 详情：番剧新 id 带 `bgm:` 前缀走 Bangumi；老历史（豆瓣数字 id）与影视继续走豆瓣 */
    suspend fun detail(id: String, type: VodType): VodDetail = when {
        type == VodType.ANIME && id.startsWith(BangumiRepository.ID_PREFIX) -> BangumiRepository.detail(id)
        else -> DoubanRepository.detail(id, type)
    }

    /** 搜索：番剧走 Bangumi，其余沿用豆瓣 */
    suspend fun search(keyword: String, type: VodType): List<VodItem> = when (type) {
        VodType.ANIME -> BangumiRepository.search(keyword)
        else -> DoubanRepository.search(keyword)
    }

    private suspend fun animeList(
        start: Int,
        count: Int,
        tag: String,
        sort: String,
    ): List<VodItem> {
        if (sort == "rank") {
            // 排行榜只有首页有意义：不再按 start 翻页，避免用户越翻越空
            if (start > 0) return emptyList()
            return BangumiRepository.rank(offset = 0, limit = count)
        }

        val all = BangumiRepository.calendar()
        if (all.isEmpty()) return emptyList()

        val today = todayWeekday()
        val filtered = when (tag) {
            "", ANIME_TAG_ALL -> all
            ANIME_TAG_TODAY -> all.filter { it.weekday == today }
            else -> all.filter { BangumiRepository.weekdayLabelOf(it.weekday) == tag }
        }

        val sorted = when (sort) {
            "time" -> filtered.sortedWith(
                compareByDescending<VodItem> { it.year }.thenByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            )
            "rank" -> filtered.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            else -> filtered.sortedWith(
                compareBy<VodItem> { it.weekday }.thenByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            )
        }
        return sorted.drop(start).take(count)
    }
}
