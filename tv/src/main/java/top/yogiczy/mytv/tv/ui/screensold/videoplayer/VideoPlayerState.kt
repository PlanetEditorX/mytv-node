package top.yogiczy.mytv.tv.ui.screensold.videoplayer

import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.IjkVideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.Media3VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.utils.Configs

@Stable
class VideoPlayerState(
    val instance: VideoPlayer,
    private var defaultDisplayModeProvider: () -> VideoPlayerDisplayMode = { VideoPlayerDisplayMode.ORIGINAL },
) {
    /** 显示模式 */
    var displayMode by mutableStateOf(defaultDisplayModeProvider())

    /** 视频宽高比 */
    var aspectRatio by mutableFloatStateOf(16f / 9f)

    /** 错误 */
    var error by mutableStateOf<String?>(null)

    /** 正在缓冲 */
    var isBuffering by mutableStateOf(false)

    /** 正在播放 */
    var isPlaying by mutableStateOf(false)

    /**
     * 正在换台遮黑。
     *
     * SurfaceView 在下一帧渲染出来之前会一直显示上一台的最后一帧，
     * 换台频繁时看起来像「串台」。这个状态用来在期间盖一层黑。
     */
    var isSwitching by mutableStateOf(false)
        private set

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val unblackRunnable = Runnable { isSwitching = false }

    /** 总时长 */
    var duration by mutableLongStateOf(0L)

    /** 当前播放位置 */
    var currentPosition by mutableLongStateOf(0L)

    /** 当前下载速度（字节/秒），0 表示未知 */
    var downloadBps by mutableLongStateOf(0L)

    /** 已缓冲时长（毫秒） */
    var bufferedDurationMs by mutableLongStateOf(0L)

    /** 当前视频分辨率 */
    var videoWidth by mutableIntStateOf(0)
    var videoHeight by mutableIntStateOf(0)

    /** 当前音量 */
    private var _volume by mutableFloatStateOf(1f)
    var volume: Float
        get() = _volume
        set(value) {
            _volume = value
            instance.setVolume(value)
        }

    /** 元数据 */
    var metadata by mutableStateOf(VideoPlayer.Metadata())

    fun prepare(line: ChannelLine) {
        error = null
        metadata = VideoPlayer.Metadata()
        downloadBps = 0L
        bufferedDurationMs = 0L
        webViewPlaybackNotified = false

        // 先盖黑，等首帧到了再撤；兜底 1.5s，防止内核不报首帧导致一直黑着
        isSwitching = true
        mainHandler.removeCallbacks(unblackRunnable)
        mainHandler.postDelayed(unblackRunnable, 1500)

        instance.prepare(line)
    }

    private fun markFirstFrame() {
        mainHandler.removeCallbacks(unblackRunnable)
        isSwitching = false
    }

    /** 网页线路（WebView）已经上报过一次「真实在播」，避免每次轮询都重放 onReady */
    private var webViewPlaybackNotified = false

    /**
     * 网页线路把 <video> 的实际播放状态回传上来。
     *
     * WebView 线路不走 ExoPlayer，isPlaying/currentPosition 原本一直是 0，
     * 结果 AI 看不到「是否在播」，直播看门狗也永远跳过网页线路。
     * 这里用页面轮询上报的值补齐，并且只在首次确认在播时触发 onReady。
     */
    fun applyWebViewPlayback(playing: Boolean, positionMs: Long, durationMs: Long) {
        isPlaying = playing
        currentPosition = positionMs.coerceAtLeast(0L)
        if (durationMs > 0L) duration = durationMs
        if (playing) {
            isBuffering = false
            markFirstFrame()
            if (!webViewPlaybackNotified) {
                webViewPlaybackNotified = true
                onReadyListeners.toList().forEach { it() }
            }
        }
    }

    fun play() {
        instance.play()
    }

    fun pause() {
        instance.pause()
    }

    fun seekTo(position: Long) {
        instance.seekTo(position)
    }

    /** 当前播放倍速（设置面板直接读写，切换线路后由页面重新下发） */
    var playbackSpeed by mutableFloatStateOf(1f)
        private set

    fun setSpeed(speed: Float) {
        playbackSpeed = speed.coerceIn(0.25f, 4f)
        instance.setSpeed(playbackSpeed)
    }

    fun stop() {
        webViewPlaybackNotified = false
        isPlaying = false
        instance.stop()
    }

    fun selectVideoTrack(track: VideoPlayer.Metadata.Video?) {
        instance.selectVideoTrack(track)
    }

    fun selectAudioTrack(track: VideoPlayer.Metadata.Audio?) {
        instance.selectAudioTrack(track)
    }

    fun selectSubtitleTrack(track: VideoPlayer.Metadata.Subtitle?) {
        instance.selectSubtitleTrack(track)
    }

    fun setVideoSurfaceView(surfaceView: SurfaceView) {
        instance.setVideoSurfaceView(surfaceView)
    }

    fun setVideoTextureView(textureView: TextureView) {
        instance.setVideoTextureView(textureView)
    }

    private val onReadyListeners = mutableListOf<() -> Unit>()
    private val onErrorListeners = mutableListOf<() -> Unit>()
    private val onInterruptListeners = mutableListOf<() -> Unit>()
    private val onIsBufferingListeners = mutableListOf<(Boolean) -> Unit>()

    fun onReady(listener: () -> Unit) {
        onReadyListeners.add(listener)
    }

    fun onError(listener: () -> Unit) {
        onErrorListeners.add(listener)
    }

    fun onInterrupt(listener: () -> Unit) {
        onInterruptListeners.add(listener)
    }

    fun onIsBuffering(listener: (Boolean) -> Unit) {
        onIsBufferingListeners.add(listener)
    }

    fun initialize() {
        instance.initialize()
        instance.onResolution { width, height ->
            if (width > 0 && height > 0) {
                aspectRatio = width.toFloat() / height
                videoWidth = width
                videoHeight = height
            }
        }
        instance.onError { ex ->
            error = ex?.let { "${it.errorCodeName}(${it.errorCode})" }
                ?.apply { onErrorListeners.forEach { it.invoke() } }

        }
        instance.onReady {
            onReadyListeners.forEach { it.invoke() }
            error = null
            displayMode = defaultDisplayModeProvider()
        }
        instance.onBuffering {
            isBuffering = it
            if (it) error = null
            onIsBufferingListeners.forEach { cb -> cb(isBuffering) }
        }
        instance.onPrepared { }
        instance.onFirstFrame { markFirstFrame() }
        instance.onIsPlayingChanged { isPlaying = it }
        instance.onDurationChanged { duration = it }
        instance.onCurrentPositionChanged { currentPosition = it }
        instance.onNetworkStats { speed, buffered ->
            downloadBps = speed
            bufferedDurationMs = buffered
        }
        instance.onMetadata { metadata = it }
        instance.onInterrupt { onInterruptListeners.forEach { it.invoke() } }
    }

    fun release() {
        mainHandler.removeCallbacks(unblackRunnable)
        onReadyListeners.clear()
        onErrorListeners.clear()
        onInterruptListeners.clear()
        onIsBufferingListeners.clear()
        instance.release()
    }
}

