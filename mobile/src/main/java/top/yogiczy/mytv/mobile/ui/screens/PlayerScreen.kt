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
import androidx.compose.runtime.mutableLongStateOf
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
import top.yogiczy.mytv.mobile.data.MobileEpg
import top.yogiczy.mytv.mobile.data.MobileConfigs
import top.yogiczy.mytv.mobile.data.MobileLineQuality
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

    // 离线重试：前 3 次快速轮询线路，仍失败就黑屏等 10 分钟再试
    var failStreak by remember { mutableIntStateOf(0) }
    var offline by remember { mutableStateOf(false) }
    var retryAt by remember { mutableLongStateOf(0L) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var countdownSec by remember { mutableLongStateOf(0L) }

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
                if (playbackState == Player.STATE_READY) {
                    // 起播成功：清零重试计数并退出离线态；从离线态恢复给一句明确反馈
                    val recovered = offline
                    failStreak = 0
                    offline = false
                    retryAt = 0L
                    if (recovered) status = "网络已恢复，正在播放"
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                status = "播放失败：${error.errorCodeName}"
                failStreak += 1
                if (failStreak <= 3 && channel.lineList.size > 1) {
                    // 前 3 次：轮询下一条线路
                    lineIdx = (lineIdx + 1) % channel.lineList.size
                } else {
                    // 3 次仍失败：停播黑屏，10 分钟后再试一轮
                    offline = true
                    retryAt = System.currentTimeMillis() + 10 * 60 * 1000L
                    exoPlayer.stop()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(channel, lineIdx, reloadTick) {
        val line = channel.lineList.getOrNull(lineIdx) ?: return@LaunchedEffect
        MobileConfigs.lastChannelKey = MobileChannels.channelKey(channel)
        MobileConfigs.lastLineIdx = lineIdx

        if (line.url.startsWith("webview://")) {
            status = "该线路是网页播放，手机版暂不支持，正在换线…"
            if (lineIdx + 1 < channel.lineList.size) lineIdx += 1
            return@LaunchedEffect
        }

        status = "正在连接线路 ${lineIdx + 1}/${channel.lineList.size}…"
        // 与 TV 版一致：不强制自定义 UA（不少回源站只认播放内核默认 UA/浏览器 UA，
        // 写死 MyTVMobile/1.0 会被 403）；源自带 UA 才覆盖，另支持设置里的播放请求头。
        val headers = MobileConfigs.playerHeaderMap()
        val dataSource = DefaultHttpDataSource.Factory()
            .apply {
                if (headers.isNotEmpty()) setDefaultRequestProperties(headers)
                line.httpUserAgent?.takeIf { it.isNotBlank() }?.let { setUserAgent(it) }
            }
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

    // 后台补几条候选线路的实测数据（2.5s 短探测，最多 3 条），
    // 下次进同一频道时「线路排序策略」就能按实测延迟/清晰度排，而不是只靠名称启发式。
    LaunchedEffect(channel) {
        val initialIdx = lineIdx
        val others = channel.lineList.toList()
            .filterIndexed { index, line ->
                index != initialIdx && !line.url.startsWith("webview://")
            }
        MobileLineQuality.probeAll(others, limit = 3)
    }

    // 离线态：每秒刷新倒计时，到点重新走一轮 3 次快速重试

    LaunchedEffect(offline, retryAt) {
        if (!offline) {
            countdownSec = 0L
            return@LaunchedEffect
        }
        while (offline) {
            val left = retryAt - System.currentTimeMillis()
            countdownSec = (left / 1000).coerceAtLeast(0)
            if (left <= 0L) {
                offline = false
                failStreak = 0
                reloadTick += 1
                break
            }
            kotlinx.coroutines.delay(500L)
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (offline) {
            Column(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    channel.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "网络异常，已停止重试",
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "将在 ${countdownSec / 60}:${(countdownSec % 60).toString().padStart(2, '0')} 后自动重试",
                    color = Color(0xFFFFB300),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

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
                MobileEpg.nowAndNext(channel)?.first?.takeIf { it.isNotBlank() }?.let { now ->
                    Text(
                        "正在播出：$now",
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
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
