package top.yogiczy.mytv.mobile.data

import top.yogiczy.mytv.core.data.utils.SP

/**
 * 手机版本地配置：只放 MVP 用得到的几项，避免把 TV 侧庞大的 Configs 搬过来。
 */
object MobileConfigs {
    private const val KEY_SOURCE_URL = "MOBILE_IPTV_SOURCE_URL"
    private const val KEY_FAVORITES = "MOBILE_FAVORITES"
    private const val KEY_LAST_CHANNEL = "MOBILE_LAST_CHANNEL"
    private const val KEY_LAST_LINE = "MOBILE_LAST_LINE"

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
