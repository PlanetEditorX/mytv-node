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
    /** 直接指定苹果 CMS 采集接口（不经过 TVBox 配置解析），如 https://x/api.php/provide/vod/ */
    val directApi: String = "",
    /**
     * 采集接口协议：
     * - `cms`（默认）：标准苹果 CMS，`?ac=detail&wd=` / `?ac=detail&ids=`
     * - `girigiri`：izuko-tv 自带的 rule 源，`?vod_name=` 搜索 + `?vod_id=` 取详情，
     *   响应是 `{"code":1,"info":{...}}`，播放字段仍是 `vod_play_from` / `vod_play_url`
     */
    val apiKind: String = "cms",
) {
    val key: String get() = if (directApi.isNotBlank()) "direct::$directApi" else "$isLocal::$url"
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

/**
 * 内置 CMS 采集源（参考 PandaTv 的 play-sources.json，按优先级排序）。
 *
 * 这些接口直接返回苹果 CMS 的 `list`/`vod_play_url`，与 TVBox 配置里的 0/1 型
 * 采集站完全同构；内置一份可以保证用户没导 TVBox 配置、或配置里的站全挂时
 * 仍能搜索到可播线路。
 */
val BUILTIN_VOD_CMS_SOURCES: List<VodSource> = listOf(
    VodSource(name = "量子资源", directApi = "https://cj.lzcaiji.com/api.php/provide/vod/"),
    VodSource(name = "魔都资源", directApi = "https://www.mdzyapi.com/api.php/provide/vod/"),
    VodSource(name = "非凡资源", directApi = "https://api.ffzyapi.com/api.php/provide/vod/"),
    VodSource(name = "U酷资源", directApi = "https://api.ukuapi88.com/api.php/provide/vod/"),
    VodSource(name = "红牛资源", directApi = "https://www.hongniuzy2.com/api.php/provide/vod/"),
    VodSource(name = "爱坤资源", directApi = "https://ikunzyapi.com/api.php/provide/vod/"),
    VodSource(name = "光速资源", directApi = "https://api.guangsuapi.com/api.php/provide/vod/"),
    VodSource(name = "无尽资源", directApi = "https://api.wujinapi.com/api.php/provide/vod/"),
    VodSource(name = "360资源", directApi = "https://360zy.com/api.php/provide/vod/"),
    // 以下接口在 2026-12 逐条探测可用，和 izuko-tv 的「多采集站并发搜索」对齐。
    VodSource(name = "百度资源", directApi = "https://api.apibdzy.com/api.php/provide/vod/"),
    VodSource(name = "暴风资源", directApi = "https://bfzyapi.com/api.php/provide/vod/"),
    VodSource(name = "极速资源", directApi = "https://jszyapi.com/api.php/provide/vod/"),
    VodSource(name = "最大资源", directApi = "https://api.zuidapi.com/api.php/provide/vod/"),
    VodSource(name = "索尼资源", directApi = "https://suoniapi.com/api.php/provide/vod/"),
    VodSource(name = "闪电资源", directApi = "https://sdzyapi.com/api.php/provide/vod/"),
    VodSource(name = "豪华资源", directApi = "https://hhzyapi.com/api.php/provide/vod/"),
    VodSource(name = "如意资源", directApi = "https://cj.rycjapi.com/api.php/provide/vod/"),
    VodSource(name = "1080资源", directApi = "https://api.1080zyku.com/inc/api_mac10.php"),
    VodSource(name = "无尽备用", directApi = "https://api.wujinapi.me/api.php/provide/vod/"),
    VodSource(name = "非凡备用", directApi = "https://cj.ffzyapi.com/api.php/provide/vod/"),
    VodSource(name = "量子备用", directApi = "https://cj.lziapi.com/api.php/provide/vod/"),
    VodSource(name = "电影天堂", directApi = "https://caiji.dyttzyapi.com/api.php/provide/vod/"),
    // 来自 izuko-tv 内置 rule 源（BundledSubscriptions 之外的 girigiri 爱动漫 API）。
    // 它直接返回苹果 CMS 同构的 vod_play_from / vod_play_url，且自带繁/简两条线路，
    // 对冷门番剧（如「葬送的芙莉莲 第二季」）的覆盖率明显高于采集聚合站。
    VodSource(
        name = "girigiri爱动漫",
        directApi = "https://m3u8.girigirilove.com/api.php/Vod",
        apiKind = "girigiri",
    ),
    // 动漫向苹果 CMS（来源：animeko-subs 数据源清单，2026-12 实测 ac=list 可返回 JSON）
    VodSource(name = "樱花动漫", directApi = "https://www.yinhuadm.xyz/api.php/provide/vod/"),
    VodSource(name = "新优酷", directApi = "https://www.youknow.tv/api.php/provide/vod/"),
    // Animeko json-api 源（App 内 127.0.0.1:10481/ja 适配成 CMS 结构）
    VodSource(
        name = "稀饭动漫Next",
        directApi = "http://127.0.0.1:10481/ja?src=xifan",
        userAgent = "okhttp/3.12.1",
    ),
    VodSource(
        name = "AniWatch",
        directApi = "http://127.0.0.1:10481/ja?src=aniwatch",
        userAgent = "okhttp/3.12.1",
    ),
)

/**
 * 单个标题可交给采集站搜索的几种写法。
 *
 * 采集站的 `wd=` 是整串模糊匹配：标题带空格时大多数站直接搜不到
 * （例：`葬送的芙莉莲 第二季` 在 360/非凡/百度/光速 都是 0 条，去掉空格才命中）。
 * 所以除原标题外，中文标题再补「去掉空白」与「去掉季数后缀（用主标题兜底）」两个变体；
 * 英文标题去空格会粘成一串没意义，只做季数后缀裁剪。纯字符串逻辑，便于单测。
 */
fun vodSearchTitleVariants(raw: String): List<String> {
    val title = raw.trim()
    if (title.isEmpty()) return emptyList()
    val out = linkedSetOf(title)
    val hasCjk = title.any { it.code in 0x3040..0x9FFF }
    if (hasCjk) {
        val compact = title.replace(WHITESPACE_REGEX, "")
        if (compact.isNotEmpty()) out += compact
    }
    // 采集站对半角/全角标点敏感：「超时空辉夜姬!」搜不到，「超时空辉夜姬」能命中。
    // 去掉末尾标点后再补一组变体，避免别名索引里的 `!`/`！` 把整次搜索拖死。
    val punctuationTrimmed = title.trimEnd { it in "!！?？.。 " }
    if (punctuationTrimmed.isNotEmpty() && punctuationTrimmed != title) {
        out += punctuationTrimmed
        if (hasCjk) {
            val trimmedCompact = punctuationTrimmed.replace(WHITESPACE_REGEX, "")
            if (trimmedCompact.isNotEmpty()) out += trimmedCompact
        }
    }
    val base = SEASON_SUFFIX_REGEX.replace(punctuationTrimmed, "").trim()
    if (base.isNotEmpty() && base != punctuationTrimmed) {
        out += base
        if (hasCjk) {
            val baseCompact = base.replace(WHITESPACE_REGEX, "")
            if (baseCompact.isNotEmpty()) out += baseCompact
        }
    }
    // 采集站标题常比 Bangumi 多前缀（超辉夜姬 → 超时空辉夜姬）：
    // 短标题去掉开头 1~2 个字再搜，给核心词命中的机会。
    val shortTitle = punctuationTrimmed
    if (hasCjk && shortTitle.length <= 5) {
        for (drop in 1..2) {
            val suffix = shortTitle.drop(drop)
            if (suffix.length >= 2 && suffix.any { it.code in 0x3040..0x9FFF }) out += suffix
        }
    }
    return out.toList()
}

private val WHITESPACE_REGEX = Regex("[\\s\\u3000]+")

/** 标题末尾的季数标记：`第2季` / `第二季` / `第2期` / `Season 2` */
private val SEASON_SUFFIX_REGEX = Regex(
    "(?i)\\s*(?:第\\s*[0-9一二三四五六七八九十]+\\s*[季期]|season\\s*\\d+)$"
)

@Serializable
/** 一条播放线路（对应 CMS 的 vod_play_from 一项） */
data class VodPlayLine(
    val name: String = "",
    val episodes: List<VodEpisode> = emptyList(),
)

/** 一集 */
@Serializable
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
    val typeId: String = "",
    val typeName: String = "",
    val className: String = "",
    val score: String = "",
    val content: String = "",
    val area: String = "",
    val lang: String = "",
    val actors: String = "",
    val directors: String = "",
) {
    val playable: Boolean get() = lines.any { it.episodes.isNotEmpty() }
}

