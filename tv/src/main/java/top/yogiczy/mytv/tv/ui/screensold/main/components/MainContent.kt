package top.yogiczy.mytv.tv.ui.screensold.main.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.chanelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.Epg
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import org.json.JSONArray
import org.json.JSONObject
import top.yogiczy.mytv.tv.ai.AiBridge
import top.yogiczy.mytv.tv.ai.EpgHealth
import top.yogiczy.mytv.tv.ai.LiveMetrics
import top.yogiczy.mytv.tv.ui.material.PopupContent
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.material.popupable
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsSubCategories
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.audiotracks.AudioTracksScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelNumberSelectScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelSwitchScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelTempScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.rememberChannelNumberSelectState
import top.yogiczy.mytv.tv.ui.screensold.channelline.ChannelLineScreen
import top.yogiczy.mytv.tv.ui.screensold.classicchannel.ClassicChannelScreen
import top.yogiczy.mytv.tv.ui.screensold.datetime.DatetimeScreen
import top.yogiczy.mytv.tv.ui.screensold.epg.EpgProgrammeProgressScreen
import top.yogiczy.mytv.tv.ui.screensold.epg.EpgScreen
import top.yogiczy.mytv.tv.ui.screensold.epgreverse.EpgReverseScreen
import top.yogiczy.mytv.tv.ui.screensold.quickop.QuickOpScreen
import top.yogiczy.mytv.tv.ui.screensold.subtitletracks.SubtitleTracksScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.VideoPlayerControllerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayerdiaplaymode.VideoPlayerDisplayModeScreen
import top.yogiczy.mytv.tv.ui.screensold.videotracks.VideoTracksScreen
import top.yogiczy.mytv.tv.ui.screensold.webview.WebViewScreen
import top.yogiczy.mytv.tv.ui.utils.X5CoreManager

import top.yogiczy.mytv.tv.ui.utils.backHandler
import top.yogiczy.mytv.tv.ui.utils.handleDragGestures
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

