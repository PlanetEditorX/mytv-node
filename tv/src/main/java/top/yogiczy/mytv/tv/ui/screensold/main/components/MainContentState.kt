package top.yogiczy.mytv.tv.ui.screensold.main.components

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelFirstOrNull
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroupIdx
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelIdx
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelLastOrNull
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserve
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourcePriority
import top.yogiczy.mytv.core.data.utils.ChannelLineOrdering
import top.yogiczy.mytv.core.data.utils.ChannelUtil
import top.yogiczy.mytv.core.data.utils.Loggable
import top.yogiczy.mytv.core.util.utils.urlHost
import top.yogiczy.mytv.tv.ai.LiveMetrics
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.channelline.AllLinesFailPolicy
import top.yogiczy.mytv.tv.ui.screensold.channelline.ChannelLineSorter
import top.yogiczy.mytv.tv.ui.screensold.channelline.LineQuality
import top.yogiczy.mytv.tv.ui.screensold.channelline.LineQualityCache
import top.yogiczy.mytv.tv.ui.screensold.channelline.LineQualityProbe
import top.yogiczy.mytv.tv.ui.screensold.channelline.PreviewPromotePolicy
import top.yogiczy.mytv.tv.ui.screensold.channelline.StabilityTracker
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

@Stable
class MainContentState(
    private val coroutineScope: CoroutineScope,
    private val videoPlayerState: VideoPlayerState,
    private val channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    private val favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    private val settingsViewModel: SettingsViewModel,
) : Loggable("MainContentState") {
    private var _currentChannel by mutableStateOf(Channel())
    val currentChannel get() = _currentChannel

    /** 播放失败/卡住后的自动换源任务（防抖 + 退避） */
    private var autoSwitchJob: Job? = null
    private var retryStreak = 0

    /** 本轮失败循环里已试过的线路下标；多条线路时，所有候选都失败一轮才进入离线态。 */
    private val triedLineIdx = mutableSetOf<Int>()

    /** 「全部线路失败后切下一频道」本轮已失败的频道键；有频道播放成功或用户手动换台时清空。 */
    private val failedChannelsInRound = mutableSetOf<String>()

    /** 当前线路是否已经起播过 + 连续缓冲起始时间，用于识别「源带宽跟不上」的长时间缓冲 */
    private var lineEverReady = false
    private var bufferingSinceMs = 0L

    /**
     * 只有一条可用线路时的原地重载兜底次数上限。多条线路时不再按固定次数停，
     * 改为「每条候选线路都失败一轮」才进入离线态（黑屏 + 居中频道信息），
     * 10 分钟后再自动重试一轮——早先固定 3 次会在 10 条线路时只试到第 3 条就误报停止。
     */
    private val maxQuickRetries = 3
    private val offlineRetryDelayMs = 10 * 60 * 1000L
    private var offlineRetryJob: Job? = null

    private var _isNetworkErrorVisible by mutableStateOf(false)
    val isNetworkErrorVisible get() = _isNetworkErrorVisible

    private var _networkErrorRetryAt by mutableLongStateOf(0L)
    val networkErrorRetryAt get() = _networkErrorRetryAt

    private var _networkErrorChannel by mutableStateOf(Channel())
    val networkErrorChannel get() = _networkErrorChannel

    /** 进入离线态后，等待一次起播成功来提示「网络已恢复」 */
    private var offlineRecoveredPending = false

    private var _networkRecoveredNoticeSeq by mutableStateOf(0)
    val networkRecoveredNoticeSeq get() = _networkRecoveredNoticeSeq

    /** 后台线路优选：稳定播放后周期性探测其它线路 */
    private var qualityJob: Job? = null
    private var qualityProbeCursor = 0
    private var lastAutoQualitySwitchAt = 0L

    /** 用户手动选过线路后，当前频道不再自动抢线；换台时复位 */
    private var manualLineOverride = false

    /** 预播探针连续失败次数；达到阈值后本频道降级回 HTTP 探测（弱盒子/内核不支持时） */
    private var probeFailureStreak = 0
    private var probeFallbackToHttp = false
    val isProbeFallbackToHttp get() = probeFallbackToHttp

    /** 自动优选切换前的线路，切过去一段时间内失败就回退 */
    private var pendingAutoSwitchFromIdx: Int? = null
    private var pendingAutoSwitchAt = 0L
    private var pendingAutoSwitchToUrl: String? = null

    private val autoQualityFallbackWindowMs = 120_000L

    /**
     * 当前换台所处的分组下标。同一频道可能出现在多个分组（CCTV5+ 既在「体育」也在「央视」，
     * 而且在这两组里都与 CCTV5 相邻），只靠 `indexOfFirst` 会命中体育组那一份，
     * 于是「央视组从 CCTV1 按到 CCTV5+ 再按下一个」会跳到体育组的后续频道。
     * 记住分组后，连续换台就始终留在用户当前所在的那一组。
     */
    private var _currentGroupIdx by mutableIntStateOf(-1)

    private var _currentChannelLineIdx by mutableIntStateOf(0)
    val currentChannelLineIdx get() = _currentChannelLineIdx

    val currentChannelLine get() = _currentChannel.lineList[_currentChannelLineIdx]

    /**
     * 应用线路新顺序到当前频道：保持正在播放的那条线路不变，只重排列表。
     * 供线路浮层的上移/置顶/自动排序使用；同时写入配置，下次加载也按新顺序。
     */
    fun applyCurrentChannelLineOrder(order: List<String>) {
        val playing = currentChannelLine
        val reordered = ChannelLineOrdering.reorder(
            lines = _currentChannel.lineList,
            order = order,
            sourcePriority = IptvSourcePriority(),
        )
        Configs.setIptvChannelLineOrder(
            _currentChannel.standardName.ifBlank { _currentChannel.name },
            reordered.map { it.url },
        )
        if (reordered.size == _currentChannel.lineList.size &&
            reordered.indices.all { reordered[it] == _currentChannel.lineList[it] }
        ) {
            return
        }
        _currentChannel = _currentChannel.copy(lineList = ChannelLineList(reordered))
        _currentChannelLineIdx = reordered.indexOfFirst { it.url == playing.url }.coerceAtLeast(0)
    }

    private var _currentPlaybackEpgProgramme by mutableStateOf<EpgProgramme?>(null)
    val currentPlaybackEpgProgramme get() = _currentPlaybackEpgProgramme

    private var _tempChannelScreenHideJob: Job? = null

    /**
     * 排一次「频道信息条自动收起」。
     *
     * 真实线路靠 [VideoPlayerState.onIsBuffering] 的缓冲结束回调来排；网页线路走的是
     * WebView、压根不碰播放器（play() 里直接 stop），那个回调永远不会来，信息条就一直
     * 压在画面底部不走。所以两条路都得能主动排一次。
     */
    private fun scheduleHideTempChannelScreen() {
        _tempChannelScreenHideJob?.cancel()
        _tempChannelScreenHideJob = coroutineScope.launch {
            val name = _currentChannel.name
            val lineIdx = _currentChannelLineIdx
            // 时长走设置（默认 3 秒）：原来写死 Constants.UI_TEMP_CHANNEL_SCREEN_SHOW_DURATION=2s，
            // 网页源首帧常常 1 秒多才出来，2 秒等于刚看到节目名就没了。
            val showSec = settingsViewModel.uiTempChannelScreenShowSec.coerceAtLeast(1)
            // 留一条日志：信息条什么时候该收、什么时候真收，用 logcat 时间差就能校准，
            // 不用靠抓 UI（网页播放时 uiautomator 一次要好几秒，量不出 1s/3s 的差别）。
            log.d("信息条：$name（线路${lineIdx + 1}）${showSec}s 后收起")
            delay(showSec * 1000L)
            if (name == _currentChannel.name && lineIdx == _currentChannelLineIdx) {
                _isTempChannelScreenVisible = false
                log.d("信息条：已收起（$name）")
            } else {
                log.d("信息条：跳过收起（已切到 ${_currentChannel.name}）")
            }
        }
    }

    private var _isTempChannelScreenVisible by mutableStateOf(false)
    var isTempChannelScreenVisible
        get() = _isTempChannelScreenVisible
        set(value) {
            _isTempChannelScreenVisible = value
        }

    private var _isChannelScreenVisible by mutableStateOf(false)
    var isChannelScreenVisible
        get() = _isChannelScreenVisible
        set(value) {
            _isChannelScreenVisible = value
        }

    private var _isVideoPlayerControllerScreenVisible by mutableStateOf(false)
    var isVideoPlayerControllerScreenVisible
        get() = _isVideoPlayerControllerScreenVisible
        set(value) {
            _isVideoPlayerControllerScreenVisible = value
        }

    private var _isQuickOpScreenVisible by mutableStateOf(false)
    var isQuickOpScreenVisible
        get() = _isQuickOpScreenVisible
        set(value) {
            _isQuickOpScreenVisible = value
        }

    private var _isEpgScreenVisible by mutableStateOf(false)
    var isEpgScreenVisible
        get() = _isEpgScreenVisible
        set(value) {
            _isEpgScreenVisible = value
        }

    private var _isChannelLineScreenVisible by mutableStateOf(false)
    var isChannelLineScreenVisible
        get() = _isChannelLineScreenVisible
        set(value) {
            _isChannelLineScreenVisible = value
        }

    private var _isVideoPlayerDisplayModeScreenVisible by mutableStateOf(false)
    var isVideoPlayerDisplayModeScreenVisible
        get() = _isVideoPlayerDisplayModeScreenVisible
        set(value) {
            _isVideoPlayerDisplayModeScreenVisible = value
        }

    private var _isVideoTracksScreenVisible by mutableStateOf(false)
    var isVideoTracksScreenVisible
        get() = _isVideoTracksScreenVisible
        set(value) {
            _isVideoTracksScreenVisible = value
        }

    private var _isAudioTracksScreenVisible by mutableStateOf(false)
    var isAudioTracksScreenVisible
        get() = _isAudioTracksScreenVisible
        set(value) {
            _isAudioTracksScreenVisible = value
        }

    private var _isSubtitleTracksScreenVisible by mutableStateOf(false)
    var isSubtitleTracksScreenVisible
        get() = _isSubtitleTracksScreenVisible
        set(value) {
            _isSubtitleTracksScreenVisible = value
        }

    init {
        val channelGroupList = channelGroupListProvider()
        val lastPlay = settingsViewModel.iptvChannelLastPlay

        // 上次播放的频道只按名字定位，线路用本次加载结果：
        // 源优先级 / 线路排序 / 聚合源变化后重启，默认线路才能按最新顺序生效。
        val restored = if (lastPlay.name.isBlank()) {
            channelGroupList.channelFirstOrNull() ?: Channel.EMPTY
        } else {
            channelGroupList.channelList.firstOrNull {
                it.standardName == lastPlay.standardName || it.name == lastPlay.name
            } ?: lastPlay
        }
        changeCurrentChannel(restored)

        videoPlayerState.onReady {
            videoPlayerState.stopProbe()
            autoSwitchJob?.cancel()
            retryStreak = 0
            triedLineIdx.clear()
            offlineRetryJob?.cancel()
            val recoveredFromOffline = offlineRecoveredPending
            offlineRecoveredPending = false
            _isNetworkErrorVisible = false
            _networkErrorRetryAt = 0L
            if (recoveredFromOffline) {
                _networkRecoveredNoticeSeq += 1
                LiveMetrics.record("recovered", currentChannel.name, currentChannelLine.url, "网络已恢复")
            }
            settingsViewModel.iptvChannelLinePlayableUrlList += currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList += currentChannelLine.url.urlHost()
            failedChannelsInRound.clear()
            lineEverReady = true
            bufferingSinceMs = 0L
            restartQualityJob()
            LiveMetrics.record("ready", currentChannel.name, currentChannelLine.url, "播放就绪")
        }

        videoPlayerState.onError {
            settingsViewModel.iptvChannelLinePlayableUrlList -= currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList -= currentChannelLine.url.urlHost()
            LiveMetrics.record("error", currentChannel.name, currentChannelLine.url, "播放错误")

            // 刚被后台优选切过来的线路失败：优先回退到切换前的线路，避免在坏线上来回试。
            if (tryFallbackFromAutoQuality()) return@onError

            // 日常使用不弹错误、不卡住：失败即自动换下一条线路重试。
            // 具体异常仅在调试/测试模式由播放器错误层展示。
            scheduleAutoSwitchLine()
        }

        videoPlayerState.onInterrupt {
            LiveMetrics.record("interrupt", currentChannel.name, currentChannelLine.url, "画面中断")
            // 画面卡住：同样换源重试，而不是原地重载同一个失效地址。
            if (tryFallbackFromAutoQuality()) return@onInterrupt
            scheduleAutoSwitchLine()
        }

        videoPlayerState.onIsBuffering { isBuffering ->
            if (isBuffering) {
                _isTempChannelScreenVisible = true
            } else {
                scheduleHideTempChannelScreen()
            }
        }

        // 看门狗：播放中 position 长时间不走（>=8s）即视为卡死，记录并触发换线。
        coroutineScope.launch {
            var lastPosition = -1L
            var lastChangeAt = System.currentTimeMillis()
            var triggered = false
            var bufferingTriggered = false
            while (isActive) {
                delay(WATCHDOG_TICK_MS)
                val now = System.currentTimeMillis()
                val position = videoPlayerState.currentPosition
                // 起播后连续缓冲超过阈值（典型是 1080 源带宽持续低于码率、直播窗口不断滑走）：
                // 直接按卡住走自动换线/回退，不再原地无限重新加载。
                if (lineEverReady && videoPlayerState.isBuffering) {
                    if (bufferingSinceMs == 0L) bufferingSinceMs = now
                    if (!bufferingTriggered && now - bufferingSinceMs >= BUFFERING_STALL_MS) {
                        bufferingTriggered = true
                        LiveMetrics.noteStall(now - bufferingSinceMs)
                        LiveMetrics.record(
                            "watchdog",
                            currentChannel.name,
                            currentChannelLine.url,
                            "连续缓冲 ${now - bufferingSinceMs}ms",
                        )
                        if (!tryFallbackFromAutoQuality()) scheduleAutoSwitchLine()
                    }
                } else {
                    bufferingSinceMs = 0L
                    bufferingTriggered = false
                }
                if (!videoPlayerState.isPlaying) {
                    lastPosition = position
                    lastChangeAt = now
                    triggered = false
                    continue
                }
                if (position != lastPosition) {
                    lastPosition = position
                    lastChangeAt = now
                    triggered = false
                    continue
                }
                val stalledMs = now - lastChangeAt
                if (!triggered && stalledMs >= WATCHDOG_STALL_MS) {
                    triggered = true
                    LiveMetrics.noteStall(stalledMs)
                    LiveMetrics.record(
                        "watchdog",
                        currentChannel.name,
                        currentChannelLine.url,
                        "position 停滞 ${stalledMs}ms",
                    )
                    // 刚自动切/转正过去的线路卡住：优先回退到切换前的线路（如咪咕预览源）
                    if (!tryFallbackFromAutoQuality()) scheduleAutoSwitchLine()
                }
            }
        }
    }

    /**
     * 用户当前实际所在的分组下标。
     *
     * 只要记住的分组还包含当前频道就继续用它——频道面板里选台、连续换台都靠这个保持分组；
     * 只有当前频道不在该组（比如换台跨到了下一组）才重新定位。
     */
    private fun currentGroupIdx(list: ChannelGroupList): Int {
        if (_currentGroupIdx in list.indices &&
            list[_currentGroupIdx].channelList.any { it == _currentChannel }
        ) return _currentGroupIdx

        val idx = list.channelGroupIdx(_currentChannel)
        _currentGroupIdx = idx
        return idx
    }

    /** 当前频道在全局扁平列表里的下标，按用户所在分组定位，避免命中同名频道的另一份 */
    private fun currentChannelGlobalIdx(list: ChannelGroupList): Int {
        val groupIdx = currentGroupIdx(list)
        if (groupIdx < 0) return list.channelIdx(_currentChannel)
        val before = (0 until groupIdx).sumOf { list[it].channelList.size }
        return before + list[groupIdx].channelList.indexOf(_currentChannel)
    }

    private fun getPrevFavoriteChannel(): Channel? {
        if (!settingsViewModel.iptvChannelFavoriteListVisible) return null

        val channelGroupList = channelGroupListProvider()
        val favoriteChannelList = favoriteChannelListProvider()

        if (_currentChannel !in favoriteChannelList) return null

        val currentIdx = favoriteChannelList.indexOf(_currentChannel)

        return favoriteChannelList.getOrElse(currentIdx - 1) {
            if (settingsViewModel.iptvChannelChangeListLoop) favoriteChannelList.lastOrNull()
            else channelGroupList.channelLastOrNull()
        }
    }

    private fun getNextFavoriteChannel(): Channel? {
        if (!settingsViewModel.iptvChannelFavoriteListVisible) return null

        val channelGroupList = channelGroupListProvider()
        val favoriteChannelList = favoriteChannelListProvider()

        if (_currentChannel !in favoriteChannelList) return null

        val currentIdx = favoriteChannelList.indexOf(_currentChannel)

        return favoriteChannelList.getOrElse(currentIdx + 1) {
            if (settingsViewModel.iptvChannelChangeListLoop) favoriteChannelList.firstOrNull()
            else channelGroupList.channelFirstOrNull()
        }
    }

    private fun getPrevChannel(): Channel {
        return getPrevFavoriteChannel() ?: run {
            val channelGroupList = channelGroupListProvider()
            return if (settingsViewModel.iptvChannelChangeListLoop) {
                val group =
                    channelGroupList.getOrElse(currentGroupIdx(channelGroupList)) { channelGroupList.first() }
                val currentIdx = group.channelList.indexOf(_currentChannel)
                group.channelList.getOrElse(currentIdx - 1) { group.channelList.last() }
            } else {
                val currentIdx = currentChannelGlobalIdx(channelGroupList)
                channelGroupList.channelList.getOrElse(currentIdx - 1) {
                    channelGroupList.channelLastOrNull() ?: Channel()
                }
            }
        }
    }

    private fun getNextChannel(): Channel {
        return getNextFavoriteChannel() ?: run {
            val channelGroupList = channelGroupListProvider()
            return if (settingsViewModel.iptvChannelChangeListLoop) {
                val group =
                    channelGroupList.getOrElse(currentGroupIdx(channelGroupList)) { channelGroupList.first() }
                val currentIdx = group.channelList.indexOf(_currentChannel)
                group.channelList.getOrElse(currentIdx + 1) { group.channelList.first() }
            } else {
                val currentIdx = currentChannelGlobalIdx(channelGroupList)
                channelGroupList.channelList.getOrElse(currentIdx + 1) {
                    channelGroupList.channelFirstOrNull() ?: Channel()
                }
            }
        }
    }

    private fun getLineIdx(
        lineList: ChannelLineList,
        lineIdx: Int? = null,
        standardName: String = "",
    ): Int {
        if (lineIdx != null) {
            return max(0, min((lineIdx + lineList.size) % lineList.size, lineList.size - 1))
        }
        if (lineList.isEmpty()) return 0

        // 用户显式排过序时，列表顺序本身就是默认顺序：
        //  - 线路浮层里手动排过该频道 → 取手动排在第一位的线路；
        //  - 聚合模式里设置过源优先级 → 先取高优先级源的线路，不被「画质优先」策略插队。
        val manualOrder = Configs.iptvChannelLineOrderOf(standardName)
        val hasExplicitOrder = !manualOrder.isNullOrEmpty() ||
            (Configs.iptvAggregateMode && Configs.iptvSourcePriority.names.isNotEmpty())
        if (hasExplicitOrder) return 0

        val playable = lineList.indices.filter { idx ->
            settingsViewModel.iptvChannelLinePlayableUrlList.contains(lineList[idx].url)
        }
        val playableHost = lineList.indices.filter { idx ->
            settingsViewModel.iptvChannelLinePlayableHostList.contains(lineList[idx].url.urlHost())
        }
        val candidates = when {
            playable.isNotEmpty() -> playable
            playableHost.isNotEmpty() -> playableHost
            else -> listOf(0)
        }

        // 按「线路排序策略」挑默认线路：画质优先（默认）= 清晰度优先、同档低延迟在前，
        // 网页线路折算成「最高清晰度 + 起播偏慢」；延迟优先 = 纯按延迟，网页线路最后。
        val idx = ChannelLineSorter.bestIndex(
            lines = lineList.toList(),
            candidates = candidates,
            policy = Configs.lineSortPolicy,
        ) ?: 0

        return max(0, min(idx, lineList.size - 1))
    }

    fun changeCurrentChannel(
        channel: Channel,
        lineIdx: Int? = null,
        playbackEpgProgramme: EpgProgramme? = null,
        fromAllLinesFailFallback: Boolean = false,
    ) {
        settingsViewModel.iptvChannelLastPlay = channel

        if (channel == _currentChannel && lineIdx == _currentChannelLineIdx && playbackEpgProgramme == _currentPlaybackEpgProgramme) return

        // 换台/换线都先停掉还在跑的后台预播探针，避免继续占用带宽与解码器
        videoPlayerState.stopProbe()

        if (channel != _currentChannel) {
            // 换台：无论之前是否处于离线态，都重置本轮失败循环，按新频道重新开始。
            // 早先只在「离线态时换台」才清 retryStreak，导致旧频道的失败计数带到新频道上，
            // 新频道刚播没几次就误判「网络异常，已停止重试」。
            retryStreak = 0
            triedLineIdx.clear()
            offlineRetryJob?.cancel()
            offlineRecoveredPending = false
            _isNetworkErrorVisible = false
            _networkErrorRetryAt = 0L

            // 换台后重新允许后台优选，并清掉上一条线路的回退信息
            manualLineOverride = false
            probeFailureStreak = 0
            probeFallbackToHttp = false
            pendingAutoSwitchFromIdx = null
            pendingAutoSwitchToUrl = null
            lastAutoQualitySwitchAt = 0L
            qualityJob?.cancel()
            if (!fromAllLinesFailFallback) failedChannelsInRound.clear()
        }

        if (channel == _currentChannel && lineIdx != _currentChannelLineIdx) {
            settingsViewModel.iptvChannelLinePlayableUrlList -= currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList -= currentChannelLine.url.urlHost()
        }

        lineEverReady = false
        bufferingSinceMs = 0L
        _isTempChannelScreenVisible = true

        _currentChannel = channel
        // 换台后校准分组：新频道仍在当前组就保持，跨组了就切到包含它的组。
        // 同频道切线路时 channel == 旧值，当前组一定包含它，不会被改掉。
        val groups = channelGroupListProvider()
        if (_currentGroupIdx !in groups.indices ||
            !groups[_currentGroupIdx].channelList.any { it == channel }
        ) {
            _currentGroupIdx = groups.channelGroupIdx(channel)
        }
        _currentChannelLineIdx = getLineIdx(
            _currentChannel.lineList,
            lineIdx,
            _currentChannel.standardName.ifBlank { _currentChannel.name },
        )

        _currentPlaybackEpgProgramme = playbackEpgProgramme

        var url = currentChannelLine.playableUrl
        if (_currentPlaybackEpgProgramme != null) {
            val timeFormat = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault())
            val query = listOf(
                "playseek=",
                timeFormat.format(_currentPlaybackEpgProgramme!!.startAt),
                "-",
                timeFormat.format(_currentPlaybackEpgProgramme!!.endAt),
            ).joinToString("")
            url = if (URI(url).query.isNullOrBlank()) "$url?$query" else "$url&$query"
            url = ChannelUtil.urlToCanPlayback(url)
        }
        val line = currentChannelLine.copy(url = url)

        log.d("播放${_currentChannel.name}（${_currentChannelLineIdx + 1}/${_currentChannel.lineList.size}）: $line")

        if (line.url.startsWith("webview://")) {
            videoPlayerState.metadata = VideoPlayer.Metadata()
            videoPlayerState.stop()
            // 网页线路不走播放器，收不到「缓冲结束」回调，这里主动排一次收起信息条，
            // 否则底部节目信息会一直挂着（用户反馈的那个问题）。
            scheduleHideTempChannelScreen()
        } else {
            videoPlayerState.prepare(line)
        }
    }

    /**
     * 自动换源：优先切到下一条非网页线路；只有一条线路时延时重载。
     * 连续失败时逐步退避，避免快速空转。
     */
    private fun scheduleAutoSwitchLine() {
        if (autoSwitchJob?.isActive == true) return

        val lineList = _currentChannel.lineList
        if (lineList.isEmpty()) {
            enterNetworkErrorState()
            return
        }

        // 自动换源候选：优先直连流；全是网页线路时才退回全部。
        val candidates = lineList.indices
            .filter { !lineList[it].url.startsWith("webview://") }
            .ifEmpty { lineList.indices.toList() }

        // 何时停止：单线路时原地重载最多 maxQuickRetries 次；多条线路时任意一条候选
        // 还没试过就继续换下一条，所有候选都失败一轮才进离线态（不再按固定 3 次提前停）。
        if (candidates.size > 1) triedLineIdx.add(_currentChannelLineIdx)
        val allTried = if (candidates.size <= 1) {
            retryStreak >= maxQuickRetries
        } else {
            candidates.all { it in triedLineIdx }
        }

        // 低清源兜底分档：预播转正模式下，先尝试预览源/1080 源，720/480 等最后才启用。
        val holdLowRes = settingsViewModel.iptvLinePreviewPromote &&
            settingsViewModel.iptvLowResFallback
        val pool = PreviewPromotePolicy.autoSwitchCandidatePool(
            lines = lineList.toList(),
            tried = triedLineIdx,
            holdLowRes = holdLowRes,
        )
        // 兜底：候选再多也最多试 candidates.size*2 次，防止同一线路异常反复触发而空转。
        if (allTried || retryStreak >= candidates.size * 2 + maxQuickRetries) {
            enterNetworkErrorState()
            return
        }

        retryStreak += 1
        LiveMetrics.record(
            "lineSwitch",
            _currentChannel.name,
            currentChannelLine.url,
            "自动换线第 ${retryStreak} 次",
        )
        // 网页线路天然比直连流慢：页面脚本 + 拉流 + 起播动辄 20~40 秒，
        // 用直连流那套 1.2s/3s 的退避会把「还在加载」的网页线路提前切走。
        val isWebviewLine = currentChannelLine.url.startsWith("webview://")
        val delayMs = if (isWebviewLine) {
            when {
                retryStreak <= 1 -> 20_000L
                retryStreak <= 3 -> 35_000L
                else -> 60_000L
            }
        } else {
            when {
                retryStreak <= 1 -> 1_200L
                retryStreak <= 3 -> 3_000L
                else -> 6_000L
            }
        }
        val channel = _currentChannel

        autoSwitchJob = coroutineScope.launch {
            log.d("自动换源：${channel.name} ${delayMs}ms 后重试（第 ${retryStreak} 次）")
            delay(delayMs)
            if (channel != _currentChannel) return@launch

            if (lineList.isEmpty()) return@launch

            // 优先挑还没试过的候选：按列表顺序，从当前线路之后开始绕回。
            val ordered = pool.filter { it > _currentChannelLineIdx } +
                pool.filter { it <= _currentChannelLineIdx }
            val next = ordered.firstOrNull { it !in triedLineIdx } ?: ordered.first()

            if (pool.size <= 1 || next == _currentChannelLineIdx) {
                forceReloadCurrentLine()
            } else {
                log.d("自动换源：${channel.name} 线路 ${_currentChannelLineIdx + 1} → ${next + 1}")
                changeCurrentChannel(channel, next)
            }
        }
    }

    /**
     * 所有可用线路都失败一轮后：进入离线态。
     * 停播 → 黑屏 + 居中频道信息 → 10 分钟后自动把所有线路再试一轮。
     */
    private fun enterNetworkErrorState() {
        autoSwitchJob?.cancel()
        offlineRetryJob?.cancel()
        videoPlayerState.stopProbe()

        // 当前频道所有线路都失败后：默认切到下一个还没失败过的频道继续试；
        // 只有本轮所有频道都失败（或用户关了该开关）才进入网络异常暂停。
        if (settingsViewModel.iptvSwitchChannelWhenAllLinesFail) {
            val currentKey = AllLinesFailPolicy.channelKey(_currentChannel)
            failedChannelsInRound.add(currentKey)
            val next = AllLinesFailPolicy.nextChannel(
                channels = channelGroupListProvider().channelList,
                currentKey = currentKey,
                failedKeys = failedChannelsInRound,
            )
            if (next != null) {
                log.w(
                    "全部线路失败：${_currentChannel.name} → 尝试下一频道 ${next.name}" +
                        "（本轮已失败 ${failedChannelsInRound.size} 个频道）"
                )
                LiveMetrics.record(
                    "allLinesFailNextChannel",
                    _currentChannel.name,
                    currentChannelLine.url,
                    "当前频道全部线路失败，切换下一频道 ${next.name}",
                )
                changeCurrentChannel(next, fromAllLinesFailFallback = true)
                return
            }
            log.w("全部频道均失败（本轮 ${failedChannelsInRound.size} 个频道），进入网络异常暂停")
        }

        _isTempChannelScreenVisible = false
        _isNetworkErrorVisible = true
        offlineRecoveredPending = true
        _networkErrorChannel = _currentChannel
        _networkErrorRetryAt = System.currentTimeMillis() + offlineRetryDelayMs

        log.w(
            "网络异常：${_currentChannel.name} 所有可用线路均失败（本轮 ${retryStreak} 次），" +
                "停止重试，${offlineRetryDelayMs / 60000} 分钟后自动重试",
        )
        LiveMetrics.record(
            "offline",
            _currentChannel.name,
            currentChannelLine.url,
            "网络异常，${offlineRetryDelayMs / 60000} 分钟后重试",
        )

        videoPlayerState.stop()

        val channel = _currentChannel
        offlineRetryJob = coroutineScope.launch {
            delay(offlineRetryDelayMs)
            if (channel != _currentChannel) return@launch
            log.d("网络异常冷却结束：${channel.name} 重新开始快速重试")
            _isNetworkErrorVisible = false
            _networkErrorRetryAt = 0L
            retryStreak = 0
            triedLineIdx.clear()
            failedChannelsInRound.clear()
            scheduleAutoSwitchLine()
        }
    }

    /** 原地重载当前线路（只有一条线路可用时的兜底）。 */
    private fun forceReloadCurrentLine() {
        if (_currentChannel.lineList.isEmpty()) return

        var url = currentChannelLine.playableUrl
        val epg = _currentPlaybackEpgProgramme
        if (epg != null) {
            val timeFormat = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault())
            val query = listOf(
                "playseek=",
                timeFormat.format(epg.startAt),
                "-",
                timeFormat.format(epg.endAt),
            ).joinToString("")
            url = if (URI(url).query.isNullOrBlank()) "$url?$query" else "$url&$query"
            url = ChannelUtil.urlToCanPlayback(url)
        }

        if (url.startsWith("webview://")) return

        _isTempChannelScreenVisible = true
        videoPlayerState.stopProbe()
        log.d("重试当前线路：${_currentChannel.name}（${_currentChannelLineIdx + 1}/${_currentChannel.lineList.size}）")
        videoPlayerState.prepare(currentChannelLine.copy(url = url))
    }

    /**
     * 当前线路（通常是网页线路）播不出来时自动换线。
     *
     * 网页线路走 WebView，没有 ExoPlayer 的 onError 可挂，由页面脚本上报失败后
     * 统一走自动换源；只有一条可用线路时用延时重载兜底，避免黑屏当死机。
     */
    fun onCurrentLineFailed() {
        scheduleAutoSwitchLine()
    }

    /**
     * 用户手动选线：当前频道不再参与后台优选，直到换台。
     * 否则用户主动选了低码率线路，过一分钟又被后台抢回高码率，体验很怪。
     */
    fun selectLineManually(channel: Channel, lineIdx: Int) {
        manualLineOverride = true
        pendingAutoSwitchFromIdx = null
        pendingAutoSwitchToUrl = null
        qualityJob?.cancel()
        // 手动选线不受自动重试上限限制：清空本轮失败计数、退出离线态，从这条线重新开始试，
        // 避免自动换源刚试到几台就显示「已停止重试」后，用户手动换线仍被旧计数立刻打回离线。
        autoSwitchJob?.cancel()
        offlineRetryJob?.cancel()
        offlineRecoveredPending = false
        _isNetworkErrorVisible = false
        _networkErrorRetryAt = 0L
        retryStreak = 0
        triedLineIdx.clear()
        failedChannelsInRound.clear()
        changeCurrentChannel(channel, lineIdx)
    }

    /**
     * 起播成功后启动后台探测。
     *
     * 先等 20 秒让当前线路稳定，再每 30 秒探测少量候选；探测本身不碰播放器，
     * 只有「更清晰 + 连续稳定 + 延迟合格」才真正切线。
     */
    private fun restartQualityJob() {
        qualityJob?.cancel()

        val channel = _currentChannel
        val lineIdx = _currentChannelLineIdx
        val previewPromote = settingsViewModel.iptvLinePreviewPromote

        qualityJob = coroutineScope.launch {
            delay(if (previewPromote) PREVIEW_PROBE_INITIAL_DELAY_MS else 20_000)
            while (isActive) {
                if (!settingsViewModel.iptvLineAutoQuality) return@launch
                if (channel != _currentChannel || lineIdx != _currentChannelLineIdx) return@launch

                runCatching {
                    if (settingsViewModel.iptvLinePreviewPromote && !probeFallbackToHttp) {
                        maybePreviewPromote(channel)
                    } else {
                        maybeUpgradeLine(channel)
                    }
                }.onFailure { log.e("后台优选探测失败：${channel.name}", it) }

                delay(if (previewPromote) PREVIEW_PROBE_RETRY_MS else 30_000)
            }
        }
    }

    private fun isAnyOverlayVisible(): Boolean =
        isChannelScreenVisible || isChannelLineScreenVisible || isQuickOpScreenVisible ||
            isEpgScreenVisible || isVideoPlayerControllerScreenVisible

    /**
     * 后台预播转正：启动静音副播放器真实播放 1080 候选，连续稳定 30 秒后
     * 直接把副播放器转正到前台（不重新起播）；任何异常/取消都会释放探针。
     */
    private suspend fun maybePreviewPromote(channel: Channel) {
        if (!settingsViewModel.iptvLinePreviewPromote) return
        if (probeFallbackToHttp) {
            maybeUpgradeLine(channel)
            return
        }
        if (manualLineOverride) return
        if (!videoPlayerState.isPlaying || videoPlayerState.isBuffering) return
        if (isAnyOverlayVisible()) return

        val currentLine = currentChannelLine
        if (currentLine.url.startsWith("webview://")) return

        val candidateIdx = PreviewPromotePolicy.pickCandidate(
            channel.lineList,
            _currentChannelLineIdx,
            preferredUrls = settingsViewModel.iptvChannelLinePlayableUrlList,
        ) ?: return
        val candidate = channel.lineList[candidateIdx]

        if (!videoPlayerState.startProbe(candidate)) {
            recordProbeAbort(
                channel,
                candidate.url,
                PREVIEW_ABORT_START_FAILED,
                candidateFailure = false,
                mechanismFailure = true,
            )
            return
        }
        log.d("后台预播开始：${channel.name} 候选线路${candidateIdx + 1}（${candidate.url}）")
        LiveMetrics.record("probeStart", channel.name, candidate.url, "后台预播候选线路${candidateIdx + 1}")

        val tracker = StabilityTracker()
        var lastProbePosition = -1L
        var lastPositionAt = SystemClock.elapsedRealtime()

        try {
            while (true) {
                delay(PREVIEW_PROBE_TICK_MS)
                val now = SystemClock.elapsedRealtime()

                val abortReason = when {
                    channel != _currentChannel || candidateIdx == _currentChannelLineIdx ->
                        PREVIEW_ABORT_CHANGED
                    manualLineOverride -> PREVIEW_ABORT_MANUAL
                    !settingsViewModel.iptvLinePreviewPromote ||
                        !settingsViewModel.iptvLineAutoQuality -> PREVIEW_ABORT_SWITCH_OFF
                    isAnyOverlayVisible() -> PREVIEW_ABORT_OVERLAY
                    !videoPlayerState.isProbeActive -> PREVIEW_ABORT_ENDED
                    !videoPlayerState.isPlaying || videoPlayerState.isBuffering -> PREVIEW_ABORT_FOREGROUND
                    videoPlayerState.probeError -> PREVIEW_ABORT_PROBE_ERROR
                    videoPlayerState.probeInterrupted -> PREVIEW_ABORT_PROBE_INTERRUPTED
                    videoPlayerState.probePlaying && videoPlayerState.probeHeight > 0 &&
                        videoPlayerState.probeHeight < PreviewPromotePolicy.MIN_PROMOTE_HEIGHT ->
                        PREVIEW_ABORT_LOW_RES
                    else -> null
                }
                if (abortReason != null) {
                    val candidateFailed = abortReason == PREVIEW_ABORT_PROBE_ERROR ||
                        abortReason == PREVIEW_ABORT_PROBE_INTERRUPTED ||
                        abortReason == PREVIEW_ABORT_LOW_RES ||
                        abortReason == PREVIEW_ABORT_STALL
                    recordProbeAbort(
                        channel,
                        candidate.url,
                        abortReason,
                        candidateFailure = candidateFailed,
                        // 只有探针完全起不来（无工厂/无法创建副播放器）才计入「弱盒子降级」；
                        // 候选流自己的报错/卡住/中断/低分辨率都只冷却该候选，继续试下一条，
                        // 否则几条坏候选就会把预播永久降级成 HTTP 探测，再也不会切 1080。
                        mechanismFailure = abortReason == PREVIEW_ABORT_START_FAILED,
                    )
                    return
                }

                val probePos = videoPlayerState.probePosition
                val positionAdvanced = probePos != lastProbePosition
                if (positionAdvanced) {
                    lastProbePosition = probePos
                    lastPositionAt = now
                }
                if (now - lastPositionAt >= PREVIEW_PROBE_STALL_MS) {
                    recordProbeAbort(
                        channel,
                        candidate.url,
                        PREVIEW_ABORT_STALL,
                        candidateFailure = true,
                        mechanismFailure = false,
                    )
                    return
                }

                // 稳定不只要求「在播、不缓冲、分辨率达标」，还要求 position 真的在前进：
                // 否则流在后台 20 多秒卡住时，30 秒健康窗口会被误判达标并转正，随后立刻被看门狗回退。
                val healthy = videoPlayerState.probePlaying &&
                    !videoPlayerState.probeBuffering &&
                    videoPlayerState.probeHeight >= PreviewPromotePolicy.MIN_PROMOTE_HEIGHT &&
                    now - lastPositionAt <= PREVIEW_PROBE_ADVANCE_WINDOW_MS
                if (!tracker.update(now, healthy)) continue

                val height = videoPlayerState.probeHeight
                val fromIdx = _currentChannelLineIdx
                if (!videoPlayerState.promoteProbe()) return

                LineQualityCache.record(
                    candidate,
                    LineQuality(url = candidate.url, latencyMs = 0L, height = height),
                )
                probeFailureStreak = 0
                promoteCurrentLine(channel, fromIdx, candidateIdx, height)
                return
            }
        } finally {
            // 转正成功后 probePlayer 已移交前台，stopProbe 会安全空转
            videoPlayerState.stopProbe()
        }
    }

    /**
     * 记录一次预播探针取消；探针自身连续失败（起不来/报错/中断/停滞）达到阈值后，
     * 本频道降级回旧的 HTTP 探测，避免弱盒子或内核不支持时永远卡在探针里。
     * 用户操作导致的取消（换台/手动选线/开浮层/关开关）不计数。
     */
    private fun recordProbeAbort(
        channel: Channel,
        url: String,
        reason: String,
        candidateFailure: Boolean,
        mechanismFailure: Boolean,
    ) {
        LiveMetrics.record("probeAbort", channel.name, url, reason)
        log.d("后台预播取消：${channel.name} $reason")
        if (candidateFailure) LineQualityCache.markFailure(url)
        if (!mechanismFailure) return
        probeFailureStreak += 1
        if (probeFailureStreak >= PREVIEW_PROBE_FAILURE_THRESHOLD) {
            probeFallbackToHttp = true
            log.i(
                "后台预播降级：${channel.name} 探针连续失败 $probeFailureStreak 次，" +
                    "改用 HTTP 探测"
            )
            LiveMetrics.record(
                "probeFallback",
                channel.name,
                url,
                "探针连续失败 $probeFailureStreak 次，降级 HTTP 探测",
            )
        }
    }

    /** 探针转正后的状态收尾：切线路下标、记成功、设置回退窗口、重启后续优选。 */
    private fun promoteCurrentLine(channel: Channel, fromIdx: Int, toIdx: Int, height: Int) {
        val line = channel.lineList.getOrNull(toIdx) ?: return
        _currentChannelLineIdx = toIdx
        settingsViewModel.iptvChannelLastPlay = channel
        settingsViewModel.iptvChannelLinePlayableUrlList += line.url
        settingsViewModel.iptvChannelLinePlayableHostList += line.url.urlHost()
        pendingAutoSwitchFromIdx = fromIdx
        pendingAutoSwitchAt = System.currentTimeMillis()
        pendingAutoSwitchToUrl = line.url
        lastAutoQualitySwitchAt = System.currentTimeMillis()
        log.i(
            "后台预播转正：${channel.name} 线路${fromIdx + 1} → 线路${toIdx + 1}（${height}p，不重新起播）"
        )
        LiveMetrics.record(
            "promote",
            channel.name,
            line.url,
            "后台预播转正 第${toIdx + 1} 线 ${height}p",
        )
        restartQualityJob()
    }

    private suspend fun maybeUpgradeLine(channel: Channel) {
        if (manualLineOverride) return
        if (!settingsViewModel.iptvLineAutoQuality) return
        if (!videoPlayerState.isPlaying || videoPlayerState.isBuffering) return
        if (isChannelScreenVisible || isChannelLineScreenVisible || isQuickOpScreenVisible ||
            isEpgScreenVisible || isVideoPlayerControllerScreenVisible
        ) return

        val currentLine = currentChannelLine
        if (currentLine.url.startsWith("webview://")) return

        val metadataHeight = videoPlayerState.metadata.video?.height ?: 0
        val currentTier = maxOf(
            LineQualityCache.tier(metadataHeight),
            LineQualityCache.effectiveTier(currentLine),
        )
        val currentIdx = _currentChannelLineIdx

        val candidates = channel.lineList.filterIndexed { idx, line ->
            idx != currentIdx &&
                !line.url.startsWith("webview://") &&
                !LineQualityCache.isCooling(line.url)
        }
        if (candidates.isEmpty()) return

        val probeCount = min(4, candidates.size)
        for (offset in 0 until probeCount) {
            val candidate = candidates[(qualityProbeCursor + offset) % candidates.size]
            val quality = LineQualityProbe.probeStable(candidate, attempts = 2, gapMs = 1_500L)
            val entry = LineQualityCache.record(candidate, quality)
            log.d(
                "后台优选探测：${channel.name} 线路${channel.lineList.indexOf(candidate) + 1} " +
                    if (entry.ok) {
                        "ok ${entry.height}p ${entry.latencyMs}ms stable=${entry.stableCount}"
                    } else {
                        "失败（冷却 10 分钟）"
                    }
            )
        }
        qualityProbeCursor = (qualityProbeCursor + probeCount) % candidates.size

        val now = System.currentTimeMillis()
        if (now - lastAutoQualitySwitchAt < 60_000L) return

        val policy = Configs.lineSortPolicy
        val best = if (policy == Configs.LineSortPolicy.LATENCY) {
            LineQualityCache.fastestCandidate(
                lines = channel.lineList.toList(),
                currentUrl = currentLine.url,
                currentLatencyMs = LineQualityCache.latencyOf(currentLine.url),
            )
        } else {
            LineQualityCache.bestCandidate(channel.lineList, currentLine.url, currentTier)
        } ?: return
        val bestIdx = channel.lineList.indexOfFirst { it.url == best.url }
        if (bestIdx < 0 || bestIdx == currentIdx) return

        // 探测耗时较长，切之前再看一眼是否已经换台/打开浮层
        if (channel != _currentChannel || currentIdx != _currentChannelLineIdx) return
        if (isChannelScreenVisible || isChannelLineScreenVisible || isQuickOpScreenVisible ||
            isEpgScreenVisible || isVideoPlayerControllerScreenVisible
        ) return

        pendingAutoSwitchFromIdx = currentIdx
        pendingAutoSwitchAt = now
        pendingAutoSwitchToUrl = best.url
        lastAutoQualitySwitchAt = now

        log.i(
            "后台优选切换：${channel.name} 线路${currentIdx + 1}（${currentTier}档）→ " +
                "线路${bestIdx + 1}（${LineQualityCache.effectiveHeight(best)}p，" +
                "${LineQualityCache.latencyOf(best.url)}ms）"
        )
        changeCurrentChannel(channel, bestIdx)
    }

    /**
     * 后台优选刚切过去的线路在 2 分钟内失败/卡住：回退到切换前的线路，
     * 并把候选标记为失败（10 分钟冷却），避免在同一坏线上反复切换。
     */
    private fun tryFallbackFromAutoQuality(): Boolean {
        val from = pendingAutoSwitchFromIdx ?: return false
        val toUrl = pendingAutoSwitchToUrl ?: return false
        if (System.currentTimeMillis() - pendingAutoSwitchAt > autoQualityFallbackWindowMs) {
            pendingAutoSwitchFromIdx = null
            pendingAutoSwitchToUrl = null
            return false
        }
        if (currentChannelLine.url != toUrl) {
            pendingAutoSwitchFromIdx = null
            pendingAutoSwitchToUrl = null
            return false
        }
        pendingAutoSwitchFromIdx = null
        pendingAutoSwitchToUrl = null

        if (from !in _currentChannel.lineList.indices || from == _currentChannelLineIdx) {
            return false
        }

        LineQualityCache.markFailure(currentChannelLine.url)
        log.w(
            "后台优选回退：${_currentChannel.name} 线路${_currentChannelLineIdx + 1} → " +
                "线路${from + 1}（候选进入 10 分钟冷却）"
        )
        // 播放器回调栈里直接 prepare 容易重入，挪到下一拍再切
        val channel = _currentChannel
        coroutineScope.launch {
            delay(300L)
            changeCurrentChannel(channel, from)
        }
        return true
    }

    fun changeCurrentChannelToPrev() {
        changeCurrentChannel(getPrevChannel())
    }

    fun changeCurrentChannelToNext() {
        changeCurrentChannel(getNextChannel())
    }

    fun reverseEpgProgrammeOrNot(channel: Channel, programme: EpgProgramme) {
        val reverse = settingsViewModel.epgChannelReserveList.firstOrNull {
            it.test(channel, programme)
        }

        if (reverse != null) {
            settingsViewModel.epgChannelReserveList =
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList - reverse)
            Snackbar.show("取消预约：${reverse.channel} - ${reverse.programme}")
        } else {
            val newReserve = EpgProgrammeReserve(
                channel = channel.name,
                programme = programme.title,
                startAt = programme.startAt,
                endAt = programme.endAt,
            )

            settingsViewModel.epgChannelReserveList =
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList + newReserve)
            Snackbar.show("已预约：${channel.name} - ${programme.title}")
        }
    }

    fun supportPlayback(
        channel: Channel = _currentChannel,
        lineIdx: Int? = _currentChannelLineIdx,
    ): Boolean {
        val currentLineIdx = getLineIdx(
            channel.lineList,
            lineIdx,
            channel.standardName.ifBlank { channel.name },
        )
        return ChannelUtil.urlSupportPlayback(channel.lineList[currentLineIdx].url)
    }
}

