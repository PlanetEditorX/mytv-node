package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.util.utils.toHeaders
import top.yogiczy.mytv.tv.ui.utils.Configs

@OptIn(UnstableApi::class)
class Media3VideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope) {

    private var videoPlayer = getPlayer()

    private var softDecode: Boolean? = null
    private var surfaceView: SurfaceView? = null
    private var textureView: TextureView? = null
    private var offscreenSurface: Surface? = null

    private var currentChannelLine = ChannelLine()
    private val contentTypeAttempts = mutableMapOf<Int, Boolean>()
    private var updatePositionJob: Job? = null

    /** 最后一次渲染出新帧的时间（elapsedRealtime），0 = 还没收到过帧回调 */
    @Volatile
    private var lastFrameAt = 0L

    /** 本次卡住已经触发过重连，避免同一个卡死状态反复重连 */
    @Volatile
    private var stuckTriggered = false

    /** 上一次看到的 Media3 原始播放位置，用于补充帧心跳（部分硬件解码路径不回调帧监听） */
    private var lastRawPosition = C.TIME_UNSET

    /** 短时间反复滑出直播窗口（源带宽跟不上码率）计数，达到阈值后交给上层自动换线 */
    private var behindLiveWindowCount = 0
    private var lastBehindLiveWindowAt = 0L

    /**
     * 按「有没有渲染出新帧」判断画面是否卡住。
     *
     * 不能只看播放位置：直播流的 position 是按墙钟算的，画面定住了它照样在涨，
     * 卡死之后播放器自己完全无感。这里用每帧一次的回调做心跳。
     */
    private val frameListener = object : AnalyticsListener {
        override fun onVideoFrameProcessingOffset(
            eventTime: AnalyticsListener.EventTime,
            totalProcessingOffsetUs: Long,
            frameCount: Int,
        ) {
            lastFrameAt = android.os.SystemClock.elapsedRealtime()
            stuckTriggered = false
        }
    }

    /**
     * 每帧真正要上屏前的回调（MediaCodecVideoRenderer 渲染路径）。
     * `onVideoFrameProcessingOffset` 在部分盒子/直播源上不会触发，不能单独作为心跳，
     * 否则画面流畅播放时也会在 5 秒后被判卡住自动换源。
     */
    private val frameMetadataListener = object : VideoFrameMetadataListener {
        override fun onVideoFrameAboutToBeRendered(
            presentationTimeUs: Long,
            releaseTimeNs: Long,
            format: Format,
            mediaFormat: android.media.MediaFormat?,
        ) {
            lastFrameAt = android.os.SystemClock.elapsedRealtime()
            stuckTriggered = false
        }
    }

