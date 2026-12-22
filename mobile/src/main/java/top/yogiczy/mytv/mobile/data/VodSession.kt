package top.yogiczy.mytv.mobile.data

import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult

/**
 * 手机版影视的页面间传递（单 Activity + 对象持有，避免把整棵详情塞进路由参数）。
 */
object VodSession {
    @Volatile
    var item: VodItem? = null

    @Volatile
    var detail: VodDetail? = null

    @Volatile
    var typeKey: String = "TV"

    /** 详情页流式探测到的片源（已按源记忆排序） */
    @Volatile
    var results: List<VodPlayResult> = emptyList()

    @Volatile
    var sourceIndex: Int = 0

    @Volatile
    var lineIndex: Int = 0

    @Volatile
    var episodeIndex: Int = 0

    /** 续播起点（毫秒），0 表示从头播 */
    @Volatile
    var startPositionMs: Long = 0L

    /** 从历史进入时记录的片源，用于在其就绪后自动定位 */
    @Volatile
    var historySourceName: String = ""

    @Volatile
    var historySiteName: String = ""

    fun clear() {
        item = null
        detail = null
        results = emptyList()
        sourceIndex = 0
        lineIndex = 0
        episodeIndex = 0
        startPositionMs = 0L
    }
}
