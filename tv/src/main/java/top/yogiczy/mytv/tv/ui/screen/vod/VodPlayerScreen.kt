package top.yogiczy.mytv.tv.ui.screen.vod

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory
import top.yogiczy.mytv.tv.ui.material.ProgressBar
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerDisplayMode
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.utils.Configs

private const val SEEK_STEP_MS = 10_000L
/** OSD（节目信息/进度/提示）无操作后自动收起的时长 */
private const val OSD_HIDE_DELAY_MS = 4_000L

/** 倍速档位，参考 izuko-tv 播放器的常用档 */
private val SPEED_STEPS = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 2f)
/** 左右键快进步长档位 */
private val SEEK_STEPS_MS = longArrayOf(5_000L, 10_000L, 30_000L, 60_000L)

/**
 * 点播播放页：复用直播的播放内核，做播放/暂停、快进快退、续播保存与播放中设置
 * （快速换源 / 倍速 / 画面比例 / 音轨 / 字幕 / 快进步长）。返回键先落盘进度再退出。
 *
 * 设置面板借鉴 izuko-tv 的 TvEpisodeScreen 侧边抽屉：任意方向键唤醒 OSD，
 * 菜单键（或方向下）打开面板，面板打开时不自动收起。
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

    // ---- 播放中面板：片源 / 选集 / 设置，同一时间只开一个 ----
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsFocus by remember { mutableIntStateOf(0) }
    var sourcePanelOpen by remember { mutableStateOf(false) }
    var sourcePanelFocus by remember { mutableIntStateOf(0) }
    var episodePanelOpen by remember { mutableStateOf(false) }
    var episodePanelFocus by remember { mutableIntStateOf(0) }
    var seekStepIndex by remember { mutableIntStateOf(SEEK_STEPS_MS.indexOf(SEEK_STEP_MS).coerceAtLeast(0)) }
    val seekStepMs = SEEK_STEPS_MS.getOrNull(seekStepIndex) ?: SEEK_STEP_MS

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

    /** 切到指定线路/片源，保留当前播放进度（快速换源用） */
    fun switchTo(index: Int): Boolean {
        if (index !in requests.indices || index == requestIndex) return false
        // switchSeekMs 要一起参与取最大：自动换源可能连续切多条线路，
        // 后一次切换时播放器已被重置到 0，只有它还能保住最初的续播进度。
        val resumeFrom = maxOf(
            playerState.currentPosition,
            requests.getOrNull(requestIndex)?.startPositionMs ?: 0L,
            switchSeekMs,
        )
        switchSeekMs = resumeFrom
        requestIndex = index
        showControls()
        return true
    }

    fun switchToNextAlternate(): Boolean = switchTo(requestIndex + 1)

    /** 跳到当前线路的第 [nextIndex] 个后续剧集；0 即下一集 */
    fun playUpNext(nextIndex: Int): Boolean {
        val current = requests.getOrNull(requestIndex) ?: return false
        val next = current.upNext.getOrNull(nextIndex) ?: return false
        val nextRequest = current.copy(
            url = next.url,
            sourceName = next.sourceName,
            siteName = next.siteName,
            lineName = next.lineName,
            episodeName = next.episodeName,
            episodeIndex = next.episodeIndex,
            startPositionMs = 0L,
            alternates = emptyList(),
            upNext = current.upNext.drop(nextIndex + 1),
        )
        // 选集后只保留这一集的线路，避免上一集的旧线路混进片源面板、
        // 也保证自动换源只在当前集内进行。
        requests.clear()
        requests.add(nextRequest)
        next.alternates.forEach { alt ->
            requests.add(
                nextRequest.copy(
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
        switchSeekMs = 0L
        requestIndex = 0
        sourcePanelFocus = 0
        showControls()
        return true
    }

    /** 当前线路播完后自动连播下一集（同线路） */
    fun advanceToNextEpisode(): Boolean = playUpNext(0)

    fun closePanels() {
        settingsOpen = false
        sourcePanelOpen = false
        episodePanelOpen = false
    }

    BackHandler {
        if (settingsOpen || sourcePanelOpen || episodePanelOpen) {
            closePanels()
            showControls()
            return@BackHandler
        }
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
        // 内核重建/换线路后重新下发倍速，避免设置丢失
        playerState.setSpeed(playerState.playbackSpeed)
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
    //
    // 关键修复：必须把 isPlaying 也放进 effect 的 key（对应 izuko 的 playWhenReady）。
    // 起播阶段在 4s 时往往还在 buffering、isPlaying=false，旧代码只判断一次就什么都不
    // 做，之后又没有 token 变化来重新触发 —— OSD 于是一直显示。现在 isPlaying 变 true
    // 会重启计时；暂停时直接退出、保持显示，符合 izuko 的「暂停不收」语义。
    LaunchedEffect(
        controlsHideToken,
        playerState.isPlaying,
        settingsOpen,
        sourcePanelOpen,
        episodePanelOpen,
    ) {
        if (!playerState.isPlaying || settingsOpen || sourcePanelOpen || episodePanelOpen) {
            return@LaunchedEffect
        }
        delay(OSD_HIDE_DELAY_MS)
        controlsVisible = false
        seekHint = null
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

    // ---- 设置面板项：值 + 左右键切换动作（参考 izuko-tv 播放页下拉设置） ----
    val speedOptions = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    val displayModes = VideoPlayerDisplayMode.entries
    val metadata = playerState.metadata
    val isPlaying = playerState.isPlaying

    fun adjustSetting(delta: Int) {
        showControls()
        when (settingsFocus) {
            0 -> { // 快速换源：左右键直接切上/下一条线路
                val target = (requestIndex + delta).coerceIn(0, requests.lastIndex)
                switchTo(target)
            }
            1 -> { // 倍速
                val idx = speedOptions.indexOf(playerState.playbackSpeed)
                    .takeIf { it >= 0 } ?: speedOptions.indexOf(1f)
                val next = (idx + delta).coerceIn(0, speedOptions.lastIndex)
                playerState.setSpeed(speedOptions[next])
            }
            2 -> { // 画面比例
                val idx = displayModes.indexOf(playerState.displayMode)
                val next = (idx + delta).coerceIn(0, displayModes.lastIndex)
                playerState.displayMode = displayModes[next]
            }
            3 -> { // 音轨
                val tracks = metadata.audioTracks
                if (tracks.isEmpty()) return
                val idx = tracks.indexOfFirst { it.isSelected == true }.takeIf { it >= 0 } ?: 0
                playerState.selectAudioTrack(tracks[(idx + delta).coerceIn(0, tracks.lastIndex)])
            }
            4 -> { // 字幕轨
                val tracks = metadata.subtitleTracks
                if (tracks.isEmpty()) return
                val idx = tracks.indexOfFirst { it.isSelected == true }.takeIf { it >= 0 } ?: 0
                playerState.selectSubtitleTrack(tracks[(idx + delta).coerceIn(0, tracks.lastIndex)])
            }
            5 -> { // 快进步长
                seekStepIndex = (seekStepIndex + delta).coerceIn(0, SEEK_STEPS_MS.lastIndex)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val key = event.key

                // 片源面板：按站点分组列表，上下选择、确定换源（保留进度）
                if (sourcePanelOpen) {
                    when (key) {
                        Key.DirectionUp, Key.DirectionLeft ->
                            sourcePanelFocus = (sourcePanelFocus - 1).coerceAtLeast(0)
                        Key.DirectionDown, Key.DirectionRight ->
                            sourcePanelFocus = (sourcePanelFocus + 1).coerceAtMost(requests.lastIndex)
                        Key.DirectionCenter, Key.Enter -> {
                            switchTo(sourcePanelFocus)
                            sourcePanelFocus = requestIndex
                        }
                        Key.Menu -> {
                            sourcePanelOpen = false
                            settingsOpen = true
                            settingsFocus = 0
                        }
                        Key.Back -> closePanels()
                        else -> {}
                    }
                    showControls()
                    return@onKeyEvent true
                }

                // 选集面板：当前集 + 同线路后续剧集
                if (episodePanelOpen) {
                    val maxIndex = requests.getOrNull(requestIndex)?.upNext?.size ?: 0
                    when (key) {
                        Key.DirectionUp, Key.DirectionLeft ->
                            episodePanelFocus = (episodePanelFocus - 1).coerceAtLeast(0)
                        Key.DirectionDown, Key.DirectionRight ->
                            episodePanelFocus = (episodePanelFocus + 1).coerceAtMost(maxIndex)
                        Key.DirectionCenter, Key.Enter -> {
                            if (episodePanelFocus > 0) playUpNext(episodePanelFocus - 1)
                            episodePanelOpen = false
                        }
                        Key.Menu -> {
                            episodePanelOpen = false
                            settingsOpen = true
                            settingsFocus = 0
                        }
                        Key.Back -> closePanels()
                        else -> {}
                    }
                    showControls()
                    return@onKeyEvent true
                }

                if (settingsOpen) {
                    when (key) {
                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> adjustSetting(1)
                        Key.DirectionLeft -> adjustSetting(-1)
                        Key.DirectionRight -> adjustSetting(1)
                        Key.DirectionUp -> settingsFocus = (settingsFocus - 1 + 6) % 6
                        Key.DirectionDown -> settingsFocus = (settingsFocus + 1) % 6
                        Key.Menu -> settingsOpen = false
                        Key.Back -> closePanels()
                        else -> {}
                    }
                    showControls()
                    return@onKeyEvent true
                }

                when (key) {
                    Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                        if (isPlaying) playerState.pause() else playerState.play()
                        showControls()
                        true
                    }

                    Key.DirectionLeft -> {
                        val target = (seekHint ?: playerState.currentPosition) - seekStepMs
                        val clamped = target.coerceAtLeast(0L)
                        playerState.seekTo(clamped)
                        showSeekHint(clamped)
                        true
                    }

                    Key.DirectionRight -> {
                        val max = if (playerState.duration > 0L) {
                            playerState.duration
                        } else {
                            (seekHint ?: playerState.currentPosition) + seekStepMs
                        }
                        val clamped = ((seekHint ?: playerState.currentPosition) + seekStepMs)
                            .coerceAtMost(max)
                        playerState.seekTo(clamped)
                        showSeekHint(clamped)
                        true
                    }

                    Key.DirectionUp -> {
                        sourcePanelOpen = true
                        sourcePanelFocus = requestIndex
                        showControls()
                        true
                    }

                    Key.DirectionDown -> {
                        episodePanelOpen = true
                        episodePanelFocus = 0
                        showControls()
                        true
                    }

                    Key.Menu -> {
                        settingsOpen = true
                        settingsFocus = 0
                        showControls()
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
            targetValue = if (controlsVisible || settingsOpen || sourcePanelOpen || episodePanelOpen) 1000 else 0,
            animationSpec = tween(300),
            label = "vod-controls-alpha",
        )
        val controlsAlpha = controlsAlphaInt / 1000f

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(24.dp)
                .graphicsLayer { alpha = controlsAlpha },
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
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

            Column(
                modifier = Modifier
                    .background(Color(0x99000000))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val video = metadata.video
                val resolution = when {
                    video?.width != null && video.height != null -> "${video.width}x${video.height}"
                    else -> "自动"
                }
                Text(
                    text = resolution,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFF7FD1FF),
                )
                Text(
                    text = listOf(req.siteName, req.sourceName)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                        .ifBlank { "默认片源" },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "线路 ${requestIndex + 1}/${requests.size} · ${playerState.playbackSpeed}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.55f),
                )
            }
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

        // 底部控制条：进度预览 + 进度条 + 动作栏，随 OSD 淡入淡出
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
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

            if (seekHint != null) {
                Row(
                    modifier = Modifier.padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    AsyncImage(
                        model = req.poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(200.dp)
                            .height(112.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1A2030)),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "进度预览",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF7FD1FF),
                        )
                        Text(
                            text = req.episodeName.ifBlank { "第${req.episodeIndex + 1}集" },
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                        )
                        Text(
                            text = "${formatPlaybackPosition(shownPosition)} / ${formatPlaybackPosition(duration)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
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

            Spacer(Modifier.height(8.dp))

            Text(
                text = "${formatPlaybackPosition(shownPosition)} / ${formatPlaybackPosition(duration)}",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f),
            )

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                VodOsdChip(if (isPlaying) "暂停" else "播放", active = true)
                VodOsdChip("片源 ${requests.size}")
                VodOsdChip(
                    "选集 ${
                        ((requests.getOrNull(requestIndex)?.upNext?.size ?: 0) + 1)
                    }",
                )
                VodOsdChip("设置")
                Spacer(Modifier.weight(1f))
                Text(
                    text = "确定 播放/暂停 · 左右 ±${seekStepMs / 1000}s · 上 片源 · 下 选集 · 菜单 设置",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.55f),
                )
            }
        }

        // ---- 片源面板（上键）：按站点分组，换源保留当前进度 ----
        if (sourcePanelOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(24.dp)
                    .background(Color(0xEE0B1020))
                    .padding(18.dp),
            ) {
                Column(
                    modifier = Modifier.width(440.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "片源 ${requests.size} 条",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFF7FD1FF),
                    )
                    Text(
                        "按站点分组 · 上下选择 · 确定换源（保留进度）",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                    LazyColumn(
                        modifier = Modifier.height(520.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items((0 until requests.size).toList(), key = { it }) { index ->
                            val each = requests[index]
                            val previousSite = requests.getOrNull(index - 1)?.siteName.orEmpty()
                            val focused = index == sourcePanelFocus
                            Column {
                                if (index == 0 || each.siteName != previousSite) {
                                    Text(
                                        text = each.siteName.ifBlank { "其它站点" },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color(0xFF7FD1FF).copy(alpha = 0.85f),
                                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (focused) Color(0xFF22406B) else Color.Transparent)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        if (index == requestIndex) "●" else " ",
                                        color = Color(0xFF7FD1FF),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = each.sourceName.ifBlank { "线路 ${index + 1}" },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = listOf(each.lineName, each.episodeName)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.55f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---- 选集面板（下键）：当前集 + 同线路后续剧集 ----
        if (episodePanelOpen) {
            val current = requests.getOrNull(requestIndex)
            val upNext = current?.upNext.orEmpty()
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(24.dp)
                    .background(Color(0xEE0B1020))
                    .padding(18.dp),
            ) {
                Column(
                    modifier = Modifier.width(400.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "选集",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFF7FD1FF),
                    )
                    Text(
                        "当前集 + 后续 ${upNext.size} 集 · 上下选择 · 确定播放",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                    LazyColumn(
                        modifier = Modifier.height(520.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items((0..upNext.size).toList(), key = { it }) { index ->
                            val focused = index == episodePanelFocus
                            val title = if (index == 0) {
                                current?.episodeName?.ifBlank { "第${(current?.episodeIndex ?: 0) + 1}集" }
                                    ?: "当前集"
                            } else {
                                upNext[index - 1].episodeName
                                    .ifBlank { "第${upNext[index - 1].episodeIndex + 1}集" }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (focused) Color(0xFF22406B) else Color.Transparent)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(if (index == 0) "●" else " ", color = Color(0xFF7FD1FF))
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.weight(1f))
                                if (index == 0) {
                                    Text(
                                        "正在播放",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.55f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---- 播放设置面板（菜单键打开）：快速换源 + izuko 风格常用项 ----
        if (settingsOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(24.dp)
                    .background(Color(0xEE0B1020))
                    .padding(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("播放设置", style = MaterialTheme.typography.titleMedium, color = Color(0xFF7FD1FF))

                    val currentReq = requests.getOrNull(requestIndex)
                    val sourceLabel = listOfNotNull(
                        currentReq?.siteName?.takeIf { it.isNotBlank() },
                        currentReq?.sourceName?.takeIf { it.isNotBlank() },
                        currentReq?.lineName?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ").ifBlank { "默认线路" }

                    val rows = listOf(
                        "片源" to "(${requestIndex + 1}/${requests.size}) $sourceLabel",
                        "倍速" to "${playerState.playbackSpeed}x",
                        "画面" to playerState.displayMode.label,
                        "音轨" to (metadata.audioTracks.firstOrNull { it.isSelected == true }?.shortLabel ?: "默认"),
                        "字幕" to (metadata.subtitleTracks.firstOrNull { it.isSelected == true }?.shortLabel ?: "关闭"),
                        "快进步长" to "${seekStepMs / 1000} 秒",
                    )
                    rows.forEachIndexed { index, (label, value) ->
                        val focused = index == settingsFocus
                        Row(
                            modifier = Modifier
                                .background(if (focused) Color(0xFF22406B) else Color.Transparent)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(
                                text = if (focused) "▶ $label" else "  $label",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (focused) Color.White else Color.White.copy(alpha = 0.7f),
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFF7FD1FF),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "上下 选择 · 左右 调整 · 确定 下一档 · 返回 收起",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                }
            }
        }
    }
}

@Composable
private fun VodOsdChip(
    label: String,
    active: Boolean = false,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (active) Color.White else Color.White.copy(alpha = 0.75f),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Color(0xFF22406B) else Color(0x66000000))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}