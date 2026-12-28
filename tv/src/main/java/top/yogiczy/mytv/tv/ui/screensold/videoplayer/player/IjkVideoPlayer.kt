package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.TextureView.SurfaceTextureListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.util.utils.toHeaders
import top.yogiczy.mytv.tv.ui.utils.Configs
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaMeta
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import tv.danmaku.ijk.media.player.misc.IjkMediaFormat
import tv.danmaku.ijk.media.player.misc.ITrackInfo


class IjkVideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope),
    IMediaPlayer.OnPreparedListener,
    IMediaPlayer.OnVideoSizeChangedListener,
    IMediaPlayer.OnErrorListener {

    private val player by lazy {
        IjkMediaPlayer().apply {
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_clear", 1)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_timeout", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "http-detect-range-support", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1)
            setOption(
                IjkMediaPlayer.OPT_CATEGORY_FORMAT,
                "timeout",
                Configs.videoPlayerLoadTimeout
            )
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzemaxduration", 100L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", 1)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", 1024 * 10)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "fflags", "fastseek")
        }
    }
    private var cacheSurfaceView: SurfaceView? = null
    private var lastTextureView: TextureView? = null
    private var cacheSurfaceTexture: Surface? = null
    private var offscreenSurface: Surface? = null
    private var updateJob: Job? = null

    private fun setOption() {
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos", 1)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-hevc", 1)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 5)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 1)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", 1)
    }

    override fun prepare(line: ChannelLine) {
        player.reset()
        player.setDataSource(
            line.playableUrl,
            Configs.videoPlayerHeaders.toHeaders() + mapOf(
                "User-Agent" to (line.httpUserAgent ?: Configs.videoPlayerUserAgent),
            )
        )
        setOption()
        player.prepareAsync()

        triggerPrepared()
    }

    override fun play() {
        player.start()
    }

    override fun pause() {
        player.pause()
    }

    override fun seekTo(position: Long) {
        player.seekTo(position)
    }

    override fun setSpeed(speed: Float) {
        player.setSpeed(speed)
    }

    override fun setVolume(volume: Float) {
        player.setVolume(volume, volume)
    }

    override fun getVolume(): Float {
        return 1f
    }

    override fun stop() {
        player.stop()
        updateJob?.cancel()
        super.stop()
    }

    override fun selectVideoTrack(track: Metadata.Video?) {}

    /** IJK 的流选择：track.index 即 ffmpeg 流下标（getTrackInfo 顺序与 mStreams 一致） */
    override fun selectAudioTrack(track: Metadata.Audio?) {
        val index = track?.index ?: return
        val audioIndices = runCatching { player.trackInfo }.getOrNull().orEmpty()
            .mapIndexedNotNull { i, info ->
                if (info.trackType == ITrackInfo.MEDIA_TRACK_TYPE_AUDIO) i else null
            }
        if (index !in audioIndices) return
        audioIndices.filter { it != index }.forEach { runCatching { player.deselectTrack(it) } }
        runCatching { player.selectTrack(index) }

        val before = metadata
        val selected = before.audioTracks.firstOrNull { it.index == index } ?: track
        metadata = before.copy(
            audioTracks = before.audioTracks.map { it.copy(isSelected = it.index == index) },
            audio = selected.copy(isSelected = true),
        )
        triggerMetadata(metadata)
    }

    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
        val subtitleIndices = runCatching { player.trackInfo }.getOrNull().orEmpty()
            .mapIndexedNotNull { i, info ->
                val type = info.trackType
                if (type == ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT ||
                    type == ITrackInfo.MEDIA_TRACK_TYPE_SUBTITLE
                ) i else null
            }
        val before = metadata
        if (track == null) {
            subtitleIndices.forEach { runCatching { player.deselectTrack(it) } }
            metadata = before.copy(
                subtitleTracks = before.subtitleTracks.map { it.copy(isSelected = false) },
                subtitle = null,
            )
            triggerMetadata(metadata)
            return
        }
        val index = track.index ?: return
        if (index !in subtitleIndices) return
        subtitleIndices.filter { it != index }.forEach { runCatching { player.deselectTrack(it) } }
        runCatching { player.selectTrack(index) }

        val selected = before.subtitleTracks.firstOrNull { it.index == index } ?: track
        metadata = before.copy(
            subtitleTracks = before.subtitleTracks.map { it.copy(isSelected = it.index == index) },
            subtitle = selected.copy(isSelected = true),
        )
        triggerMetadata(metadata)
    }

    override fun setVideoSurfaceView(surfaceView: SurfaceView) {
        val changed = cacheSurfaceView !== surfaceView
        cacheSurfaceView = surfaceView
        lastTextureView = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        offscreenSurface = null
        // 探针转正时 IJK 已经 prepared 过，只缓存 display 不会生效，这里立即重绑一次；
        // 同一个 View 反复 update 时不要重复 setDisplay，否则画面会被反复重挂。
        if (changed) runCatching { player.setDisplay(surfaceView.holder) }
    }

    override fun setVideoTextureView(textureView: TextureView) {
        if (lastTextureView === textureView) return
        lastTextureView = textureView
        cacheSurfaceView = null
        offscreenSurface = null
        textureView.surfaceTextureListener = object : SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int
            ) {
                cacheSurfaceTexture?.release()
                cacheSurfaceTexture = Surface(surfaceTexture)
                player.setSurface(cacheSurfaceTexture)
            }

            override fun onSurfaceTextureSizeChanged(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int
            ) {
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                return true
            }

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
            }
        }
        if (textureView.isAvailable) {
            textureView.surfaceTexture?.let { surfaceTexture ->
                cacheSurfaceTexture?.release()
                cacheSurfaceTexture = Surface(surfaceTexture)
                player.setSurface(cacheSurfaceTexture)
            }
        }
    }

    override fun setVideoSurface(surface: Surface?) {
        offscreenSurface = surface
        cacheSurfaceView = null
        lastTextureView = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        player.setSurface(surface)
    }

    override fun initialize() {
        super.initialize()
        player.setOnPreparedListener(this)
        player.setOnVideoSizeChangedListener(this)
        player.setOnErrorListener(this)
    }

    override fun release() {
        player.setOnPreparedListener(null)
        player.setOnVideoSizeChangedListener(null)
        player.setOnErrorListener(null)
        AudioLoudnessEqualizer.release()
        player.stop()
        player.release()
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        offscreenSurface = null
        super.release()
    }

    override fun onPrepared(player: IMediaPlayer) {
        cacheSurfaceView?.let { player.setDisplay(it.holder) }
        cacheSurfaceTexture?.let { player.setSurface(it) }
        offscreenSurface?.let { player.setSurface(it) }

        val info = player.mediaInfo
        metadata = Metadata(
            video = Metadata.Video(
                width = info.mMeta.mVideoStream?.mWidth,
                height = info.mMeta.mVideoStream?.mHeight,
                frameRate = info.mMeta.mVideoStream?.mFpsNum?.toFloat(),
                bitrate = info.mMeta.mVideoStream?.mBitrate?.toInt(),
                mimeType = info.mMeta.mVideoStream?.mCodecName,
                decoder = info.mVideoDecoderImpl,
            ),

            audio = Metadata.Audio(
                channels = when (info.mMeta.mAudioStream?.mChannelLayout) {
                    IjkMediaMeta.AV_CH_LAYOUT_MONO -> 1
                    IjkMediaMeta.AV_CH_LAYOUT_STEREO,
                    IjkMediaMeta.AV_CH_LAYOUT_2POINT1,
                    IjkMediaMeta.AV_CH_LAYOUT_STEREO_DOWNMIX -> 2

                    IjkMediaMeta.AV_CH_LAYOUT_2_1,
                    IjkMediaMeta.AV_CH_LAYOUT_SURROUND -> 3

                    IjkMediaMeta.AV_CH_LAYOUT_3POINT1,
                    IjkMediaMeta.AV_CH_LAYOUT_4POINT0,
                    IjkMediaMeta.AV_CH_LAYOUT_2_2,
                    IjkMediaMeta.AV_CH_LAYOUT_QUAD -> 4

                    IjkMediaMeta.AV_CH_LAYOUT_4POINT1,
                    IjkMediaMeta.AV_CH_LAYOUT_5POINT0 -> 5

                    IjkMediaMeta.AV_CH_LAYOUT_HEXAGONAL,
                    IjkMediaMeta.AV_CH_LAYOUT_5POINT1,
                    IjkMediaMeta.AV_CH_LAYOUT_6POINT0 -> 6

                    IjkMediaMeta.AV_CH_LAYOUT_6POINT1,
                    IjkMediaMeta.AV_CH_LAYOUT_7POINT0 -> 7

                    IjkMediaMeta.AV_CH_LAYOUT_7POINT1,
                    IjkMediaMeta.AV_CH_LAYOUT_7POINT1_WIDE,
                    IjkMediaMeta.AV_CH_LAYOUT_7POINT1_WIDE_BACK,
                    IjkMediaMeta.AV_CH_LAYOUT_OCTAGONAL -> 8

                    else -> 0
                },
                channelsLabel = when (info.mMeta.mAudioStream?.mChannelLayout) {
                    IjkMediaMeta.AV_CH_LAYOUT_MONO -> "单声道"
                    IjkMediaMeta.AV_CH_LAYOUT_STEREO -> "立体声"
                    IjkMediaMeta.AV_CH_LAYOUT_2POINT1 -> "2.1 声道"
                    IjkMediaMeta.AV_CH_LAYOUT_2_1 -> "立体声"
                    IjkMediaMeta.AV_CH_LAYOUT_SURROUND -> "环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_3POINT1 -> "3.1 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_4POINT0 -> "4.0 四声道"
                    IjkMediaMeta.AV_CH_LAYOUT_4POINT1 -> "4.1 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_2_2 -> "四声道"
                    IjkMediaMeta.AV_CH_LAYOUT_QUAD -> "四声道"
                    IjkMediaMeta.AV_CH_LAYOUT_5POINT0 -> "5.0 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_5POINT1 -> "5.1 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_6POINT0 -> "6.0 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_6POINT1 -> "6.1 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_7POINT0 -> "7.0 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_7POINT1 -> "7.1 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_7POINT1_WIDE -> "宽域 7.1 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_7POINT1_WIDE_BACK -> "后置 7.1 环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_HEXAGONAL -> "六角环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_OCTAGONAL -> "八角环绕声"
                    IjkMediaMeta.AV_CH_LAYOUT_STEREO_DOWNMIX -> "立体声下混音"
                    else -> null
                },
                sampleRate = info.mMeta.mAudioStream?.mSampleRate,
                bitrate = info.mMeta.mAudioStream?.mBitrate?.toInt(),
                mimeType = info.mMeta.mAudioStream?.mCodecName,
                decoder = info.mAudioDecoderImpl,
            ),
        )

        // 枚举音轨/字幕轨（IJK 暴露 ffmpeg 流），让播放页设置面板能真正选择与显示。
        // 注意 onPrepared 的参数 player 是 IMediaPlayer（同名遮蔽了字段），取流信息要用 IjkMediaPlayer。
        val ijkPlayer = player as? IjkMediaPlayer
        val trackInfos = runCatching { ijkPlayer?.trackInfo }.getOrNull().orEmpty()
        val selectedAudioIndex = info.mMeta.mAudioStream?.mIndex ?: -1
        val selectedTextIndex = runCatching {
            ijkPlayer?.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT) ?: -1
        }.getOrDefault(-1)
        val audioTracks = mutableListOf<Metadata.Audio>()
        val subtitleTracks = mutableListOf<Metadata.Subtitle>()
        trackInfos.forEachIndexed { streamIndex, infoTrack ->
            val type = infoTrack.trackType
            val fmt = runCatching { infoTrack.format as? IjkMediaFormat }.getOrNull()
            val codec = fmt?.getString(IjkMediaFormat.KEY_IJK_CODEC_NAME_UI)
                ?.takeIf { it.isNotBlank() && it != "N/A" }
            val language = friendlyLanguage(infoTrack.language)
            if (type == ITrackInfo.MEDIA_TRACK_TYPE_AUDIO) {
                audioTracks += Metadata.Audio(
                    index = streamIndex,
                    isSelected = streamIndex == selectedAudioIndex,
                    channelsLabel = if (streamIndex == selectedAudioIndex) metadata.audio?.channelsLabel else null,
                    language = language,
                    mimeType = codec,
                )
            } else if (type == ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT ||
                type == ITrackInfo.MEDIA_TRACK_TYPE_SUBTITLE
            ) {
                subtitleTracks += Metadata.Subtitle(
                    index = streamIndex,
                    isSelected = streamIndex == selectedTextIndex,
                    mimeType = codec,
                    language = language ?: codec,
                )
            }
        }
        metadata = metadata.copy(
            videoTracks = trackInfos.mapIndexedNotNull { streamIndex, infoTrack ->
                if (infoTrack.trackType != ITrackInfo.MEDIA_TRACK_TYPE_VIDEO) return@mapIndexedNotNull null
                val fmt = runCatching { infoTrack.format as? IjkMediaFormat }.getOrNull()
                Metadata.Video(
                    index = streamIndex,
                    isSelected = streamIndex == info.mMeta.mVideoStream?.mIndex,
                    width = info.mMeta.mVideoStream?.mWidth,
                    height = info.mMeta.mVideoStream?.mHeight,
                    mimeType = fmt?.getString(IjkMediaFormat.KEY_IJK_CODEC_NAME_UI)
                        ?.takeIf { it.isNotBlank() && it != "N/A" },
                )
            },
            audioTracks = audioTracks,
            audio = metadata.audio?.copy(
                index = selectedAudioIndex.takeIf { it >= 0 },
                isSelected = selectedAudioIndex >= 0,
            ),
            subtitleTracks = subtitleTracks,
            subtitle = subtitleTracks.firstOrNull { it.isSelected == true },
        )
        triggerMetadata(metadata)
        triggerReady()
        triggerBuffering(false)
        triggerDuration(player.duration)

        updateJob?.cancel()
        updateJob = coroutineScope.launch {
            while (true) {
                triggerIsPlayingChanged(player.isPlaying)
                triggerCurrentPosition(player.currentPosition)
                // 音量均衡：IJK 的音频会话要等音频轨起来才有值，放在轮询里同步。
                // getAudioSessionId 是 native 的，拿不到时会抛，别让它把轮询协程带走。
                // 后台探针是静音副实例，不能抢走前台播放器的均衡效果器。
                if (!probeMode) {
                    AudioLoudnessEqualizer.sync(
                        runCatching { player.audioSessionId }.getOrDefault(0),
                        Configs.videoPlayerAudioLoudnessEqualization,
                    )
                }
                delay(500)
            }
        }
    }

    override fun onError(player: IMediaPlayer, what: Int, extra: Int): Boolean {
        triggerError(PlaybackException("IJK_ERROR_WHAT_$what", extra))
        return true
    }

    override fun onVideoSizeChanged(
        player: IMediaPlayer,
        width: Int,
        height: Int,
        sarNum: Int,
        sarDen: Int
    ) {
        triggerResolution(width, height)
    }

    private fun friendlyLanguage(raw: String?): String? {
        val lang = raw?.trim()?.lowercase().orEmpty()
        if (lang.isEmpty() || lang == "und" || lang == "unknown") return null
        return when {
            lang == "zh" || lang == "chi" || lang == "zho" || lang == "cmn" || lang.startsWith("zh-") -> "中文"
            lang == "chs" || lang == "zh-cn" || lang == "zh-hans" -> "简体中文"
            lang == "cht" || lang == "zh-tw" || lang == "zh-hant" -> "繁体中文"
            lang == "en" || lang == "eng" || lang.startsWith("en-") -> "英语"
            lang == "ja" || lang == "jpn" || lang == "jp" -> "日语"
            lang == "ko" || lang == "kor" -> "韩语"
            else -> raw
        }
    }
}