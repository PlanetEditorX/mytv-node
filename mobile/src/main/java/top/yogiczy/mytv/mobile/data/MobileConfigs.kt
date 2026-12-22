package top.yogiczy.mytv.mobile.data

import top.yogiczy.mytv.core.data.utils.LineSortPolicy
import top.yogiczy.mytv.core.data.utils.SP

/**
 * 手机版本地配置：只放 MVP 用得到的几项，避免把 TV 侧庞大的 Configs 搬过来。
 */
object MobileConfigs {
    private const val KEY_SOURCE_URL = "MOBILE_IPTV_SOURCE_URL"
    private const val KEY_FAVORITES = "MOBILE_FAVORITES"
    private const val KEY_LAST_CHANNEL = "MOBILE_LAST_CHANNEL"
    private const val KEY_LAST_LINE = "MOBILE_LAST_LINE"
    private const val KEY_LINE_SORT_POLICY = "MOBILE_LINE_SORT_POLICY"
    private const val KEY_PLAYER_HEADERS = "MOBILE_PLAYER_HEADERS"

    /**
     * 播放请求头（与 TV 版「播放器 Headers」同格式：每行 `Key: Value`，空行忽略）。
     *
     * 不少采集源/回源站只认浏览器 UA 或需要 Referer，缺了就 403；
     * 默认留空表示不干预（沿用播放内核默认 UA），需要时再填。
     */
    var videoPlayerHeaders: String
        get() = SP.getString(KEY_PLAYER_HEADERS, "")
        set(value) = SP.putString(KEY_PLAYER_HEADERS, value.trim())

    /** 把 [videoPlayerHeaders] 解析成请求头表 */
    fun playerHeaderMap(): Map<String, String> =
        videoPlayerHeaders.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.contains(':') }
            .map { line ->
                val idx = line.indexOf(':')
                line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }
            .filter { it.first.isNotEmpty() }
            .toMap()

    /**
     * 线路排序策略（与 TV 版同口径，默认画质优先）。
     *
     * 画质优先：清晰度高在前，同档低延迟在前（网页线路手机版不可播，直接排除）；
     * 延迟优先：不看画质，按延迟从低到高。
     */
    var lineSortPolicy: LineSortPolicy
        get() = LineSortPolicy.fromValue(
            SP.getInt(KEY_LINE_SORT_POLICY, LineSortPolicy.QUALITY.value)
        )
        set(value) = SP.putInt(KEY_LINE_SORT_POLICY, value.value)

    /** 用户自填的直播源 M3U 地址；空串表示用内嵌聚合服务 */
    var sourceUrl: String
        get() = SP.getString(KEY_SOURCE_URL, "")
        set(value) = SP.putString(KEY_SOURCE_URL, value.trim())

    /** 收藏的频道（按 standardName 记，换源后仍能对上） */
    var favorites: Set<String>
        get() = SP.getStringSet(KEY_FAVORITES, emptySet())
        set(value) = SP.putStringSet(KEY_FAVORITES, value)

    var lastChannelKey: String
        get() = SP.getString(KEY_LAST_CHANNEL, "")
        set(value) = SP.putString(KEY_LAST_CHANNEL, value)

    var lastLineIdx: Int
        get() = SP.getInt(KEY_LAST_LINE, 0)
        set(value) = SP.putInt(KEY_LAST_LINE, value)

    fun isFavorite(channelKey: String): Boolean = channelKey in favorites

    /** 返回切换后的状态（true=已收藏） */
    fun toggleFavorite(channelKey: String): Boolean {
        val current = favorites
        val next = if (channelKey in current) current - channelKey else current + channelKey
        favorites = next
        return channelKey in next
    }

    fun clearFavorites() {
        favorites = emptySet()
    }
}
