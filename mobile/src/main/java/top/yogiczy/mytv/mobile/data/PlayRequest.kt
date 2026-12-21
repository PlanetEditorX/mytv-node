package top.yogiczy.mytv.mobile.data

import top.yogiczy.mytv.core.data.entities.channel.Channel

/**
 * 播放请求：频道页点台后写这里，播放页读取。
 *
 * 单 Activity + Compose Navigation 下，用对象传参比把整个 Channel 序列化进路由简单得多。
 */
object PlayRequest {
    @Volatile
    var channel: Channel? = null

    @Volatile
    var lineIdx: Int = 0

    fun set(channel: Channel, lineIdx: Int = 0) {
        this.channel = channel
        this.lineIdx = lineIdx
    }

    fun clear() {
        channel = null
        lineIdx = 0
    }
}