/** CMS 采集站的分类，typeId 用于列表请求 `t=`。 */
data class VodCmsCategory(
    val id: String = "",
    val name: String = "",
    val parentId: String = "",
)

/** 匹配到的可播放结果 */
@Serializable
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

/** 追番条目：记录目录 id、上次确认看到的集数，以及播放入口。 */
@Serializable
@Immutable
data class VodFollow(
    val key: String = "",
    val vodId: String = "",
    val type: String = "ANIME",
    val title: String = "",
    val poster: String = "",
    /** 已向用户确认过的集数（打开详情或看到该集后推进） */
    val knownEpisodes: Int = 0,
    /** 是否已建立“已知集数”基线；首次追番时目录没给集数时为 false */
    val baselineSet: Boolean = false,
    /** 最近一次刷新目录拿到的总集数 */
    val totalEpisodes: Int = 0,
    val lastWatchedEpisodeIndex: Int = -1,
    val lastWatchedEpisodeName: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val newEpisodes: Int
        get() = if (baselineSet) (totalEpisodes - knownEpisodes).coerceAtLeast(0) else 0
    val isFinished: Boolean
        get() = totalEpisodes > 0 &&
            lastWatchedEpisodeIndex >= totalEpisodes - 1 &&
            durationMs > 0L &&
            positionMs * 10L >= durationMs * 9L
}

