package top.yogiczy.mytv.tv.ui.screen.vod

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.utils.Configs

private const val SEEK_STEP_MS = 10_000L

/**
 * 点播播放页：复用直播的播放内核，只做播放/暂停、左右快进快退与续播保存。
 * 返回键先落盘进度再退出。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VodPlayerScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val request = remember { VodPlaySession.request }
    val playerState = rememberVideoPlayerState()
    val focusRequester = remember { FocusRequester() }

    var resumed by remember { mutableStateOf(false) }
    val skipResume = remember(request) {
        request == null || request.startPositionMs < 10_000L
    }

    fun saveProgress() {
        val req = request ?: return
        val position = playerState.currentPosition
        if (position <= 0L && playerState.duration <= 0L) return

        Configs.recordVodHistory(
            VodPlayHistory(
                key = req.historyKey,
                vodId = req.vodId,
                type = req.typeKey,
                title = req.title,
                poster = req.poster,
                sourceName = req.sourceName,
                siteName = req.siteName,
                lineName = req.lineName,
                episodeIndex = req.episodeIndex,
                episodeName = req.episodeName,
                url = req.url,
                positionMs = position,
                durationMs = playerState.duration,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    BackHandler {
        saveProgress()
        onBackPressed()
    }

    LaunchedEffect(request) {
        val req = request ?: return@LaunchedEffect
        playerState.prepare(ChannelLine(url = req.url))
        playerState.play()
    }

    // 起播完成后跳到上次进度；只跳一次
    LaunchedEffect(playerState.currentPosition, playerState.duration) {
        val req = request ?: return@LaunchedEffect
        if (resumed || skipResume) return@LaunchedEffect
        if (playerState.duration <= 0L) return@LaunchedEffect
        if (req.startPositionMs >= playerState.duration - 5_000L) return@LaunchedEffect

        playerState.seekTo(req.startPositionMs)
        resumed = true
    }

    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        while (true) {
            delay(5_000)
            if (playerState.isPlaying) saveProgress()
        }
    }

    DisposableEffect(Unit) {
        onDispose { saveProgress() }
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    if (request == null) {
        Box(modifier = modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("播放信息已失效，请返回重新选择剧集")
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                        if (playerState.isPlaying) playerState.pause() else playerState.play()
                        true
                    }

                    Key.DirectionLeft -> {
                        val target = (playerState.currentPosition - SEEK_STEP_MS)
                            .coerceAtLeast(0L)
                        playerState.seekTo(target)
                        true
                    }

                    Key.DirectionRight -> {
                        val max = if (playerState.duration > 0L) {
                            playerState.duration
                        } else {
                            playerState.currentPosition + SEEK_STEP_MS
                        }
                        playerState.seekTo((playerState.currentPosition + SEEK_STEP_MS).coerceAtMost(max))
                        true
                    }

                    else -> false
                }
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
                        text = "正在加载 ${request.title}…",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                }
            },
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(24.dp),
        ) {
            Text(
                text = "点播",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF7FD1FF),
            )
            Text(
                text = request.title,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOf(request.episodeName, request.lineName)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        playerState.error?.let { error ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .background(Color.Black.copy(alpha = 0.75f)),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("播放失败：$error", color = Color(0xFFFF8A80))
                    Spacer(Modifier.height(10.dp))
                    Text("按返回键重新选线路/剧集", color = Color.White.copy(alpha = 0.7f))
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = if (playerState.isPlaying) "暂停" else "播放",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Text(
                text = "${formatPlaybackPosition(playerState.currentPosition)} / ${
                    formatPlaybackPosition(playerState.duration)
                }",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.8f),
            )
            Text(
                text = "确定 播放/暂停 · 左右 ±10 秒 · 返回退出",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
    }
}