@Composable
fun rememberVideoPlayerState(
    defaultDisplayModeProvider: () -> VideoPlayerDisplayMode = { VideoPlayerDisplayMode.ORIGINAL },
    /**
     * 固定内核（null = 跟随设置）。
     *
     * 点播固定 Media3：只有它会上报下载速率，遮罩里才能显示真实网速；
     * 直播仍按设置走（默认 IJK，兼容裸标识地址）。
     */
    forceCore: Configs.VideoPlayerCore? = null,
): VideoPlayerState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val videoPlayerCore = forceCore ?: settingsVM.videoPlayerCore
    val state = remember(videoPlayerCore) {
        val player = when (videoPlayerCore) {
            Configs.VideoPlayerCore.MEDIA3 -> Media3VideoPlayer(context, coroutineScope)
            Configs.VideoPlayerCore.IJK -> IjkVideoPlayer(context, coroutineScope)
        }

        VideoPlayerState(player, defaultDisplayModeProvider)
    }

    DisposableEffect(videoPlayerCore) {
        state.initialize()
        onDispose { state.release() }
    }

    DisposableEffect(lifecycleOwner, videoPlayerCore) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state.play()
            else if (event == Lifecycle.Event.ON_STOP) {
                // 画中画已移除：退到后台一律暂停
                state.pause()
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return state
}

enum class VideoPlayerDisplayMode(val value: Int, val label: String) {
    /** 原始 */
    ORIGINAL(0, "原始"),

    /** 填充 */
    FILL(1, "填充"),

    /** 裁剪 */
    CROP(2, "裁剪"),

    /** 4:3 */
    FOUR_THREE(3, "4:3"),

    /** 16:9 */
    SIXTEEN_NINE(4, "16:9"),

    /** 2.35:1 */
    WIDE(5, "2.35:1");

    companion object {
        fun fromValue(value: Int): VideoPlayerDisplayMode {
            return entries.firstOrNull { it.value == value } ?: ORIGINAL
        }
    }
}