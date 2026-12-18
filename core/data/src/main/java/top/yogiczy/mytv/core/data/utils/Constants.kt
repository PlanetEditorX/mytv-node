package top.yogiczy.mytv.core.data.utils

/**
 * 常量
 */
object Constants {
    /**
     * 应用 标题
     */
    const val APP_TITLE = "电视直播 · 内置聚合"

    /**
     * 应用 代码仓库
     *
     * 不再内置默认值：这个 fork 没有对外发布的仓库，写死任何一个地址都只会得到 404。
     * 实际取值见 `Configs.appRepoUrl`（可在 `/node` 页面填）；留空时关于页不显示该条目。
     */

    /**
     * 交流群 telegram
     */
    const val GROUP_TELEGRAM = "https://t.me/mytv_android" // 上游社群，保留致谢

    /**
     * 直播源缓存时间（毫秒）
     */
    const val IPTV_SOURCE_CACHE_TIME = 1000 * 60 * 60 * 24L // 24小时

    /**
     * 节目单刷新时间阈值（小时）
     */
    const val EPG_REFRESH_TIME_THRESHOLD = 2 // 不到2点不刷新

    /**
     * 频道图标提供
     *
     * {name} 频道名称
     *
     * {name|lowercase} 转成小写
     *
     * {name|uppercase} 转成大写
     *
     */
    const val CHANNEL_LOGO_PROVIDER =
        "https://cdn.jsdelivr.net/gh/fanmingming/live@main/tv/{name|uppercase}.png"

    /**
     * GitHub 加速代理前缀
     *
     * 原值 `https://ghp.ci/` 早已停服（实测 curl 返回 HTTP 000），留空改为直连。
     * 实际取值见 `Globals.githubProxy`（由 `Configs.githubProxy` 同步）；需要加速时可填，
     * 例如 `https://gh-proxy.com/`，结尾带不带斜杠都行。
     */

    /**
     * 更新源
     *
     * 原来硬编码指向 `yaoxieyoulei/mytv-android-update`，三条地址实测全 404。
     * 实际取值见 `Configs.updateReleaseBaseUrl`：留空 = 未配置，不发起任何请求。
     */

    /**
     * 网络请求重试次数
     */
    const val NETWORK_RETRY_COUNT = 10L

    /**
     * 网络请求重试间隔时间（毫秒）
     */
    const val NETWORK_RETRY_INTERVAL = 3000L

    /**
     * 播放器 userAgent
     */
    const val VIDEO_PLAYER_USER_AGENT = "okhttp"

    /**
     * 播放器加载超时
     */
    const val VIDEO_PLAYER_LOAD_TIMEOUT = 1000L * 15 // 15秒

    /** 画面卡住多久（秒）判定为播放卡死并重连，0 = 关闭 */
    const val VIDEO_PLAYER_STUCK_RECONNECT_SEC = 5

    /**
     * 日志历史最大保留条数
     */
    const val LOG_HISTORY_MAX_SIZE = 100

    /**
     * 界面 临时频道界面显示时间
     */
    const val UI_TEMP_CHANNEL_SCREEN_SHOW_DURATION = 2000L // 2秒

    /**
     * 界面 超时未操作自动关闭界面
     */
    const val UI_SCREEN_AUTO_CLOSE_DELAY = 1000L * 15 // 15秒

    /**
     * 界面 时间显示前后范围
     */
    const val UI_TIME_SCREEN_SHOW_DURATION = 1000L * 30 // 前后30秒
}