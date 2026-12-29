package top.yogiczy.mytv.tv.ui.utils

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineOrderMap
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourcePriority
import top.yogiczy.mytv.core.data.entities.vod.VodFollow
import top.yogiczy.mytv.core.data.entities.vod.VodFollowList
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistoryList
import top.yogiczy.mytv.core.data.entities.vod.VodSkipMarkers
import top.yogiczy.mytv.core.data.entities.vod.VodSkipMarkersList
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.VodSourceList
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.SP
import top.yogiczy.mytv.tv.sync.CloudSyncProvider
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.components.AppThemeDef
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerDisplayMode

/**
 * 应用配置
 */
object Configs {
    /** 开机自启延迟默认值（秒）：需大于桌面抢占前台的窗口（实测在 boot 后 4s 内），留足余量 */
    const val DEFAULT_BOOT_LAUNCH_DELAY_SEC = 20

    /** 网页加载超时默认 45 秒：网页播放器起播天然比直连 HLS 慢（实测 CCTV 网页线路 20~40s），
     *  10 秒会让「还在加载」的线路被当成失败、提前切下一条 */
    const val DEFAULT_WEBVIEW_LOAD_TIMEOUT_SEC = 45

    /** 网页 UA 预设表。桌面版 UA 能绕开一部分只给手机/桌面出播放器的页面 */
    const val WEBVIEW_UA_WINDOWS =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36 Edg/126.0.0.0"
    const val WEBVIEW_UA_MACOS =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15"
    const val WEBVIEW_UA_IPAD =
        "Mozilla/5.0 (iPad; CPU OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1"
    const val MIN_BOOT_LAUNCH_DELAY_SEC = 0
    const val MAX_BOOT_LAUNCH_DELAY_SEC = 300

    /**
     * 聚合显示频道清单的版本。
     *
     * 清单结构变化时递增：老设备读到低于当前版本的值，会整体换成新的精简默认清单。
     * v1 = 内置表全量央视 + 全量卫视；v2 = CCTV1-16(含 5+) + 各省卫视；
     * v3 = 去掉 CCTV5+（体育赛事为付费频道，默认不占位），其余同 v2。
     */
    private const val AGGREGATE_CHANNEL_LIST_VERSION = 3

    /** 默认勾选的基础央视频道：CCTV1-16，不含 5+/16+/4K/8K/News/CGTN */
    private val AGGREGATE_BASE_CCTV = listOf(
        "CCTV1", "CCTV2", "CCTV3", "CCTV4", "CCTV5",
        "CCTV6", "CCTV7", "CCTV8", "CCTV9", "CCTV10",
        "CCTV11", "CCTV12", "CCTV13", "CCTV14", "CCTV15", "CCTV16",
    )

    /** 默认勾选的卫视频道：31 个省级卫视 + 深圳 / 厦门 */
    private val AGGREGATE_PROVINCIAL_SATELLITE = listOf(
        "北京卫视", "天津卫视", "河北卫视", "山西卫视", "内蒙古卫视",
        "辽宁卫视", "吉林卫视", "黑龙江卫视", "东方卫视",
        "江苏卫视", "浙江卫视", "安徽卫视", "东南卫视", "江西卫视", "山东卫视",
        "河南卫视", "湖北卫视", "湖南卫视", "广东卫视", "广西卫视", "海南卫视",
        "重庆卫视", "四川卫视", "贵州卫视", "云南卫视", "西藏卫视",
        "陕西卫视", "甘肃卫视", "青海卫视", "宁夏卫视", "新疆卫视",
        "深圳卫视", "厦门卫视",
    )

    /**
     * 预设清单里彻底剔除的频道。
     *
     * 境外 / 外语频道（CGTN 各语种、CCTV4 欧美洲版、CCTVNews）与超高清试验频道（4K/8K）
     * 日常收视用不上，留在清单里只会让遥控器越翻越长，直接从预设清单移除。
     * 卫视里的少数民族语言台、付费台与极小众上星台同样不放进默认勾选。
     */
    private val AGGREGATE_EXCLUDED_CHANNELS = setOf(
        "CCTVNews", "CCTV4K", "CCTV8K", "CCTV4欧洲", "CCTV4美洲",
        "CGTN", "CGTN俄语", "CGTN法语", "CGTN西语", "CGTN阿语", "CGTN纪录",
    )

    enum class KEY {
        /** ==================== 应用 ==================== */
        /** 开机自启 */
        APP_BOOT_LAUNCH,

        /** 开机自启延迟启动秒数 */
        APP_BOOT_LAUNCH_DELAY_SEC,

        /** 画中画启用 */
        APP_PIP_ENABLE,

        /** 上一次最新版本 */
        APP_LAST_LATEST_VERSION,

        /** 协议已同意 */
        APP_AGREEMENT_AGREED,

        /** 打开直接进入直播 */
        APP_STARTUP_SCREEN,

        /** 聚合服务的出站代理（空 = 沿用服务端自己的配置） */
        NODE_PROXY_URL,

        /** App 是否曾把代理写进聚合服务（用于区分「没设过」与「主动清空」） */
        NODE_PROXY_APPLIED,

        /** ==================== 调式 ==================== */
        /** 开发者模式 */
        DEBUG_DEVELOPER_MODE,

        /** 显示fps */
        DEBUG_SHOW_FPS,

        /** 播放器详细信息 */
        DEBUG_SHOW_VIDEO_PLAYER_METADATA,

        /** 显示布局网格 */
        DEBUG_SHOW_LAYOUT_GRIDS,

        /** ==================== 直播源 ==================== */
        /** 当前直播源 */
        IPTV_SOURCE_CURRENT,

        /** 直播源列表 */
        IPTV_SOURCE_LIST,

        /** 直播源缓存时间（毫秒） */
        IPTV_SOURCE_CACHE_TIME,

        /** 直播源分组隐藏列表 */
        IPTV_CHANNEL_GROUP_HIDDEN_LIST,

        /** 按名称隐藏的频道（关键词或正则） */
        IPTV_CHANNEL_HIDDEN_LIST,

        /** 自动添加网页源（内部仍沿用 hybrid 命名，键值不可改，已有用户配置在 SP 里） */
        IPTV_HYBRID_MODE,

        /** 相似频道合并 */
        IPTV_SIMILAR_CHANNEL_MERGE,

        /** 聚合模式开关 */
        IPTV_AGGREGATE_MODE,

        /** 聚合模式参与聚合的直播源名称（空 = 全部源） */
        IPTV_AGGREGATE_SOURCE_NAMES,

        /** 聚合模式显示的标准频道名（央视 + 卫视 + 自选） */
        IPTV_AGGREGATE_CHANNELS,

        /** 聚合显示频道清单的版本，用于把老设备上的旧清单迁移到精简清单 */
        IPTV_AGGREGATE_CHANNELS_VERSION,

        /** 线路手动顺序（频道标准名 → 线路 url 顺序） */
        IPTV_CHANNEL_LINE_ORDER,

        /** 后台线路优选：播放稳定后探测其它线路，更清晰且稳定才自动切换 */
        IPTV_LINE_AUTO_QUALITY,

        /** 后台预播转正：静音副播放器真实播放高清线路，稳定后直接转正到前台 */
        IPTV_LINE_PREVIEW_PROMOTE,

        /** 低清源兜底分档：720/480 线路仅在高清/预览线路都失效后才启用 */
        IPTV_LOW_RES_FALLBACK,

        /** 当前频道所有线路失败后：切换下一频道（默认）或进入网络异常暂停 */
        IPTV_SWITCH_CHANNEL_WHEN_ALL_LINES_FAIL,

        /** 线路排序策略（画质优先 / 延迟优先） */
        LINE_SORT_POLICY,

        /** 直播源优先级（名称从高到低） */
        IPTV_SOURCE_PRIORITY,

        /** 频道图标提供 */
        IPTV_CHANNEL_LOGO_PROVIDER,

        /** 频道图标覆盖 */
        IPTV_CHANNEL_LOGO_OVERRIDE,

        /** 是否启用直播源频道收藏 */
        IPTV_CHANNEL_FAVORITE_ENABLE,

        /** 显示直播源频道收藏列表 */
        IPTV_CHANNEL_FAVORITE_LIST_VISIBLE,

        /** 直播源频道收藏列表 */
        IPTV_CHANNEL_FAVORITE_LIST,

        /** 上一次播放频道 */
        IPTV_CHANNEL_LAST_PLAY,

        /** 直播源线路可播放host列表 */
        IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST,

        /** 直播源线路可播放地址列表 */
        IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST,

        /** 换台反转 */
        IPTV_CHANNEL_CHANGE_FLIP,

        /** 是否启用数字选台 */
        IPTV_CHANNEL_NO_SELECT_ENABLE,

        /** 换台列表首尾循环 **/
        IPTV_CHANNEL_CHANGE_LIST_LOOP,

        /** 内置订阅兼容模式（标准 / 兼容 / 全代理） */
        SUBSCRIPTION_COMPAT_MODE,

        /** ==================== 点播（影视） ==================== */
        /** 当前 TVBox 点播源 */
        VOD_SOURCE_CURRENT,

        /** TVBox 点播源列表 */
        VOD_SOURCE_LIST,

        /** 点播观看历史 / 续播记录 */
        VOD_PLAY_HISTORY,

        /** 追番列表 */
        VOD_FOLLOW_LIST,

        /** 点播数据缓存小时数，0=不缓存 */
        VOD_CACHE_TTL_HOURS,

        /** 被关闭的内置采集源（按名称） */
        VOD_BUILTIN_DISABLED,

        /** ==================== 节目单 ==================== */
        /** 启用节目单 */
        EPG_ENABLE,

        /** 当前节目单来源 */
        EPG_SOURCE_CURRENT,

        /** 节目单来源列表 */
        EPG_SOURCE_LIST,

        /** 节目单刷新时间阈值（小时） */
        EPG_REFRESH_TIME_THRESHOLD,

        /** 节目单跟随直播源 */
        EPG_SOURCE_FOLLOW_IPTV,

        /** 节目预约列表 */
        EPG_CHANNEL_RESERVE_LIST,

        /** 是否已把默认节目单迁移到内置聚合节目单（一次性，迁移后不再覆盖用户选择） */
        EPG_BUILTIN_MIGRATED,

        /** 节目单时区告警展示模式：OFF / ALWAYS / DEBUG */
    EPG_TIMEZONE_WARNING_MODE,
    EPG_TIME_SHIFT_MODE,

        /** ==================== 界面 ==================== */
        /** 显示节目进度 */
        UI_SHOW_EPG_PROGRAMME_PROGRESS,

        /** 显示常驻节目进度 */
        UI_SHOW_EPG_PROGRAMME_PERMANENT_PROGRESS,

        /** 显示台标 */
        UI_SHOW_CHANNEL_LOGO,

        /** 显示频道预览 */
        UI_SHOW_CHANNEL_PREVIEW,

        /** 主界面显示最近观看 */
        UI_SHOW_RECENT_WATCHING,

        /** 主界面显示本季热门轮播 */
        UI_SHOW_HOME_CAROUSEL,

        /** 主界面显示推荐内容行 */
        UI_SHOW_HOME_RECOMMEND,

        /** 主界面模块顺序（逗号分隔） */
        UI_HOME_SECTION_ORDER,

        /** 主界面隐藏的模块（逗号分隔） */
        UI_HOME_SECTION_HIDDEN,

        /** 使用经典选台界面 */
        UI_USE_CLASSIC_PANEL_SCREEN,

        /** 界面密度缩放比例 */
        UI_DENSITY_SCALE_RATIO,

        /** 界面字体缩放比例 */
        UI_FONT_SCALE_RATIO,

        /** 时间显示模式 */
        UI_TIME_SHOW_MODE,

        /** 焦点优化 */
        UI_FOCUS_OPTIMIZE,

        /** 启动预取影视目录（首页三档 shelf 后台预取） */
        UI_STARTUP_PREFETCH_VOD,

        /** 自动关闭界面延时 */
        UI_SCREEN_AUTO_CLOSE_DELAY,

        /** 频道信息条（切台时那层临时界面）显示时长，单位秒 */
        UI_TEMP_CHANNEL_SCREEN_SHOW_SEC,

        /**
         * 管理页是否要求访问令牌。
         *
         * 默认 true（安全）。调试时每换一台手机/电脑、每次清 Cookie 都要重输令牌，
         * 很折腾；关掉后同网段可直接打开管理页与接口。**不进云同步** —— 这是本机
         * 安全开关，不该被配置同步带到别的设备上。
         */
        HTTP_TOKEN_REQUIRED,

        /** ==================== 更新 ==================== */
        /** 自动更新（启动检测到新版本后自动下载安装） */
        UPDATE_AUTO,

        /** 更新强提醒 */
        UPDATE_FORCE_REMIND,

        /** 更新源地址（空 = 未配置，不发起检查） */
        UPDATE_RELEASE_BASE_URL,

        /** 下载更新包时直连失败自动回退内置镜像 */
        UPDATE_DOWNLOAD_MIRROR,

        /** 应用代码仓库地址（空 = 关于页不显示该条目） */
        APP_REPO_URL,

        /** GitHub 加速前缀（空 = 直连） */
        GITHUB_PROXY,

