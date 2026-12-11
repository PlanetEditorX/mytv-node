package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.media.audiofx.LoudnessEnhancer
import top.yogiczy.mytv.core.data.utils.Logger

/**
 * 音量均衡（响度归一）。
 *
 * 问题：各个台的响度差得离谱 —— 有的台广告比自己节目响一倍，切过去得赶紧按音量；
 * 有的老源声音又小到听不清。靠人耳调音量治不了，得在音频链路上拉平。
 *
 * 做法：给播放器的音频会话挂一个系统自带的 [LoudnessEnhancer]。
 * 它不是简单加增益，内部是带限幅的响度增强：轻的信号往上抬，已经够响的不再推，
 * 所以各台切来切去音量能保持在一条线上，也不会把响的台推成破音。
 *
 * 两套内核都有音频会话：Media3 是 `ExoPlayer.getAudioSessionId()`，
 * IJK 是 `IjkMediaPlayer.getAudioSessionId()`。IJK 的会话要等音频轨真正起来才有值
 * （prepare 之前是 0），所以调用方放在 500ms 的轮询里同步，会话变了就重建效果器。
 *
 * 电视盒子上这类音效不一定齐全（有的 ROM 砍了 libeffects），挂不上就静默降级，
 * 绝不能因为一个音效把播放搞挂。
 */
object AudioLoudnessEqualizer {

    private val log = Logger.create("AudioLoudness")

    /** 目标增益，单位毫贝：400mB ≈ +4dB。再高容易把底噪一起抬起来 */
    private const val TARGET_GAIN_MB = 400

    private var enhancer: LoudnessEnhancer? = null
    private var attachedSessionId: Int? = null

    /**
     * 按开关状态同步效果器，可反复调用（幂等）。
     *
     * @param sessionId 播放器音频会话；<= 0 表示还没有会话，什么都不做
     * @param enabled 「音量均衡」开关
     */
    fun sync(sessionId: Int, enabled: Boolean) {
        if (!enabled) {
            release()
            return
        }

        // 会话还没建出来（IJK 在 prepare 完成前就是这样），等下一轮
        if (sessionId <= 0) return
        if (enhancer != null && attachedSessionId == sessionId) return

        release()
        runCatching {
            LoudnessEnhancer(sessionId).apply {
                setTargetGain(TARGET_GAIN_MB)
                setEnabled(true)
            }
        }.onSuccess {
            enhancer = it
            attachedSessionId = sessionId
            log.d("音量均衡已挂上，session=$sessionId")
        }.onFailure {
            log.w("这台设备挂不上音量均衡，按不处理继续播放，session=$sessionId", it)
        }
    }

    /** 释放效果器。换台、退出播放页、关掉开关都要走这里 */
    fun release() {
        val old = enhancer ?: return

        runCatching { old.setEnabled(false) }
        runCatching { old.release() }
        enhancer = null
        attachedSessionId = null
        log.d("音量均衡已释放")
    }
}
