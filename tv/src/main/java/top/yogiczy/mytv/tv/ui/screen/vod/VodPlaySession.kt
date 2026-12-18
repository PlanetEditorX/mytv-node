package top.yogiczy.mytv.tv.ui.screen.vod

import top.yogiczy.mytv.core.data.entities.vod.VodEpisode
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult

/**
 * 详情页 -> 播放页之间的一次播放请求。
 *
 * 导航参数只带片名/集数会很脆弱，这里用进程内单例传递完整信息；
 * 页面重建（进程被杀）时 request 为空，播放页会提示返回重选。
 */
data class VodAlternate(
    val url: String,
    val sourceName: String,
    val siteName: String,
    val lineName: String,
    val episodeName: String,
    val episodeIndex: Int,
)

data class VodNextEpisode(
    val url: String,
    val sourceName: String,
    val siteName: String,
    val lineName: String,
    val episodeName: String,
    val episodeIndex: Int,
    val alternates: List<VodAlternate> = emptyList(),
)

/** 片源面板里的一个站点项：同站点多条线路归并成一条，[label] 形如「光速资源 · gsm3u8 / gsyun」 */
data class VodSourceOption(
    val sourceName: String,
    val siteName: String,
    /** 在 requests 列表中的线路下标；第一条为该站点默认选中的线路 */
    val indices: List<Int>,
    val lineNames: List<String>,
) {
    val label: String
        get() = buildString {
            append(sourceName.ifBlank { siteName.ifBlank { "默认片源" } })
            if (lineNames.isNotEmpty()) {
                append(" · ")
                append(lineNames.joinToString(" / "))
            }
        }
}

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
    val alternates: List<VodAlternate> = emptyList(),
    val upNext: List<VodNextEpisode> = emptyList(),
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
        alternates: List<VodAlternate> = emptyList(),
        upNext: List<VodNextEpisode> = emptyList(),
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
        alternates = alternates,
        upNext = upNext,
    )

    /**
     * 同一集的可替换线路：当前片源内其它线路 + 其它采集站候选。
     *
     * 播放失败时按这个顺序自动换源/换线，不需要回详情页重新搜索。
     */
    fun alternatesFor(
        results: List<VodPlayResult>,
        selectedIndex: Int,
        currentUrl: String,
        episodeIndex: Int,
        episodeName: String,
    ): List<VodAlternate> {
        val out = mutableListOf<VodAlternate>()

        fun add(lineName: String, sourceName: String, siteName: String, episode: VodEpisode) {
            if (episode.url == currentUrl) return
            if (out.any { it.url == episode.url }) return
            out += VodAlternate(
                url = episode.url,
                sourceName = sourceName,
                siteName = siteName,
                lineName = lineName,
                episodeName = episode.name,
                episodeIndex = episode.index,
            )
        }

        // 先试当前片源的其它线路（同名集优先，没有就按序号）
        results.getOrNull(selectedIndex)?.let { current ->
            current.lines.forEach { line ->
                val episode = line.episodes.firstOrNull { it.index == episodeIndex }
                    ?: line.episodes.firstOrNull { it.name == episodeName }
                    ?: line.episodes.getOrNull(episodeIndex)
                if (episode != null) {
                    add(line.name, current.sourceName, current.siteName, episode)
                }
            }
        }

        // 再试其它采集站的全部线路：同站点多条线路由片源面板归并成一项（如 光速资源 · gsm3u8 / gsyun），
        // 自动换源时也能在同一站点内先换线，再换到下一个站点。
        results.forEachIndexed { index, result ->
            if (index == selectedIndex) return@forEachIndexed
            result.lines.forEach { line ->
                if (line.episodes.isEmpty()) return@forEach
                val episode = line.episodes.firstOrNull { it.index == episodeIndex }
                    ?: line.episodes.getOrNull(episodeIndex)
                    ?: line.episodes.firstOrNull()
                if (episode != null) {
                    add(line.name, result.sourceName, result.siteName, episode)
                }
            }
        }

        return out.take(24)
    }

    /**
     * 片源面板按站点归并：同一个 sourceName 的多条线路（如 gsm3u8 / gsyun）只算一个可选项，
     * 显示成「光速资源 · gsm3u8 / gsyun」，避免同名项重复出现、项数与站点数对不上。
     *
     * [indices] 指向 requests 里属于该站点的线路下标（按首次出现顺序），换源时优先选当前线路，
     * 否则选该站点第一条线路。保持 sites 的首次出现顺序。
     */
    fun sourceOptions(requests: List<VodPlayRequest>): List<VodSourceOption> {
        val grouped = LinkedHashMap<String, MutableList<Int>>()
        requests.forEachIndexed { index, req ->
            val key = req.sourceName.ifBlank { req.siteName }.ifBlank { "默认片源" }
            grouped.getOrPut(key) { mutableListOf() }.add(index)
        }
        return grouped.map { (key, indices) ->
            val first = requests[indices.first()]
            VodSourceOption(
                sourceName = first.sourceName.ifBlank { key },
                siteName = first.siteName,
                indices = indices,
                lineNames = indices.map { requests[it].lineName }
                    .filter { it.isNotBlank() }
                    .distinct(),
            )
        }
    }

    /** 选中某个站点选项后应切到哪条线路：当前线路属于该站点就保留，否则选第一条 */
    fun primaryIndexFor(option: VodSourceOption, currentIndex: Int): Int =
        if (currentIndex in option.indices) currentIndex else option.indices.first()

    /**
     * 换源/自动换源后的续播目标：不能因播放器被重置到 0 就把进度清零。
     * 取当前进度、原请求续播点与已记录的切换目标的最大值。
     */
    fun resumeTargetFor(
        currentPositionMs: Long,
        requestStartMs: Long,
        switchSeekMs: Long,
    ): Long = maxOf(currentPositionMs, requestStartMs, switchSeekMs).coerceAtLeast(0L)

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

    /** 同一条线路后续剧集：播放结束后自动连播 */
    fun upNextFor(
        result: VodPlayResult,
        lineName: String,
        episodeIndex: Int,
        results: List<VodPlayResult> = listOf(result),
        selectedIndex: Int = 0,
    ): List<VodNextEpisode> {
        val line = result.lines.firstOrNull { it.name == lineName } ?: return emptyList()
        return line.episodes
            .filter { it.index > episodeIndex && it.url.isNotBlank() }
            .map {
                VodNextEpisode(
                    url = it.url,
                    sourceName = result.sourceName,
                    siteName = result.siteName,
                    lineName = line.name,
                    episodeName = it.name,
                    episodeIndex = it.index,
                    alternates = alternatesFor(
                        results = results,
                        selectedIndex = selectedIndex,
                        currentUrl = it.url,
                        episodeIndex = it.index,
                        episodeName = it.name,
                    ),
                )
            }
    }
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
