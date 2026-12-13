package top.yogiczy.mytv.tv.ui.screen.vod

import top.yogiczy.mytv.core.data.entities.vod.VodEpisode
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult

/**
 * 详情页 -> 播放页之间的一次播放请求。
 *
 * 导航参数只带片名/集数会很脆弱，这里用进程内单例传递完整信息；
 * 页面重建（进程被杀）时 request 为空，播放页会提示返回重选。
 */
data class VodPlayRequest(
    val historyKey: String,
    val vodId: String,
    val typeKey: String,
    val title: String,
    val poster: String,
    val sourceName: String,
    val siteName: String,
    val lineName: String,
    val episodeName: String,
    val episodeIndex: Int,
    val url: String,
    val startPositionMs: Long = 0L,
)

object VodPlaySession {
    var request: VodPlayRequest? = null

    fun from(
        result: VodPlayResult,
        historyKey: String,
        vodId: String,
        typeKey: String,
        title: String,
        poster: String,
        lineName: String,
        episode: VodEpisode,
        startPositionMs: Long,
    ) = VodPlayRequest(
        historyKey = historyKey,
        vodId = vodId,
        typeKey = typeKey,
        title = title,
        poster = poster,
        sourceName = result.sourceName,
        siteName = result.siteName,
        lineName = lineName,
        episodeName = episode.name,
        episodeIndex = episode.index,
        url = episode.url,
        startPositionMs = startPositionMs,
    )

    /** 从历史记录直接续播（不再重新匹配，URL 失效时由播放页提示返回） */
    fun fromHistory(history: top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory) =
        VodPlayRequest(
            historyKey = history.key,
            vodId = history.vodId,
            typeKey = history.type,
            title = history.title,
            poster = history.poster,
            sourceName = history.sourceName,
            siteName = history.siteName,
            lineName = history.lineName,
            episodeName = history.episodeName,
            episodeIndex = history.episodeIndex,
            url = history.url,
            startPositionMs = history.positionMs,
        )
}

/** 毫秒 -> mm:ss / h:mm:ss */
fun formatPlaybackPosition(positionMs: Long): String {
    val totalSeconds = (positionMs / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