@Composable
fun rememberMainContentState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
    videoPlayerState: VideoPlayerState = rememberVideoPlayerState(),
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    settingsViewModel: SettingsViewModel = settingsVM,
): MainContentState {
    val favoriteChannelListProviderUpdated by rememberUpdatedState(favoriteChannelListProvider)

    return remember(settingsVM.videoPlayerCore) {
        MainContentState(
            coroutineScope = coroutineScope,
            videoPlayerState = videoPlayerState,
            channelGroupListProvider = channelGroupListProvider,
            favoriteChannelListProvider = favoriteChannelListProviderUpdated,
            settingsViewModel = settingsViewModel,
        )
    }
}

private const val WATCHDOG_TICK_MS = 2_000L
private const val WATCHDOG_STALL_MS = 8_000L

/** 起播后连续缓冲超过该时长视为当前源跟不上，自动换线 */
private const val BUFFERING_STALL_MS = 6_000L

/** 后台预播转正：前台起播后等多久开始探针 */
private const val PREVIEW_PROBE_INITIAL_DELAY_MS = 5_000L
private const val PREVIEW_PROBE_TICK_MS = 500L

/** 探针 position 超过该时长不推进视为卡住，放弃本次探针 */
private const val PREVIEW_PROBE_STALL_MS = 8_000L