    private val networkListener = object : AnalyticsListener {
        override fun onLoadCompleted(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
            mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
        ) {
            val duration = loadEventInfo.loadDurationMs
            val bytes = loadEventInfo.bytesLoaded
            val speed = if (duration > 0L && bytes > 0L) bytes * 8000L / duration else 0L
            reportNetworkStats(speed)
        }

        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            elapsedMs: Int,
            totalBandwidth: Long,
            networkBandwidth: Long,
        ) {
            if (networkBandwidth > 0L) reportNetworkStats(networkBandwidth)
        }
    }

    private fun reportNetworkStats(speedBps: Long) {
        val buffered = (videoPlayer.bufferedPosition - videoPlayer.currentPosition).coerceAtLeast(0L)
        triggerNetworkStats(speedBps, buffered)
    }

    private val onCuesListeners = mutableListOf<(ImmutableList<Cue>) -> Unit>()

    private fun triggerCues(cues: ImmutableList<Cue>) {
        onCuesListeners.forEach { it(cues) }
    }

    fun onCues(listener: (ImmutableList<Cue>) -> Unit) {
        onCuesListeners.add(listener)
    }

    private fun getPlayer(): ExoPlayer {
        val renderersFactory =
            DefaultRenderersFactory(context)
                .setExtensionRendererMode(
                    if (softDecode ?: Configs.videoPlayerForceAudioSoftDecode)
                        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                    else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                )
                .setEnableDecoderFallback(true)

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE)
                .setForceHighestSupportedBitrate(true)
                .setPreferredTextLanguages("zh")
                .build()
        }

        // MediaCodecVideoRenderer.skipMultipleFramesOnSameVsync =
        //     Configs.videoPlayerSkipMultipleFramesOnSameVSync
        val loadControl = DefaultLoadControl.Builder()
            // 1080 直播源码率波动大：加长可缓冲窗口并优先保时间，减少网络抖动导致的卡住重连
            .setBufferDurationsMs(
                15_000,
                60_000,
                2_500,
                8_000,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        return ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
            .apply {
                playWhenReady = true
                setVideoFrameMetadataListener(frameMetadataListener)
            }
    }

    private fun reInitPlayer() {
        onCuesListeners.clear()
        videoPlayer.removeListener(playerListener)
        videoPlayer.removeAnalyticsListener(metadataListener)
        videoPlayer.removeAnalyticsListener(eventLogger)
        videoPlayer.removeAnalyticsListener(frameListener)
        videoPlayer.removeAnalyticsListener(networkListener)
        videoPlayer.stop()
        videoPlayer.release()

        videoPlayer = getPlayer()

        videoPlayer.addListener(playerListener)
        videoPlayer.addAnalyticsListener(metadataListener)
        videoPlayer.addAnalyticsListener(eventLogger)
        videoPlayer.addAnalyticsListener(frameListener)
        videoPlayer.addAnalyticsListener(networkListener)
        videoPlayer.setVideoFrameMetadataListener(frameMetadataListener)

        surfaceView?.let { setVideoSurfaceView(it) }
        textureView?.let { setVideoTextureView(it) }
        offscreenSurface?.let { videoPlayer.setVideoSurface(it) }
        prepare()
    }

    private fun getDataSourceFactory(): DataSource.Factory {
        val upstream = DefaultDataSource.Factory(
            context,
            DefaultHttpDataSource.Factory().apply {
                setUserAgent(currentChannelLine.httpUserAgent ?: Configs.videoPlayerUserAgent)
                setDefaultRequestProperties(Configs.videoPlayerHeaders.toHeaders())
                setConnectTimeoutMs(Configs.videoPlayerLoadTimeout.toInt())
                setReadTimeoutMs(Configs.videoPlayerLoadTimeout.toInt())
                setKeepPostFor302Redirects(true)
                setAllowCrossProtocolRedirects(true)
            },
        )
        // 边下边播 + 本地磁盘缓存：已下载的媒体分片落盘，断流重载或回看时直接从缓存读。
        val cached = CacheDataSource.Factory()
            .setCache(segmentCache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return SwitchDataSourceFactory(
            upstream = upstream,
            cached = cached,
        )
    }

    private fun getMediaSource(contentType: Int? = null): MediaSource? {
        val uri = Uri.parse(currentChannelLine.playableUrl)
        // 滚动直播窗口只有 25s 左右：默认从直播边沿 3s 处起播，1080 源稍慢就会滑出窗口
        // 触发 BEHIND_LIVE_WINDOW 反复重载；拉开到 10s 给网络抖动留余量。
        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(10_000L)
                    .build(),
            )
            .build()

        var contentTypeForce = contentType

        if (uri.toString().startsWith("rtp://")) {
            contentTypeForce = C.CONTENT_TYPE_RTSP
        }

        if (currentChannelLine.manifestType == "mpd") {
            contentTypeForce = C.CONTENT_TYPE_DASH
        }

        // 内嵌聚合服务的频道地址是裸标识（http://127.0.0.1:1905/608807420），
        // 只有 302 跳到 CDN 之后才变成 .m3u8。Util.inferContentType 只看后缀，
        // 会把它当成渐进媒体，随即报「None of the available extractors could read the stream」。
        // 本机聚合源确定是 HLS，直接指定，让 Media3 用 HlsMediaSource 走跳转。
        if (isBuiltinAggregateUrl(uri)) {
            contentTypeForce = C.CONTENT_TYPE_HLS
        }

        // 用户自己写的「按地址正则指定流类型」规则：命中则压过按后缀猜的那一步
        if (contentTypeForce == null) {
            when (MediaStreamRules.match(uri.toString())) {
                MediaStreamRules.Kind.HLS -> contentTypeForce = C.CONTENT_TYPE_HLS
                MediaStreamRules.Kind.TS -> contentTypeForce = C.CONTENT_TYPE_OTHER
                null -> Unit
            }
        }

        val dataSourceFactory = getDataSourceFactory()
        return when (contentTypeForce ?: Util.inferContentType(uri)) {
            C.CONTENT_TYPE_HLS -> {
                HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
            }

            C.CONTENT_TYPE_DASH -> {
                DashMediaSource.Factory(dataSourceFactory)
                    .apply {
                        if (!(currentChannelLine.manifestType == "mpd" && currentChannelLine.licenseType == "clearkey" && currentChannelLine.licenseKey != null))
                            return@apply

                        runCatching {
                            val (drmKeyId, drmKey) = currentChannelLine.licenseKey!!.split(":")
                            val encodedDrmKey = Base64.encodeToString(
                                drmKey.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
                                Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                            )
                            val encodedDrmKeyId = Base64.encodeToString(
                                drmKeyId.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
                                Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                            )
                            val drmBody =
                                "{\"keys\":[{\"kty\":\"oct\",\"k\":\"${encodedDrmKey}\",\"kid\":\"${encodedDrmKeyId}\"}],\"type\":\"temporary\"}"

                            val drmCallback = LocalMediaDrmCallback(drmBody.toByteArray())
                            val drmSessionManager = DefaultDrmSessionManager.Builder()
                                .setMultiSession(true)
                                .setUuidAndExoMediaDrmProvider(
                                    C.CLEARKEY_UUID,
                                    FrameworkMediaDrm.DEFAULT_PROVIDER
                                )
                                .build(drmCallback)

                            setDrmSessionManagerProvider { drmSessionManager }
                        }
                            .onFailure {
                                triggerError(
                                    PlaybackException(
                                        "MEDIA3_ERROR_DRM_LICENSE_EXPIRED",
                                        androidx.media3.common.PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED
                                    )
                                )
                            }
                    }
                    .createMediaSource(mediaItem)
            }

            C.CONTENT_TYPE_RTSP -> {
                RtspMediaSource.Factory().createMediaSource(mediaItem)
            }

            C.CONTENT_TYPE_OTHER -> {
                ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
            }

            else -> {
                triggerError(PlaybackException.UNSUPPORTED_TYPE)
                null
            }
        }
    }

    /**
     * 判断是不是内嵌聚合服务吐出来的频道地址：`http://127.0.0.1:<port>/<数字>`。
     *
     * 这类地址没有文件后缀，302 之后才是 HLS 清单，必须由我们替播放器认定类型。
     */
    private fun isBuiltinAggregateUrl(uri: Uri): Boolean {
        val host = uri.host ?: return false
        if (host != "127.0.0.1" && host != "localhost") return false
        val last = uri.pathSegments.lastOrNull() ?: return false
        return last.isNotBlank() && last.all { it.isDigit() }
    }

    private fun prepare(contentType: Int? = null) {        val uri = Uri.parse(currentChannelLine.playableUrl)
        val mediaSource = getMediaSource(contentType)

        if (mediaSource != null) {
            contentTypeAttempts[contentType ?: Util.inferContentType(uri)] = true
            videoPlayer.setMediaSource(mediaSource)
            videoPlayer.prepare()
            videoPlayer.play()
            triggerPrepared()
        }
        updatePositionJob?.cancel()
        updatePositionJob = null
    }

    private val playerListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            triggerResolution(videoSize.width, videoSize.height)
        }

        override fun onPlayerError(ex: androidx.media3.common.PlaybackException) {
            android.util.Log.w(
                "Media3VideoPlayer",
                "onPlayerError code=${ex.errorCodeName}(${ex.errorCode}) probeMode=$probeMode ${ex.message}",
            )
            when (ex.errorCode) {
                // 直播滑出窗口：偶尔一次退回直播边沿重播；短时间反复出现说明当前源带宽
                // 持续低于码率，继续原地重载只会无限卡住，交给上层自动换下一条线。
                androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastBehindLiveWindowAt > 180_000L) behindLiveWindowCount = 0
                    behindLiveWindowCount += 1
                    lastBehindLiveWindowAt = now
                    if (behindLiveWindowCount >= 2) {
                        behindLiveWindowCount = 0
                        triggerError(
                            PlaybackException(
                                "MEDIA3_BEHIND_LIVE_WINDOW_REPEATED",
                                ex.errorCode,
                            )
                        )
                    } else {
                        videoPlayer.seekToDefaultPosition()
                        videoPlayer.prepare()
                    }
                }

                androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED,
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> {
                    videoPlayer.seekToDefaultPosition()
                    videoPlayer.prepare()
                }

                // 当解析容器不支持时，尝试使用其他解析容器
                androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> {
                    videoPlayer.currentMediaItem?.localConfiguration?.uri?.let {
                        if (contentTypeAttempts[C.CONTENT_TYPE_HLS] != true) {
                            prepare(C.CONTENT_TYPE_HLS)
                        } else if (contentTypeAttempts[C.CONTENT_TYPE_DASH] != true) {
                            prepare(C.CONTENT_TYPE_DASH)
                        } else if (contentTypeAttempts[C.CONTENT_TYPE_RTSP] != true) {
                            prepare(C.CONTENT_TYPE_RTSP)
                        } else if (contentTypeAttempts[C.CONTENT_TYPE_OTHER] != true) {
                            prepare(C.CONTENT_TYPE_OTHER)
                        } else {
                            triggerError(PlaybackException.UNSUPPORTED_TYPE)
                        }
                    }
                }

                androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> {
                    if (softDecode == true) {
                        triggerError(
                            PlaybackException(
                                ex.errorCodeName.replace("ERROR_CODE", "MEDIA3_ERROR"),
                                ex.errorCode
                            )
                        )
                    } else {
                        softDecode = true
                        reInitPlayer()
                    }
                }

                else -> {
                    triggerError(
                        PlaybackException(
                            ex.errorCodeName.replace("ERROR_CODE", "MEDIA3_ERROR"),
                            ex.errorCode
                        )
                    )
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_BUFFERING) {
                triggerError(null)
                triggerBuffering(true)
            } else if (playbackState == Player.STATE_READY) {
                triggerReady()
                triggerDuration(videoPlayer.duration)

                updatePositionJob?.cancel()
                lastFrameAt = android.os.SystemClock.elapsedRealtime()
                stuckTriggered = false
                updatePositionJob = coroutineScope.launch {
                    while (true) {
                        val livePosition =
                            System.currentTimeMillis() - videoPlayer.currentLiveOffset
                        val rawPosition = videoPlayer.currentPosition
                        if (rawPosition != lastRawPosition) {
                            lastRawPosition = rawPosition
                            lastFrameAt = android.os.SystemClock.elapsedRealtime()
                            stuckTriggered = false
                        }

                        triggerCurrentPosition(
                            if (livePosition > 0) livePosition else rawPosition,
                            armStuckWatchdog = false,
                        )
                        checkStuck()
                        // 音量均衡：开关一变或音频会话换了，这里顺手重建效果器。
                        // 后台探针是静音副实例，不能抢走前台播放器的均衡效果器。
                        if (!probeMode) {
                            AudioLoudnessEqualizer.sync(
                                videoPlayer.audioSessionId,
                                Configs.videoPlayerAudioLoudnessEqualization,
                            )
                        }
                        delay(500)
                    }
                }
            }

            if (playbackState != Player.STATE_BUFFERING) {
                triggerBuffering(false)
            }

            if (playbackState == Player.STATE_ENDED) {
                videoPlayer.seekToDefaultPosition()
                videoPlayer.prepare()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            triggerIsPlayingChanged(isPlaying)
        }

        override fun onRenderedFirstFrame() {
            triggerFirstFrame()
        }

        override fun onTracksChanged(tracks: Tracks) {
            metadata = metadata.copy(
                videoTracks = emptyList(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList()
            )
            triggerMetadata(metadata)

            val videoFormats = videoPlayer.currentTracks.groups
                .filter { it.mediaTrackGroup.type == C.TRACK_TYPE_VIDEO }
                .flatMap { group ->
                    List(group.mediaTrackGroup.length) { trackIndex ->
                        group.mediaTrackGroup
                            .getFormat(trackIndex)
                            .toVideoMetadata()
                            .copy(isSelected = group.isTrackSelected(trackIndex))
                    }
                }
                .mapIndexed { index, metadata ->
                    metadata.copy(index = index)
                }

            metadata = metadata.copy(videoTracks = videoFormats)

            val audioFormats = videoPlayer.currentTracks.groups
                .filter { it.mediaTrackGroup.type == C.TRACK_TYPE_AUDIO }
                .flatMap { group ->
                    List(group.mediaTrackGroup.length) { trackIndex ->
                        group.mediaTrackGroup
                            .getFormat(trackIndex)
                            .toAudioMetadata()
                            .copy(isSelected = group.isTrackSelected(trackIndex))
                    }
                }
                .mapIndexed { index, metadata ->
                    metadata.copy(index = index)
                }

            metadata = metadata.copy(audioTracks = audioFormats)

            val subtitleFormats = videoPlayer.currentTracks.groups
                .filter { it.mediaTrackGroup.type == C.TRACK_TYPE_TEXT }
                .flatMap { group ->
                    List(group.mediaTrackGroup.length) { trackIndex ->
                        group.mediaTrackGroup
                            .getFormat(trackIndex)
                            .takeIf { it.roleFlags == C.ROLE_FLAG_SUBTITLE }
                            ?.toSubtitleMetadata()
                            ?.copy(isSelected = group.isTrackSelected(trackIndex))
                    }
                }
                .mapNotNull { it }
                .mapIndexed { index, metadata ->
                    metadata.copy(index = index)
                }

            metadata = metadata.copy(
                subtitleTracks = subtitleFormats,
                subtitle = subtitleFormats.firstOrNull { it.isSelected == true },
            )

            triggerMetadata(metadata)
        }

        override fun onCues(cueGroup: CueGroup) {
            triggerCues(cueGroup.cues)
        }
    }

    private fun Int.fromIndexFindTrack(type: @C.TrackType Int): Pair<TrackGroup, Int> {
        val groups = videoPlayer.currentTracks.groups
            .filter { group -> group.mediaTrackGroup.type == type }
            .map { it.mediaTrackGroup }

        var trackCount = 0
        val group = groups.first { group ->
            trackCount += group.length
            this < trackCount
        }

        val trackIndex = this - (trackCount - group.length)

        return Pair(group, trackIndex)
    }

    private fun Format.toVideoMetadata(video: Metadata.Video? = null): Metadata.Video {
        return (video ?: Metadata.Video()).copy(
            width = width,
            height = height,
            color = colorInfo?.toLogString(),
            frameRate = frameRate,
            // TODO 帧率、比特率目前是从tag中获取，有的返回空，后续需要实时计算
            bitrate = bitrate,
            mimeType = sampleMimeType,
        )
    }

    private fun Format.toAudioMetadata(audio: Metadata.Audio? = null): Metadata.Audio {
        return (audio ?: Metadata.Audio()).copy(
            channels = channelCount,
            // channelsLabel = if (sampleMimeType == MimeTypes.AUDIO_AV3A) "菁彩声" else null,
            sampleRate = sampleRate,
            bitrate = bitrate,
            mimeType = sampleMimeType,
            language = language,
        )
    }

    private fun Format.toSubtitleMetadata(subtitle: Metadata.Subtitle? = null): Metadata.Subtitle {
        return (subtitle ?: Metadata.Subtitle()).copy(
            bitrate = bitrate,
            mimeType = sampleMimeType,
            language = language,
        )
    }

    private val metadataListener = object : AnalyticsListener {
        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            metadata = metadata.copy(video = format.toVideoMetadata(metadata.video))
            triggerMetadata(metadata)
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            metadata = metadata.copy(
                video = (metadata.video ?: Metadata.Video()).copy(decoder = decoderName)
            )

            triggerMetadata(metadata)
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            metadata = metadata.copy(audio = format.toAudioMetadata(metadata.audio))
            triggerMetadata(metadata)
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            metadata = metadata.copy(
                audio = (metadata.audio ?: Metadata.Audio()).copy(decoder = decoderName)
            )

            triggerMetadata(metadata)
        }
    }

    private val eventLogger = EventLogger()

    /**
     * 画面定住检测。
     *
     * 三个前提才判定：配置开着重连、当前确实在播（不是用户暂停）、且已经收到过帧回调。
     * 没收到过帧回调的情况（纯音频台、或该解码路径不回调）一律不判，宁可漏也不误踢。
     */
    private fun checkStuck() {
        val stuckSec = Configs.videoPlayerStuckReconnectSec
        if (stuckSec <= 0 || stuckTriggered) return
        if (!videoPlayer.isPlaying) return
        if (lastFrameAt <= 0L) return

        val silentMs = android.os.SystemClock.elapsedRealtime() - lastFrameAt
        if (silentMs > stuckSec * 1000L) {
            stuckTriggered = true
            android.util.Log.w("Media3VideoPlayer", "画面已 ${silentMs}ms 没有新帧，重连当前线路")
            triggerInterrupt()
        }
    }

    override fun initialize() {
        super.initialize()
        videoPlayer.addListener(playerListener)
        videoPlayer.addAnalyticsListener(metadataListener)
        videoPlayer.addAnalyticsListener(eventLogger)
        videoPlayer.addAnalyticsListener(frameListener)
        videoPlayer.addAnalyticsListener(networkListener)
    }

    override fun release() {
        onCuesListeners.clear()
        videoPlayer.removeListener(playerListener)
        videoPlayer.removeAnalyticsListener(metadataListener)
        videoPlayer.removeAnalyticsListener(eventLogger)
        videoPlayer.removeAnalyticsListener(frameListener)
        videoPlayer.removeAnalyticsListener(networkListener)
        AudioLoudnessEqualizer.release()
        videoPlayer.stop()
        videoPlayer.release()
        super.release()
    }

    override fun prepare(line: ChannelLine) {
        if (Configs.videoPlayerStopPreviousMediaItem)
            videoPlayer.stop()

        contentTypeAttempts.clear()
        behindLiveWindowCount = 0
        lastBehindLiveWindowAt = 0L
        currentChannelLine = line
        prepare(null)
    }

    override fun play() {
        videoPlayer.play()
    }

    override fun pause() {
        videoPlayer.pause()
    }

    override fun seekTo(position: Long) {
        videoPlayer.seekTo(position)
    }

    override fun setSpeed(speed: Float) {
        videoPlayer.setPlaybackSpeed(speed)
    }

    override fun setVolume(volume: Float) {
        videoPlayer.volume = volume
    }

    override fun getVolume(): Float {
        return videoPlayer.volume
    }

    override fun stop() {
        videoPlayer.stop()
        updatePositionJob?.cancel()
        super.stop()
    }

    override fun selectVideoTrack(track: Metadata.Video?) {
        if (track?.index == null) {
            videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()

            return
        }

        val (group, trackIndex) = track.index.fromIndexFindTrack(C.TRACK_TYPE_VIDEO)

        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .setOverrideForType(TrackSelectionOverride(group, trackIndex))
            .build()
    }

    override fun selectAudioTrack(track: Metadata.Audio?) {
        if (track?.index == null) {
            videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()

            return
        }

        val (group, trackIndex) = track.index.fromIndexFindTrack(C.TRACK_TYPE_AUDIO)

        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group, trackIndex))
            .build()
    }

    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
        if (track?.language == null) {
            videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()

            return
        }

        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguages(track.language)
            .build()
    }

    override fun setVideoSurfaceView(surfaceView: SurfaceView) {
        this.surfaceView = surfaceView
        this.textureView = null
        offscreenSurface = null
        videoPlayer.setVideoSurfaceView(surfaceView)
    }

    override fun setVideoTextureView(textureView: TextureView) {
        this.textureView = textureView
        this.surfaceView = null
        offscreenSurface = null
        videoPlayer.setVideoTextureView(textureView)
    }

    override fun setVideoSurface(surface: Surface?) {
        offscreenSurface = surface
        videoPlayer.setVideoSurface(surface)
    }

    companion object {
        private const val SEGMENT_CACHE_MAX_BYTES = 256L * 1024 * 1024

        /** 全局共享一个磁盘分片缓存，避免多个播放器/探针实例重复打开同一缓存目录 */
        private val segmentCache: SimpleCache by lazy {
            SimpleCache(
                java.io.File(Globals.cacheDir, "media3-segment-cache"),
                LeastRecentlyUsedCacheEvictor(SEGMENT_CACHE_MAX_BYTES),
                StandaloneDatabaseProvider(Globals.appContext),
            )
        }
    }
}

