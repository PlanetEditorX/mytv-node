package top.yogiczy.mytv.tv.ui.screen.vod

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory
import top.yogiczy.mytv.tv.ui.material.ProgressBar
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.utils.Configs

private const val SEEK_STEP_MS = 10_000L
/** OSD（节目信息/进度/提示）无操作后自动收起的时长 */
private const val OSD_HIDE_DELAY_MS = 4_000L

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
    val initial = remember { VodPlaySession.request }
    val playerState = rememberVideoPlayerState()
    val focusRequester = remember { FocusRequester() }

    // 第一条 + 详情页预先算好的同集替代线路/片源；播放失败时自动往后换
    val requests = remember(initial) {
        mutableStateListOf<VodPlayRequest>().apply {
            if (initial != null) {
                add(initial)
                initial.alternates.forEach { alt ->
                    add(
                        initial.copy(
                            url = alt.url,
                            sourceName = alt.sourceName,
                            siteName = alt.siteName,
                            lineName = alt.lineName,
                            episodeName = alt.episodeName,
                            episodeIndex = alt.episodeIndex,
                            alternates = emptyList(),
                        )
                    )
                }
            }
        }
    }
    var requestIndex by remember { mutableIntStateOf(0) }
    val active = requests.getOrNull(requestIndex)

    var resumedIndex by remember { mutableIntStateOf(-1) }
    var switchSeekMs by remember { mutableLongStateOf(0L) }
    var lastKnownPosition by remember { mutableLongStateOf(0L) }
    var lastPositionChangeAt by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // OSD（节目信息 / 进度 / 提示）：进场先显示一次，无操作 4 秒后淡出；任意按键唤醒
    var controlsVisible by remember { mutableStateOf(true) }
    // 用自增 token 触发计时重启，保证连按左右键时收起时间从最后一次操作重新算
    var controlsHideToken by remember { mutableIntStateOf(0) }
    // 左右键快进/快退后的反馈：显示目标时间与进度条，2 秒后随 OSD 一起收起
    var seekHint by remember { mutableStateOf<Long?>(null) }
    var seekHintHideToken by remember { mutableIntStateOf(0) }

    fun showControls() {
        controlsVisible = true
        controlsHideToken += 1
    }

    fun showSeekHint(positionMs: Long) {
        seekHint = positionMs
        seekHintHideToken += 1
        showControls()
    }

    fun saveProgress() {
        // 必须从最新的 requestIndex 取，不能闭包捕获首次组合时的 active：
        // 自动换源后周期性保存否则会一直写回第一条线路。
        val req = requests.getOrNull(requestIndex) ?: return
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

    fun switchToNextAlternate(): Boolean {
        if (requestIndex + 1 >= requests.size) return false
        val resumeFrom = requests.getOrNull(requestIndex)?.startPositionMs ?: 0L
        switchSeekMs = maxOf(playerState.currentPosition, resumeFrom)
        requestIndex += 1
        return true
    }

    /** 当前线路播完后自动连播下一集（同线路） */
    fun advanceToNextEpisode(): Boolean {
        val current = requests.getOrNull(requestIndex) ?: return false
        val next = current.upNext.firstOrNull() ?: return false
        val nextRequest = current.copy(
            url = next.url,
            sourceName = next.sourceName,
            siteName = next.siteName,
            lineName = next.lineName,
            episodeName = next.episodeName,
            episodeIndex = next.episodeIndex,
            startPositionMs = 0L,
            alternates = emptyList(),
            upNext = current.upNext.drop(1),
        )
        requests.add(nextRequest)
        switchSeekMs = 0L
        requestIndex = requests.lastIndex
        return true
    }

    BackHandler {
        saveProgress()
        onBackPressed()
    }

    // 播放失败/卡住：先判断是不是「正常播完」，否则再换源/换线
    LaunchedEffect(Unit) {
        playerState.onError {
            val duration = playerState.duration
            val position = maxOf(playerState.currentPosition, lastKnownPosition)
            val ended = duration > 0L && position >= duration * 9 / 10
            if (!(ended && advanceToNextEpisode())) {
                switchToNextAlternate()
            }
        }
        playerState.onInterrupt {
            val duration = playerState.duration
            val position = maxOf(playerState.currentPosition, lastKnownPosition)
            val ended = duration > 0L && position >= duration * 9 / 10
            if (!(ended && advanceToNextEpisode())) {
                switchToNextAlternate()
            }
        }
    }

    LaunchedEffect(active?.url) {
        val req = active ?: return@LaunchedEffect
        playerState.prepare(ChannelLine(url = req.url))
        playerState.play()
    }

    // 起播完成后跳到指定进度；每条替代线路只跳一次
    LaunchedEffect(playerState.currentPosition, playerState.duration, requestIndex) {
        val req = active ?: return@LaunchedEffect
        if (resumedIndex == requestIndex) return@LaunchedEffect
        if (playerState.duration <= 0L) return@LaunchedEffect

        val target = if (requestIndex == 0) req.startPositionMs else switchSeekMs
        if (target < 10_000L) {
            resumedIndex = requestIndex
            return@LaunchedEffect
        }
        if (target >= playerState.duration - 5_000L) {
            resumedIndex = requestIndex
            return@LaunchedEffect
        }

        playerState.seekTo(target)
        resumedIndex = requestIndex
    }

    LaunchedEffect(active?.url) {
        if (active == null) return@LaunchedEffect
        while (true) {
            delay(5_000)
            if (playerState.isPlaying) saveProgress()
        }
    }

    // 播完自动下一集
    LaunchedEffect(active?.url) {
        if (active == null) return@LaunchedEffect
        lastKnownPosition = 0L
        lastPositionChangeAt = System.currentTimeMillis()
        while (true) {
            delay(1_000)
            val now = System.currentTimeMillis()
            val position = playerState.currentPosition
            if (position != lastKnownPosition) {
                lastKnownPosition = position
                lastPositionChangeAt = now
            }
            val duration = playerState.duration
            if (duration <= 0L) continue

            // 有些源的元数据时长比实际内容长：播到实际结尾会停住不动，
            // 这时不能只等 position 到 duration，否则永远不触发下一集。
            val nearEnd = lastKnownPosition >= duration * 9 / 10
            val stalledAtEnd = nearEnd && now - lastPositionChangeAt >= 8_000L
            if (lastKnownPosition >= duration - 2_000L || stalledAtEnd) {
                if (advanceToNextEpisode()) return@LaunchedEffect
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { saveProgress() }
    }

    // OSD 自动收起：借鉴 izuko-tv 的空闲计时——暂停时不收（用户可能停在画面上看），
    // 播放中无操作才收起；任意按键通过 controlsHideToken 重启计时。
    LaunchedEffect(controlsHideToken) {
        delay(OSD_HIDE_DELAY_MS)
        if (playerState.isPlaying) {
            controlsVisible = false
            seekHint = null
        }
    }

    // seek 反馈单独计时，比 OSD 稍早收起，避免进度提示一直盖在画面上
    LaunchedEffect(seekHintHideToken) {
        if (seekHint == null) return@LaunchedEffect
        delay(2_000)
        seekHint = null
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    if (active == null) {
        Box(modifier = modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("播放信息已失效，请返回重新选择剧集")
        }
        return
    }
    val req = active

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
                        showControls()
                        true
                    }

                    Key.DirectionLeft -> {
                        val target = (seekHint ?: playerState.currentPosition) - SEEK_STEP_MS
                        val clamped = target.coerceAtLeast(0L)
                        playerState.seekTo(clamped)
                        showSeekHint(clamped)
                        true
                    }

                    Key.DirectionRight -> {
                        val max = if (playerState.duration > 0L) {
                            playerState.duration
                        } else {
                            (seekHint ?: playerState.currentPosition) + SEEK_STEP_MS
                        }
                        val clamped = ((seekHint ?: playerState.currentPosition) + SEEK_STEP_MS)
                            .coerceAtMost(max)
                        playerState.seekTo(clamped)
                        showSeekHint(clamped)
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
                        text = "正在加载 ${req.title}…",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                }
            },
        )

        // OSD 淡入淡出：收起时不占焦点、不透事件交给播放器
        val controlsAlphaInt by animateIntAsState(
            targetValue = if (controlsVisible) 1000 else 0,
            animationSpec = tween(300),
            label = "vod-controls-alpha",
        )
        val controlsAlpha = controlsAlphaInt / 1000f

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(24.dp)
                .graphicsLayer { alpha = controlsAlpha },
        ) {
            Text(
                text = "点播",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF7FD1FF),
            )
            Text(
                text = req.title,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = (
                    listOf(req.episodeName, req.lineName) +
                        if (requests.size > 1) listOf("源 ${requestIndex + 1}/${requests.size}") else emptyList()
                    )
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
                    Text(
                        "已尝试 ${requestIndex + 1}/${requests.size} 条线路，按返回键重新选片源",
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
            }
        }

        // 底部控制条：进度条 + 播放状态/时间/按键提示，随 OSD 淡入淡出
        // seek 时圆点显示目标位置（seekHint），并在上方浮出 ±10 秒提示
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(24.dp)
                .graphicsLayer { alpha = controlsAlpha },
        ) {
            val duration = playerState.duration
            val shownPosition = seekHint ?: playerState.currentPosition
            val progress = if (duration > 0L) {
                (shownPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }

            seekHint?.let { target ->
                val delta = target - playerState.currentPosition
                Text(
                    text = "${if (delta >= 0) "快进" else "快退"} ${formatPlaybackPosition(target)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF7FD1FF),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            ProgressBar(
                process = progress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
            )

            Spacer(Modifier.height(14.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = if (playerState.isPlaying) "暂停" else "播放",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Text(
                    text = "${formatPlaybackPosition(shownPosition)} / ${
                        formatPlaybackPosition(duration)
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
}