@Serializable
@Immutable
data class VodFollowList(
    val value: List<VodFollow> = emptyList(),
) : List<VodFollow> by value {
    companion object {
        val EMPTY = VodFollowList()
        const val MAX_SIZE = 100
    }
}

/**
 * 片头/片尾跳过标记。
 *
 * 按剧集条目（[key] 与观看历史同一套 key）保存，换线路/换采集站后仍然有效。
 * 片头用「起点 + 终点」，片尾只记起点：片尾起点到结尾之间整段跳过。
 */
@Serializable
@Immutable
data class VodSkipMarkers(
    val key: String = "",
    val introStartMs: Long = 0L,
    val introEndMs: Long = 0L,
    val outroStartMs: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val hasIntro: Boolean get() = introEndMs > introStartMs
    val hasOutro: Boolean get() = outroStartMs > 0L
    val isEmpty: Boolean
        get() = introStartMs <= 0L && introEndMs <= 0L && outroStartMs <= 0L
}

@Serializable
@Immutable
data class VodSkipMarkersList(
    val value: List<VodSkipMarkers> = emptyList(),
) : List<VodSkipMarkers> by value {
    companion object {
        val EMPTY = VodSkipMarkersList()
        const val MAX_SIZE = 300
    }
}

/** 片头片尾跳过判定（纯函数，方便单测；播放器只在每次线路/剧集上执行一次） */
object VodSkipRules {
    /** 当前进度落在片头区间时返回应跳到的目标，否则 null。片头只标记终点也能从头跳。 */
    fun introTarget(positionMs: Long, markers: VodSkipMarkers?): Long? {
        if (markers == null || !markers.hasIntro) return null
        if (positionMs < markers.introStartMs) return null
        if (positionMs >= markers.introEndMs) return null
        return markers.introEndMs
    }

    /** 当前进度是否已到片尾起点 */
    fun shouldSkipOutro(positionMs: Long, markers: VodSkipMarkers?): Boolean =
        markers != null && markers.hasOutro && positionMs >= markers.outroStartMs
}
