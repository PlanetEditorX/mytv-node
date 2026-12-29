package top.yogiczy.mytv.tv.ui.screensold.videoplayer

import android.graphics.SurfaceTexture
import android.view.Surface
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
    instance: VideoPlayer,
    private var defaultDisplayModeProvider: () -> VideoPlayerDisplayMode = { VideoPlayerDisplayMode.ORIGINAL },
    private val probePlayerFactory: (() -> VideoPlayer)? = null,
) {
    /** 当前前台使用的播放器。后台探针转正后会从原实例切换为探针实例。 */
    private var activeInstance: VideoPlayer = instance

    /** 对外暴露的当前前台播放器（转正后指向探针实例） */
    val instance: VideoPlayer get() = activeInstance

    private var surfaceView: SurfaceView? = null
    private var textureView: TextureView? = null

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
            activeInstance.setVolume(value)
        }

    /** 元数据 */
    var metadata by mutableStateOf(VideoPlayer.Metadata())

    // ------------------------------------------------------------------
    // 后台预播探针（静音副播放器）
    // ------------------------------------------------------------------

    private var probePlayer: VideoPlayer? = null
    private var probeSurfaceTexture: SurfaceTexture? = null
    private var probeSurface: Surface? = null

    var probeReady by mutableStateOf(false)
        private set
    var probeError by mutableStateOf(false)
        private set
    var probeInterrupted by mutableStateOf(false)
        private set
    var probeBuffering by mutableStateOf(true)
        private set
    var probePlaying by mutableStateOf(false)
        private set
    var probePosition by mutableLongStateOf(0L)
        private set
    var probeWidth by mutableIntStateOf(0)
        private set
    var probeHeight by mutableIntStateOf(0)
        private set

    private var probeMetadata = VideoPlayer.Metadata()
    private var probeDuration = 0L
    private var probeDownloadBps = 0L
    private var probeBufferedMs = 0L

    val isProbeActive: Boolean get() = probePlayer != null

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

        activeInstance.prepare(line)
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
        activeInstance.play()
    }

    fun pause() {
        activeInstance.pause()
    }

    fun seekTo(position: Long) {
        activeInstance.seekTo(position)
    }

    /** 当前播放倍速（设置面板直接读写，切换线路后由页面重新下发） */
    var playbackSpeed by mutableFloatStateOf(1f)
        private set

    fun setSpeed(speed: Float) {
        playbackSpeed = speed.coerceIn(0.25f, 4f)
        activeInstance.setSpeed(playbackSpeed)
    }

    fun stop() {
        webViewPlaybackNotified = false
        isPlaying = false
        activeInstance.stop()
    }

    fun selectVideoTrack(track: VideoPlayer.Metadata.Video?) {
        activeInstance.selectVideoTrack(track)
    }

    fun selectAudioTrack(track: VideoPlayer.Metadata.Audio?) {
        activeInstance.selectAudioTrack(track)
    }

    fun selectSubtitleTrack(track: VideoPlayer.Metadata.Subtitle?) {
        activeInstance.selectSubtitleTrack(track)
    }

    fun setVideoSurfaceView(surfaceView: SurfaceView) {
        this.surfaceView = surfaceView
        this.textureView = null
        activeInstance.setVideoSurfaceView(surfaceView)
    }

    fun setVideoTextureView(textureView: TextureView) {
        this.textureView = textureView
        this.surfaceView = null
        activeInstance.setVideoTextureView(textureView)
    }

    /**
     * 启动后台静音探针：用离屏 Surface 让副播放器真实解码目标线路。
     * 返回 false 表示没有工厂或已有探针在跑。
     */
    fun startProbe(line: ChannelLine): Boolean {
        val factory = probePlayerFactory ?: return false
        if (probePlayer != null) return false

        val player = factory()
        player.probeMode = true
        player.initialize()

        val surfaceTexture = SurfaceTexture(0)
        val surface = Surface(surfaceTexture)
        probeSurfaceTexture = surfaceTexture
        probeSurface = surface
        player.setVideoSurface(surface)
        player.setVolume(0f)

        probeReady = false
        probeError = false
        probeInterrupted = false
        probeBuffering = true
        probePlaying = false
        probePosition = 0L
        probeWidth = 0
        probeHeight = 0
        probeMetadata = VideoPlayer.Metadata()
        probeDuration = 0L
        probeDownloadBps = 0L
        probeBufferedMs = 0L

        player.onReady { probeReady = true }
        // Media3 在进入 STATE_BUFFERING 时会用 triggerError(null) 清错误，那不是真正报错；
        // 之前这里忽略参数一律置 probeError=true，导致 Media3 探针刚起播就误判报错秒退。
        player.onError { ex -> if (ex != null) probeError = true }
        player.onInterrupt { probeInterrupted = true }
        player.onBuffering { probeBuffering = it }
        player.onIsPlayingChanged { probePlaying = it }
        player.onCurrentPositionChanged { probePosition = it }
        player.onResolution { width, height ->
            if (width > 0 && height > 0) {
                probeWidth = width
                probeHeight = height
            }
        }
        player.onDurationChanged { probeDuration = it }
        player.onMetadata { probeMetadata = it }
        player.onNetworkStats { speed, buffered ->
            probeDownloadBps = speed
            probeBufferedMs = buffered
        }

        probePlayer = player
        // 两套内核的 prepare() 都会自动开始播放（Media3 内部 play()，IJK start-on-prepared）
        player.prepare(line)
        return true
    }

    /** 取消并释放后台探针（转正后无需再调用 stopProbe）。 */
    fun stopProbe() {
        val player = probePlayer ?: return
        probePlayer = null
        runCatching { player.stop() }
        runCatching { player.release() }
        releaseProbeSurface()
        probeReady = false
        probeError = false
        probeInterrupted = false
        probeBuffering = true
        probePlaying = false
        probePosition = 0L
        probeWidth = 0
        probeHeight = 0
    }

    private fun releaseProbeSurface() {
        runCatching { probeSurface?.release() }
        probeSurface = null
        runCatching { probeSurfaceTexture?.release() }
        probeSurfaceTexture = null
    }

    /**
     * 把已经在后台真实播放的探针播放器直接转正到前台：
     * 释放旧前台（咪咕预览线），把可见 Surface 重挂到探针并恢复音量，
     * 不重新 prepare，因此没有网络重连与解码器冷启动。
     */
    fun promoteProbe(): Boolean {
        val player = probePlayer ?: return false
        val old = activeInstance

        player.probeMode = false
        activeInstance = player
        probePlayer = null

        runCatching { old.stop() }
        runCatching { old.release() }

        // 探针已经在播，不会再触发 prepare/onReady；把已知状态搬到前台字段
        val buffering = probeBuffering
        val playing = probePlaying
        val width = probeWidth
        val height = probeHeight
        val metadataSnapshot = probeMetadata
        val durationSnapshot = probeDuration
        val positionSnapshot = probePosition
        val downloadSnapshot = probeDownloadBps
        val bufferedSnapshot = probeBufferedMs

        mainHandler.removeCallbacks(unblackRunnable)
        isSwitching = false
        error = null
        isBuffering = buffering
        isPlaying = playing
        videoWidth = width
        videoHeight = height
        if (width > 0 && height > 0) {
            aspectRatio = width.toFloat() / height
        }
        metadata = metadataSnapshot
        duration = durationSnapshot
        currentPosition = positionSnapshot
        downloadBps = downloadSnapshot
        bufferedDurationMs = bufferedSnapshot

        // 重新挂可见输出面 + 恢复音量/倍速，并接管前台回调。
        // 必须先切到可见面再释放离屏 Surface：先释放会让 IJK 正在输出的 Surface 失效，画面停住直到看门狗回退。
        surfaceView?.let { player.setVideoSurfaceView(it) }
        textureView?.let { player.setVideoTextureView(it) }
        releaseProbeSurface()
        player.setVolume(_volume)
        if (playbackSpeed != 1f) player.setSpeed(playbackSpeed)
        attachForeground(player)

        // 清理探针阶段状态（旧探针回调仍在，但此后 isProbeActive=false，不会影响前台）
        probeReady = false
        probeError = false
        probeInterrupted = false
        probeBuffering = true
        probePlaying = false
        probePosition = 0L
        probeWidth = 0
        probeHeight = 0
        return true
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
        activeInstance.initialize()
        attachForeground(activeInstance)
    }

    /** 把播放器回调接到前台状态字段；转正时对新播放器再调一次。 */
    private fun attachForeground(player: VideoPlayer) {
        player.onResolution { width, height ->
            if (width > 0 && height > 0) {
                aspectRatio = width.toFloat() / height
                videoWidth = width
                videoHeight = height
            }
        }
        player.onError { ex ->
            error = ex?.let { "${it.errorCodeName}(${it.errorCode})" }
                ?.apply { onErrorListeners.forEach { it.invoke() } }
        }
        player.onReady {
            onReadyListeners.forEach { it.invoke() }
            error = null
            displayMode = defaultDisplayModeProvider()
        }
        player.onBuffering {
            isBuffering = it
            if (it) error = null
            onIsBufferingListeners.forEach { cb -> cb(isBuffering) }
        }
        player.onPrepared { }
        player.onFirstFrame { markFirstFrame() }
        player.onIsPlayingChanged { isPlaying = it }
        player.onDurationChanged { duration = it }
        player.onCurrentPositionChanged { currentPosition = it }
        player.onNetworkStats { speed, buffered ->
            downloadBps = speed
            bufferedDurationMs = buffered
        }
        player.onMetadata { metadata = it }
        player.onInterrupt { onInterruptListeners.forEach { it.invoke() } }
    }

    fun release() {
        stopProbe()
        mainHandler.removeCallbacks(unblackRunnable)
        onReadyListeners.clear()
        onErrorListeners.clear()
        onInterruptListeners.clear()
        onIsBufferingListeners.clear()
        activeInstance.release()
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
        val factory = {
            when (videoPlayerCore) {
                Configs.VideoPlayerCore.MEDIA3 -> Media3VideoPlayer(context, coroutineScope)
                Configs.VideoPlayerCore.IJK -> IjkVideoPlayer(context, coroutineScope)
            }
        }

        VideoPlayerState(factory(), defaultDisplayModeProvider, factory)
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
