package top.yogiczy.mytv.core.data.entities.vod

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * TVBox 点播源（一份配置地址指向的整份 TVBox 配置）。
 *
 * 与直播源分开存放：点播只需要配置里的 `sites`（CMS 采集站），
 * 直播源那边只关心 `lives`，两者互不影响。
 */
@Serializable
@Immutable
data class VodSource(
    val name: String = "",
    val url: String = "",
    /** 本地文件（管理台直接粘贴内容时落到应用私有目录） */
    val isLocal: Boolean = false,
    /** 拉配置与请求 CMS 时使用的 UA */
    val userAgent: String? = null,
) {
    val key: String get() = "$isLocal::$url"
}

@Serializable
@Immutable
data class VodSourceList(
    val value: List<VodSource> = emptyList(),
) : List<VodSource> by value {
    companion object {
        val EMPTY = VodSourceList()
    }
}

/** 一条播放线路（对应 CMS 的 vod_play_from 一项） */
data class VodPlayLine(
    val name: String = "",
    val episodes: List<VodEpisode> = emptyList(),
)

/** 一集 */
data class VodEpisode(
    val name: String = "",
    val url: String = "",
    /** 在该线路内的序号，从 0 开始 */
    val index: Int = 0,
)

/** CMS 采集站里的一条影片（含已解析好的线路与选集） */
data class VodCmsItem(
    val vodId: String = "",
    val name: String = "",
    val year: String = "",
    val pic: String = "",
    val remarks: String = "",
    val lines: List<VodPlayLine> = emptyList(),
) {
    val playable: Boolean get() = lines.any { it.episodes.isNotEmpty() }
}

/** 匹配到的可播放结果 */
data class VodPlayResult(
    val sourceName: String = "",
    val siteName: String = "",
    val vodId: String = "",
    val name: String = "",
    val lines: List<VodPlayLine> = emptyList(),
)

/**
 * 观看历史 / 续播记录。
 *
 * [key] 用豆瓣条目（type + id）而不是点播源 id：换源后仍能续播同一部剧。
 */
@Serializable
@Immutable
data class VodPlayHistory(
    val key: String = "",
    val vodId: String = "",
    val type: String = "",
    val title: String = "",
    val poster: String = "",
    val sourceName: String = "",
    val siteName: String = "",
    val lineName: String = "",
    val episodeIndex: Int = 0,
    val episodeName: String = "",
    val url: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
@Immutable
data class VodPlayHistoryList(
    val value: List<VodPlayHistory> = emptyList(),
) : List<VodPlayHistory> by value {
    companion object {
        val EMPTY = VodPlayHistoryList()

        /** 最多保留多少条：家庭电视用不到几千条，留多了只是拖慢读写 */
        const val MAX_SIZE = 100
    }
}
