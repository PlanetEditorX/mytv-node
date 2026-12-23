package top.yogiczy.mytv.tv.ui.screen.casting

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.dlna.CastCommand
import top.yogiczy.mytv.tv.dlna.DlnaCastState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState

private const val OVERLAY_HIDE_DELAY_MS = 5_000L

private val log = Logger.create("CastingScreen")

/**
 * 投屏全屏页：手机通过 DLNA 推送 URL 后在此播放。
 * 退出（返回键）即结束投屏、回到直播。
 */
@Composable
fun CastingScreen(modifier: Modifier = Modifier) {
    val url by DlnaCastState.activeUrl.collectAsState()
    val title by DlnaCastState.title.collectAsState()
    val volume by DlnaCastState.volume.collectAsState()
    val mute by DlnaCastState.mute.collectAsState()
    val command by DlnaCastState.commands.collectAsState()

    val playerState = rememberVideoPlayerState()

    // 投屏提示层：起播后自动淡出，避免长期压在画面上；任意按键临时唤醒 5 秒。
    val focusRequester = remember { FocusRequester() }
    var overlayVisible by remember { mutableStateOf(true) }
    var overlayToken by remember { mutableIntStateOf(0) }

    fun showOverlay() {
        overlayVisible = true
        overlayToken += 1
        log.d("投屏提示层：按键唤醒")
    }

    LaunchedEffect(overlayToken, playerState.isPlaying) {
        if (!playerState.isPlaying) {
            // 暂停/缓冲时保持可见，方便用户看清状态
            overlayVisible = true
            return@LaunchedEffect
        }
        delay(OVERLAY_HIDE_DELAY_MS)
        overlayVisible = false
        log.d("投屏提示层：${OVERLAY_HIDE_DELAY_MS}ms 无操作，自动隐藏")
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val overlayAlpha by animateFloatAsState(
        targetValue = if (overlayVisible) 1f else 0f,
        animationSpec = tween(300),
        label = "cast-overlay-alpha",
    )

    BackHandler {
        DlnaCastState.close()
    }

    LaunchedEffect(url) {
        val target = url ?: return@LaunchedEffect
        DlnaCastState.transport.value = "TRANSITIONING"
        playerState.prepare(ChannelLine(url = target))
        playerState.play()
    }

    LaunchedEffect(command.seq) {
        if (command.seq == 0L) return@LaunchedEffect
        when (val cmd = command.command) {
            CastCommand.Play -> playerState.play()
            CastCommand.Pause -> playerState.pause()
            CastCommand.Stop -> playerState.stop()
            is CastCommand.Seek -> playerState.seekTo(cmd.positionMs)
        }
    }

    LaunchedEffect(volume, mute) {
        playerState.volume = if (mute) 0f else volume
    }

    LaunchedEffect(playerState.isPlaying) {
        if (playerState.isPlaying) {
            DlnaCastState.transport.value = "PLAYING"
        } else if (DlnaCastState.transport.value == "PLAYING") {
            DlnaCastState.transport.value = "PAUSED"
        }
    }

    LaunchedEffect(playerState.duration) { DlnaCastState.durationMs.value = playerState.duration }
    LaunchedEffect(playerState.currentPosition) {
        DlnaCastState.positionMs.value = playerState.currentPosition
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) showOverlay()
                false
            },
    ) {
        VideoPlayerScreen(
            modifier = Modifier.fillMaxSize(),
            state = playerState,
            switchingOverlay = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF0B1020), Color(0xFF141A2E)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "正在接收投屏…",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                }
            },
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(24.dp)
                .alpha(overlayAlpha),
        ) {
            Text(
                text = "投屏中",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF7FD1FF),
            )
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Text(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp)
                .alpha(overlayAlpha),
            text = "按返回键退出投屏",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.6f),
        )
    }
}
