package top.yogiczy.mytv.tv.ui.screen.vod

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.VodSourceMemory
import top.yogiczy.mytv.core.data.entities.vod.VodSkipMarkers
import top.yogiczy.mytv.core.data.entities.vod.VodSkipRules
import top.yogiczy.mytv.core.util.utils.toHeaders
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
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

private fun formatSpeed(bps: Long): String = when {
    bps >= 1_000_000L -> String.format(Locale.US, "%.1f MB/s", bps / 1_000_000.0)
    bps >= 1_000L -> String.format(Locale.US, "%.0f KB/s", bps / 1_000.0)
    else -> ""
}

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
    val playerState = rememberVideoPlayerState(forceCore = Configs.VideoPlayerCore.MEDIA3)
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

    // ---- 底部控制坞：0 播放 / 1 片源 / 2 选集 / 3 设置 ----
    var dockOpen by remember { mutableStateOf(false) }
    var dockTab by remember { mutableIntStateOf(0) }
    var dockInPanel by remember { mutableStateOf(false) }
    val settingsOpen = dockOpen && dockTab == 3
    val sourcePanelOpen = dockOpen && dockTab == 1
    val episodePanelOpen = dockOpen && dockTab == 2
    var settingsFocus by remember { mutableIntStateOf(0) }
    var sourcePanelFocus by remember { mutableIntStateOf(0) }
    var episodePanelFocus by remember { mutableIntStateOf(0) }
    // 音轨/字幕选择面板：0 关闭，1 音轨，2 字幕
    var trackPickerKind by remember { mutableIntStateOf(0) }
    var trackPickerFocus by remember { mutableIntStateOf(0) }
    // 自动换源 / 切换音轨字幕的短暂提示
    var autoSwitchNotice by remember { mutableStateOf<String?>(null) }
    var autoSwitchNoticeToken by remember { mutableIntStateOf(0) }
    var trackNotice by remember { mutableStateOf<String?>(null) }
    var trackNoticeToken by remember { mutableIntStateOf(0) }
    // 源异常后不要立刻切走：给缓冲/重连留出时间，并明确显示倒计时
    var autoSwitchAt by remember { mutableLongStateOf(0L) }

    /** 起播前的轻量测速结果（字节/秒）；播放中拿到内核速率后以内核为准 */
    var probeBps by remember { mutableLongStateOf(0L) }
    var bufferingSince by remember { mutableLongStateOf(0L) }
    // 片尾自动下一集倒计时（秒）；null = 未触发，可按返回取消
    var endCountdown by remember { mutableStateOf<Int?>(null) }
    var autoNextCancelled by remember { mutableStateOf(false) }
    // 片头/片尾标记：按剧集 key 保存；跳过动作每集每线路只做一次
    var skipMarkers by remember { mutableStateOf<VodSkipMarkers?>(null) }
    var introSkippedUrl by remember { mutableStateOf<String?>(null) }
    var outroSkippedUrl by remember { mutableStateOf<String?>(null) }
    var markerPickerOpen by remember { mutableStateOf(false) }
    var markerPickerFocus by remember { mutableIntStateOf(0) }
    var markerNotice by remember { mutableStateOf<String?>(null) }
    var markerNoticeToken by remember { mutableIntStateOf(0) }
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
        val resumeFrom = VodPlaySession.resumeTargetFor(
            currentPositionMs = playerState.currentPosition,
            requestStartMs = requests.getOrNull(requestIndex)?.startPositionMs ?: 0L,
            switchSeekMs = switchSeekMs,
        )
        switchSeekMs = resumeFrom
        requestIndex = index
        autoSwitchAt = 0L
        bufferingSince = 0L
        showControls()
        return true
    }

    fun switchToNextAlternate(): Boolean = switchTo(requestIndex + 1)

    /** 自动换源后给用户明确反馈，避免误以为点错或进度丢失 */
    fun notifyAutoSwitch() {
        val switched = requests.getOrNull(requestIndex)
        val name = switched?.sourceName?.takeIf { it.isNotBlank() } ?: "下一条线路"
        autoSwitchNotice = "当前源不可用，已自动切换：$name"
        autoSwitchNoticeToken += 1
        showControls()
    }

    fun notifyTrack(text: String) {
        trackNotice = text
        trackNoticeToken += 1
        showControls()
    }

    fun notifyMarker(text: String) {
        markerNotice = text
        markerNoticeToken += 1
        showControls()
    }

    /** 保存当前剧集的片头/片尾标记；空标记会从列表里移除 */
    fun persistMarkers(next: VodSkipMarkers) {
        val key = requests.getOrNull(requestIndex)?.historyKey ?: return
        val stored = next.copy(key = key, updatedAt = System.currentTimeMillis())
        Configs.recordVodSkipMarkers(stored)
        skipMarkers = Configs.vodSkipMarkersFor(key)
        introSkippedUrl = null
        outroSkippedUrl = null
    }

    /**
     * 源异常后延迟换源。短时间卡住可能只是网速抖动，先显示倒计时并继续缓冲；
     * 到点仍没恢复才真正切到下一条线路。
     */
    fun scheduleAutoSwitch(reason: String, delayMs: Long) {
        if (autoSwitchAt > 0L) return
        if (requestIndex + 1 > requests.lastIndex) {
            autoSwitchNotice = "$reason，且没有更多备用线路"
            autoSwitchNoticeToken += 1
            showControls()
            return
        }
        val seconds = (delayMs / 1000L).coerceAtLeast(1L)
        autoSwitchAt = System.currentTimeMillis() + delayMs
        autoSwitchNotice = "$reason，${seconds} 秒后自动换源（按确定立即切换）"
        autoSwitchNoticeToken += 1
        showControls()
    }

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
        autoSwitchAt = 0L
        bufferingSince = 0L
        endCountdown = null
        autoNextCancelled = false
        showControls()
        return true
    }

    /** 当前线路播完后自动连播下一集（同线路） */
    fun advanceToNextEpisode(): Boolean = playUpNext(0)

    fun closePanels() {
        dockInPanel = false
        trackPickerKind = 0
    }

    fun resetDockFocus(tab: Int) {
        trackPickerKind = 0
        when (tab) {
            1 -> sourcePanelFocus = VodPlaySession.sourceOptions(requests)
                .indexOfFirst { requestIndex in it.indices }
                .coerceAtLeast(0)
            2 -> episodePanelFocus = 0
            3 -> settingsFocus = 0
        }
    }

    BackHandler {
        if (markerPickerOpen) {
            markerPickerOpen = false
            showControls()
            return@BackHandler
        }
        if (trackPickerKind != 0) {
            trackPickerKind = 0
            showControls()
            return@BackHandler
        }
        if (endCountdown != null) {
            autoNextCancelled = true
            endCountdown = null
            showControls()
            return@BackHandler
        }
        if (dockOpen) {
            if (dockInPanel) {
                dockInPanel = false
            } else {
                dockOpen = false
            }
            showControls()
            return@BackHandler
        }
        saveProgress()
        onBackPressed()
    }

    // 播放失败/卡住：先判断是不是「正常播完」，否则再换源/换线
    LaunchedEffect(Unit) {
        // 起播就绪：把「这部片在这个源能播」记下来，下次详情页优先用它
        playerState.onReady {
            active?.let { req ->
                runCatching {
                    VodSourceMemory.recordSuccess(
                        title = req.title,
                        type = VodType.fromKey(req.typeKey),
                        result = VodPlayResult(
                            sourceName = req.sourceName,
                            siteName = req.siteName,
                            name = req.title,
                        ),
                        latencyMs = 0L,
                    )
                }
            }
        }
        playerState.onError {
            val duration = playerState.duration
            val position = maxOf(playerState.currentPosition, lastKnownPosition)
            val ended = duration > 0L && position >= duration * 9 / 10
            if (!(ended && advanceToNextEpisode())) {
                scheduleAutoSwitch("当前源播放失败", 8_000L)
            }
        }
        playerState.onInterrupt {
            val duration = playerState.duration
            val position = maxOf(playerState.currentPosition, lastKnownPosition)
            val ended = duration > 0L && position >= duration * 9 / 10
            if (!(ended && advanceToNextEpisode())) {
                scheduleAutoSwitch("当前源连接中断", 8_000L)
            }
        }
    }

    // 缓冲看门狗：连续 20 秒没有重新播放才判定源不可用，避免网速慢时几秒就换走
    LaunchedEffect(active?.url) {
        if (active == null) return@LaunchedEffect
        bufferingSince = 0L
        while (true) {
            delay(1_000L)
            val now = System.currentTimeMillis()
            if (playerState.isBuffering && !playerState.isPlaying) {
                if (bufferingSince == 0L) bufferingSince = now
                if (now - bufferingSince >= 20_000L) {
                    scheduleAutoSwitch("缓冲超过 20 秒", 3_000L)
                }
            } else {
                bufferingSince = 0L
                if (playerState.isPlaying && autoSwitchAt > 0L) {
                    autoSwitchAt = 0L
                    autoSwitchNotice = "已恢复播放"
                    autoSwitchNoticeToken += 1
                }
            }
        }
    }

    // 延迟换源倒计时
    LaunchedEffect(autoSwitchAt) {
        val at = autoSwitchAt
        if (at <= 0L) return@LaunchedEffect
        while (true) {
            val left = at - System.currentTimeMillis()
            if (left <= 0L) break
            delay(500L)
        }
        if (autoSwitchAt == at) {
            autoSwitchAt = 0L
            if (switchToNextAlternate()) notifyAutoSwitch()
        }
    }

    LaunchedEffect(active?.url) {
        val req = active ?: return@LaunchedEffect
        playerState.prepare(ChannelLine(url = req.url))
        playerState.play()
        // 内核重建/换线路后重新下发倍速，避免设置丢失
        playerState.setSpeed(playerState.playbackSpeed)
    }

    // 起播前 Media3 还没吐统计数据，先对媒体地址做一次 1.5s / 256KB 的短测速，
    // 让遮罩从第一帧就有「↓ x KB/s」这种可感知的反馈。
    LaunchedEffect(active?.url) {
        val url = active?.url ?: return@LaunchedEffect
        probeBps = 0L
        probeBps = probeDownloadBps(url)
        android.util.Log.d("VodPlayer", "probe speed=" + (probeBps / 1000) + "KB/s")
    }

    // 便于回归：缓冲时打一条当前速率（内核值优先，其次测速值）
    LaunchedEffect(playerState.isBuffering) {
        if (!playerState.isBuffering) return@LaunchedEffect
        kotlinx.coroutines.delay(600L)
        val bps = playerState.downloadBps.takeIf { it > 0L } ?: probeBps
        android.util.Log.d("VodPlayer", "buffering speed=" + (bps / 1000) + "KB/s")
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

    // 剧集切换后重新读取该剧的片头/片尾标记
    LaunchedEffect(active?.historyKey) {
        val key = active?.historyKey ?: return@LaunchedEffect
        skipMarkers = Configs.vodSkipMarkersFor(key)
        introSkippedUrl = null
        outroSkippedUrl = null
        markerPickerOpen = false
        markerPickerFocus = 0
    }

    // 自动跳过片头：只在该集第一次进入片头区间时跳一次，用户手动拖回去不再强制
    LaunchedEffect(
        playerState.currentPosition,
        playerState.duration,
        requestIndex,
        skipMarkers,
    ) {
        val req = active ?: return@LaunchedEffect
        if (!Configs.vodAutoSkipMarkers) return@LaunchedEffect
        if (playerState.duration <= 0L) return@LaunchedEffect
        if (introSkippedUrl == req.url) return@LaunchedEffect
        val markers = skipMarkers ?: return@LaunchedEffect
        val position = playerState.currentPosition
        val target = VodSkipRules.introTarget(position, markers) ?: return@LaunchedEffect
        introSkippedUrl = req.url
        playerState.seekTo(target)
        notifyMarker("已跳过片头 ${formatPlaybackPosition(target)}")
    }

    LaunchedEffect(active?.url) {
        if (active == null) return@LaunchedEffect
        while (true) {
            delay(5_000)
            if (playerState.isPlaying) saveProgress()
        }
    }

    // 播完自动下一集：先显示 3 秒倒计时，可被返回键取消
    LaunchedEffect(active?.url) {
        if (active == null) return@LaunchedEffect
        lastKnownPosition = 0L
        lastPositionChangeAt = System.currentTimeMillis()
        endCountdown = null
        autoNextCancelled = false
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

            // 自动跳过片尾：到达片尾起点直接连播下一集（没有下一集就只提示一次）
            val markers = skipMarkers
            val currentUrl = active?.url
            if (
                Configs.vodAutoSkipMarkers &&
                currentUrl != null &&
                outroSkippedUrl != currentUrl &&
                VodSkipRules.shouldSkipOutro(lastKnownPosition, markers)
            ) {
                outroSkippedUrl = currentUrl
                if (advanceToNextEpisode()) return@LaunchedEffect
                notifyMarker("已到片尾，当前没有下一集")
            }

            // 有些源的元数据时长比实际内容长：播到实际结尾会停住不动，
            // 这时不能只等 position 到 duration，否则永远不触发下一集。
            val nearEnd = lastKnownPosition >= duration * 9 / 10
            val stalledAtEnd = nearEnd && now - lastPositionChangeAt >= 8_000L
            if (lastKnownPosition >= duration - 2_000L || stalledAtEnd) {
                val current = requests.getOrNull(requestIndex)
                if (current?.upNext?.isNotEmpty() == true) {
                    if (!autoNextCancelled && endCountdown == null) {
                        endCountdown = 3
                        showControls()
                    }
                } else if (advanceToNextEpisode()) {
                    return@LaunchedEffect
                }
            }
        }
    }

    // 片尾倒计时：每秒递减，到 0 自动切到下一集
    LaunchedEffect(endCountdown, active?.url) {
        val count = endCountdown ?: return@LaunchedEffect
        if (active == null) return@LaunchedEffect
        if (count <= 0) {
            endCountdown = null
            if (!autoNextCancelled) advanceToNextEpisode()
            return@LaunchedEffect
        }
        showControls()
        delay(1_000)
        if (endCountdown == count) endCountdown = count - 1
    }

    LaunchedEffect(autoSwitchNoticeToken) {
        if (autoSwitchNotice == null) return@LaunchedEffect
        delay(3_500)
        autoSwitchNotice = null
    }

    LaunchedEffect(trackNoticeToken) {
        if (trackNotice == null) return@LaunchedEffect
        delay(2_500)
        trackNotice = null
    }

    LaunchedEffect(markerNoticeToken) {
        if (markerNotice == null) return@LaunchedEffect
        delay(2_500)
        markerNotice = null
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
        dockOpen,
    ) {
        if (!playerState.isPlaying || dockOpen) {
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
    // 片源面板按站点归并：同 sourceName 多条线路只算一个可选项
    val sourceOptions = VodPlaySession.sourceOptions(requests)

    // ---- 设置面板项：值 + 左右键切换动作（参考 izuko-tv 播放页下拉设置） ----
    val speedOptions = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    val displayModes = VideoPlayerDisplayMode.entries
    val metadata = playerState.metadata
    val isPlaying = playerState.isPlaying

    fun applyAudioTrack(index: Int) {
        val track = metadata.audioTracks.getOrNull(index) ?: return
        playerState.selectAudioTrack(track)
        notifyTrack("音轨：${track.shortLabel.ifBlank { "音轨 ${index + 1}" }}")
    }

    fun applySubtitleTrack(pickerIndex: Int) {
        if (pickerIndex <= 0) {
            playerState.selectSubtitleTrack(null)
            notifyTrack("字幕：关闭")
            return
        }
        val index = pickerIndex - 1
        val track = metadata.subtitleTracks.getOrNull(index) ?: return
        playerState.selectSubtitleTrack(track)
        notifyTrack("字幕：${track.shortLabel.ifBlank { "字幕 ${index + 1}" }}")
    }

    fun openTrackPicker(kind: Int) {
        if (kind == 1) {
            if (metadata.audioTracks.isEmpty()) {
                notifyTrack("未发现可切换音轨")
                return
            }
            trackPickerFocus = metadata.audioTracks.indexOfFirst { it.isSelected == true }.coerceAtLeast(0)
        } else {
            val selected = metadata.subtitleTracks.indexOfFirst { it.isSelected == true }
            trackPickerFocus = if (selected >= 0) selected + 1 else 0
        }
        trackPickerKind = kind
        showControls()
    }

    fun adjustSetting(delta: Int) {
        showControls()
        when (settingsFocus) {
            0 -> { // 快速换源：按站点切换，同站点多线路只算一个可选项
                val options = VodPlaySession.sourceOptions(requests)
                if (options.isEmpty()) return
                val currentOpt = options.indexOfFirst { requestIndex in it.indices }.coerceAtLeast(0)
                val targetOpt = (currentOpt + delta).coerceIn(0, options.lastIndex)
                val option = options.getOrNull(targetOpt) ?: return
                val target = VodPlaySession.primaryIndexFor(option, requestIndex)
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
            3 -> { // 音轨：真正调内核切换并同步 OSD
                val tracks = metadata.audioTracks
                if (tracks.isEmpty()) {
                    notifyTrack("未发现可切换音轨")
                    return
                }
                val idx = tracks.indexOfFirst { it.isSelected == true }.takeIf { it >= 0 } ?: 0
                applyAudioTrack((idx + delta).coerceIn(0, tracks.lastIndex))
            }
            4 -> { // 字幕轨
                val tracks = metadata.subtitleTracks
                if (tracks.isEmpty() && delta > 0) {
                    notifyTrack("当前视频没有字幕轨")
                    return
                }
                val idx = tracks.indexOfFirst { it.isSelected == true }.takeIf { it >= 0 } ?: 0
                applySubtitleTrack(
                    if (tracks.isEmpty()) 0
                    else (idx + delta).coerceIn(0, tracks.lastIndex) + 1
                )
            }
            5 -> { // 快进步长
                seekStepIndex = (seekStepIndex + delta).coerceIn(0, SEEK_STEPS_MS.lastIndex)
            }
        }
    }

    /** 片头片尾标记面板的 4 个动作：片头起点/终点、片尾起点、清除 */
    fun executeMarkerAction(index: Int) {
        val key = requests.getOrNull(requestIndex)?.historyKey ?: return
        val position = playerState.currentPosition
        if (position <= 0L) {
            notifyMarker("请先播放到要标记的位置")
            return
        }
        val base = skipMarkers?.copy(key = key) ?: VodSkipMarkers(key = key)
        when (index) {
            0 -> {
                if (base.introEndMs > 0L && position >= base.introEndMs) {
                    notifyMarker("片头起点需早于终点")
                    return
                }
                persistMarkers(base.copy(introStartMs = position))
                notifyMarker("片头起点：${formatPlaybackPosition(position)}")
            }
            1 -> {
                if (base.introStartMs > 0L && position <= base.introStartMs) {
                    notifyMarker("片头终点需晚于起点")
                    return
                }
                persistMarkers(base.copy(introEndMs = position))
                notifyMarker("片头终点：${formatPlaybackPosition(position)}")
            }
            2 -> {
                persistMarkers(base.copy(outroStartMs = position))
                notifyMarker("片尾起点：${formatPlaybackPosition(position)}")
            }
            3 -> {
                Configs.removeVodSkipMarkers(key)
                skipMarkers = null
                introSkippedUrl = null
                outroSkippedUrl = null
                notifyMarker("已清除片头片尾标记")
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

                // 底部控制坞：先选播放/片源/选集/设置，再进入对应列表
                if (dockOpen) {
                    if (!dockInPanel) {
                        when (key) {
                            Key.DirectionLeft -> {
                                dockTab = (dockTab + 3) % 4
                                resetDockFocus(dockTab)
                            }
                            Key.DirectionRight -> {
                                dockTab = (dockTab + 1) % 4
                                resetDockFocus(dockTab)
                            }
                            Key.DirectionDown -> {
                                if (dockTab == 0) {
                                    dockTab = 1
                                    resetDockFocus(dockTab)
                                } else {
                                    dockInPanel = true
                                }
                            }
                            Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                if (dockTab == 0) {
                                    if (isPlaying) playerState.pause() else playerState.play()
                                } else {
                                    dockInPanel = true
                                }
                            }
                            Key.Menu, Key.Back -> {
                                dockOpen = false
                                dockInPanel = false
                                trackPickerKind = 0
                            }
                            else -> {}
                        }
                        showControls()
                        return@onKeyEvent true
                    }

                    when (dockTab) {
                        1 -> {
                            val options = VodPlaySession.sourceOptions(requests)
                            val last = (options.size - 1).coerceAtLeast(0)
                            when (key) {
                                Key.DirectionUp ->
                                    sourcePanelFocus = (sourcePanelFocus - 1).coerceIn(0, last)
                                Key.DirectionDown ->
                                    sourcePanelFocus = (sourcePanelFocus + 1).coerceIn(0, last)
                                Key.DirectionLeft -> {
                                    dockTab = 2
                                    resetDockFocus(dockTab)
                                }
                                Key.DirectionRight -> {
                                    dockTab = 3
                                    resetDockFocus(dockTab)
                                }
                                Key.DirectionCenter, Key.Enter -> {
                                    val option = options.getOrNull(sourcePanelFocus)
                                    if (option != null) {
                                        val target = VodPlaySession.primaryIndexFor(option, requestIndex)
                                        switchTo(target)
                                        sourcePanelFocus = VodPlaySession.sourceOptions(requests)
                                            .indexOfFirst { requestIndex in it.indices }
                                            .coerceAtLeast(0)
                                    }
                                }
                                Key.Menu, Key.Back -> dockInPanel = false
                                else -> {}
                            }
                        }

                        2 -> {
                            val maxIndex = requests.getOrNull(requestIndex)?.upNext?.size ?: 0
                            when (key) {
                                Key.DirectionUp ->
                                    episodePanelFocus = (episodePanelFocus - 1).coerceAtLeast(0)
                                Key.DirectionDown ->
                                    episodePanelFocus = (episodePanelFocus + 1).coerceAtMost(maxIndex)
                                Key.DirectionLeft -> {
                                    dockTab = 1
                                    resetDockFocus(dockTab)
                                }
                                Key.DirectionRight -> {
                                    dockTab = 3
                                    resetDockFocus(dockTab)
                                }
                                Key.DirectionCenter, Key.Enter -> {
                                    if (episodePanelFocus > 0) playUpNext(episodePanelFocus - 1)
                                    dockInPanel = false
                                }
                                Key.Menu, Key.Back -> dockInPanel = false
                                else -> {}
                            }
                        }

                        3 -> {
                            if (markerPickerOpen) {
                                when (key) {
                                    Key.DirectionUp, Key.DirectionLeft ->
                                        markerPickerFocus = (markerPickerFocus - 1).coerceIn(0, 4)
                                    Key.DirectionDown, Key.DirectionRight ->
                                        markerPickerFocus = (markerPickerFocus + 1).coerceIn(0, 4)
                                    Key.DirectionCenter, Key.Enter, Key.Spacebar ->
                                        if (markerPickerFocus >= 4) markerPickerOpen = false
                                        else executeMarkerAction(markerPickerFocus)
                                    Key.Back, Key.Menu -> markerPickerOpen = false
                                    else -> {}
                                }
                            } else if (trackPickerKind != 0) {
                                val count = if (trackPickerKind == 1) {
                                    metadata.audioTracks.size
                                } else {
                                    metadata.subtitleTracks.size + 1
                                }.coerceAtLeast(1)
                                when (key) {
                                    Key.DirectionUp, Key.DirectionLeft ->
                                        trackPickerFocus = (trackPickerFocus - 1).coerceIn(0, count - 1)
                                    Key.DirectionDown, Key.DirectionRight ->
                                        trackPickerFocus = (trackPickerFocus + 1).coerceIn(0, count - 1)
                                    Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                        if (trackPickerKind == 1) applyAudioTrack(trackPickerFocus)
                                        else applySubtitleTrack(trackPickerFocus)
                                        trackPickerKind = 0
                                    }
                                    Key.Back, Key.Menu -> trackPickerKind = 0
                                    else -> {}
                                }
                            } else {
                                when (key) {
                                    Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                        if (settingsFocus == 3) openTrackPicker(1)
                                        else if (settingsFocus == 4) openTrackPicker(2)
                                        else if (settingsFocus == 6) {
                                            markerPickerFocus = 0
                                            markerPickerOpen = true
                                        } else adjustSetting(1)
                                    }
                                    Key.DirectionLeft -> adjustSetting(-1)
                                    Key.DirectionRight -> adjustSetting(1)
                                    Key.DirectionUp -> settingsFocus = (settingsFocus - 1 + 7) % 7
                                    Key.DirectionDown -> settingsFocus = (settingsFocus + 1) % 7
                                    Key.Menu, Key.Back -> dockInPanel = false
                                    else -> {}
                                }
                            }
                        }
                    }
                    showControls()
                    return@onKeyEvent true
                }

                // 片尾倒计时：确定立即播下一集，返回取消自动连播
                if (endCountdown != null) {
                    when (key) {
                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                            endCountdown = null
                            advanceToNextEpisode()
                        }
                        Key.Back -> {
                            autoNextCancelled = true
                            endCountdown = null
                        }
                        else -> {}
                    }
                    showControls()
                    return@onKeyEvent true
                }

                if (autoSwitchAt > 0L) {
                    when (key) {
                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                            autoSwitchAt = 0L
                            if (switchToNextAlternate()) notifyAutoSwitch()
                            showControls()
                            return@onKeyEvent true
                        }
                        else -> {}
                    }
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
                        dockOpen = true
                        dockTab = 1
                        dockInPanel = true
                        resetDockFocus(1)
                        showControls()
                        true
                    }

                    Key.DirectionDown -> {
                        dockOpen = true
                        dockTab = 2
                        dockInPanel = true
                        resetDockFocus(2)
                        showControls()
                        true
                    }

                    Key.Menu -> {
                        dockOpen = true
                        dockTab = 0
                        dockInPanel = false
                        trackPickerKind = 0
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(modifier = Modifier.width(36.dp).height(36.dp))
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "正在加载 ${req.title}…",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "线路 ${requestIndex + 1}/${requests.size} · 加载慢会自动换源",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.55f),
                        )
                    }
                }
            },
        )

        // OSD 淡入淡出：收起时不占焦点、不透事件交给播放器
        val controlsAlphaInt by animateIntAsState(
            targetValue = if (controlsVisible || dockOpen) 1000 else 0,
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
                Text(
                    text = "音轨 ${
                        metadata.audioTracks.firstOrNull { it.isSelected == true }?.shortLabel
                            ?.ifBlank { null } ?: "默认"
                    } · 字幕 ${
                        metadata.subtitleTracks.firstOrNull { it.isSelected == true }?.shortLabel
                            ?.ifBlank { null } ?: "关闭"
                    }",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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

        // 缓冲提示：明确区分「正在加载/网速慢」与「源不可用」
        if (playerState.isBuffering && playerState.error == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xAA000000), RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.width(26.dp).height(26.dp))
                    Column {
                        Text(
                            text = if (autoSwitchAt > 0L) "缓冲较慢，准备自动换源…" else "正在加载中…",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                        )
                        val speedBps = playerState.downloadBps.takeIf { it > 0L } ?: probeBps
                        val speedLabel = formatSpeed(speedBps).takeIf { it.isNotBlank() }
                            ?.let { "↓ $it" } ?: "↓ 测速中…"
                        val details = buildList {
                            add(speedLabel)
                            if (playerState.bufferedDurationMs > 0L) {
                                add("已缓冲 ${playerState.bufferedDurationMs / 1000}s")
                            }
                            if (playerState.videoHeight > 0) {
                                add("${playerState.videoHeight}P")
                            }
                            add("线路 ${requestIndex + 1}/${requests.size.coerceAtLeast(1)}")
                        }
                        if (details.isNotEmpty()) {
                            Text(
                                text = details.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                            )
                        }
                    }
                }
            }
        }

        // 自动换源提示：明确告知用户不是误触/丢进度
        autoSwitchNotice?.let { notice ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 112.dp)
                    .background(Color(0xDD0B1020), RoundedCornerShape(10.dp))
                    .padding(horizontal = 22.dp, vertical = 12.dp),
            ) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
        }

        // 音轨/字幕切换提示
        trackNotice?.let { notice ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 164.dp)
                    .background(Color(0xCC1A2A44), RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB9E4FF),
                )
            }
        }

        // 片尾自动下一集倒计时（可取消）
        endCountdown?.let { count ->
            val nextTitle = requests.getOrNull(requestIndex)?.upNext?.firstOrNull()
                ?.episodeName?.takeIf { it.isNotBlank() } ?: "下一集"
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 190.dp)
                    .background(Color(0xE60B1020), RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${count.coerceAtLeast(1)} 秒后自动播放下一集",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFFFE082),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "$nextTitle · 确定 立即播放 · 返回 取消",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.75f),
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
                VodDockTab(
                    label = if (isPlaying) "暂停" else "播放",
                    active = dockOpen && dockTab == 0,
                    focused = dockOpen && !dockInPanel && dockTab == 0,
                    onClick = {
                        dockOpen = true
                        dockTab = 0
                        dockInPanel = false
                        showControls()
                    },
                )
                VodDockTab(
                    label = "片源 ${sourceOptions.size}",
                    active = dockOpen && dockTab == 1,
                    focused = dockOpen && !dockInPanel && dockTab == 1,
                    onClick = {
                        dockOpen = true
                        dockTab = 1
                        dockInPanel = true
                        resetDockFocus(1)
                        showControls()
                    },
                )
                VodDockTab(
                    label = "选集 ${
                        ((requests.getOrNull(requestIndex)?.upNext?.size ?: 0) + 1)
                    }",
                    active = dockOpen && dockTab == 2,
                    focused = dockOpen && !dockInPanel && dockTab == 2,
                    onClick = {
                        dockOpen = true
                        dockTab = 2
                        dockInPanel = true
                        resetDockFocus(2)
                        showControls()
                    },
                )
                VodDockTab(
                    label = "设置",
                    active = dockOpen && dockTab == 3,
                    focused = dockOpen && !dockInPanel && dockTab == 3,
                    onClick = {
                        dockOpen = true
                        dockTab = 3
                        dockInPanel = true
                        resetDockFocus(3)
                        showControls()
                    },
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "菜单 打开控制栏 · 左右 切换 · 下 进入列表 · 确定 选择",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.55f),
                )
            }
        }

        // ---- 底部片源面板：控制坞选中「片源」后展开，换源保留当前进度 ----
        if (sourcePanelOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 24.dp, end = 24.dp, bottom = 150.dp)
                    .background(Color(0xEE0B1020), RoundedCornerShape(14.dp))
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier.width(820.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "片源 ${sourceOptions.size} 个站点",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFF7FD1FF),
                    )
                    Text(
                        "按站点归并（同站点多线路合并为一项）· 上下选择 · 确定换源（保留进度）",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                    LazyColumn(
                        modifier = Modifier.height(300.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items((0 until sourceOptions.size).toList(), key = { it }) { index ->
                            val option = sourceOptions[index]
                            val focused = index == sourcePanelFocus
                            val active = requestIndex in option.indices
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (focused) Color(0xFF22406B) else Color.Transparent)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    if (active) "●" else " ",
                                    color = Color(0xFF7FD1FF),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val episodeName = option.indices
                                        .mapNotNull { requests.getOrNull(it)?.episodeName }
                                        .firstOrNull { it.isNotBlank() }
                                        .orEmpty()
                                    val siteNote = option.siteName
                                        .takeIf { it.isNotBlank() && it != option.sourceName }
                                        ?.let { "站点 $it" }
                                    Text(
                                        text = listOfNotNull(siteNote, episodeName.takeIf { it.isNotBlank() })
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

        // ---- 选集面板（下键）：当前集 + 同线路后续剧集 ----
        if (episodePanelOpen) {
            val current = requests.getOrNull(requestIndex)
            val upNext = current?.upNext.orEmpty()
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 24.dp, end = 24.dp, bottom = 150.dp)
                    .background(Color(0xEE0B1020), RoundedCornerShape(14.dp))
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier.width(820.dp),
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
                        modifier = Modifier.height(300.dp),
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

        // ---- 底部播放设置面板：控制坞选中「设置」后展开 ----
        if (settingsOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 24.dp, end = 24.dp, bottom = 150.dp)
                    .background(Color(0xEE0B1020), RoundedCornerShape(14.dp))
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier.width(820.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (markerPickerOpen) {
                        Text(
                            "片头片尾",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(0xFF7FD1FF),
                        )
                        val markers = skipMarkers
                        Text(
                            text = buildString {
                                append("片头 ")
                                if (markers?.hasIntro == true) {
                                    append(formatPlaybackPosition(markers.introStartMs))
                                    append(" - ")
                                    append(formatPlaybackPosition(markers.introEndMs))
                                } else {
                                    append("未标记")
                                }
                                append("  ·  片尾 ")
                                if (markers?.hasOutro == true) {
                                    append(formatPlaybackPosition(markers.outroStartMs))
                                } else {
                                    append("未标记")
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                        val position = playerState.currentPosition
                        val actions = listOf(
                            "标记片头起点（当前 ${formatPlaybackPosition(position)}）",
                            "标记片头终点（当前 ${formatPlaybackPosition(position)}）",
                            "标记片尾起点（当前 ${formatPlaybackPosition(position)}）",
                            "清除标记",
                            "关闭",
                        )
                        actions.forEachIndexed { index, label ->
                            val focused = index == markerPickerFocus
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (focused) Color(0xFF22406B) else Color.Transparent)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = if (focused) "▶" else " ",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFF7FD1FF),
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (focused) Color.White else Color.White.copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "先播到片头结束处标记终点，再拖到片尾处标记片尾 · 上下 选择 · 确定 执行 · 返回 收起",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.55f),
                        )
                    } else if (trackPickerKind != 0) {
                        val title = if (trackPickerKind == 1) "选择音轨" else "选择字幕"
                        Text(title, style = MaterialTheme.typography.titleMedium, color = Color(0xFF7FD1FF))
                        val choices: List<Pair<String, Boolean>> = if (trackPickerKind == 1) {
                            metadata.audioTracks.mapIndexed { index, track ->
                                track.shortLabel.ifBlank { "音轨 ${index + 1}" } to (track.isSelected == true)
                            }
                        } else {
                            listOf(
                                "关闭字幕" to metadata.subtitleTracks.none { it.isSelected == true }
                            ) + metadata.subtitleTracks.mapIndexed { index, track ->
                                track.shortLabel.ifBlank { "字幕 ${index + 1}" } to (track.isSelected == true)
                            }
                        }
                        if (choices.isEmpty()) {
                            Text(
                                "当前视频未检测到可选轨道",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.6f),
                            )
                        }
                        choices.forEachIndexed { index, (label, selected) ->
                            val focused = index == trackPickerFocus
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (focused) Color(0xFF22406B) else Color.Transparent)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = if (focused) "▶" else " ",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFF7FD1FF),
                                )
                                Text(
                                    text = label + if (selected) "  ✓" else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (focused) Color.White else Color.White.copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "上下 选择 · 确定 切换 · 返回 收起列表",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.55f),
                        )
                    } else {
                        Text("播放设置", style = MaterialTheme.typography.titleMedium, color = Color(0xFF7FD1FF))

                        val currentReq = requests.getOrNull(requestIndex)
                        val currentOptionIndex = sourceOptions.indexOfFirst { requestIndex in it.indices }
                            .coerceAtLeast(0)
                        val sourceLabel = listOfNotNull(
                            currentReq?.siteName?.takeIf { it.isNotBlank() },
                            currentReq?.sourceName?.takeIf { it.isNotBlank() },
                            currentReq?.lineName?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ").ifBlank { "默认线路" }

                        val audioTracks = metadata.audioTracks
                        val subtitleTracks = metadata.subtitleTracks
                        val audioValue = audioTracks.firstOrNull { it.isSelected == true }?.shortLabel
                            ?.ifBlank { null }
                            ?: if (audioTracks.isEmpty()) "默认" else audioTracks.first().shortLabel.ifBlank { "默认" }
                        val subtitleValue = subtitleTracks.firstOrNull { it.isSelected == true }?.shortLabel
                            ?.ifBlank { null } ?: "关闭"

                        val markerValue = skipMarkers?.let { m ->
                            buildList {
                                if (m.hasIntro) add("片头已标记")
                                if (m.hasOutro) add("片尾已标记")
                            }.joinToString(" · ").ifBlank { null }
                        } ?: "未标记"

                        val rows = listOf(
                            "片源" to "(${currentOptionIndex + 1}/${sourceOptions.size}) $sourceLabel",
                            "倍速" to "${playerState.playbackSpeed}x",
                            "画面" to playerState.displayMode.label,
                            "音轨" to "$audioValue（${audioTracks.size}）",
                            "字幕" to "$subtitleValue（${subtitleTracks.size}）",
                            "快进步长" to "${seekStepMs / 1000} 秒",
                            "片头片尾" to markerValue,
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
                            text = "上下 选择 · 左右 调整 · 音轨/字幕/片头片尾 确定 打开列表 · 返回 收起",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.55f),
                        )
                    }
                }
            }
        }

        // 片头片尾标记提示（最后绘制，盖在设置面板之上）
        markerNotice?.let { notice ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 60.dp)
                    .background(Color(0xE62A2418), RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFFFE082),
                )
            }
        }

    }
}


