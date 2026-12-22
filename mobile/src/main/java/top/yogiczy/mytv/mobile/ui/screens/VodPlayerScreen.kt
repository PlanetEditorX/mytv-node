package top.yogiczy.mytv.mobile.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.repositories.vod.VodSourceMemory
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.mobile.data.MobileVodHistory
import top.yogiczy.mytv.mobile.data.MobileVodHistoryStore
import top.yogiczy.mytv.mobile.data.VodSession

private data class PlayCandidate(
    val result: VodPlayResult,
    val lineIndex: Int,
    val url: String,
    val episodeName: String,
)

@OptIn(UnstableApi::class)
@Composable
fun VodPlayerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val detail = VodSession.detail
    val item = VodSession.item
    val type = runCatching { VodType.valueOf(VodSession.typeKey) }.getOrDefault(VodType.TV)

    BackHandler(onBack = onBack)

    DisposableEffect(Unit) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }

    val candidates = remember(VodSession.results) {
        val episodeIdx = VodSession.episodeIndex
        VodSession.results.flatMap { result ->
            result.lines.mapIndexedNotNull { lineIdx, line ->
                val episode = line.episodes.getOrNull(episodeIdx)
                    ?: line.episodes.firstOrNull()
                    ?: return@mapIndexedNotNull null
                if (episode.url.isBlank()) return@mapIndexedNotNull null
                PlayCandidate(result, lineIdx, episode.url, episode.name)
            }
        }
    }

    if (candidates.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有可播放的线路")
        }
        return
    }

    var index by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("准备中…") }
    var playing by remember { mutableStateOf(false) }

    val exoPlayer = remember { ExoPlayer.Builder(context).build().apply { playWhenReady = true } }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                playing = playbackState == Player.STATE_READY ||
                    playbackState == Player.STATE_BUFFERING
                status = when (playbackState) {
                    Player.STATE_BUFFERING -> "缓冲中…"
                    Player.STATE_READY -> "正在播放"
                    Player.STATE_ENDED -> "播放结束"
                    else -> "准备中…"
                }
                if (playbackState == Player.STATE_READY) {
                    item?.let {
                        runCatching {
                            VodSourceMemory.recordSuccess(
                                title = it.title,
                                type = type,
                                result = candidates[index].result,
                                latencyMs = 0L,
                            )
                        }
                    }
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                item?.let {
                    runCatching {
                        VodSourceMemory.recordFailure(it.title, type, candidates[index].result)
                    }
                }
                if (index + 1 < candidates.size) {
                    index += 1
                    status = "换源中…"
                } else {
                    status = "播放失败：${error.errorCodeName}"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            runCatching {
                if (exoPlayer.currentPosition > 5_000L) {
                    saveMobileHistory(
                        item,
                        type,
                        candidates[index],
                        exoPlayer.currentPosition,
                        exoPlayer.duration.coerceAtLeast(0L),
                    )
                }
            }
            exoPlayer.release()
        }
    }

    LaunchedEffect(index) {
        val candidate = candidates.getOrNull(index) ?: return@LaunchedEffect
        status = "连接 ${candidate.result.sourceName}…"
        val dataSource = DefaultHttpDataSource.Factory()
            .setUserAgent("MyTVMobile/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val mediaSource = DefaultMediaSourceFactory(dataSource)
            .createMediaSource(MediaItem.fromUri(candidate.url))
        exoPlayer.stop()
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        // 续播：起播后跳到上次位置（0 表示从头）
        if (VodSession.startPositionMs > 0L) {
            exoPlayer.seekTo(VodSession.startPositionMs)
        }
    }

    // 每 5 秒落一次进度，退出页面时再落一次，供「继续观看」使用
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000L)
            if (exoPlayer.currentPosition > 5_000L) {
                saveMobileHistory(
                    item, type, candidates[index],
                    exoPlayer.currentPosition,
                    exoPlayer.duration.coerceAtLeast(0L),
                )
            }
        }
    }


    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0x99000000))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${item?.title.orEmpty()} · ${candidates[index].episodeName.ifBlank { "第${VodSession.episodeIndex + 1}集" }}",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                Text(
                    "${candidates[index].result.sourceName} · $status",
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            IconButton(
                onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
            ) {
                Icon(
                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "播放/暂停",
                    tint = Color.White,
                )
            }
        }
        Spacer(Modifier.width(1.dp))
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun saveMobileHistory(
    item: top.yogiczy.mytv.core.data.entities.vod.VodItem?,
    type: VodType,
    candidate: PlayCandidate,
    positionMs: Long,
    durationMs: Long,
) {
    item ?: return
    val episodeIdx = VodSession.episodeIndex
    MobileVodHistoryStore.record(
        MobileVodHistory(
            key = "${type.name}:${item.id}",
            id = item.id,
            title = item.title,
            type = type.name,
            poster = item.poster,
            sourceName = candidate.result.sourceName,
            siteName = candidate.result.siteName,
            lineIndex = candidate.lineIndex,
            episodeIndex = episodeIdx,
            episodeName = candidate.episodeName,
            positionMs = positionMs,
            durationMs = durationMs,
        ),
    )
}