@Composable
fun MainContent(
    modifier: Modifier = Modifier,
    filteredChannelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    epgListProvider: () -> EpgList = { EpgList() },
    settingsViewModel: SettingsViewModel = settingsVM,
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    toSettingsScreen: (SettingsSubCategories?) -> Unit = {},
    toHomeScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()

    val videoPlayerState =
        rememberVideoPlayerState(defaultDisplayModeProvider = { settingsViewModel.videoPlayerDisplayMode })
    val mainContentState = rememberMainContentState(
        videoPlayerState = videoPlayerState,
        channelGroupListProvider = filteredChannelGroupListProvider,
        favoriteChannelListProvider = favoriteChannelListProvider,
    )
    val channelNumberSelectState = rememberChannelNumberSelectState {
        val idx = it.toInt() - 1
        filteredChannelGroupListProvider().channelList.getOrNull(idx)?.let { channel ->
            mainContentState.changeCurrentChannel(channel)
        }
    }

    val appContext = LocalContext.current.applicationContext

    LaunchedEffect(mainContentState, videoPlayerState) {

        AiBridge.register(
            state = {
                val channel = mainContentState.currentChannel
                val line = runCatching { mainContentState.currentChannelLine }.getOrNull()
                val recent = runCatching { epgListProvider().recentProgramme(channel) }.getOrNull()
                JSONObject()
                    .put("page", if (mainContentState.isChannelScreenVisible) "channels" else "live")
                    .put(
                        "channel",
                        JSONObject()
                            .put("id", channel.standardName.ifBlank { channel.name })
                            .put("name", channel.name)
                            .put("no", channel.no)
                            .put("group", ""),
                    ).put(
                        "line",
                        JSONObject()
                            .put("index", mainContentState.currentChannelLineIdx + 1)
                            .put("total", channel.lineList.size)
                            .put("url", line?.url.orEmpty()),
                    ).put(
                        "playback",
                        JSONObject()
                            .put("playing", videoPlayerState.isPlaying)
                            .put("buffering", videoPlayerState.isBuffering)
                            .put("positionMs", videoPlayerState.currentPosition)
                            .put("durationMs", videoPlayerState.duration)
                            .put("networkError", mainContentState.isNetworkErrorVisible)
                            .put("networkRetryAtMs", mainContentState.networkErrorRetryAt)
                            .put("networkRecoveredSeq", mainContentState.networkRecoveredNoticeSeq),

                    ).put(
                        "video",
                        JSONObject()
                            .put("width", videoPlayerState.metadata.video?.width ?: 0)
                            .put("height", videoPlayerState.metadata.video?.height ?: 0),
                    ).put(
                        "epg",
                        JSONObject()
                            .put("now", recent?.now?.title.orEmpty())
                            .put("next", recent?.next?.title.orEmpty()),
                    ).put("supervisor", LiveMetrics.snapshot())
                    .put("epgHealth", EpgHealth.json())
                    .put("lineSortPolicy", top.yogiczy.mytv.tv.ui.utils.Configs.lineSortPolicy.name)
                    .put(
                        "previewPromote",
                        JSONObject()
                            .put("enabled", top.yogiczy.mytv.tv.ui.utils.Configs.iptvLinePreviewPromote)
                            .put("probeActive", videoPlayerState.isProbeActive)
                            .put("probeHeight", videoPlayerState.probeHeight)
                            .put(
                                "lowResFallback",
                                top.yogiczy.mytv.tv.ui.utils.Configs.iptvLowResFallback,
                            )
                            .put("probeFallbackHttp", mainContentState.isProbeFallbackToHttp),
                    )
                    .put(
                        "x5",
                        JSONObject()
                            .put("installedVersion", X5CoreManager.installedVersion)
                            .put("ready", X5CoreManager.isReady(appContext))
                            .put("phase", X5CoreManager.phase.name)
                            .put("message", X5CoreManager.message)
                            .put("lastSource", X5CoreManager.lastSource),
                    )

            },
            ui = {
                bridgeUiTree(
                    filteredChannelGroupListProvider().channelList,
                    mainContentState.currentChannel,
                )
            },
            actions = { action, args ->
                bridgeAction(
                    action,
                    args,
                    mainContentState,
                    videoPlayerState,
                    filteredChannelGroupListProvider,
                    appContext,
                )

            },
        )
    }
    DisposableEffect(Unit) {
        onDispose { AiBridge.unregister() }
    }

    val networkRecoveredSeq = mainContentState.networkRecoveredNoticeSeq
    LaunchedEffect(networkRecoveredSeq) {
        if (networkRecoveredSeq > 0) Snackbar.show("网络已恢复，继续播放")
    }


    Box(
        modifier = modifier
            .popupable()
            .backHandler { onBackPressed() }
            .handleKeyEvents(
                onUp = {
                    if (settingsViewModel.iptvChannelChangeFlip) mainContentState.changeCurrentChannelToNext()
                    else mainContentState.changeCurrentChannelToPrev()
                },
                onDown = {
                    if (settingsViewModel.iptvChannelChangeFlip) mainContentState.changeCurrentChannelToPrev()
                    else mainContentState.changeCurrentChannelToNext()
                },
                onLeft = {
                    if (mainContentState.currentChannel.lineList.size > 1) {
                        mainContentState.changeCurrentChannel(
                            mainContentState.currentChannel,
                            mainContentState.currentChannelLineIdx - 1,
                        )
                    }
                },
                onRight = {
                    if (mainContentState.currentChannel.lineList.size > 1) {
                        mainContentState.changeCurrentChannel(
                            mainContentState.currentChannel,
                            mainContentState.currentChannelLineIdx + 1,
                        )
                    }
                },
                onSelect = { mainContentState.isChannelScreenVisible = true },
                onLongSelect = { mainContentState.isQuickOpScreenVisible = true },
                onSettings = { mainContentState.isQuickOpScreenVisible = true },
                onLongLeft = { mainContentState.isEpgScreenVisible = true },
                onLongRight = { mainContentState.isChannelLineScreenVisible = true },
                onLongDown = { mainContentState.isVideoPlayerControllerScreenVisible = true },
                onNumber = { channelNumberSelectState.input(it) },
            )
            .handleDragGestures(
                onSwipeDown = {
                    if (settingsViewModel.iptvChannelChangeFlip) mainContentState.changeCurrentChannelToNext()
                    else mainContentState.changeCurrentChannelToPrev()
                },
                onSwipeUp = {
                    if (settingsViewModel.iptvChannelChangeFlip) mainContentState.changeCurrentChannelToPrev()
                    else mainContentState.changeCurrentChannelToNext()
                },
                onSwipeRight = {
                    if (mainContentState.currentChannel.lineList.size > 1) {
                        mainContentState.changeCurrentChannel(
                            mainContentState.currentChannel,
                            mainContentState.currentChannelLineIdx - 1,
                        )
                    }
                },
                onSwipeLeft = {
                    if (mainContentState.currentChannel.lineList.size > 1) {
                        mainContentState.changeCurrentChannel(
                            mainContentState.currentChannel,
                            mainContentState.currentChannelLineIdx + 1,
                        )
                    }
                },
            ),
    ) {
        VideoPlayerScreen(
            state = videoPlayerState,
            showMetadataProvider = { settingsViewModel.debugShowVideoPlayerMetadata },
            showErrorProvider = { settingsViewModel.debugDeveloperMode },
            switchingOverlay = {
                ChannelSwitchScreen(
                    channelProvider = { mainContentState.currentChannel },
                    channelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                )
            },
        )

        Visibility({ mainContentState.currentChannelLine.url.startsWith("webview://") }) {
            WebViewScreen(
                urlProvider = { mainContentState.currentChannelLine.url },
                channelProvider = { mainContentState.currentChannel },
                channelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                onVideoResolutionChanged = { width, height ->
                    videoPlayerState.metadata = videoPlayerState.metadata.copy(
                        video = (videoPlayerState.metadata.video
                            ?: VideoPlayer.Metadata.Video()).copy(
                            width = width,
                            height = height,
                        ),
                    )
                    // 这里原来还有一行 `isTempChannelScreenVisible = false`：页面上报分辨率时
                    // 直接把信息条关掉。那是「网页自带控件盖住信息条」时期留下的补丁，全屏修复后
                    // 已无必要，反而让网页线路的信息条变成「约 1 秒就消失」（2 秒定时器被抢跑）。
                    // 现在统一由 scheduleHideTempChannelScreen() 按时长设置收起。
                },
                onPlaybackFailed = { mainContentState.onCurrentLineFailed() },
                onPlaybackState = { playing, positionMs, durationMs ->
                    videoPlayerState.applyWebViewPlayback(playing, positionMs, durationMs)
                },

            )
        }
    }

    Visibility({ settingsViewModel.uiShowEpgProgrammePermanentProgress }) {
        EpgProgrammeProgressScreen(
            currentEpgProgrammeProvider = {
                mainContentState.currentPlaybackEpgProgramme ?: epgListProvider().recentProgramme(
                    mainContentState.currentChannel
                )?.now
            },
            videoPlayerCurrentPositionProvider = { videoPlayerState.currentPosition },
        )
    }

    Visibility({
        !mainContentState.isTempChannelScreenVisible
                && !mainContentState.isNetworkErrorVisible
                && !mainContentState.isChannelScreenVisible
                && !mainContentState.isQuickOpScreenVisible
                && !mainContentState.isEpgScreenVisible
                && !mainContentState.isChannelLineScreenVisible
                && channelNumberSelectState.channelNumber.isEmpty()
    }) {
        DatetimeScreen(showModeProvider = { settingsViewModel.uiTimeShowMode })
    }

    ChannelNumberSelectScreen(channelNumberProvider = { channelNumberSelectState.channelNumber })

    Visibility({
        mainContentState.isTempChannelScreenVisible
                && !mainContentState.isNetworkErrorVisible
                && !mainContentState.isChannelScreenVisible
                && !mainContentState.isQuickOpScreenVisible
                && !mainContentState.isEpgScreenVisible
                && !mainContentState.isChannelLineScreenVisible
                && !mainContentState.isVideoPlayerControllerScreenVisible
                && channelNumberSelectState.channelNumber.isEmpty()
    }) {
        ChannelTempScreen(
            channelProvider = { mainContentState.currentChannel },
            channelLineIdxProvider = { mainContentState.currentChannelLineIdx },
            recentEpgProgrammeProvider = {
                epgListProvider().recentProgramme(mainContentState.currentChannel)
            },
            currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
            playerMetadataProvider = { videoPlayerState.metadata },
        )
    }

    Visibility({ mainContentState.isNetworkErrorVisible }) {
        NetworkErrorScreen(
            channelProvider = { mainContentState.networkErrorChannel },
            lineIdxProvider = { mainContentState.currentChannelLineIdx },
            retryAtProvider = { mainContentState.networkErrorRetryAt },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isEpgScreenVisible },
        onDismissRequest = { mainContentState.isEpgScreenVisible = false },
    ) {
        EpgScreen(
            epgProvider = {
                epgListProvider().match(mainContentState.currentChannel) ?: Epg.empty(
                    mainContentState.currentChannel
                )
            },
            epgProgrammeReserveListProvider = {
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList.filter {
                    it.channel == mainContentState.currentChannel.name
                })
            },
            supportPlaybackProvider = { mainContentState.supportPlayback() },
            currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
            onEpgProgrammePlayback = {
                mainContentState.isEpgScreenVisible = false
                mainContentState.changeCurrentChannel(
                    mainContentState.currentChannel,
                    mainContentState.currentChannelLineIdx,
                    it,
                )
            },
            onEpgProgrammeReserve = { programme ->
                mainContentState.reverseEpgProgrammeOrNot(
                    mainContentState.currentChannel, programme
                )
            },
            onClose = { mainContentState.isEpgScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isChannelLineScreenVisible },
        onDismissRequest = { mainContentState.isChannelLineScreenVisible = false },
    ) {
        ChannelLineScreen(
            channelProvider = { mainContentState.currentChannel },
            currentLineProvider = { mainContentState.currentChannelLine },
            onLineSelected = {
                mainContentState.isChannelLineScreenVisible = false
                mainContentState.selectLineManually(
                    mainContentState.currentChannel,
                    mainContentState.currentChannel.lineList.indexOf(it),
                )
            },
            onApplyOrder = { order ->
                mainContentState.applyCurrentChannelLineOrder(order)
            },
            onClose = { mainContentState.isChannelLineScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isVideoPlayerControllerScreenVisible },
        onDismissRequest = { mainContentState.isVideoPlayerControllerScreenVisible = false },
    ) {
        val threshold = 1000L * 60 * 60 * 24 * 365
        val hour0 = -28800000L

        VideoPlayerControllerScreen(
            isVideoPlayerPlayingProvider = { videoPlayerState.isPlaying },
            isVideoPlayerBufferingProvider = { videoPlayerState.isBuffering },
            videoPlayerCurrentPositionProvider = {
                if (videoPlayerState.currentPosition >= threshold) videoPlayerState.currentPosition
                else hour0 + videoPlayerState.currentPosition
            },
            videoPlayerDurationProvider = {
                if (videoPlayerState.currentPosition >= threshold) {
                    val playback = mainContentState.currentPlaybackEpgProgramme

                    if (playback != null) {
                        playback.startAt to playback.endAt
                    } else {
                        val programme =
                            epgListProvider().recentProgramme(mainContentState.currentChannel)?.now
                        (programme?.startAt ?: hour0) to (programme?.endAt ?: hour0)
                    }
                } else {
                    hour0 to (hour0 + videoPlayerState.duration)
                }
            },
            onVideoPlayerPlay = { videoPlayerState.play() },
            onVideoPlayerPause = { videoPlayerState.pause() },
            onVideoPlayerSeekTo = { videoPlayerState.seekTo(it) },
            onClose = { mainContentState.isVideoPlayerControllerScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isVideoPlayerDisplayModeScreenVisible },
        onDismissRequest = { mainContentState.isVideoPlayerDisplayModeScreenVisible = false },
    ) {
        VideoPlayerDisplayModeScreen(
            currentDisplayModeProvider = { videoPlayerState.displayMode },
            onDisplayModeChanged = { videoPlayerState.displayMode = it },
            onApplyToGlobal = {
                mainContentState.isVideoPlayerDisplayModeScreenVisible = false
                settingsViewModel.videoPlayerDisplayMode = videoPlayerState.displayMode
                Snackbar.show("已应用到全局")
            },
            onClose = { mainContentState.isVideoPlayerDisplayModeScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isVideoTracksScreenVisible },
        onDismissRequest = { mainContentState.isVideoTracksScreenVisible = false },
    ) {
        VideoTracksScreen(
            trackListProvider = { videoPlayerState.metadata.videoTracks },
            onTrackChanged = {
                videoPlayerState.selectVideoTrack(it)
                mainContentState.isVideoTracksScreenVisible = false
            },
            onClose = { mainContentState.isVideoTracksScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isAudioTracksScreenVisible },
        onDismissRequest = { mainContentState.isAudioTracksScreenVisible = false },
    ) {
        AudioTracksScreen(
            trackListProvider = { videoPlayerState.metadata.audioTracks },
            onTrackChanged = {
                videoPlayerState.selectAudioTrack(it)
                mainContentState.isAudioTracksScreenVisible = false
            },
            onClose = { mainContentState.isAudioTracksScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isSubtitleTracksScreenVisible },
        onDismissRequest = { mainContentState.isSubtitleTracksScreenVisible = false },
    ) {
        SubtitleTracksScreen(
            trackListProvider = { videoPlayerState.metadata.subtitleTracks },
            onTrackChanged = {
                videoPlayerState.selectSubtitleTrack(it)
                mainContentState.isSubtitleTracksScreenVisible = false
            },
            onClose = { mainContentState.isSubtitleTracksScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isQuickOpScreenVisible },
        onDismissRequest = { mainContentState.isQuickOpScreenVisible = false },
    ) {
        QuickOpScreen(
            currentChannelProvider = { mainContentState.currentChannel },
            currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
            currentChannelNumberProvider = {
                (filteredChannelGroupListProvider().channelList.indexOf(mainContentState.currentChannel) + 1).toString()
            },
            epgListProvider = epgListProvider,
            currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
            playerDisplayModeProvider = { videoPlayerState.displayMode },
            videoPlayerMetadataProvider = { videoPlayerState.metadata },
            onShowEpg = {
                mainContentState.isQuickOpScreenVisible = false
                mainContentState.isEpgScreenVisible = true
            },
            onShowChannelLine = {
                mainContentState.isQuickOpScreenVisible = false
                mainContentState.isChannelLineScreenVisible = true
            },
            onShowVideoPlayerController = {
                mainContentState.isQuickOpScreenVisible = false
                mainContentState.isVideoPlayerControllerScreenVisible = true
            },
            onShowVideoPlayerDisplayMode = {
                mainContentState.isQuickOpScreenVisible = false
                mainContentState.isVideoPlayerDisplayModeScreenVisible = true
            },
            onShowVideoTracks = {
                mainContentState.isQuickOpScreenVisible = false
                mainContentState.isVideoTracksScreenVisible = true
            },
            onShowAudioTracks = {
                mainContentState.isQuickOpScreenVisible = false
                mainContentState.isAudioTracksScreenVisible = true
            },
            onShowSubtitleTracks = {
                mainContentState.isQuickOpScreenVisible = false
                mainContentState.isSubtitleTracksScreenVisible = true
            },
        toHomeScreen = {
            mainContentState.isQuickOpScreenVisible = false
            toHomeScreen()
        },
        toSettingsScreen = {
            mainContentState.isQuickOpScreenVisible = false
            toSettingsScreen(it)
        },
            onClearCache = {
                settingsViewModel.iptvChannelLinePlayableHostList = emptySet()
                settingsViewModel.iptvChannelLinePlayableUrlList = emptySet()
                coroutineScope.launch {
                    IptvRepository(settingsViewModel.iptvSourceCurrent).clearCache()
                    EpgRepository(settingsViewModel.epgSourceCurrent).clearCache()
                    Snackbar.show("缓存已清除，请重启应用")
                }
            },
            onClose = { mainContentState.isQuickOpScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isChannelScreenVisible && !settingsViewModel.uiUseClassicPanelScreen },
        onDismissRequest = { mainContentState.isChannelScreenVisible = false },
    ) {
        ChannelScreen(
            channelGroupListProvider = filteredChannelGroupListProvider,
            favoriteChannelListProvider = favoriteChannelListProvider,
            currentChannelProvider = { mainContentState.currentChannel },
            currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
            showChannelLogoProvider = { settingsViewModel.uiShowChannelLogo },
            onChannelSelected = {
                mainContentState.isChannelScreenVisible = false
                mainContentState.changeCurrentChannel(it)
            },
            onChannelFavoriteToggle = onChannelFavoriteToggle,
            epgListProvider = epgListProvider,
            showEpgProgrammeProgressProvider = { settingsViewModel.uiShowEpgProgrammeProgress },
            currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
            videoPlayerMetadataProvider = { videoPlayerState.metadata },
            channelFavoriteEnabledProvider = { settingsViewModel.iptvChannelFavoriteEnable },
            channelFavoriteListVisibleProvider = { settingsViewModel.iptvChannelFavoriteListVisible },
            onChannelFavoriteListVisibleChange = {
                settingsViewModel.iptvChannelFavoriteListVisible = it
            },
            onClose = { mainContentState.isChannelScreenVisible = false },
        )
    }

    PopupContent(
        visibleProvider = { mainContentState.isChannelScreenVisible && settingsViewModel.uiUseClassicPanelScreen },
        onDismissRequest = { mainContentState.isChannelScreenVisible = false },
    ) {
        ClassicChannelScreen(
            channelGroupListProvider = filteredChannelGroupListProvider,
            favoriteChannelListProvider = favoriteChannelListProvider,
            currentChannelProvider = { mainContentState.currentChannel },
            currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
            showChannelLogoProvider = { settingsViewModel.uiShowChannelLogo },
            onChannelSelected = {
                mainContentState.isChannelScreenVisible = false
                mainContentState.changeCurrentChannel(it)
            },
            onChannelFavoriteToggle = onChannelFavoriteToggle,
            epgListProvider = epgListProvider,
            epgProgrammeReserveListProvider = {
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList)
            },
            showEpgProgrammeProgressProvider = { settingsViewModel.uiShowEpgProgrammeProgress },
            supportPlaybackProvider = { mainContentState.supportPlayback(it, null) },
            currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
            onEpgProgrammePlayback = { channel, programme ->
                mainContentState.isChannelScreenVisible = false
                mainContentState.changeCurrentChannel(channel, null, programme)
            },
            onEpgProgrammeReserve = { channel, programme ->
                mainContentState.reverseEpgProgrammeOrNot(channel, programme)
            },
            videoPlayerMetadataProvider = { videoPlayerState.metadata },
            channelFavoriteEnabledProvider = { settingsViewModel.iptvChannelFavoriteEnable },
            channelFavoriteListVisibleProvider = { settingsViewModel.iptvChannelFavoriteListVisible },
            onChannelFavoriteListVisibleChange = {
                settingsViewModel.iptvChannelFavoriteListVisible = it
            },
            onClose = { mainContentState.isChannelScreenVisible = false },
        )
    }

    EpgReverseScreen(
        epgProgrammeReserveListProvider = { settingsViewModel.epgChannelReserveList },
        onConfirmReserve = { reserve ->
            filteredChannelGroupListProvider().channelList.firstOrNull { it.name == reserve.channel }
                ?.let {
                    mainContentState.changeCurrentChannel(it)
                }
        },
        onDeleteReserve = { reserve ->
            settingsViewModel.epgChannelReserveList =
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList - reserve)
        },
    )
}
private fun bridgeUiTree(
    channels: List<Channel>,
    current: Channel,
): JSONObject {
    val nodes = JSONArray()
    nodes.put(
        JSONObject()
            .put("id", "page.live")
            .put("role", "PAGE")
            .put("text", "直播")
            .put("focused", false),
    )
    nodes.put(
        JSONObject()
            .put("id", "nav.channels")
            .put("role", "BUTTON")
            .put("text", "频道面板")
            .put("focused", false),
    )
    channels.take(BRIDGE_MAX_CHANNELS).forEach { channel ->
        val id = channel.standardName.ifBlank { channel.name }
        nodes.put(
            JSONObject()
                .put("id", "channel.$id")
                .put("role", "LIST_ITEM")
                .put("text", channel.name)
                .put("focused", channel.standardName == current.standardName && channel.name == current.name),
        )
    }
    return JSONObject().put("nodes", nodes)
}

private fun bridgeAction(
    action: String,
    args: JSONObject,
    state: MainContentState,
    player: VideoPlayerState,
    groupsProvider: () -> ChannelGroupList,
    context: android.content.Context,
): JSONObject {

    val channels = groupsProvider().channelList
    fun findChannel(): Channel? {
        val key = args.optString("channel").ifBlank { args.optString("id") }
        val index = args.optInt("index", 0)
        return when {
            index in 1..channels.size -> channels[index - 1]
            key.isBlank() -> null
            else ->
                channels.firstOrNull {
                    it.standardName == key || it.name == key || it.no == key
                }
        }
    }

    when (action) {
        "play" -> {
            val channel = findChannel() ?: return JSONObject().put("ok", false).put("error", "channel not found")
            state.changeCurrentChannel(channel)
        }
        "next" -> state.changeCurrentChannelToNext()
        "prev" -> state.changeCurrentChannelToPrev()
        "switchLine" -> {
            val index = args.optInt("index", 0)
            val channel = state.currentChannel
            if (index !in 1..channel.lineList.size) {
                return JSONObject().put("ok", false).put("error", "line index out of range")
            }
            state.selectLineManually(channel, index - 1)
        }
        "pause" -> player.pause()
        "resume" -> player.play()
        "togglePause" -> if (player.isPlaying) player.pause() else player.play()
        "channels" -> state.isChannelScreenVisible = args.optBoolean("open", true)
        // 网页内核（X5）离线安装：腾讯服务端不给电视盒子下发内核，只能用本地 .tbs 安装。
        // 路径默认取应用外部私有目录下的 x5core.apk（adb push 进去即可），供 AI/脚本一键装机。
        "x5InstallLocal" -> {
            val version = args.optInt("version", 0).takeIf { it > 0 } ?: 46270
            val path = args.optString("path").ifBlank {
                val external = context.getExternalFilesDir(null)
                val candidate = listOfNotNull(
                    external?.let { java.io.File(it, "x5core.apk") },
                    java.io.File(context.filesDir, "x5core.apk"),
                ).firstOrNull { it.exists() }
                candidate?.absolutePath.orEmpty()
            }
            if (path.isBlank() || !java.io.File(path).exists()) {
                return JSONObject().put("ok", false).put("error", "x5 core file not found")
            }
            X5CoreManager.installLocal(context, path, version)
            return JSONObject().put("ok", true).put("action", action)
                .put("path", path).put("version", version)
        }
        "x5Status" -> return JSONObject().put("ok", true).put("action", action)
            .put("installedVersion", X5CoreManager.installedVersion)
            .put("ready", X5CoreManager.isReady(context))
            .put("phase", X5CoreManager.phase.name)
            .put("message", X5CoreManager.message)
            .put("lastSource", X5CoreManager.lastSource)
            .put("candidates", org.json.JSONArray(X5CoreManager.coreUrlCandidates()))
        // 走自己的直链下载（args.url 可覆盖 BuildConfig，便于本地起 HTTP 服务验证）
        "x5Download" -> {
            val url = args.optString("url")
            if (url.isNotBlank()) X5CoreManager.downloadFromUrl(context, url) else X5CoreManager.download(context)
            return JSONObject().put("ok", true).put("action", action).put("url", url)
        }
        "x5Clear" -> {
            X5CoreManager.clear(context)
            return JSONObject().put("ok", true).put("action", action)
        }
        else -> return JSONObject().put("ok", false).put("error", "unknown action: $action")

    }
    return JSONObject().put("ok", true).put("action", action)
}

private const val BRIDGE_MAX_CHANNELS = 200

/**
 * 离线态：连续快速重试仍失败后展示。
 * 黑屏 + 居中频道信息 + 距下次自动重试的倒计时。
 */
@Composable
private fun NetworkErrorScreen(
    channelProvider: () -> Channel,
    lineIdxProvider: () -> Int,
    retryAtProvider: () -> Long,
) {
    val channel = channelProvider()
    var remainSec by remember { mutableStateOf(0L) }

    LaunchedEffect(retryAtProvider()) {
        while (true) {
            remainSec =
                ((retryAtProvider() - System.currentTimeMillis()) / 1000).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = channel.name,
                color = Color.White,
                fontSize = 42.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "线路 ${lineIdxProvider() + 1}/${channel.lineList.size} · 网络异常，已停止重试",
                color = Color(0xFFB0B0B0),
                fontSize = 24.sp,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "将在 ${remainSec / 60}:${(remainSec % 60).toString().padStart(2, '0')} 后自动重试",
                color = Color(0xFFFFB300),
                fontSize = 24.sp,
            )
        }
    }
}