        /** 点播出站代理（空 = 直连） */
        VOD_PROXY_URL,

        /** 全局出站代理（http/socks5，空 = 直连） */
        GLOBAL_PROXY_URL,

        /** 按 URL 正则匹配的代理规则，每行 `正则 代理地址` */
        GLOBAL_PROXY_RULES,

        /** ==================== 播放器 ==================== */
        /** 播放器 内核 */
        VIDEO_PLAYER_CORE,

        /** 播放器 渲染方式 */
        VIDEO_PLAYER_RENDER_MODE,

        /** 播放器 自定义ua */
        VIDEO_PLAYER_USER_AGENT,

        /** 播放器 自定义headers */
        VIDEO_PLAYER_HEADERS,

        /** 播放器 加载超时 */
        VIDEO_PLAYER_LOAD_TIMEOUT,

        /** 播放器 画面卡住时自动重连（秒，0=关闭） */
        VIDEO_PLAYER_STUCK_RECONNECT_SEC,

        /** 播放器 换台时先黑屏 */
        VIDEO_PLAYER_BLACK_SCREEN_ON_SWITCH,

        /** 播放器 音量均衡 */
        VIDEO_PLAYER_AUDIO_LOUDNESS_EQUALIZATION,

        /** 网页内核（系统 WebView / TBS X5） */
        WEBVIEW_CORE,
        /** 网页内核 替换系统 WebView */
        WEBVIEW_REPLACE_SYSTEM,

        /** X5 内核下载地址（多条，换行分隔） */
        WEBVIEW_CORE_URLS,

        /** 网页加载超时（秒） */
        WEBVIEW_LOAD_TIMEOUT_SEC,

        /** 网页加载风格 */
        WEBVIEW_LOADING_STYLE,

        /** 网页源默认清晰度（央视网等站点按此选码率） */
        WEBVIEW_RESOLUTION,

        /** 网页缩放 */
        WEBVIEW_SCALE,

        /** 网页 UA 预设 */
        WEBVIEW_UA_PRESET,

        /** 网页是否加载图片 */
        WEBVIEW_LOAD_IMAGE,

        /** 网页图层加速 */
        WEBVIEW_LAYER_ACCELERATION,

        /** 播放器 显示模式 */
        VIDEO_PLAYER_DISPLAY_MODE,

        /** 播放器 强制音频软解 */
        VIDEO_PLAYER_FORCE_AUDIO_SOFT_DECODE,

        /** 播放器 停止上一媒体项 */
        VIDEO_PLAYER_STOP_PREVIOUS_MEDIA_ITEM,

        /** 播放器 跳过同一VSync渲染多帧 */
        VIDEO_PLAYER_SKIP_MULTIPLE_FRAMES_ON_SAME_VSYNC,

        /** 点播 自动跳过片头片尾 */
        VOD_AUTO_SKIP_MARKERS,

        /** 点播 片头片尾跳过标记 */
        VOD_SKIP_MARKERS,

        /** 点播 弹幕（占位：待接入数据源） */
        VOD_DANMAKU_ENABLE,

        /** 弹幕 AppId（弹弹play 开放平台） */
        VOD_DANMAKU_APP_ID,

        /** 弹幕 AppSecret */
        VOD_DANMAKU_APP_SECRET,

        /** 播放器 按地址正则指定流类型（hls / ts / flv） */
        MEDIA_STREAM_RULES,

        /** ==================== 主题 ==================== */
        /** 当前应用主题 */
        THEME_APP_CURRENT,

        /** ==================== 云同步 ==================== */
        /** 云同步 自动拉取 */
        CLOUD_SYNC_AUTO_PULL,

        /** 云同步 提供商 */
        CLOUD_SYNC_PROVIDER,

        /** 云同步 github gist id */
        CLOUD_SYNC_GITHUB_GIST_ID,

        /** 云同步 github gist token */
        CLOUD_SYNC_GITHUB_GIST_TOKEN,

        /** 云同步 gitee gist id */
        CLOUD_SYNC_GITEE_GIST_ID,

        /** 云同步 gitee gist token */
        CLOUD_SYNC_GITEE_GIST_TOKEN,

        /** 云同步 网络链接 */
        CLOUD_SYNC_NETWORK_URL,

        /** 云同步 本地文件 */
        CLOUD_SYNC_LOCAL_FILE,

        /** 云同步 webdav url */
        CLOUD_SYNC_WEBDAV_URL,

        /** 云同步 webdav 用户名 */
        CLOUD_SYNC_WEBDAV_USERNAME,

        /** 云同步 webdav 密码 */
        CLOUD_SYNC_WEBDAV_PASSWORD,

        /** 肥羊 AllInOne 文件路径 */
        FEIYANG_ALLINONE_FILE_PATH,
    }

    /** ==================== 应用 ==================== */
    /** 开机自启 */
    var appBootLaunch: Boolean
        get() = SP.getBoolean(KEY.APP_BOOT_LAUNCH.name, false)
        set(value) = SP.putBoolean(KEY.APP_BOOT_LAUNCH.name, value)

    /**
     * 开机自启延迟秒数：开机广播收到后等这么久再拉起界面。
     *
     * 定制 ROM（如当贝）的桌面会在 boot 完成后数秒内再发一次 MAIN 抢前台，
     * 立即启动的界面会被覆盖，留出延迟才能稳定拿到前台。默认 20 秒。
     */
    var appBootLaunchDelaySec: Int
        get() = SP.getInt(KEY.APP_BOOT_LAUNCH_DELAY_SEC.name, DEFAULT_BOOT_LAUNCH_DELAY_SEC)
            .coerceIn(MIN_BOOT_LAUNCH_DELAY_SEC, MAX_BOOT_LAUNCH_DELAY_SEC)
        set(value) = SP.putInt(
            KEY.APP_BOOT_LAUNCH_DELAY_SEC.name,
            value.coerceIn(MIN_BOOT_LAUNCH_DELAY_SEC, MAX_BOOT_LAUNCH_DELAY_SEC),
        )

    /** 开机自启延迟可选值（秒），0 表示收到广播后立即启动 */
    val appBootLaunchDelaySecOptions = listOf(0, 5, 10, 15, 20, 30, 45, 60, 90)

    /** 画面卡住自动重连的可选时长（秒），0 = 关闭 */
    val videoPlayerStuckReconnectSecOptions = listOf(0, 3, 5, 8, 10, 15, 20, 30)

    /** 画面卡住自动重连的默认时长（秒） */
    val videoPlayerStuckReconnectSecDefault = Constants.VIDEO_PLAYER_STUCK_RECONNECT_SEC

    /** 画中画启用 */
    var appPipEnable: Boolean
        get() = SP.getBoolean(KEY.APP_PIP_ENABLE.name, false)
        set(value) = SP.putBoolean(KEY.APP_PIP_ENABLE.name, value)

    /** 上一次最新版本 */
    var appLastLatestVersion: String
        get() = SP.getString(KEY.APP_LAST_LATEST_VERSION.name, "")
        set(value) = SP.putString(KEY.APP_LAST_LATEST_VERSION.name, value)

    /** 协议已同意 */
    var appAgreementAgreed: Boolean
        get() = SP.getBoolean(KEY.APP_AGREEMENT_AGREED.name, false)
        set(value) = SP.putBoolean(KEY.APP_AGREEMENT_AGREED.name, value)

    /**
     * 起始界面。
     *
     * 起始界面。仪表盘（Dashboard）已并入设置页，直播页是唯一首页：
     * 全新安装直接进直播；老版本存下的「Dashboard」等取值一律回到直播页。
     * 「设置 / 主页」从直播页浮层的「设置」按钮进入。
     */
    var appStartupScreen: String
        get() = SP.getString(KEY.APP_STARTUP_SCREEN.name, Screens.Home.name).takeIf {
            it in STARTUP_SCREENS
        } ?: Screens.Home.name
        set(value) = SP.putString(KEY.APP_STARTUP_SCREEN.name, value)

    /**
     * 聚合服务的出站代理。
     *
     * 写进 `iptv-data/system-config.json` 的 `proxy` 字段后由内嵌服务自己使用（海外源、YouTube、
     * 自定义源勾了「经网络代理转发」的那部分）。空字符串表示「不改服务端配置」，
     * 服务端管理台里填过的代理保持原样。
     */
    var nodeProxyUrl: String
        get() = SP.getString(KEY.NODE_PROXY_URL.name, "")
        set(value) = SP.putString(KEY.NODE_PROXY_URL.name, value)

    /**
     * App 是否把代理写进过聚合服务的 system-config.json。
     *
     * 只用来区分两种「输入框是空的」：从没设过（此时不能碰服务端，管理台里手填的代理要留着）
     * 与主动清空（此时必须把服务端的 proxy 删掉）。不参与云同步，是本机与服务的对账标记。
     */
    var nodeProxyApplied: Boolean
        get() = SP.getBoolean(KEY.NODE_PROXY_APPLIED.name, false)
        set(value) = SP.putBoolean(KEY.NODE_PROXY_APPLIED.name, value)

    /** ==================== 调式 ==================== */
    /** 开发者模式 */
    var debugDeveloperMode: Boolean
        get() = SP.getBoolean(KEY.DEBUG_DEVELOPER_MODE.name, false)
        set(value) = SP.putBoolean(KEY.DEBUG_DEVELOPER_MODE.name, value)

    /** 显示fps */
    var debugShowFps: Boolean
        get() = SP.getBoolean(KEY.DEBUG_SHOW_FPS.name, false)
        set(value) = SP.putBoolean(KEY.DEBUG_SHOW_FPS.name, value)

    /** 播放器详细信息 */
    var debugShowVideoPlayerMetadata: Boolean
        get() = SP.getBoolean(KEY.DEBUG_SHOW_VIDEO_PLAYER_METADATA.name, false)
        set(value) = SP.putBoolean(KEY.DEBUG_SHOW_VIDEO_PLAYER_METADATA.name, value)

    /** 显示布局网格 */
    var debugShowLayoutGrids: Boolean
        get() = SP.getBoolean(KEY.DEBUG_SHOW_LAYOUT_GRIDS.name, false)
        set(value) = SP.putBoolean(KEY.DEBUG_SHOW_LAYOUT_GRIDS.name, value)

    /** ==================== 直播源 ==================== */
    /** 当前直播源 */
    var iptvSourceCurrent: IptvSource
        get() = Globals.json.decodeFromString(SP.getString(KEY.IPTV_SOURCE_CURRENT.name, "")
            .ifBlank { Globals.json.encodeToString(IptvSource()) })
        set(value) = SP.putString(KEY.IPTV_SOURCE_CURRENT.name, Globals.json.encodeToString(value))

    /** 直播源列表 */
    var iptvSourceList: IptvSourceList
        get() = Globals.json.decodeFromString(
            SP.getString(KEY.IPTV_SOURCE_LIST.name, Globals.json.encodeToString(IptvSourceList()))
        )
        set(value) = SP.putString(KEY.IPTV_SOURCE_LIST.name, Globals.json.encodeToString(value))

    /** 直播源缓存时间（毫秒） */
    var iptvSourceCacheTime: Long
        get() = SP.getLong(KEY.IPTV_SOURCE_CACHE_TIME.name, Constants.IPTV_SOURCE_CACHE_TIME)
        set(value) = SP.putLong(KEY.IPTV_SOURCE_CACHE_TIME.name, value)

    /** ==================== 点播 / 影视 ==================== */
    /** 当前 TVBox 点播源 */
    var vodSourceCurrent: VodSource
        get() = Globals.json.decodeFromString(
            SP.getString(KEY.VOD_SOURCE_CURRENT.name, Globals.json.encodeToString(VodSource()))
        )
        set(value) = SP.putString(KEY.VOD_SOURCE_CURRENT.name, Globals.json.encodeToString(value))

    /** TVBox 点播源列表 */
    var vodSourceList: VodSourceList
        get() = Globals.json.decodeFromString(
            SP.getString(KEY.VOD_SOURCE_LIST.name, Globals.json.encodeToString(VodSourceList()))
        )
        set(value) = SP.putString(KEY.VOD_SOURCE_LIST.name, Globals.json.encodeToString(value))

