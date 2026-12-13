package top.yogiczy.mytv.tv.dlna

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong

/** 投屏控制命令（来自手机端 DLNA 控制器） */
sealed interface CastCommand {
    data object Play : CastCommand
    data object Pause : CastCommand
    data object Stop : CastCommand
    data class Seek(val positionMs: Long) : CastCommand
}

data class CastCommandEvent(val seq: Long, val command: CastCommand)

/**
 * 投屏会话状态：DLNA 渲染器写入，投屏页读取并驱动播放器。
 */
object DlnaCastState {

    /** 当前投屏播放地址；非 null 表示处于投屏全屏页 */
    val activeUrl = MutableStateFlow<String?>(null)

    /** 投屏标题（来自 DIDL-Lite 的 dc:title，可空） */
    val title = MutableStateFlow("")

    /** UPnP 传输状态：STOPPED / PLAYING / PAUSED / TRANSITIONING */
    val transport = MutableStateFlow("STOPPED")

    val volume = MutableStateFlow(1f)
    val mute = MutableStateFlow(false)

    val durationMs = MutableStateFlow(0L)
    val positionMs = MutableStateFlow(0L)

    private val seq = AtomicLong(0)
    val commands = MutableStateFlow(CastCommandEvent(0, CastCommand.Stop))

    fun setUri(url: String, titleText: String) {
        activeUrl.value = url
        title.value = titleText
        transport.value = "STOPPED"
        durationMs.value = 0
        positionMs.value = 0
    }

    fun play() = emit(CastCommand.Play)
    fun pause() = emit(CastCommand.Pause)
    fun stop() {
        transport.value = "STOPPED"
        emit(CastCommand.Stop)
    }

    fun seekTo(positionMs: Long) = emit(CastCommand.Seek(positionMs))

    fun setVolume(value: Float) {
        volume.value = value.coerceIn(0f, 1f)
    }

    fun setMute(value: Boolean) {
        mute.value = value
    }

    private fun emit(command: CastCommand) {
        commands.value = CastCommandEvent(seq.incrementAndGet(), command)
    }

    /** 退出投屏，回到直播 */
    fun close() {
        activeUrl.value = null
        title.value = ""
        transport.value = "STOPPED"
        durationMs.value = 0
        positionMs.value = 0
    }
}
