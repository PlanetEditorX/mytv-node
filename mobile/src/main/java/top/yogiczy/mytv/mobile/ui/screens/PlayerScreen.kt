package top.yogiczy.mytv.mobile.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.mobile.data.MobileChannels
import top.yogiczy.mytv.mobile.data.MobileConfigs
import top.yogiczy.mytv.mobile.data.PlayRequest

/**
 * 播放页：Media3 起播 + 线路切换。
 *
 * 竖屏时视频占上半屏、下方是频道信息与线路按钮；进页面自动转横屏（退出恢复竖屏）。
 * `webview://` 线路手机版不内嵌网页，统一提示换线。
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val channel: Channel? = PlayRequest.channel

    BackHandler(onBack = onBack)

    DisposableEffect(Unit) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            // 手机版以竖屏为默认布局：退出播放固定回竖屏，避免残留在横屏
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    if (channel == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有选中的频道")
        }
        return
    }

    var lineIdx by remember {
        mutableIntStateOf(PlayRequest.lineIdx.coerceIn(0, (channel.lineList.size - 1).coerceAtLeast(0)))
    }
    var playing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("准备中…") }
    var showLines by remember { mutableStateOf(false) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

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
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                status = "播放失败：${error.errorCodeName}"
                // 失败自动试下一条线路
                if (lineIdx + 1 < channel.lineList.size) {
                    lineIdx += 1
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(channel, lineIdx) {
        val line = channel.lineList.getOrNull(lineIdx) ?: return@LaunchedEffect
        MobileConfigs.lastChannelKey = MobileChannels.channelKey(channel)
        MobileConfigs.lastLineIdx = lineIdx

        if (line.url.startsWith("webview://")) {
            status = "该线路是网页播放，手机版暂不支持，正在换线…"
            if (lineIdx + 1 < channel.lineList.size) lineIdx += 1
            return@LaunchedEffect
        }

        status = "正在连接线路 ${lineIdx + 1}/${channel.lineList.size}…"
        val dataSource = DefaultHttpDataSource.Factory()
            .setUserAgent(line.httpUserAgent ?: "MyTVMobile/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val mediaSource = DefaultMediaSourceFactory(dataSource)
            .createMediaSource(MediaItem.fromUri(line.playableUrl))

        exoPlayer.stop()
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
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
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(channel.name, color = Color.White, style = MaterialTheme.typography.titleSmall)
                Text(
                    "线路 ${lineIdx + 1}/${channel.lineList.size} · $status",
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            IconButton(
                onClick = {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                },
            ) {
                Icon(
                    imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "播放/暂停",
                    tint = Color.White,
                )
            }
            IconButton(onClick = { showLines = !showLines }) {
                Icon(
                    imageVector = Icons.Default.SwapHoriz,
                    contentDescription = "换线",
                    tint = Color.White,
                )
            }
        }

        if (showLines) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xE6000000))
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                Text(
                    "选择线路",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                channel.lineList.forEachIndexed { index, line ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                lineIdx = index
                                showLines = false
                            },
                        ) {
                            Text(
                                text = "线路 ${index + 1}" +
                                    (line.sourceName?.let { " · $it" } ?: "") +
                                    if (index == lineIdx) "（当前）" else "",
                                color = if (index == lineIdx) Color(0xFFFFB300) else Color.White,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
            }
        }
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

/** 竖屏预览用的视频比例占位（保留给以后竖屏布局使用） */
@Composable
@Suppress("unused")
private fun VideoAspectPlaceholder() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black),
    )
}