    /** 点播观看历史（按最近更新时间倒序） */
    var vodPlayHistory: VodPlayHistoryList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.VOD_PLAY_HISTORY.name,
                Globals.json.encodeToString(VodPlayHistoryList())
            )
        )
        set(value) = SP.putString(KEY.VOD_PLAY_HISTORY.name, Globals.json.encodeToString(value))

    var vodFollowList: VodFollowList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.VOD_FOLLOW_LIST.name,
                Globals.json.encodeToString(VodFollowList())
            )
        )
        set(value) = SP.putString(KEY.VOD_FOLLOW_LIST.name, Globals.json.encodeToString(value))

    /** 片头/片尾跳过标记（按剧集 key 保存，换源仍有效） */
    var vodSkipMarkers: VodSkipMarkersList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.VOD_SKIP_MARKERS.name,
                Globals.json.encodeToString(VodSkipMarkersList())
            )
        )
        set(value) = SP.putString(KEY.VOD_SKIP_MARKERS.name, Globals.json.encodeToString(value))

    fun vodSkipMarkersFor(key: String): VodSkipMarkers? =
        if (key.isBlank()) null else vodSkipMarkers.firstOrNull { it.key == key }

    fun recordVodSkipMarkers(entry: VodSkipMarkers) {
        if (entry.key.isBlank()) return
        val list = vodSkipMarkers.filterNot { it.key == entry.key }
        if (entry.isEmpty) {
            vodSkipMarkers = VodSkipMarkersList(list.take(VodSkipMarkersList.MAX_SIZE))
        } else {
            vodSkipMarkers = VodSkipMarkersList(
                (listOf(entry) + list).take(VodSkipMarkersList.MAX_SIZE)
            )
        }
    }

    fun removeVodSkipMarkers(key: String) {
        vodSkipMarkers = VodSkipMarkersList(vodSkipMarkers.filterNot { it.key == key })
    }

    fun vodFollowFor(key: String): VodFollow? = vodFollowList.firstOrNull { it.key == key }

    fun recordVodFollow(entry: VodFollow) {
        if (entry.key.isBlank() || entry.vodId.isBlank()) return
        val list = vodFollowList.filterNot { it.key == entry.key }
        vodFollowList = VodFollowList((listOf(entry) + list).take(VodFollowList.MAX_SIZE))
    }

    fun removeVodFollow(key: String) {
        vodFollowList = VodFollowList(vodFollowList.filterNot { it.key == key })
    }

    /** 播放历史更新时同步追番进度；看到 90% 即视为该集看完。 */
    fun updateFollowFromHistory(history: VodPlayHistory) {
        val follow = vodFollowFor(history.key) ?: return
        val watchedToEnd = history.durationMs > 0L &&
            history.positionMs * 10L >= history.durationMs * 9L
        val lastIndex = if (watchedToEnd) {
            maxOf(follow.lastWatchedEpisodeIndex, history.episodeIndex)
        } else {
            follow.lastWatchedEpisodeIndex
        }
        recordVodFollow(
            follow.copy(
                knownEpisodes = maxOf(follow.knownEpisodes, lastIndex + 1),
                baselineSet = true,
                totalEpisodes = maxOf(follow.totalEpisodes, follow.knownEpisodes, lastIndex + 1),
                lastWatchedEpisodeIndex = lastIndex,
                lastWatchedEpisodeName = history.episodeName.ifBlank {
                    follow.lastWatchedEpisodeName
                },
                positionMs = history.positionMs,
                durationMs = history.durationMs,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    /** 被关闭的内置采集源（按名称）。未配点播代理时 girigiri 默认关闭（该站设备侧 TLS 被 reset） */
    var vodBuiltinDisabled: Set<String>
        get() = SP.getStringSet(
            KEY.VOD_BUILTIN_DISABLED.name,
            emptySet(),
        )
        set(value) = SP.putStringSet(KEY.VOD_BUILTIN_DISABLED.name, value)

    /** 记录/更新一条续播记录，超出上限时丢掉最旧的 */
    fun recordVodHistory(entry: VodPlayHistory) {
        if (entry.key.isBlank() || entry.url.isBlank()) return
        val list = vodPlayHistory.filterNot { it.key == entry.key }
        vodPlayHistory = VodPlayHistoryList(
            (listOf(entry) + list).take(VodPlayHistoryList.MAX_SIZE)
        )
        updateFollowFromHistory(entry)
    }

    fun vodHistoryFor(key: String): VodPlayHistory? =
        vodPlayHistory.firstOrNull { it.key == key }

    fun removeVodHistory(key: String) {
        vodPlayHistory = VodPlayHistoryList(vodPlayHistory.filterNot { it.key == key })
    }

    /** 直播源分组隐藏列表 */
    var iptvChannelGroupHiddenList: Set<String>
        get() = SP.getStringSet(KEY.IPTV_CHANNEL_GROUP_HIDDEN_LIST.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_CHANNEL_GROUP_HIDDEN_LIST.name, value)

    /**
     * 按名称隐藏的频道规则。
     *
     * 每条规则先按正则匹配频道名，正则非法时退化为「包含」判断，避免用户随手写的
     * 字符（比如 `CCTV-1`）把整条列表废掉。聚合源动辄上千个频道，这个能力是刚需。
     */
    var iptvChannelHiddenList: Set<String>
        get() = SP.getStringSet(KEY.IPTV_CHANNEL_HIDDEN_LIST.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_CHANNEL_HIDDEN_LIST.name, value)

    /** 自动添加网页源：订阅源线路失效时，从频道网页提取视频链接补进线路列表 */
    var iptvHybridMode: IptvHybridMode
        get() = IptvHybridMode.fromValue(
            SP.getInt(KEY.IPTV_HYBRID_MODE.name, IptvHybridMode.DISABLE.value)
        )
        set(value) = SP.putInt(KEY.IPTV_HYBRID_MODE.name, value.value)

    /**
     * 相似频道合并
     *
     * 默认开启：聚合源动辄上千个频道，同一个台被多个源重复收录（CCTV1 / CCTV-1 / CCTV1综合…），
     * 不合并时列表里要翻很久才能找到想看的那一个。合并只是把同名频道的线路收进同一项，
     * 不删线路，用户仍可在详情里择源，因此默认开启是更合理的取舍。
     * 已显式关掉该选项的用户不受影响（SharedPreferences 里有键值就沿用用户的选择）。
     */
    var iptvSimilarChannelMerge: Boolean
        get() = SP.getBoolean(KEY.IPTV_SIMILAR_CHANNEL_MERGE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_SIMILAR_CHANNEL_MERGE.name, value)

    /**
     * 聚合模式。
     *
     * 开启后：所有勾选的直播源都参与抓取，但分组与显示频道完全由 App 控制——
     * 忽略源自带分组，只显示预设清单里勾选的频道，重建为「央视 / 卫视 / 其他」三组。
     * 节目单仍按频道的 epgName 正常匹配。
     *
     * 默认开启：全新安装的用户不该先面对一屏几千个杂项频道再去设置里翻开关。
     * 装机后内置聚合服务会自动产出频道表（[NodeIntegration.seedSources] 注入订阅源），
     * 配合默认清单（CCTV1-16 + 各省卫视）与默认节目单，开箱即是「央视 / 卫视」两组的成品界面。
     * 想回到单源全量模式，在「设置 → 聚合模式 → 总开关」里关掉即可（会写入 false，不再回默认值）。
     */
    var iptvAggregateMode: Boolean
        get() = SP.getBoolean(KEY.IPTV_AGGREGATE_MODE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_AGGREGATE_MODE.name, value)

    /**
     * 聚合模式参与抓取的直播源名称。
     *
     * 空集合 = 全部源（内置本机源 + 手动添加的所有源），这也是默认值。
     * 非空时只抓这些名字对应的源。
     */
    var iptvAggregateSourceNames: Set<String>
        get() = SP.getStringSet(KEY.IPTV_AGGREGATE_SOURCE_NAMES.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_AGGREGATE_SOURCE_NAMES.name, value)

    /**
     * 线路手动顺序：频道标准名 → 线路 url 顺序。
     *
     * 用户在线路浮层里上移/置顶/自动排序后写入；下次加载频道表时按它重排线路，
     * 从而同时影响默认选线和浮层里的「线路N」顺序。
     */
    var iptvChannelLineOrder: ChannelLineOrderMap
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.IPTV_CHANNEL_LINE_ORDER.name,
                Globals.json.encodeToString(ChannelLineOrderMap())
            )
        )
        set(value) = SP.putString(
            KEY.IPTV_CHANNEL_LINE_ORDER.name,
            Globals.json.encodeToString(value)
        )

    fun iptvChannelLineOrderOf(standardName: String): List<String>? =
        iptvChannelLineOrder.orderOf(standardName)

    fun setIptvChannelLineOrder(standardName: String, order: List<String>) {
        if (standardName.isBlank()) return
        iptvChannelLineOrder = iptvChannelLineOrder.withOrder(standardName, order)
    }

    /**
     * 后台线路优选。
     *
     * 开启后，频道稳定播放 20 秒起，后台每 30 秒探测少量其它线路；
     * 只有「清晰度更高 + 连续两次探测稳定 + 延迟可接受」才切换，卡住自动回退。
     * 默认开：电视用户通常更在意画质，且失败有回退与 10 分钟冷却兜底。
     */
    var iptvLineAutoQuality: Boolean
        get() = SP.getBoolean(KEY.IPTV_LINE_AUTO_QUALITY.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_LINE_AUTO_QUALITY.name, value)

    /**
     * 后台预播转正（实验）。
     *
     * 默认关。开启后，前台稳定播放（如内置咪咕源）时，后台用静音副播放器
     * 真实播放更高清（1080 档）的候选线路，连续稳定 30 秒后直接把副播放器
     * 转正到前台（不重新起播）；失败自动回退并冷却候选。
     */
    var iptvLinePreviewPromote: Boolean
        get() = SP.getBoolean(KEY.IPTV_LINE_PREVIEW_PROMOTE.name, false)
        set(value) = SP.putBoolean(KEY.IPTV_LINE_PREVIEW_PROMOTE.name, value)

    /**
     * 低清源兜底分档（源角色策略）。
     *
     * 默认开。开启且「高清源预播转正」也开启时，自动换线优先在预览源/1080 源里尝试；
     * 720/480 等低分辨率线路只在前两者都失败一轮后才启用，按清晰度降序、延迟升序兜底。
     */
    var iptvLowResFallback: Boolean
        get() = SP.getBoolean(KEY.IPTV_LOW_RES_FALLBACK.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_LOW_RES_FALLBACK.name, value)

    /**
     * 当前频道所有线路都失败后怎么办。
     *
     * 默认开：切到下一个频道继续试，直到本轮所有频道都失败才进入网络异常暂停；
     * 关闭：停在当前频道直接进入网络异常暂停（10 分钟后重试）。
     */
    var iptvSwitchChannelWhenAllLinesFail: Boolean
        get() = SP.getBoolean(KEY.IPTV_SWITCH_CHANNEL_WHEN_ALL_LINES_FAIL.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_SWITCH_CHANNEL_WHEN_ALL_LINES_FAIL.name, value)

    /**
     * 线路排序策略（默认画质优先）。
     *
     * - [LineSortPolicy.QUALITY]：清晰度从高到低，同清晰度低延迟在前；
     *   网页线路按「最高清晰度 + 起播偏慢」处理，排在最高清晰度的低延迟线路之后。
     * - [LineSortPolicy.LATENCY]：不看清晰度，按延迟从低到高；网页线路没有可测延迟，排最后。
     */
    var lineSortPolicy: LineSortPolicy
        get() = LineSortPolicy.fromValue(
            SP.getInt(KEY.LINE_SORT_POLICY.name, LineSortPolicy.QUALITY.value)
        )
        set(value) = SP.putInt(KEY.LINE_SORT_POLICY.name, value.value)

    enum class LineSortPolicy(val value: Int, val label: String) {
        QUALITY(0, "画质优先"),
        LATENCY(1, "延迟优先");

        companion object {
            fun fromValue(value: Int): LineSortPolicy =
                entries.firstOrNull { it.value == value } ?: QUALITY
        }
    }

    /**
     * 直播源优先级：名称从高到低。聚合合并后同名频道的线路先按它排。
     * 空列表表示不干预，按源列表顺序 + 源内顺序。
     */
    var iptvSourcePriority: IptvSourcePriority
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.IPTV_SOURCE_PRIORITY.name,
                Globals.json.encodeToString(IptvSourcePriority())
            )
        )
        set(value) = SP.putString(
            KEY.IPTV_SOURCE_PRIORITY.name,
            Globals.json.encodeToString(value)
        )

    /** 参与聚合的源按优先级排序（未列入的源保持原顺序排在后面） */
    fun orderedSources(sources: IptvSourceList): IptvSourceList {
        val priority = iptvSourcePriority
        if (priority.names.isEmpty()) return sources
        return IptvSourceList(sources.sortedBy { priority.rankOf(it.name) })
    }

    /**
     * 聚合模式显示的标准频道名。
     *
     * 首次启用（key 不存在）时默认勾选「CCTV1-16 + 各省卫视」，
     * 老设备升级时按清单版本号整体换成新的精简默认值。
     */
    var iptvAggregateChannels: Set<String>
        get() {
            val stored = SP.getStringSet(KEY.IPTV_AGGREGATE_CHANNELS.name, emptySet())
            if (!SP.contains(KEY.IPTV_AGGREGATE_CHANNELS.name)) {
                return aggregateDefaultChannels()
            }
            val version = SP.getInt(KEY.IPTV_AGGREGATE_CHANNELS_VERSION.name, 0)
            if (version < AGGREGATE_CHANNEL_LIST_VERSION) {
                // 老清单是「内置表全量央视 + 全量卫视」，混着 CCTVNews、CGTN 各语种、
                // 4K/8K 试验频道和少数民族语言台。清单结构变了就整体换成精简默认值，
                // 否则升级后电视上还是一屏用不上的台。这是默认值的迁移，不是保留用户自选。
                val migrated = aggregateDefaultChannels()
                persistAggregateChannels(migrated)
                return migrated
            }
            return stored
        }
        set(value) = persistAggregateChannels(value)

    private fun persistAggregateChannels(value: Set<String>) {
        SP.putStringSet(KEY.IPTV_AGGREGATE_CHANNELS.name, value)
        SP.putInt(KEY.IPTV_AGGREGATE_CHANNELS_VERSION.name, AGGREGATE_CHANNEL_LIST_VERSION)
    }

    /** 聚合默认显示频道：最基础的 CCTV1-16 + 各省卫视 */
    fun aggregateDefaultChannels(): Set<String> = aggregateChannelOrder().toSet()

    /**
     * 聚合频道的推荐排列顺序。
     *
     * 央视按台号、卫视按行政区习惯顺序，和电视上翻台的顺序一致。
     * [top.yogiczy.mytv.core.data.utils.AggregateChannelProcessor] 用它排组内频道，
     * 预设清单也按它排序——纯字符串排序会把 CCTV10 排到 CCTV2 前面。
     */
    fun aggregateChannelOrder(): List<String> = AGGREGATE_BASE_CCTV + AGGREGATE_PROVINCIAL_SATELLITE

    /** 聚合模式分组 */
    enum class AggregateGroup(val label: String) {
        CCTV("央视"),
        SATELLITE("卫视"),
        OTHER("其他"),
    }

    /**
     * 聚合模式预设频道清单：只保留央视 + 卫视。
     *
     * 「其他」类（CHC / 风云 / 纬来 / 天映 / 求索等付费频道，港台境外台，
     * 以及各省地面小频道）不进预设清单——聚合模式的定位是「精选基础台」，
     * 这些台既用不上，混进来只会让遥控器越翻越长。
     * 需要时仍可通过管理台把频道名写进显示清单，[aggregateGroupOf] 会归到「其他」组。
     *
     * 英文台名（`CCTV-Billiards`、`CCTV-World Geography` 之类）也不处理：
     * 别名表里没有英文写法，且这些台本身属于付费频道，一并不要。
     */
    fun aggregatePresetChannels(): List<Pair<String, AggregateGroup>> {
        val index = aggregateChannelOrder().withIndex().associate { (i, name) -> name to i }
        return top.yogiczy.mytv.core.data.utils.ChannelAlias.builtinAlias.keys
            .filter { it.isNotBlank() && it != "__suffix" && it !in AGGREGATE_EXCLUDED_CHANNELS }
            .map { name -> name to aggregateGroupOf(name) }
            .filter { (_, group) -> group != AggregateGroup.OTHER }
            .sortedWith(
                Comparator { a, b ->
                    val ia = index[a.first] ?: Int.MAX_VALUE
                    val ib = index[b.first] ?: Int.MAX_VALUE
                    if (ia != ib) ia.compareTo(ib)
                    else top.yogiczy.mytv.core.data.utils.AggregateChannelProcessor
                        .naturalOrderKey(a.first)
                        .compareTo(
                            top.yogiczy.mytv.core.data.utils.AggregateChannelProcessor
                                .naturalOrderKey(b.first)
                        )
                }
            )
    }

    fun aggregateGroupOf(name: String): AggregateGroup = when {
        name.startsWith("CCTV", ignoreCase = true) || name.startsWith("CGTN", ignoreCase = true) ->
            AggregateGroup.CCTV
        name.contains("卫视") -> AggregateGroup.SATELLITE
        else -> AggregateGroup.OTHER
    }

    /** 频道图标提供 */
    var iptvChannelLogoProvider: String
        get() {
            val saved = SP.getString(KEY.IPTV_CHANNEL_LOGO_PROVIDER.name, Constants.CHANNEL_LOGO_PROVIDER)
            // 旧默认值在国内已不可达；用户没改过时自动迁移到 jsDelivr 镜像。
            return if (saved == "https://live.fanmingming.com/tv/{name|uppercase}.png") {
                Constants.CHANNEL_LOGO_PROVIDER
            } else saved
        }
        set(value) = SP.putString(KEY.IPTV_CHANNEL_LOGO_PROVIDER.name, value)

    /** 频道图标覆盖 */
    var iptvChannelLogoOverride: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_LOGO_OVERRIDE.name, false)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_LOGO_OVERRIDE.name, value)

    /** 是否启用直播源频道收藏 */
    var iptvChannelFavoriteEnable: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_FAVORITE_ENABLE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_FAVORITE_ENABLE.name, value)

    /** 显示直播源频道收藏列表 */
    var iptvChannelFavoriteListVisible: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_FAVORITE_LIST_VISIBLE.name, false)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_FAVORITE_LIST_VISIBLE.name, value)

    /** 直播源频道收藏列表 */
    var iptvChannelFavoriteList: ChannelFavoriteList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.IPTV_CHANNEL_FAVORITE_LIST.name,
                Globals.json.encodeToString(ChannelFavoriteList())
            )
        )
        set(value) = SP.putString(
            KEY.IPTV_CHANNEL_FAVORITE_LIST.name,
            Globals.json.encodeToString(value)
        )

    /** 上一次播放频道 */
    var iptvChannelLastPlay: Channel
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.IPTV_CHANNEL_LAST_PLAY.name,
                Globals.json.encodeToString(Channel.EMPTY)
            )
        )
        set(value) = SP.putString(
            KEY.IPTV_CHANNEL_LAST_PLAY.name,
            Globals.json.encodeToString(value)
        )

    /** 直播源线路可播放host列表 */
    var iptvChannelLinePlayableHostList: Set<String>
        get() = SP.getStringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST.name, value)

    /** 直播源线路可播放地址列表 */
    // IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST,
    var iptvChannelLinePlayableUrlList: Set<String>
        get() = SP.getStringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST.name, value)

    /** 换台反转 */
    var iptvChannelChangeFlip: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_CHANGE_FLIP.name, false)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_CHANGE_FLIP.name, value)

    /** 是否启用数字选台 */
    var iptvChannelNoSelectEnable: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_NO_SELECT_ENABLE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_NO_SELECT_ENABLE.name, value)

    /** 换台列表首尾循环 **/
    var iptvChannelChangeListLoop: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_CHANGE_LIST_LOOP.name, false)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_CHANGE_LIST_LOOP.name, value)

    /**
     * 内置订阅的兼容模式。
     *
     * 内嵌聚合服务默认下发裸标识地址（`http://127.0.0.1:1905/608807420`），本 App 自己能认出来，
     * 但把这份订阅导出给别的播放器（极影视、部分老盒子）时，它们按 URL 后缀判断流类型，无后缀直接判死。
     * 上游为此提供了 `?relay=1`（清单直出，地址带 `.m3u8`）与 `?relay=2`（连分片也经服务端转发）。
     */
    var subscriptionCompatMode: SubscriptionCompatMode
        get() = SubscriptionCompatMode.fromValue(
            SP.getInt(KEY.SUBSCRIPTION_COMPAT_MODE.name, SubscriptionCompatMode.STANDARD.value)
        )
        set(value) = SP.putInt(KEY.SUBSCRIPTION_COMPAT_MODE.name, value.value)

    /** ==================== 节目单 ==================== */
    /** 启用节目单 */
    var epgEnable: Boolean
        get() = SP.getBoolean(KEY.EPG_ENABLE.name, true)
        set(value) = SP.putBoolean(KEY.EPG_ENABLE.name, value)

    /** 节目单时区告警展示模式：OFF / ALWAYS / DEBUG（默认不打扰） */
    var epgTimezoneWarningMode: String
        get() = SP.getString(KEY.EPG_TIMEZONE_WARNING_MODE.name, "OFF")
            .takeIf { it in EPG_TIMEZONE_WARNING_MODES } ?: "OFF"
        set(value) = SP.putString(KEY.EPG_TIMEZONE_WARNING_MODE.name, value)

    /**
     * EPG 时区补偿模式：0 不补偿 / 1 自动（按源声明时区与设备差值）/ 2 +1h / 3 -1h。
     *
     * 默认自动：像央视这种声明 +09:00 的源，节目时间会整体挪回 +08:00，
     * 避免「正在播出」与实际差一小时。
     */
    var epgTimeShiftMode: Int
        get() = SP.getInt(KEY.EPG_TIME_SHIFT_MODE.name, 1).coerceIn(0, 3)
        set(value) = SP.putInt(KEY.EPG_TIME_SHIFT_MODE.name, value.coerceIn(0, 3))

    /** 当前节目单来源 */
    var epgSourceCurrent: EpgSource
        get() = Globals.json.decodeFromString(SP.getString(KEY.EPG_SOURCE_CURRENT.name, "")
            .ifBlank { Globals.json.encodeToString(EpgSource()) })
        set(value) = SP.putString(KEY.EPG_SOURCE_CURRENT.name, Globals.json.encodeToString(value))

    /** 节目单来源列表 */
    var epgSourceList: EpgSourceList
        get() = Globals.json.decodeFromString(
            SP.getString(KEY.EPG_SOURCE_LIST.name, Globals.json.encodeToString(EpgSourceList()))
        )
        set(value) = SP.putString(KEY.EPG_SOURCE_LIST.name, Globals.json.encodeToString(value))

    /** 节目单刷新时间阈值（小时） */
    var epgRefreshTimeThreshold: Int
        get() = SP.getInt(KEY.EPG_REFRESH_TIME_THRESHOLD.name, Constants.EPG_REFRESH_TIME_THRESHOLD)
        set(value) = SP.putInt(KEY.EPG_REFRESH_TIME_THRESHOLD.name, value)

    /** 节目单跟随直播源 */
    var epgSourceFollowIptv: Boolean
        get() = SP.getBoolean(KEY.EPG_SOURCE_FOLLOW_IPTV.name, false)
        set(value) = SP.putBoolean(KEY.EPG_SOURCE_FOLLOW_IPTV.name, value)

    /** 节目预约列表 */
    var epgChannelReserveList: EpgProgrammeReserveList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.EPG_CHANNEL_RESERVE_LIST.name,
                Globals.json.encodeToString(EpgProgrammeReserveList())
            )
        )
        set(value) = SP.putString(
            KEY.EPG_CHANNEL_RESERVE_LIST.name,
            Globals.json.encodeToString(value)
        )

    /**
     * 是否已把默认节目单迁到内置聚合节目单。
     *
     * 只在首次迁移时改一次用户的节目单选择：之后用户在设置里手选别的节目单
     * 不会被启动流程反复覆盖。
     */
    var epgBuiltinMigrated: Boolean
        get() = SP.getBoolean(KEY.EPG_BUILTIN_MIGRATED.name, false)
        set(value) = SP.putBoolean(KEY.EPG_BUILTIN_MIGRATED.name, value)

    /** ==================== 界面 ==================== */
    /** 显示节目进度 */
    var uiShowEpgProgrammeProgress: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_EPG_PROGRAMME_PROGRESS.name, true)
        set(value) = SP.putBoolean(KEY.UI_SHOW_EPG_PROGRAMME_PROGRESS.name, value)

    /** 显示常驻节目进度 */
    var uiShowEpgProgrammePermanentProgress: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_EPG_PROGRAMME_PERMANENT_PROGRESS.name, false)
        set(value) = SP.putBoolean(KEY.UI_SHOW_EPG_PROGRAMME_PERMANENT_PROGRESS.name, value)

    /** 显示台标 */
    var uiShowChannelLogo: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_CHANNEL_LOGO.name, true)
        set(value) = SP.putBoolean(KEY.UI_SHOW_CHANNEL_LOGO.name, value)

    /** 显示频道预览 */
    var uiShowChannelPreview: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_CHANNEL_PREVIEW.name, false)
        set(value) = SP.putBoolean(KEY.UI_SHOW_CHANNEL_PREVIEW.name, value)

    /** 主界面是否显示「最近观看」 */
    var uiShowRecentWatching: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_RECENT_WATCHING.name, true)
        set(value) = SP.putBoolean(KEY.UI_SHOW_RECENT_WATCHING.name, value)

    /** 主界面是否显示「本季热门」轮播 */
    var uiShowHomeCarousel: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_HOME_CAROUSEL.name, true)
        set(value) = SP.putBoolean(KEY.UI_SHOW_HOME_CAROUSEL.name, value)

    /** 主界面是否显示推荐内容行 */
    var uiShowHomeRecommend: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_HOME_RECOMMEND.name, true)
        set(value) = SP.putBoolean(KEY.UI_SHOW_HOME_RECOMMEND.name, value)

    /** 主界面模块顺序：nav(导航) / recent(最近) / carousel(轮播) / rows(推荐) */
    var uiHomeSectionOrder: String
        get() = normalizeHomeSectionOrder(
            SP.getString(KEY.UI_HOME_SECTION_ORDER.name, DEFAULT_HOME_SECTION_ORDER)
                ?.takeIf { it.isNotBlank() } ?: DEFAULT_HOME_SECTION_ORDER
        )
        set(value) = SP.putString(
            KEY.UI_HOME_SECTION_ORDER.name,
            normalizeHomeSectionOrder(value),
        )

    /** 主界面隐藏的模块，默认全部显示 */
    var uiHomeSectionHidden: String
        get() = normalizeHomeSectionHidden(
            SP.getString(KEY.UI_HOME_SECTION_HIDDEN.name, "") ?: ""
        )
        set(value) = SP.putString(
            KEY.UI_HOME_SECTION_HIDDEN.name,
            normalizeHomeSectionHidden(value),
        )

    /** 点播/番剧目录缓存小时数；0 表示每次都重新请求 */
    var vodCacheTtlHours: Int
        get() = SP.getInt(KEY.VOD_CACHE_TTL_HOURS.name, 1).coerceIn(0, 24)
        set(value) = SP.putInt(KEY.VOD_CACHE_TTL_HOURS.name, value.coerceIn(0, 24))

    /** 使用经典选台界面（默认开：三段式的组/台/节目单一眼看全，比默认列表好用） */
    var uiUseClassicPanelScreen: Boolean
        get() = SP.getBoolean(KEY.UI_USE_CLASSIC_PANEL_SCREEN.name, true)
        set(value) = SP.putBoolean(KEY.UI_USE_CLASSIC_PANEL_SCREEN.name, value)

    /** 界面密度缩放比例 */
    var uiDensityScaleRatio: Float
        get() = SP.getFloat(KEY.UI_DENSITY_SCALE_RATIO.name, 0f)
        set(value) = SP.putFloat(KEY.UI_DENSITY_SCALE_RATIO.name, value)

    /** 界面字体缩放比例 */
    var uiFontScaleRatio: Float
        get() = SP.getFloat(KEY.UI_FONT_SCALE_RATIO.name, 1f)
        set(value) = SP.putFloat(KEY.UI_FONT_SCALE_RATIO.name, value)

    /** 时间显示模式 */
    var uiTimeShowMode: UiTimeShowMode
        get() = UiTimeShowMode.fromValue(
            SP.getInt(KEY.UI_TIME_SHOW_MODE.name, UiTimeShowMode.HIDDEN.value)
        )
        set(value) = SP.putInt(KEY.UI_TIME_SHOW_MODE.name, value.value)

    /** 焦点优化 */
    var uiFocusOptimize: Boolean
        get() = SP.getBoolean(KEY.UI_FOCUS_OPTIMIZE.name, true)
        set(value) = SP.putBoolean(KEY.UI_FOCUS_OPTIMIZE.name, value)

    /**
     * 启动预取影视目录：冷启动时后台把电视剧/电影/番剧首页 shelf 的默认 key 拉好。
     * 默认开启；关闭后回到「shelf 进入可视区才请求」的旧行为。
     */
    var uiStartupPrefetchVod: Boolean
        get() = SP.getBoolean(KEY.UI_STARTUP_PREFETCH_VOD.name, true)
        set(value) = SP.putBoolean(KEY.UI_STARTUP_PREFETCH_VOD.name, value)

    /** 自动关闭界面延时 */
    var uiScreenAutoCloseDelay: Long
        get() =
            SP.getLong(KEY.UI_SCREEN_AUTO_CLOSE_DELAY.name, Constants.UI_SCREEN_AUTO_CLOSE_DELAY)
        set(value) = SP.putLong(KEY.UI_SCREEN_AUTO_CLOSE_DELAY.name, value)

    /**
     * 频道信息条（切台时那层临时界面）显示时长，单位秒。
     *
     * 原是写死的 `Constants.UI_TEMP_CHANNEL_SCREEN_SHOW_DURATION`（2 秒）。网页源线路第一帧
     * 通常要 1 秒以上才出来，2 秒常常「刚出画面就没了」，所以改成可选并默认 3 秒。
     */
    var uiTempChannelScreenShowSec: Int
        get() = SP.getInt(KEY.UI_TEMP_CHANNEL_SCREEN_SHOW_SEC.name, 3)
            .coerceIn(1, 30)
        set(value) = SP.putInt(KEY.UI_TEMP_CHANNEL_SCREEN_SHOW_SEC.name, value.coerceIn(1, 30))

    /**
     * 管理页是否要求访问令牌，默认要求。
     *
     * 关闭后页面与全部接口都免令牌，方便调试；生产环境请保持开启。
     * 刻意不写进 [ConfigsData]，避免云同步把「免密钥」推到别的设备。
     * 注意：注释里别写「斜杠 + 星号」这种组合，Kotlin 的块注释可嵌套，会吞掉后面的代码。
     */
    var httpTokenRequired: Boolean
        get() = SP.getBoolean(KEY.HTTP_TOKEN_REQUIRED.name, true)
        set(value) = SP.putBoolean(KEY.HTTP_TOKEN_REQUIRED.name, value)

    /** ==================== 更新 ==================== */
    /** 自动更新：启动检查到新版本后自动下载并安装（仍需系统确认安装权限） */
    var updateAuto: Boolean
        get() = SP.getBoolean(KEY.UPDATE_AUTO.name, false)
        set(value) = SP.putBoolean(KEY.UPDATE_AUTO.name, value)

    /** 更新强提醒 */
    var updateForceRemind: Boolean
        get() = SP.getBoolean(KEY.UPDATE_FORCE_REMIND.name, false)
        set(value) = SP.putBoolean(KEY.UPDATE_FORCE_REMIND.name, value)

    /**
     * 更新源地址。
     *
     * 两种写法都认：
     * - 目录形式（`https://raw.githubusercontent.com/<owner>/<repo>/main`）→ 拼 `tv-<channel>.json`，
     *   对应 [top.yogiczy.mytv.core.data.repositories.git.parser.CustomGitReleaseParser] 的格式；
     * - 直链形式（含 `/releases`，如 `https://api.github.com/repos/<owner>/<repo>/releases/latest`）→ 原样使用，
     *   不分通道，对应 [top.yogiczy.mytv.core.data.repositories.git.parser.GithubGitReleaseParser]。
     *
     * 留空表示「没配更新源」，检查更新直接跳过，不发请求也不报错。
     *
     * 默认值指向本 fork 自己的 Release（不随通道分），用户仍可在设置里改成别的地址覆盖。
     * 注意 GitHub 未认证接口按 IP 限流 60 次/小时，超限时检查更新会失败，可配 [githubProxy] 缓解。
     */
    private const val DEFAULT_UPDATE_RELEASE_BASE_URL =
        "https://api.github.com/repos/PlanetEditorX/mytv-node/releases/latest"

    var updateReleaseBaseUrl: String
        get() = SP.getString(KEY.UPDATE_RELEASE_BASE_URL.name, DEFAULT_UPDATE_RELEASE_BASE_URL)
        set(value) = SP.putString(KEY.UPDATE_RELEASE_BASE_URL.name, value.trim())

    /**
     * 内置下载镜像前缀，按顺序尝试。
     *
     * 用法都是「前缀 + 原始 GitHub 地址」。放在这里而不是散在下载逻辑里，
     * 是因为这些站点会失效，换列表要一眼能找到。
     */
    val updateDownloadMirrors: List<String> = listOf(
        "https://ghfast.top/",
        "https://gh-proxy.com/",
        "https://ghproxy.net/",
    )

    /**
     * 下载更新包时直连失败自动回退镜像。
     *
     * 默认开启：本 fork 的分发网络里 github.com 的 DNS 经常被污染成假 IP
     * （实测电视端解析到 20.247.166.64，TLS 直接超时），而 api.github.com 是通的，
     * 表现为「能发现新版本、下载必失败」。有这条回退，用户至少还能升上去。
     */
    var updateDownloadMirror: Boolean
        get() = SP.getBoolean(KEY.UPDATE_DOWNLOAD_MIRROR.name, true)
        set(value) = SP.putBoolean(KEY.UPDATE_DOWNLOAD_MIRROR.name, value)

    /** 应用代码仓库地址，留空则不显示入口 */
    var appRepoUrl: String
        get() = SP.getString(KEY.APP_REPO_URL.name, "")
        set(value) = SP.putString(KEY.APP_REPO_URL.name, value.trim())

    /** GitHub 加速前缀，空 = 直连；写进 [Globals.githubProxy] 供 core 的解析器使用 */
    var githubProxy: String
        get() = Globals.githubProxy
        set(value) {
            val normalized = value.trim().let { if (it.isBlank()) "" else if (it.endsWith("/")) it else "$it/" }
            Globals.githubProxy = normalized
            SP.putString(KEY.GITHUB_PROXY.name, normalized)
        }

    /** 从 SP 把加速前缀回填到 [Globals]，App 启动时调一次 */
    fun restoreGithubProxy() {
        Globals.githubProxy = SP.getString(KEY.GITHUB_PROXY.name, "")
    }

    /** 点播出站代理，空 = 直连；写进 [Globals.vodProxyUrl] 供 core 的 girigiri 传输使用 */
    var vodProxyUrl: String
        get() = Globals.vodProxyUrl
        set(value) {
            val normalized = value.trim()
            Globals.vodProxyUrl = normalized
            SP.putString(KEY.VOD_PROXY_URL.name, normalized)
        }

    /** 从 SP 把点播代理回填到 [Globals]，App 启动时调一次 */
    fun restoreVodProxy() {
        Globals.vodProxyUrl = SP.getString(KEY.VOD_PROXY_URL.name, "")
    }

    /** 全局出站代理：http://host:port / socks5://host:port，空 = 直连 */
    var globalProxyUrl: String
        get() = SP.getString(KEY.GLOBAL_PROXY_URL.name, "")
        set(value) = SP.putString(KEY.GLOBAL_PROXY_URL.name, value.trim())

    /** 代理规则：每行 `正则 代理地址`，命中的 URL 优先走对应代理 */
    var globalProxyRules: String
        get() = SP.getString(KEY.GLOBAL_PROXY_RULES.name, "")
        set(value) = SP.putString(KEY.GLOBAL_PROXY_RULES.name, value.trim())

    /** ==================== 播放器 ==================== */
    /** 播放器 内核 */
    var videoPlayerCore: VideoPlayerCore
        get() = VideoPlayerCore.fromValue(
            // 内置聚合服务的频道地址是本机裸 ID（/608807420），真实流要 302 之后才是 m3u8。
            // Media3 按 URL 后缀选媒体源，认不出这种地址会当成渐进媒体解析并报
            // 「None of the available extractors could read the stream」，
            // 所以默认用 IJK（ffmpeg 系，自己跟随跳转、按内容识别 HLS）。
            SP.getInt(KEY.VIDEO_PLAYER_CORE.name, VideoPlayerCore.IJK.value)
        )
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_CORE.name, value.value)

    /** 播放器 渲染方式 */
    var videoPlayerRenderMode: VideoPlayerRenderMode
        get() = VideoPlayerRenderMode.fromValue(
            SP.getInt(KEY.VIDEO_PLAYER_RENDER_MODE.name, VideoPlayerRenderMode.SURFACE_VIEW.value)
        )
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_RENDER_MODE.name, value.value)

    /** 播放器 自定义ua */
    var videoPlayerUserAgent: String
        get() = SP.getString(KEY.VIDEO_PLAYER_USER_AGENT.name, "").ifBlank {
            Constants.VIDEO_PLAYER_USER_AGENT
        }
        set(value) = SP.putString(KEY.VIDEO_PLAYER_USER_AGENT.name, value)

    /** 播放器 自定义headers */
    var videoPlayerHeaders: String
        get() = SP.getString(KEY.VIDEO_PLAYER_HEADERS.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_HEADERS.name, value)

    /**
     * 播放器 按地址正则指定流类型。
     *
     * 一行一条，`类型 正则`，例如：
     * ```
     * hls ^http://example\.com/live/\d+$
     * ts  ^http://example\.com/ts/
     * ```
     * 类型取 `hls` / `ts`。命中的地址会让 Media3 跳过「按后缀猜格式」这一步，直接按指定容器解析——
     * 专治地址不带 `.m3u8`、302 之后才是清单的源（内嵌聚合服务的裸 ID 地址就是这类，已内置处理）。
     * 以 `#` 开头的行是注释。
     */
    var mediaStreamRules: String
        get() = SP.getString(KEY.MEDIA_STREAM_RULES.name, "")
        set(value) = SP.putString(KEY.MEDIA_STREAM_RULES.name, value)

    /** 播放器 加载超时 */
    var videoPlayerLoadTimeout: Long
        get() = SP.getLong(KEY.VIDEO_PLAYER_LOAD_TIMEOUT.name, Constants.VIDEO_PLAYER_LOAD_TIMEOUT)
        set(value) = SP.putLong(KEY.VIDEO_PLAYER_LOAD_TIMEOUT.name, value)

    /**
     * 播放器 画面卡住时自动重连（秒，0=关闭）。
     *
     * 直播流最烦人的一种故障是「画面定住但连接没断」：播放器认为自己在播，
     * 上层的加载超时也不会触发，用户只能手动换台。这里按「多久没渲染出新帧」判断，
     * 超时就重新加载当前线路。
     */
    var videoPlayerStuckReconnectSec: Int
        get() = SP.getInt(
            KEY.VIDEO_PLAYER_STUCK_RECONNECT_SEC.name,
            Constants.VIDEO_PLAYER_STUCK_RECONNECT_SEC,
        )
        set(value) = SP.putInt(
            KEY.VIDEO_PLAYER_STUCK_RECONNECT_SEC.name,
            value.coerceIn(0, 120),
        )

    /** 播放器 换台遮挡：首帧出来前用频道信息加载页遮住上一台残影 */
    var videoPlayerBlackScreenOnSwitch: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_BLACK_SCREEN_ON_SWITCH.name, true)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_BLACK_SCREEN_ON_SWITCH.name, value)

    /** 播放器 音量均衡：各台响度差得大，开着由播放器自己拉平 */
    var videoPlayerAudioLoudnessEqualization: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_AUDIO_LOUDNESS_EQUALIZATION.name, false)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_AUDIO_LOUDNESS_EQUALIZATION.name, value)

    /** 播放器 显示模式 */
    var videoPlayerDisplayMode: VideoPlayerDisplayMode
        get() = VideoPlayerDisplayMode.fromValue(
            SP.getInt(KEY.VIDEO_PLAYER_DISPLAY_MODE.name, VideoPlayerDisplayMode.ORIGINAL.value)
        )
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_DISPLAY_MODE.name, value.value)

    // ---------------- 网页源播放 ----------------

    /** 网页内核：系统 WebView 还是腾讯 X5（X5 需先在设置里下载） */
    var webviewCore: WebviewCore
        // 默认 X5：全新设备上网页源必须能开箱可用（内核由内置包/直链自动装好，
        // 真装不上时 WebViewScreen 会自己退回系统 WebView）。用户主动选过则尊重用户选择。
        get() = WebviewCore.fromValue(SP.getInt(KEY.WEBVIEW_CORE.name, WebviewCore.X5.value))
        set(value) = SP.putInt(KEY.WEBVIEW_CORE.name, value.value)

    /**
     * 替换系统 WebView 内核：用私有目录里的内核 APK 顶替系统那份（重启应用生效）。
     *
     * 只对兼容 Android 系统 WebView 的 Chromium 内核有效，X5 是另一套 API，不走这里。
     * 实际替换发生在 Application.onCreate 里、任何 WebView 创建之前。
     */
    var webviewReplaceSystem: Boolean
        get() = SP.getBoolean(KEY.WEBVIEW_REPLACE_SYSTEM.name, false)
        set(value) = SP.putBoolean(KEY.WEBVIEW_REPLACE_SYSTEM.name, value)

    /** 网页加载超时（秒）：超过这个时间还没起来就按播不了处理 */
    var webviewLoadTimeoutSec: Int
        get() = SP.getInt(KEY.WEBVIEW_LOAD_TIMEOUT_SEC.name, DEFAULT_WEBVIEW_LOAD_TIMEOUT_SEC)
        set(value) = SP.putInt(KEY.WEBVIEW_LOAD_TIMEOUT_SEC.name, value.coerceIn(10, 180))

    /**
     * X5 内核下载地址（可多条，换行分隔）。
     *
     * 「智能路径」：构建注入的直链 → 这里配置的仓库地址（按顺序试）→ 腾讯官方 TBS 下发。
     * 哪条先能下到有效内核就用哪条；地址由部署方/管理台提供，代码里不写死任何站点。
     */
    var webviewCoreUrls: String
        get() = SP.getString(KEY.WEBVIEW_CORE_URLS.name, "")
        set(value) = SP.putString(KEY.WEBVIEW_CORE_URLS.name, value.trim())

    /** 网页加载风格：默认网页 / 只显示百分比 / 只显示黑屏 */
    var webviewLoadingStyle: WebviewLoadingStyle
        get() = WebviewLoadingStyle.fromValue(
            SP.getInt(KEY.WEBVIEW_LOADING_STYLE.name, WebviewLoadingStyle.DEFAULT.value)
        )
        set(value) = SP.putInt(KEY.WEBVIEW_LOADING_STYLE.name, value.value)

    /**
     * 网页源默认清晰度。央视网页源会在播放器里提供超清/高清/标清/流畅/自动，
     * 这里指定的值会拼进 webview:// 线路的 resolution 参数，由注入脚本写进
     * localStorage 让页面默认选中，避免盒子默认落到最低码率导致画面模糊。
     */
    var webviewResolution: WebviewResolution
        get() = WebviewResolution.fromValue(
            SP.getInt(KEY.WEBVIEW_RESOLUTION.name, WebviewResolution.SUPER.value)
        )
        set(value) = SP.putInt(KEY.WEBVIEW_RESOLUTION.name, value.value)

    /** 网页缩放：0 = 自适应，其余为百分比 */
    var webviewScale: Int
        get() = SP.getInt(KEY.WEBVIEW_SCALE.name, 0)
        set(value) = SP.putInt(KEY.WEBVIEW_SCALE.name, value)

    /** 网页 UA：系统默认，或伪装成常见桌面/平板浏览器 */
    var webviewUserAgentPreset: WebviewUaPreset
        get() = WebviewUaPreset.fromValue(
            SP.getInt(KEY.WEBVIEW_UA_PRESET.name, WebviewUaPreset.SYSTEM.value)
        )
        set(value) = SP.putInt(KEY.WEBVIEW_UA_PRESET.name, value.value)

    /** 网页是否加载图片：关掉能明显加快加载、省流量 */
    var webviewLoadImage: Boolean
        get() = SP.getBoolean(KEY.WEBVIEW_LOAD_IMAGE.name, true)
        set(value) = SP.putBoolean(KEY.WEBVIEW_LOAD_IMAGE.name, value)

    /** 网页图层加速：关 / 硬件 / 软件 */
    var webviewLayerAcceleration: WebviewLayerAcceleration
        get() = WebviewLayerAcceleration.fromValue(
            SP.getInt(
                KEY.WEBVIEW_LAYER_ACCELERATION.name,
                WebviewLayerAcceleration.OFF.value
            )
        )
        set(value) = SP.putInt(KEY.WEBVIEW_LAYER_ACCELERATION.name, value.value)

    /** 播放器 强制音频软解 */
    var videoPlayerForceAudioSoftDecode: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_FORCE_AUDIO_SOFT_DECODE.name, false)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_FORCE_AUDIO_SOFT_DECODE.name, value)

    /** 播放器 停止上一媒体项 */
    var videoPlayerStopPreviousMediaItem: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_STOP_PREVIOUS_MEDIA_ITEM.name, true)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_STOP_PREVIOUS_MEDIA_ITEM.name, value)

    /** 播放器 跳过同一VSync渲染多帧 */
    var videoPlayerSkipMultipleFramesOnSameVSync: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_SKIP_MULTIPLE_FRAMES_ON_SAME_VSYNC.name, true)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_SKIP_MULTIPLE_FRAMES_ON_SAME_VSYNC.name, value)

    /** 点播 自动跳过片头片尾（标记存在时生效） */
    var vodAutoSkipMarkers: Boolean
        get() = SP.getBoolean(KEY.VOD_AUTO_SKIP_MARKERS.name, true)
        set(value) = SP.putBoolean(KEY.VOD_AUTO_SKIP_MARKERS.name, value)

    /** 占位：弹幕总开关，默认关；数据源接入后再放开 UI */
    var vodDanmakuEnable: Boolean
        get() = SP.getBoolean(KEY.VOD_DANMAKU_ENABLE.name, false)
        set(value) = SP.putBoolean(KEY.VOD_DANMAKU_ENABLE.name, value)

    /** 占位：弹幕服务 AppId */
    var vodDanmakuAppId: String
        get() = SP.getString(KEY.VOD_DANMAKU_APP_ID.name, "")
        set(value) = SP.putString(KEY.VOD_DANMAKU_APP_ID.name, value)

    /** 占位：弹幕服务 AppSecret */
    var vodDanmakuAppSecret: String
        get() = SP.getString(KEY.VOD_DANMAKU_APP_SECRET.name, "")
        set(value) = SP.putString(KEY.VOD_DANMAKU_APP_SECRET.name, value)

    /** ==================== 主题 ==================== */
    /** 当前应用主题 */
    var themeAppCurrent: AppThemeDef?
        get() = SP.getString(KEY.THEME_APP_CURRENT.name, "").let {
            if (it.isBlank()) null else Globals.json.decodeFromString(it)
        }
        set(value) = SP.putString(
            KEY.THEME_APP_CURRENT.name,
            value?.let { Globals.json.encodeToString(value) } ?: "")

    /** ==================== 云同步 ==================== */
    /** 云同步 自动拉取 */
    var cloudSyncAutoPull: Boolean
        get() = SP.getBoolean(KEY.CLOUD_SYNC_AUTO_PULL.name, false)
        set(value) = SP.putBoolean(KEY.CLOUD_SYNC_AUTO_PULL.name, value)

    /** 云同步 提供商 */
    var cloudSyncProvider: CloudSyncProvider
        get() = CloudSyncProvider.fromValue(
            SP.getInt(KEY.CLOUD_SYNC_PROVIDER.name, CloudSyncProvider.GITHUB_GIST.value)
        )
        set(value) = SP.putInt(KEY.CLOUD_SYNC_PROVIDER.name, value.value)

    /** 云同步 github gist id */
    var cloudSyncGithubGistId: String
        get() = SP.getString(KEY.CLOUD_SYNC_GITHUB_GIST_ID.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_GITHUB_GIST_ID.name, value)

    /** 云同步 github gist token */
    var cloudSyncGithubGistToken: String
        get() = SP.getString(KEY.CLOUD_SYNC_GITHUB_GIST_TOKEN.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_GITHUB_GIST_TOKEN.name, value)

    /** 云同步 gitee gist id */
    var cloudSyncGiteeGistId: String
        get() = SP.getString(KEY.CLOUD_SYNC_GITEE_GIST_ID.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_GITEE_GIST_ID.name, value)

    /** 云同步 gitee gist token */
    var cloudSyncGiteeGistToken: String
        get() = SP.getString(KEY.CLOUD_SYNC_GITEE_GIST_TOKEN.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_GITEE_GIST_TOKEN.name, value)

    /** 云同步 网络链接 */
    var cloudSyncNetworkUrl: String
        get() = SP.getString(KEY.CLOUD_SYNC_NETWORK_URL.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_NETWORK_URL.name, value)

    /** 云同步 本地文件 */
    var cloudSyncLocalFilePath: String
        get() = SP.getString(KEY.CLOUD_SYNC_LOCAL_FILE.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_LOCAL_FILE.name, value)

    /** 云同步 webdav url */
    var cloudSyncWebDavUrl: String
        get() = SP.getString(KEY.CLOUD_SYNC_WEBDAV_URL.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_WEBDAV_URL.name, value)

    /** 云同步 webdav 用户名 */
    // CLOUD_SYNC_WEBDAV_USERNAME,
    var cloudSyncWebDavUsername: String
        get() = SP.getString(KEY.CLOUD_SYNC_WEBDAV_USERNAME.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_WEBDAV_USERNAME.name, value)

    /** 云同步 webdav 密码 */
    var cloudSyncWebDavPassword: String
        get() = SP.getString(KEY.CLOUD_SYNC_WEBDAV_PASSWORD.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_WEBDAV_PASSWORD.name, value)

    /** 肥羊 AllInOne 文件路径 */
    var feiyangAllInOneFilePath: String
        get() = SP.getString(KEY.FEIYANG_ALLINONE_FILE_PATH.name, "")
        set(value) = SP.putString(KEY.FEIYANG_ALLINONE_FILE_PATH.name, value)

    enum class UiTimeShowMode(val value: Int, val label: String) {
        /** 隐藏 */
        HIDDEN(0, "隐藏"),

        /** 常显 */
        ALWAYS(1, "常显"),

        /** 整点 */
        EVERY_HOUR(2, "整点"),

        /** 半点 */
        HALF_HOUR(3, "半点");

        companion object {
            fun fromValue(value: Int): UiTimeShowMode {
                return entries.firstOrNull { it.value == value } ?: ALWAYS
            }
        }
    }

    enum class IptvHybridMode(val value: Int, val label: String) {
        /** 禁用 */
        DISABLE(0, "关闭"),

        /** 直播源优先 */
        IPTV_FIRST(1, "直播源优先"),

        /** 网页源优先 */
        HYBRID_FIRST(2, "网页源优先");

        companion object {
            fun fromValue(value: Int): IptvHybridMode {
                return entries.firstOrNull { it.value == value } ?: DISABLE
            }
        }
    }

    /**
     * 内置订阅的兼容模式（对应上游 `?relay=` 参数）。
     */
    enum class SubscriptionCompatMode(val value: Int, val label: String, val query: String) {
        /** 标准：裸标识地址，302 之后才是清单。本 App 与 IJK 内核都能直接播 */
        STANDARD(0, "标准", ""),

        /** 兼容：清单直出，地址带 `.m3u8` 后缀，分片仍直连。导给第三方播放器用 */
        RELAY(1, "兼容（地址带 .m3u8）", "?relay=1"),

        /** 全代理：连分片也经服务端转发，兼容不跟随跳转、只认同源清单的老播放器 */
        RELAY_FULL(2, "全代理（兼容老盒子）", "?relay=2");

        companion object {
            fun fromValue(value: Int): SubscriptionCompatMode {
                return entries.firstOrNull { it.value == value } ?: STANDARD
            }
        }
    }

    /** 网页内核 */
    enum class WebviewCore(val value: Int, val label: String) {
        /** 系统自带 WebView */
        SYSTEM(0, "Android"),

        /** 腾讯 X5（TBS） */
        X5(1, "TBS X5");

        companion object {
            fun fromValue(value: Int): WebviewCore =
                entries.firstOrNull { it.value == value } ?: SYSTEM
        }
    }

    /**
     * 网页源默认清晰度。label 与央视网播放器菜单文字一致，
     * scriptValue 是拼进 URL 的 resolution 参数值，auto 表示交给站点自己决定。
     */
    enum class WebviewResolution(val value: Int, val label: String, val scriptValue: String) {
        SUPER(0, "超清", "超清"),
        HIGH(1, "高清", "高清"),
        STANDARD(2, "标清", "标清"),
        SMOOTH(3, "流畅", "流畅"),
        AUTO(4, "自动", "auto");

        companion object {
            fun fromValue(value: Int): WebviewResolution =
                entries.firstOrNull { it.value == value } ?: SUPER
        }
    }

    /** 网页加载风格 */
    enum class WebviewLoadingStyle(val value: Int, val label: String) {
        /** 显示网页本身（加载过程中能看到页面骨架） */
        DEFAULT(0, "默认网页"),

        /** 只显示百分比 */
        PERCENT(1, "只显示百分比"),

        /** 只显示黑屏 */
        BLACK(2, "只显示黑屏");

        companion object {
            fun fromValue(value: Int): WebviewLoadingStyle =
                entries.firstOrNull { it.value == value } ?: DEFAULT
        }
    }

    /** 网页 UA 预设 */
    enum class WebviewUaPreset(val value: Int, val label: String) {
        /** 系统默认 */
        SYSTEM(0, "系统默认"),

        /** Windows 桌面 Chrome/Edge */
        WINDOWS(1, "Windows"),

        /** macOS Safari */
        MACOS(2, "macOS"),

        /** iPad Safari */
        IPAD(3, "iPad");

        val userAgent: String?
            get() = when (this) {
                SYSTEM -> null
                // 嵌套类里不依赖外层 object 的隐式接收者，显式带上 Configs 前缀
                WINDOWS -> Configs.WEBVIEW_UA_WINDOWS
                MACOS -> Configs.WEBVIEW_UA_MACOS
                IPAD -> Configs.WEBVIEW_UA_IPAD
            }

        companion object {
            fun fromValue(value: Int): WebviewUaPreset =
                entries.firstOrNull { it.value == value } ?: SYSTEM
        }
    }

    /** 网页图层加速 */
    enum class WebviewLayerAcceleration(val value: Int, val label: String) {
        /** 跟随系统默认（不开额外开关） */
        OFF(0, "关"),

        /** 强制硬件加速 */
        HARDWARE(1, "硬件"),

        /** 强制软件渲染 */
        SOFTWARE(2, "软件");

        companion object {
            fun fromValue(value: Int): WebviewLayerAcceleration =
                entries.firstOrNull { it.value == value } ?: OFF
        }
    }

    /** 网页缩放可选值，0 = 自适应 */
    val webviewScaleOptions = listOf(0, 100, 75, 50)

    /** 频道信息条显示时长可选值（秒） */
    val tempChannelScreenShowSecOptions = listOf(2, 3, 5)

    enum class VideoPlayerCore(val value: Int, val label: String) {        /** Media3 */
        MEDIA3(0, "Media3"),

        /** IJK */
        IJK(1, "IjkPlayer");

        companion object {
            fun fromValue(value: Int): VideoPlayerCore {
                return entries.firstOrNull { it.value == value } ?: MEDIA3
            }
        }
    }

    enum class VideoPlayerRenderMode(val value: Int, val label: String) {
        /** SurfaceView */
        SURFACE_VIEW(0, "SurfaceView"),

        /** TextureView */
        TEXTURE_VIEW(1, "TextureView");

        companion object {
            fun fromValue(value: Int): VideoPlayerRenderMode {
                return entries.firstOrNull { it.value == value } ?: SURFACE_VIEW
            }
        }
    }

    fun toPartial(): Partial {
        return Partial(
            appBootLaunch = appBootLaunch,
            appBootLaunchDelaySec = appBootLaunchDelaySec,
            appPipEnable = appPipEnable,
            appLastLatestVersion = appLastLatestVersion,
            appAgreementAgreed = appAgreementAgreed,
            appStartupScreen = appStartupScreen,
            nodeProxyUrl = nodeProxyUrl,
            debugDeveloperMode = debugDeveloperMode,
            debugShowFps = debugShowFps,
            debugShowVideoPlayerMetadata = debugShowVideoPlayerMetadata,
            debugShowLayoutGrids = debugShowLayoutGrids,
            iptvSourceCacheTime = iptvSourceCacheTime,
            iptvSourceCurrent = iptvSourceCurrent,
            iptvSourceList = iptvSourceList,
            iptvChannelGroupHiddenList = iptvChannelGroupHiddenList,
            iptvChannelHiddenList = iptvChannelHiddenList,
            iptvHybridMode = iptvHybridMode,
            iptvSimilarChannelMerge = iptvSimilarChannelMerge,
            iptvAggregateMode = iptvAggregateMode,
            iptvAggregateSourceNames = iptvAggregateSourceNames,
            iptvAggregateChannels = iptvAggregateChannels,
            iptvChannelLogoProvider = iptvChannelLogoProvider,
            iptvChannelLogoOverride = iptvChannelLogoOverride,
            iptvChannelFavoriteEnable = iptvChannelFavoriteEnable,
            iptvChannelFavoriteListVisible = iptvChannelFavoriteListVisible,
            iptvChannelFavoriteList = iptvChannelFavoriteList,
            iptvChannelLastPlay = iptvChannelLastPlay,
            iptvChannelLinePlayableHostList = iptvChannelLinePlayableHostList,
            iptvChannelLinePlayableUrlList = iptvChannelLinePlayableUrlList,
            iptvChannelChangeFlip = iptvChannelChangeFlip,
            iptvLineAutoQuality = iptvLineAutoQuality,
            iptvLinePreviewPromote = iptvLinePreviewPromote,
            iptvLowResFallback = iptvLowResFallback,
            iptvSwitchChannelWhenAllLinesFail = iptvSwitchChannelWhenAllLinesFail,
            lineSortPolicy = lineSortPolicy.value,
            iptvChannelNoSelectEnable = iptvChannelNoSelectEnable,
            iptvChannelChangeListLoop = iptvChannelChangeListLoop,
            subscriptionCompatMode = subscriptionCompatMode,
            vodSourceCurrent = vodSourceCurrent,
            vodSourceList = vodSourceList,
            vodPlayHistory = vodPlayHistory,
            vodFollowList = vodFollowList,
            epgEnable = epgEnable,
            epgSourceCurrent = epgSourceCurrent,
            epgSourceList = epgSourceList,
            epgRefreshTimeThreshold = epgRefreshTimeThreshold,
            epgSourceFollowIptv = epgSourceFollowIptv,
            epgChannelReserveList = epgChannelReserveList,
            uiShowEpgProgrammeProgress = uiShowEpgProgrammeProgress,
            uiShowEpgProgrammePermanentProgress = uiShowEpgProgrammePermanentProgress,
            uiShowChannelLogo = uiShowChannelLogo,
            uiShowChannelPreview = uiShowChannelPreview,
            uiUseClassicPanelScreen = uiUseClassicPanelScreen,
            uiDensityScaleRatio = uiDensityScaleRatio,
            uiFontScaleRatio = uiFontScaleRatio,
            uiTimeShowMode = uiTimeShowMode,
            uiFocusOptimize = uiFocusOptimize,
            uiStartupPrefetchVod = uiStartupPrefetchVod,
            uiScreenAutoCloseDelay = uiScreenAutoCloseDelay,
            uiTempChannelScreenShowSec = uiTempChannelScreenShowSec,
            updateAuto = updateAuto,
            updateForceRemind = updateForceRemind,
            updateReleaseBaseUrl = updateReleaseBaseUrl,
            updateDownloadMirror = updateDownloadMirror,
            appRepoUrl = appRepoUrl,
            githubProxy = githubProxy,
            videoPlayerCore = videoPlayerCore,
            videoPlayerRenderMode = videoPlayerRenderMode,
            videoPlayerUserAgent = videoPlayerUserAgent,
            videoPlayerHeaders = videoPlayerHeaders,
            mediaStreamRules = mediaStreamRules,
            videoPlayerLoadTimeout = videoPlayerLoadTimeout,
            videoPlayerStuckReconnectSec = videoPlayerStuckReconnectSec,
            videoPlayerBlackScreenOnSwitch = videoPlayerBlackScreenOnSwitch,
            videoPlayerAudioLoudnessEqualization = videoPlayerAudioLoudnessEqualization,
            webviewCore = webviewCore,
            webviewReplaceSystem = webviewReplaceSystem,
            webviewLoadTimeoutSec = webviewLoadTimeoutSec,
            webviewCoreUrls = webviewCoreUrls,
            webviewLoadingStyle = webviewLoadingStyle,
            webviewResolution = webviewResolution,
            webviewScale = webviewScale,
            webviewUserAgentPreset = webviewUserAgentPreset,
            webviewLoadImage = webviewLoadImage,
            webviewLayerAcceleration = webviewLayerAcceleration,
            videoPlayerDisplayMode = videoPlayerDisplayMode,
            videoPlayerForceAudioSoftDecode = videoPlayerForceAudioSoftDecode,
            videoPlayerStopPreviousMediaItem = videoPlayerStopPreviousMediaItem,
            videoPlayerSkipMultipleFramesOnSameVSync = videoPlayerSkipMultipleFramesOnSameVSync,
            themeAppCurrent = themeAppCurrent,
            cloudSyncAutoPull = cloudSyncAutoPull,
            cloudSyncProvider = cloudSyncProvider,
            cloudSyncGithubGistId = cloudSyncGithubGistId,
            cloudSyncGithubGistToken = cloudSyncGithubGistToken,
            cloudSyncGiteeGistId = cloudSyncGiteeGistId,
            cloudSyncGiteeGistToken = cloudSyncGiteeGistToken,
            cloudSyncNetworkUrl = cloudSyncNetworkUrl,
            cloudSyncLocalFilePath = cloudSyncLocalFilePath,
            cloudSyncWebDavUrl = cloudSyncWebDavUrl,
            cloudSyncWebDavUsername = cloudSyncWebDavUsername,
            cloudSyncWebDavPassword = cloudSyncWebDavPassword,
            feiyangAllInOneFilePath = feiyangAllInOneFilePath,
        )
    }

    fun fromPartial(configs: Partial) {
        configs.appBootLaunch?.let { appBootLaunch = it }
        configs.appBootLaunchDelaySec?.let { appBootLaunchDelaySec = it }
        configs.appPipEnable?.let { appPipEnable = it }
        configs.appLastLatestVersion?.let { appLastLatestVersion = it }
        configs.appAgreementAgreed?.let { appAgreementAgreed = it }
        configs.appStartupScreen?.let { appStartupScreen = it }
        configs.nodeProxyUrl?.let { nodeProxyUrl = it }
        configs.debugDeveloperMode?.let { debugDeveloperMode = it }
        configs.debugShowFps?.let { debugShowFps = it }
        configs.debugShowVideoPlayerMetadata?.let { debugShowVideoPlayerMetadata = it }
        configs.debugShowLayoutGrids?.let { debugShowLayoutGrids = it }
        configs.iptvSourceCacheTime?.let { iptvSourceCacheTime = it }
        configs.iptvSourceCurrent?.let { iptvSourceCurrent = it }
        configs.iptvSourceList?.let { iptvSourceList = it }
        configs.iptvChannelGroupHiddenList?.let { iptvChannelGroupHiddenList = it }
        configs.iptvChannelHiddenList?.let { iptvChannelHiddenList = it }
        configs.iptvHybridMode?.let { iptvHybridMode = it }
        configs.iptvSimilarChannelMerge?.let { iptvSimilarChannelMerge = it }
        configs.iptvAggregateMode?.let { iptvAggregateMode = it }
        configs.iptvAggregateSourceNames?.let { iptvAggregateSourceNames = it }
        configs.iptvAggregateChannels?.let { iptvAggregateChannels = it }
        configs.iptvChannelLogoProvider?.let { iptvChannelLogoProvider = it }
        configs.iptvChannelLogoOverride?.let { iptvChannelLogoOverride = it }
        configs.iptvChannelFavoriteEnable?.let { iptvChannelFavoriteEnable = it }
        configs.iptvChannelFavoriteListVisible?.let { iptvChannelFavoriteListVisible = it }
        configs.iptvChannelFavoriteList?.let { iptvChannelFavoriteList = it }
        configs.iptvChannelLastPlay?.let { iptvChannelLastPlay = it }
        configs.iptvChannelLinePlayableHostList?.let { iptvChannelLinePlayableHostList = it }
        configs.iptvChannelLinePlayableUrlList?.let { iptvChannelLinePlayableUrlList = it }
        configs.iptvChannelChangeFlip?.let { iptvChannelChangeFlip = it }
        configs.iptvLineAutoQuality?.let { iptvLineAutoQuality = it }
        configs.iptvLinePreviewPromote?.let { iptvLinePreviewPromote = it }
        configs.iptvLowResFallback?.let { iptvLowResFallback = it }
        configs.iptvSwitchChannelWhenAllLinesFail?.let { iptvSwitchChannelWhenAllLinesFail = it }
        configs.lineSortPolicy?.let { lineSortPolicy = LineSortPolicy.fromValue(it) }
        configs.iptvChannelNoSelectEnable?.let { iptvChannelNoSelectEnable = it }
        configs.iptvChannelChangeListLoop?.let { iptvChannelChangeListLoop = it }
        configs.subscriptionCompatMode?.let { subscriptionCompatMode = it }
        configs.vodSourceCurrent?.let { vodSourceCurrent = it }
        configs.vodSourceList?.let { vodSourceList = it }
        configs.vodPlayHistory?.let { vodPlayHistory = it }
        configs.vodFollowList?.let { vodFollowList = it }
        configs.epgEnable?.let { epgEnable = it }
        configs.epgSourceCurrent?.let { epgSourceCurrent = it }
        configs.epgSourceList?.let { epgSourceList = it }
        configs.epgRefreshTimeThreshold?.let { epgRefreshTimeThreshold = it }
        configs.epgSourceFollowIptv?.let { epgSourceFollowIptv = it }

        // 源列表可能来自云端恢复 / 手机管理台推送：重新对齐内置源并按需启停聚合服务
        if (configs.iptvSourceList != null || configs.iptvSourceCurrent != null) {
            runCatching { top.yogiczy.mytv.tv.NodeIntegration.onSourcesChanged() }
        }
        configs.epgChannelReserveList?.let { epgChannelReserveList = it }
        configs.uiShowEpgProgrammeProgress?.let { uiShowEpgProgrammeProgress = it }
        configs.uiShowEpgProgrammePermanentProgress?.let {
            uiShowEpgProgrammePermanentProgress = it
        }
        configs.uiShowChannelLogo?.let { uiShowChannelLogo = it }
        configs.uiShowChannelPreview?.let { uiShowChannelPreview = it }
        configs.uiUseClassicPanelScreen?.let { uiUseClassicPanelScreen = it }
        configs.uiDensityScaleRatio?.let { uiDensityScaleRatio = it }
        configs.uiFontScaleRatio?.let { uiFontScaleRatio = it }
        configs.uiTimeShowMode?.let { uiTimeShowMode = it }
        configs.uiFocusOptimize?.let { uiFocusOptimize = it }
        configs.uiStartupPrefetchVod?.let { uiStartupPrefetchVod = it }
        configs.uiScreenAutoCloseDelay?.let { uiScreenAutoCloseDelay = it }
        configs.uiTempChannelScreenShowSec?.let { uiTempChannelScreenShowSec = it }
        configs.updateAuto?.let { updateAuto = it }
        configs.updateForceRemind?.let { updateForceRemind = it }
        configs.updateReleaseBaseUrl?.let { updateReleaseBaseUrl = it }
        configs.updateDownloadMirror?.let { updateDownloadMirror = it }
        configs.appRepoUrl?.let { appRepoUrl = it }
        configs.githubProxy?.let { githubProxy = it }
        configs.videoPlayerCore?.let { videoPlayerCore = it }
        configs.videoPlayerRenderMode?.let { videoPlayerRenderMode = it }
        configs.videoPlayerUserAgent?.let { videoPlayerUserAgent = it }
        configs.videoPlayerHeaders?.let { videoPlayerHeaders = it }
        configs.mediaStreamRules?.let { mediaStreamRules = it }
        configs.videoPlayerLoadTimeout?.let { videoPlayerLoadTimeout = it }
        configs.videoPlayerStuckReconnectSec?.let { videoPlayerStuckReconnectSec = it }
        configs.videoPlayerBlackScreenOnSwitch?.let { videoPlayerBlackScreenOnSwitch = it }
        configs.videoPlayerAudioLoudnessEqualization?.let { videoPlayerAudioLoudnessEqualization = it }
        configs.webviewCore?.let { webviewCore = it }
        configs.webviewReplaceSystem?.let { webviewReplaceSystem = it }
        configs.webviewLoadTimeoutSec?.let { webviewLoadTimeoutSec = it }
        configs.webviewCoreUrls?.let { webviewCoreUrls = it }
        configs.webviewLoadingStyle?.let { webviewLoadingStyle = it }
        configs.webviewResolution?.let { webviewResolution = it }
        configs.webviewScale?.let { webviewScale = it }
        configs.webviewUserAgentPreset?.let { webviewUserAgentPreset = it }
        configs.webviewLoadImage?.let { webviewLoadImage = it }
        configs.webviewLayerAcceleration?.let { webviewLayerAcceleration = it }
        configs.videoPlayerDisplayMode?.let { videoPlayerDisplayMode = it }
        configs.videoPlayerForceAudioSoftDecode?.let { videoPlayerForceAudioSoftDecode = it }
        configs.videoPlayerStopPreviousMediaItem?.let { videoPlayerStopPreviousMediaItem = it }
        configs.themeAppCurrent?.let { themeAppCurrent = it }
        configs.cloudSyncAutoPull?.let { cloudSyncAutoPull = it }
        configs.cloudSyncProvider?.let { cloudSyncProvider = it }
        configs.cloudSyncGithubGistId?.let { cloudSyncGithubGistId = it }
        configs.cloudSyncGithubGistToken?.let { cloudSyncGithubGistToken = it }
        configs.cloudSyncGiteeGistId?.let { cloudSyncGiteeGistId = it }
        configs.cloudSyncGiteeGistToken?.let { cloudSyncGiteeGistToken = it }
        configs.cloudSyncNetworkUrl?.let { cloudSyncNetworkUrl = it }
        configs.cloudSyncLocalFilePath?.let { cloudSyncLocalFilePath = it }
        configs.cloudSyncWebDavUrl?.let { cloudSyncWebDavUrl = it }
        configs.cloudSyncWebDavUsername?.let { cloudSyncWebDavUsername = it }
        configs.cloudSyncWebDavPassword?.let { cloudSyncWebDavPassword = it }
        configs.feiyangAllInOneFilePath?.let { feiyangAllInOneFilePath = it }
    }

    @Serializable
    data class Partial(
        val appBootLaunch: Boolean? = null,
        val appBootLaunchDelaySec: Int? = null,
        val appPipEnable: Boolean? = null,
        val appLastLatestVersion: String? = null,
        val appAgreementAgreed: Boolean? = null,
        val appStartupScreen: String? = null,
        val nodeProxyUrl: String? = null,
        val debugDeveloperMode: Boolean? = null,
        val debugShowFps: Boolean? = null,
        val debugShowVideoPlayerMetadata: Boolean? = null,
        val debugShowLayoutGrids: Boolean? = null,
        val iptvSourceCacheTime: Long? = null,
        val iptvSourceCurrent: IptvSource? = null,
        val iptvSourceList: IptvSourceList? = null,
        val iptvChannelGroupHiddenList: Set<String>? = null,
        val iptvChannelHiddenList: Set<String>? = null,
        val iptvHybridMode: IptvHybridMode? = null,
        val iptvSimilarChannelMerge: Boolean? = null,
        val iptvAggregateMode: Boolean? = null,
        val iptvAggregateSourceNames: Set<String>? = null,
        val iptvAggregateChannels: Set<String>? = null,
        val iptvChannelLogoProvider: String? = null,
        val iptvChannelLogoOverride: Boolean? = null,
        val iptvChannelFavoriteEnable: Boolean? = null,
        val iptvChannelFavoriteListVisible: Boolean? = null,
        val iptvChannelFavoriteList: ChannelFavoriteList? = null,
        val iptvChannelLastPlay: Channel? = null,
        val iptvChannelLinePlayableHostList: Set<String>? = null,
        val iptvChannelLinePlayableUrlList: Set<String>? = null,
        val iptvChannelChangeFlip: Boolean? = null,
        val iptvLineAutoQuality: Boolean? = null,
        val iptvLinePreviewPromote: Boolean? = null,
        val iptvLowResFallback: Boolean? = null,
        val iptvSwitchChannelWhenAllLinesFail: Boolean? = null,
        val lineSortPolicy: Int? = null,
        val iptvChannelNoSelectEnable: Boolean? = null,
        val iptvChannelChangeListLoop: Boolean? = null,
        val subscriptionCompatMode: SubscriptionCompatMode? = null,
        val vodSourceCurrent: VodSource? = null,
        val vodSourceList: VodSourceList? = null,
        val vodPlayHistory: VodPlayHistoryList? = null,
        val vodFollowList: VodFollowList? = null,
        val epgEnable: Boolean? = null,
        val epgSourceCurrent: EpgSource? = null,
        val epgSourceList: EpgSourceList? = null,
        val epgRefreshTimeThreshold: Int? = null,
        val epgSourceFollowIptv: Boolean? = null,
        val epgChannelReserveList: EpgProgrammeReserveList? = null,
        val uiShowEpgProgrammeProgress: Boolean? = null,
        val uiShowEpgProgrammePermanentProgress: Boolean? = null,
        val uiShowChannelLogo: Boolean? = null,
        val uiShowChannelPreview: Boolean? = null,
        val uiUseClassicPanelScreen: Boolean? = null,
        val uiDensityScaleRatio: Float? = null,
        val uiFontScaleRatio: Float? = null,
        val uiTimeShowMode: UiTimeShowMode? = null,
        val uiFocusOptimize: Boolean? = null,
        val uiStartupPrefetchVod: Boolean? = null,
        val uiScreenAutoCloseDelay: Long? = null,
        val uiTempChannelScreenShowSec: Int? = null,
        val updateAuto: Boolean? = null,
        val updateForceRemind: Boolean? = null,
        val updateReleaseBaseUrl: String? = null,
        val updateDownloadMirror: Boolean? = null,
        val appRepoUrl: String? = null,
        val githubProxy: String? = null,
        val videoPlayerCore: VideoPlayerCore? = null,
        val videoPlayerRenderMode: VideoPlayerRenderMode? = null,
        val videoPlayerUserAgent: String? = null,
        val videoPlayerHeaders: String? = null,
        val mediaStreamRules: String? = null,
        val videoPlayerLoadTimeout: Long? = null,
        val videoPlayerStuckReconnectSec: Int? = null,
        val videoPlayerBlackScreenOnSwitch: Boolean? = null,
        val videoPlayerAudioLoudnessEqualization: Boolean? = null,
        val webviewCore: WebviewCore? = null,
        val webviewReplaceSystem: Boolean? = null,
        val webviewLoadTimeoutSec: Int? = null,
        val webviewCoreUrls: String? = null,
        val webviewLoadingStyle: WebviewLoadingStyle? = null,
        val webviewResolution: WebviewResolution? = null,
        val webviewScale: Int? = null,
        val webviewUserAgentPreset: WebviewUaPreset? = null,
        val webviewLoadImage: Boolean? = null,
        val webviewLayerAcceleration: WebviewLayerAcceleration? = null,
        val videoPlayerDisplayMode: VideoPlayerDisplayMode? = null,
        val videoPlayerForceAudioSoftDecode: Boolean? = null,
        val videoPlayerStopPreviousMediaItem: Boolean? = null,
        val videoPlayerSkipMultipleFramesOnSameVSync: Boolean? = null,
        val themeAppCurrent: AppThemeDef? = null,
        val cloudSyncAutoPull: Boolean? = null,
        val cloudSyncProvider: CloudSyncProvider? = null,
        val cloudSyncGithubGistId: String? = null,
        val cloudSyncGithubGistToken: String? = null,
        val cloudSyncGiteeGistId: String? = null,
        val cloudSyncGiteeGistToken: String? = null,
        val cloudSyncNetworkUrl: String? = null,
        val cloudSyncLocalFilePath: String? = null,
        val cloudSyncWebDavUrl: String? = null,
        val cloudSyncWebDavUsername: String? = null,
        val cloudSyncWebDavPassword: String? = null,
        val feiyangAllInOneFilePath: String? = null,
    ) {
        fun desensitized() = copy(
            cloudSyncAutoPull = null,
            cloudSyncProvider = null,
            cloudSyncGithubGistId = null,
            cloudSyncGithubGistToken = null,
            cloudSyncGiteeGistId = null,
            cloudSyncGiteeGistToken = null,
            cloudSyncNetworkUrl = null,
            cloudSyncLocalFilePath = null,
            cloudSyncWebDavUrl = null,
            cloudSyncWebDavUsername = null,
            cloudSyncWebDavPassword = null,
            iptvChannelLastPlay = null,
            iptvChannelLinePlayableHostList = null,
            iptvChannelLinePlayableUrlList = null,
        )
    }
}
private const val DEFAULT_HOME_SECTION_ORDER =
    "nav,recent,carousel,follow,site,animeHot,animeRank,tv,movie"
private val HOME_ROW_IDS = listOf("follow", "site", "animeHot", "animeRank", "tv", "movie")
private val HOME_SECTION_IDS = listOf("nav", "recent", "carousel") + HOME_ROW_IDS

/** 去重、补全并过滤未知模块，保证顺序配置始终可用 */
internal fun normalizeHomeSectionOrder(raw: String): String {
    val ordered = raw.split(",")
        .map { it.trim() }
        .flatMap { if (it == "rows") HOME_ROW_IDS else listOf(it) }
        .filter { it in HOME_SECTION_IDS }
        .distinct()
        .toMutableList()
    HOME_SECTION_IDS.forEach { if (it !in ordered) ordered.add(it) }
    return ordered.joinToString(",")
}

internal fun normalizeHomeSectionHidden(raw: String): String =
    raw.split(",")
        .map { it.trim() }
        .filter { it in HOME_SECTION_IDS }
        .distinct()
        .joinToString(",")

private val STARTUP_SCREENS = setOf(Screens.Home.name, Screens.Live.name, "TV", "MOVIE", "ANIME")
private val EPG_TIMEZONE_WARNING_MODES = setOf("OFF", "ALWAYS", "DEBUG")