/**
 * 起播前的轻量测速：只拉 256KB 或最多 1.5 秒，算一个近似的下载速率。
 *
 * 目的不是精确带宽，而是让遮罩在 Media3 吐出统计数据之前也能显示
 * 「↓ x KB/s」；和播放内核用同一套请求头（设置里的播放器 Headers），
 * 否则防盗链源会 403、测速永远为 0。失败返回 0，UI 不显示速率。
 */
private suspend fun probeDownloadBps(url: String): Long = withContext(Dispatchers.IO) {
    if (url.isBlank() || url.startsWith("webview://")) return@withContext 0L
    var connection: HttpURLConnection? = null
    var stream: InputStream? = null
    try {
        val startedAt = System.currentTimeMillis()
        val headers = runCatching { Configs.videoPlayerHeaders.toHeaders() }.getOrDefault(emptyMap())
        connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 1_500
            readTimeout = 1_500
            instanceFollowRedirects = true
            requestMethod = "GET"
            // 与 Media3/IJK 内核一致的请求头：不少采集站会校验 UA/Referer，不带就 403，测速一直是 0
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                setRequestProperty("User-Agent", "MyTV/1.0 (Android)")
            }
            setRequestProperty("Range", "bytes=0-262143")
        }
        connection.connect()
        val code = connection.responseCode
        if (code !in 200..299) {
            android.util.Log.d("VodPlayer", "probe http=" + code)
            return@withContext 0L
        }
        stream = connection.inputStream
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (total < 256L * 1024L) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (System.currentTimeMillis() - startedAt >= 1_500L) break
        }
        val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
        if (total <= 0L) 0L else total * 1_000L / elapsed
    } catch (ex: Exception) {
        android.util.Log.d("VodPlayer", "probe failed: " + (ex.message ?: ex.javaClass.simpleName))
        0L
    } finally {
        runCatching { stream?.close() }
        runCatching { connection?.disconnect() }
    }
}
@Composable
private fun VodDockTab(
    label: String,
    active: Boolean,
    focused: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = if (active || focused) Color.White else Color.White.copy(alpha = 0.75f),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    focused -> Color(0xFF7FD1FF)
                    active -> Color(0xFF22406B)
                    else -> Color(0x66000000)
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