/**
 * 只缓存媒体分片、不缓存 HLS/DASH 播放列表的 DataSource 工厂。
 *
 * 直播 m3u8 是滚动刷新的；如果连 m3u8 也落盘缓存，播放器会拿到旧清单 →
 * 请求已被轮播淘汰的旧分片 → 404 → 频繁卡住重载。这里只对 .ts/.m4s 等分片走缓存。
 */
@OptIn(UnstableApi::class)
private class SwitchDataSourceFactory(
    private val upstream: DataSource.Factory,
    private val cached: DataSource.Factory,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = SwitchDataSource(upstream, cached)
}

@OptIn(UnstableApi::class)
private class SwitchDataSource(
    private val upstream: DataSource.Factory,
    private val cached: DataSource.Factory,
) : DataSource {
    private var active: DataSource? = null
    private var listener: TransferListener? = null

    override fun addTransferListener(transferListener: TransferListener) {
        listener = transferListener
    }

    override fun open(dataSpec: DataSpec): Long {
        val path = dataSpec.uri.path?.lowercase().orEmpty()
        val cacheable = MEDIA_SEGMENT_SUFFIXES.any { path.endsWith(it) }
        val factory = if (cacheable) cached else upstream
        val source = factory.createDataSource()
        listener?.let { source.addTransferListener(it) }
        active = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active?.read(buffer, offset, length) ?: 0

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        active?.responseHeaders ?: emptyMap()

    override fun close() {
        active?.close()
        active = null
    }

    companion object {
        private val MEDIA_SEGMENT_SUFFIXES = listOf(
            ".ts", ".m4s", ".mp4", ".flv", ".aac", ".mp3", ".m4a", ".webm", ".mkv",
        )
    }
}