/** 探针 position 超过该时长没前进就视为「不健康」，稳定计时清零 */
private const val PREVIEW_PROBE_ADVANCE_WINDOW_MS = 3_000L

/** 预播候选失败冷却后，隔多久再试下一个候选 */
private const val PREVIEW_PROBE_RETRY_MS = 10_000L

/** 探针连续失败达到该次数后，本频道降级回 HTTP 探测（弱盒子自适应） */
private const val PREVIEW_PROBE_FAILURE_THRESHOLD = 2

private const val PREVIEW_ABORT_START_FAILED = "探针无法启动"
private const val PREVIEW_ABORT_CHANGED = "频道或线路已变"
private const val PREVIEW_ABORT_MANUAL = "用户手动选线"
private const val PREVIEW_ABORT_SWITCH_OFF = "开关已关闭"
private const val PREVIEW_ABORT_OVERLAY = "打开了浮层"
private const val PREVIEW_ABORT_ENDED = "探针已结束"
private const val PREVIEW_ABORT_FOREGROUND = "前台不稳定"
private const val PREVIEW_ABORT_PROBE_ERROR = "探针报错"
private const val PREVIEW_ABORT_PROBE_INTERRUPTED = "探针画面中断"
private const val PREVIEW_ABORT_LOW_RES = "探针分辨率不足 1080"
private const val PREVIEW_ABORT_STALL = "探针位置停滞"
