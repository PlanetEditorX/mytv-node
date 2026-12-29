package top.yogiczy.mytv.tv.ui.screen.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistoryList
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.VodSourceList
import top.yogiczy.mytv.tv.NodeIntegration
import top.yogiczy.mytv.tv.sync.CloudSyncProvider
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.components.AppThemeDef
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerDisplayMode
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.tv.ui.utils.normalizeHomeSectionHidden
import top.yogiczy.mytv.tv.ui.utils.normalizeHomeSectionOrder

class SettingsViewModel : ViewModel() {
    private var _appBootLaunch by mutableStateOf(false)
    var appBootLaunch: Boolean
        get() = _appBootLaunch
        set(value) {
            _appBootLaunch = value
            Configs.appBootLaunch = value
            afterSetWhenCloudSyncAutoPull()
        }

    /** 开机自启延迟秒数，0 表示收到广播后立即启动 */
    private var _appBootLaunchDelaySec by mutableStateOf(Configs.DEFAULT_BOOT_LAUNCH_DELAY_SEC)
    var appBootLaunchDelaySec: Int
        get() = _appBootLaunchDelaySec
        set(value) {
            val fixed = value.coerceIn(
                Configs.MIN_BOOT_LAUNCH_DELAY_SEC,
                Configs.MAX_BOOT_LAUNCH_DELAY_SEC,
            )
            _appBootLaunchDelaySec = fixed
            Configs.appBootLaunchDelaySec = fixed
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appLastLatestVersion by mutableStateOf("")
    var appLastLatestVersion: String
        get() = _appLastLatestVersion
        set(value) {
            _appLastLatestVersion = value
            Configs.appLastLatestVersion = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appAgreementAgreed by mutableStateOf(false)
    var appAgreementAgreed: Boolean
        get() = _appAgreementAgreed
        set(value) {
            _appAgreementAgreed = value
            Configs.appAgreementAgreed = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appStartupScreen by mutableStateOf(Screens.Live.name)
    var appStartupScreen: String
        get() = _appStartupScreen
        set(value) {
            _appStartupScreen = value
            Configs.appStartupScreen = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _debugDeveloperMode by mutableStateOf(false)
    var debugDeveloperMode: Boolean
        get() = _debugDeveloperMode
        set(value) {
            _debugDeveloperMode = value
            Configs.debugDeveloperMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _debugShowFps by mutableStateOf(false)
    var debugShowFps: Boolean
        get() = _debugShowFps
        set(value) {
            _debugShowFps = value
            Configs.debugShowFps = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _debugShowVideoPlayerMetadata by mutableStateOf(false)
    var debugShowVideoPlayerMetadata: Boolean
        get() = _debugShowVideoPlayerMetadata
        set(value) {
            _debugShowVideoPlayerMetadata = value
            Configs.debugShowVideoPlayerMetadata = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _debugShowLayoutGrids by mutableStateOf(false)
    var debugShowLayoutGrids: Boolean
        get() = _debugShowLayoutGrids
        set(value) {
            _debugShowLayoutGrids = value
            Configs.debugShowLayoutGrids = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvSourceCacheTime by mutableLongStateOf(0)
    var iptvSourceCacheTime: Long
        get() = _iptvSourceCacheTime
        set(value) {
            _iptvSourceCacheTime = value
            Configs.iptvSourceCacheTime = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvSourceCurrent by mutableStateOf(IptvSource())
    var iptvSourceCurrent: IptvSource
        get() = _iptvSourceCurrent
        set(value) {
            _iptvSourceCurrent = value
            Configs.iptvSourceCurrent = value
            NodeIntegration.onSourcesChanged()
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvSourceList by mutableStateOf(IptvSourceList())
    var iptvSourceList: IptvSourceList
        get() = _iptvSourceList
        set(value) {
            _iptvSourceList = value
            Configs.iptvSourceList = value
            NodeIntegration.onSourcesChanged()
            afterSetWhenCloudSyncAutoPull()
        }

    private var _vodSourceCurrent by mutableStateOf(VodSource())
    var vodSourceCurrent: VodSource
        get() = _vodSourceCurrent
        set(value) {
            _vodSourceCurrent = value
            Configs.vodSourceCurrent = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _vodSourceList by mutableStateOf(VodSourceList())
    var vodSourceList: VodSourceList
        get() = _vodSourceList
        set(value) {
            _vodSourceList = value
            Configs.vodSourceList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _vodPlayHistory by mutableStateOf(VodPlayHistoryList())
    var vodPlayHistory: VodPlayHistoryList
        get() = _vodPlayHistory
        set(value) {
            _vodPlayHistory = value
            Configs.vodPlayHistory = value
        }

    private var _iptvChannelGroupHiddenList by mutableStateOf(emptySet<String>())
    var iptvChannelGroupHiddenList: Set<String>
        get() = _iptvChannelGroupHiddenList
        set(value) {
            _iptvChannelGroupHiddenList = value
            Configs.iptvChannelGroupHiddenList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelHiddenList by mutableStateOf(emptySet<String>())
    var iptvChannelHiddenList: Set<String>
        get() = _iptvChannelHiddenList
        set(value) {
            _iptvChannelHiddenList = value
            Configs.iptvChannelHiddenList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvHybridMode by mutableStateOf(Configs.IptvHybridMode.DISABLE)
    var iptvHybridMode: Configs.IptvHybridMode
        get() = _iptvHybridMode
        set(value) {
            _iptvHybridMode = value
            Configs.iptvHybridMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    // 与 Configs.iptvSimilarChannelMerge 的默认值保持一致，避免首帧渲染出「关」再被 init 纠正
    private var _iptvSimilarChannelMerge by mutableStateOf(true)
    var iptvSimilarChannelMerge: Boolean
        get() = _iptvSimilarChannelMerge
        set(value) {
            _iptvSimilarChannelMerge = value
            Configs.iptvSimilarChannelMerge = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvAggregateMode by mutableStateOf(false)
    var iptvAggregateMode: Boolean
        get() = _iptvAggregateMode
        set(value) {
            _iptvAggregateMode = value
            Configs.iptvAggregateMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvAggregateSourceNames by mutableStateOf(emptySet<String>())
    var iptvAggregateSourceNames: Set<String>
        get() = _iptvAggregateSourceNames
        set(value) {
            _iptvAggregateSourceNames = value
            Configs.iptvAggregateSourceNames = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvAggregateChannels by mutableStateOf(Configs.aggregateDefaultChannels())
    var iptvAggregateChannels: Set<String>
        get() = _iptvAggregateChannels
        set(value) {
            _iptvAggregateChannels = value
            Configs.iptvAggregateChannels = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLogoProvider by mutableStateOf("")
    var iptvChannelLogoProvider: String
        get() = _iptvChannelLogoProvider
        set(value) {
            _iptvChannelLogoProvider = value
            Configs.iptvChannelLogoProvider = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLogoOverride by mutableStateOf(false)
    var iptvChannelLogoOverride: Boolean
        get() = _iptvChannelLogoOverride
        set(value) {
            _iptvChannelLogoOverride = value
            Configs.iptvChannelLogoOverride = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelFavoriteEnable by mutableStateOf(false)
    var iptvChannelFavoriteEnable: Boolean
        get() = _iptvChannelFavoriteEnable
        set(value) {
            _iptvChannelFavoriteEnable = value
            Configs.iptvChannelFavoriteEnable = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelFavoriteListVisible by mutableStateOf(false)
    var iptvChannelFavoriteListVisible: Boolean
        get() = _iptvChannelFavoriteListVisible
        set(value) {
            _iptvChannelFavoriteListVisible = value
            Configs.iptvChannelFavoriteListVisible = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelFavoriteList by mutableStateOf(ChannelFavoriteList())
    var iptvChannelFavoriteList: ChannelFavoriteList
        get() = _iptvChannelFavoriteList
        set(value) {
            _iptvChannelFavoriteList = value
            Configs.iptvChannelFavoriteList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLastPlay by mutableStateOf(Channel.EMPTY)
    var iptvChannelLastPlay: Channel
        get() = _iptvChannelLastPlay
        set(value) {
            _iptvChannelLastPlay = value
            Configs.iptvChannelLastPlay = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLinePlayableHostList by mutableStateOf(emptySet<String>())
    var iptvChannelLinePlayableHostList: Set<String>
        get() = _iptvChannelLinePlayableHostList
        set(value) {
            _iptvChannelLinePlayableHostList = value
            Configs.iptvChannelLinePlayableHostList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelLinePlayableUrlList by mutableStateOf(emptySet<String>())
    var iptvChannelLinePlayableUrlList: Set<String>
        get() = _iptvChannelLinePlayableUrlList
        set(value) {
            _iptvChannelLinePlayableUrlList = value
            Configs.iptvChannelLinePlayableUrlList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelChangeFlip by mutableStateOf(false)
    var iptvChannelChangeFlip: Boolean
        get() = _iptvChannelChangeFlip
        set(value) {
            _iptvChannelChangeFlip = value
            Configs.iptvChannelChangeFlip = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvLineAutoQuality by mutableStateOf(true)
    var iptvLineAutoQuality: Boolean
        get() = _iptvLineAutoQuality
        set(value) {
            _iptvLineAutoQuality = value
            Configs.iptvLineAutoQuality = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvLinePreviewPromote by mutableStateOf(false)
    var iptvLinePreviewPromote: Boolean
        get() = _iptvLinePreviewPromote
        set(value) {
            _iptvLinePreviewPromote = value
            Configs.iptvLinePreviewPromote = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvLowResFallback by mutableStateOf(true)
    var iptvLowResFallback: Boolean
        get() = _iptvLowResFallback
        set(value) {
            _iptvLowResFallback = value
            Configs.iptvLowResFallback = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvSwitchChannelWhenAllLinesFail by mutableStateOf(true)
    var iptvSwitchChannelWhenAllLinesFail: Boolean
        get() = _iptvSwitchChannelWhenAllLinesFail
        set(value) {
            _iptvSwitchChannelWhenAllLinesFail = value
            Configs.iptvSwitchChannelWhenAllLinesFail = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _lineSortPolicy by mutableStateOf(Configs.LineSortPolicy.QUALITY)
    var lineSortPolicy: Configs.LineSortPolicy
        get() = _lineSortPolicy
        set(value) {
            _lineSortPolicy = value
            Configs.lineSortPolicy = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelNoSelectEnable by mutableStateOf(false)
    var iptvChannelNoSelectEnable: Boolean
        get() = _iptvChannelNoSelectEnable
        set(value) {
            _iptvChannelNoSelectEnable = value
            Configs.iptvChannelNoSelectEnable = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _iptvChannelChangeListLoop by mutableStateOf(false)
    var iptvChannelChangeListLoop: Boolean
        get() = _iptvChannelChangeListLoop
        set(value) {
            _iptvChannelChangeListLoop = value
            Configs.iptvChannelChangeListLoop = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgEnable by mutableStateOf(false)
    var epgEnable: Boolean
        get() = _epgEnable
        set(value) {
            _epgEnable = value
            Configs.epgEnable = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgTimezoneWarningMode by mutableStateOf("OFF")
    var epgTimezoneWarningMode: String
        get() = _epgTimezoneWarningMode
        set(value) {
            _epgTimezoneWarningMode = value
            Configs.epgTimezoneWarningMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgTimeShiftMode by mutableStateOf(1)
    var epgTimeShiftMode: Int
        get() = _epgTimeShiftMode
        set(value) {
            _epgTimeShiftMode = value.coerceIn(0, 3)
            Configs.epgTimeShiftMode = _epgTimeShiftMode
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgSourceCurrent by mutableStateOf(EpgSource())
    var epgSourceCurrent: EpgSource
        get() = _epgSourceCurrent
        set(value) {
            _epgSourceCurrent = value
            Configs.epgSourceCurrent = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgSourceList by mutableStateOf(EpgSourceList())
    var epgSourceList: EpgSourceList
        get() = _epgSourceList
        set(value) {
            _epgSourceList = value
            Configs.epgSourceList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgRefreshTimeThreshold by mutableIntStateOf(0)
    var epgRefreshTimeThreshold: Int
        get() = _epgRefreshTimeThreshold
        set(value) {
            _epgRefreshTimeThreshold = value
            Configs.epgRefreshTimeThreshold = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgSourceFollowIptv by mutableStateOf(false)
    var epgSourceFollowIptv: Boolean
        get() = _epgSourceFollowIptv
        set(value) {
            _epgSourceFollowIptv = value
            Configs.epgSourceFollowIptv = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _epgChannelReserveList by mutableStateOf(EpgProgrammeReserveList())
    var epgChannelReserveList: EpgProgrammeReserveList
        get() = _epgChannelReserveList
        set(value) {
            _epgChannelReserveList = value
            Configs.epgChannelReserveList = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowEpgProgrammeProgress by mutableStateOf(false)
    var uiShowEpgProgrammeProgress: Boolean
        get() = _uiShowEpgProgrammeProgress
        set(value) {
            _uiShowEpgProgrammeProgress = value
            Configs.uiShowEpgProgrammeProgress = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowEpgProgrammePermanentProgress by mutableStateOf(false)
    var uiShowEpgProgrammePermanentProgress: Boolean
        get() = _uiShowEpgProgrammePermanentProgress
        set(value) {
            _uiShowEpgProgrammePermanentProgress = value
            Configs.uiShowEpgProgrammePermanentProgress = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowChannelLogo by mutableStateOf(true)
    var uiShowChannelLogo: Boolean
        get() = _uiShowChannelLogo
        set(value) {
            _uiShowChannelLogo = value
            Configs.uiShowChannelLogo = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowChannelPreview by mutableStateOf(false)
    var uiShowChannelPreview: Boolean
        get() = _uiShowChannelPreview
        set(value) {
            _uiShowChannelPreview = value
            Configs.uiShowChannelPreview = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowRecentWatching by mutableStateOf(true)
    var uiShowRecentWatching: Boolean
        get() = _uiShowRecentWatching
        set(value) {
            _uiShowRecentWatching = value
            Configs.uiShowRecentWatching = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowHomeCarousel by mutableStateOf(true)
    var uiShowHomeCarousel: Boolean
        get() = _uiShowHomeCarousel
        set(value) {
            _uiShowHomeCarousel = value
            Configs.uiShowHomeCarousel = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiShowHomeRecommend by mutableStateOf(true)
    var uiShowHomeRecommend: Boolean
        get() = _uiShowHomeRecommend
        set(value) {
            _uiShowHomeRecommend = value
            Configs.uiShowHomeRecommend = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiHomeSectionOrder by mutableStateOf(Configs.uiHomeSectionOrder)
    var uiHomeSectionOrder: String
        get() = _uiHomeSectionOrder
        set(value) {
            _uiHomeSectionOrder = normalizeHomeSectionOrder(value)
            Configs.uiHomeSectionOrder = _uiHomeSectionOrder
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiHomeSectionHidden by mutableStateOf(Configs.uiHomeSectionHidden)
    var uiHomeSectionHidden: String
        get() = _uiHomeSectionHidden
        set(value) {
            _uiHomeSectionHidden = normalizeHomeSectionHidden(value)
            Configs.uiHomeSectionHidden = _uiHomeSectionHidden
            afterSetWhenCloudSyncAutoPull()
        }

    fun toggleHomeSectionHidden(section: String) {
        val hidden = _uiHomeSectionHidden.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toMutableSet()
        if (!hidden.add(section)) hidden.remove(section)
        uiHomeSectionHidden = hidden.joinToString(",")
    }

    private var _vodCacheTtlHours by mutableStateOf(Configs.vodCacheTtlHours)
    var vodCacheTtlHours: Int
        get() = _vodCacheTtlHours
        set(value) {
            _vodCacheTtlHours = value.coerceIn(0, 24)
            Configs.vodCacheTtlHours = _vodCacheTtlHours
            VodCatalog.cacheTtlMs = _vodCacheTtlHours * 60L * 60L * 1000L
        }

    /** 把首页模块上移/下移一位；导航固定头部，其余模块都可调整。 */
    fun moveHomeSection(section: String, delta: Int) {
        val order = _uiHomeSectionOrder.split(",").toMutableList()
        val from = order.indexOf(section)
        if (from < 0) return
        val minIndex = if (order.firstOrNull() == "nav") 1 else 0
        val to = when {
            delta < 0 && from <= minIndex -> order.lastIndex
            delta > 0 && from >= order.lastIndex -> minIndex
            else -> (from + delta).coerceIn(minIndex, order.lastIndex)
        }
        if (to == from) return
        val moved = order.removeAt(from)
        order.add(to, moved)
        uiHomeSectionOrder = order.joinToString(",")
    }

    private var _uiUseClassicPanelScreen by mutableStateOf(Configs.uiUseClassicPanelScreen)
    var uiUseClassicPanelScreen: Boolean
        get() = _uiUseClassicPanelScreen
        set(value) {
            _uiUseClassicPanelScreen = value
            Configs.uiUseClassicPanelScreen = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiDensityScaleRatio by mutableFloatStateOf(0f)
    var uiDensityScaleRatio: Float
        get() = _uiDensityScaleRatio
        set(value) {
            _uiDensityScaleRatio = value
            Configs.uiDensityScaleRatio = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiFontScaleRatio by mutableFloatStateOf(1f)
    var uiFontScaleRatio: Float
        get() = _uiFontScaleRatio
        set(value) {
            _uiFontScaleRatio = value
            Configs.uiFontScaleRatio = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiTimeShowMode by mutableStateOf(Configs.UiTimeShowMode.HIDDEN)
    var uiTimeShowMode: Configs.UiTimeShowMode
        get() = _uiTimeShowMode
        set(value) {
            _uiTimeShowMode = value
            Configs.uiTimeShowMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiFocusOptimize by mutableStateOf(false)
    var uiFocusOptimize: Boolean
        get() = _uiFocusOptimize
        set(value) {
            _uiFocusOptimize = value
            Configs.uiFocusOptimize = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiStartupPrefetchVod by mutableStateOf(true)
    var uiStartupPrefetchVod: Boolean
        get() = _uiStartupPrefetchVod
        set(value) {
            _uiStartupPrefetchVod = value
            Configs.uiStartupPrefetchVod = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiScreenAutoCloseDelay by mutableLongStateOf(0)
    var uiScreenAutoCloseDelay: Long
        get() = _uiScreenAutoCloseDelay
        set(value) {
            _uiScreenAutoCloseDelay = value
            Configs.uiScreenAutoCloseDelay = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _uiTempChannelScreenShowSec by mutableIntStateOf(3)
    var uiTempChannelScreenShowSec: Int
        get() = _uiTempChannelScreenShowSec
        set(value) {
            _uiTempChannelScreenShowSec = value
            Configs.uiTempChannelScreenShowSec = value
            afterSetWhenCloudSyncAutoPull()
        }

    /** 管理页是否要求令牌。刻意不走云同步：这是本机安全开关 */
    private var _httpTokenRequired by mutableStateOf(true)
    var httpTokenRequired: Boolean
        get() = _httpTokenRequired
        set(value) {
            _httpTokenRequired = value
            Configs.httpTokenRequired = value
        }

    private var _updateAuto by mutableStateOf(false)
    var updateAuto: Boolean
        get() = _updateAuto
        set(value) {
            _updateAuto = value
            Configs.updateAuto = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _updateForceRemind by mutableStateOf(false)
    var updateForceRemind: Boolean
        get() = _updateForceRemind
        set(value) {
            _updateForceRemind = value
            Configs.updateForceRemind = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _updateReleaseBaseUrl by mutableStateOf("")
    var updateReleaseBaseUrl: String
        get() = _updateReleaseBaseUrl
        set(value) {
            _updateReleaseBaseUrl = value
            Configs.updateReleaseBaseUrl = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _updateDownloadMirror by mutableStateOf(true)
    var updateDownloadMirror: Boolean
        get() = _updateDownloadMirror
        set(value) {
            _updateDownloadMirror = value
            Configs.updateDownloadMirror = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _appRepoUrl by mutableStateOf("")
    var appRepoUrl: String
        get() = _appRepoUrl
        set(value) {
            _appRepoUrl = value
            Configs.appRepoUrl = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _githubProxy by mutableStateOf("")
    var githubProxy: String
        get() = _githubProxy
        set(value) {
            _githubProxy = value
            Configs.githubProxy = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _nodeProxyUrl by mutableStateOf("")
    var nodeProxyUrl: String
        get() = _nodeProxyUrl
        set(value) {
            _nodeProxyUrl = value
            Configs.nodeProxyUrl = value
        }

    private var _subscriptionCompatMode by mutableStateOf(Configs.SubscriptionCompatMode.STANDARD)
    var subscriptionCompatMode: Configs.SubscriptionCompatMode
        get() = _subscriptionCompatMode
        set(value) {
            _subscriptionCompatMode = value
            Configs.subscriptionCompatMode = value
        }

    private var _mediaStreamRules by mutableStateOf("")
    var mediaStreamRules: String
        get() = _mediaStreamRules
        set(value) {
            _mediaStreamRules = value
            Configs.mediaStreamRules = value
        }

    private var _videoPlayerCore by mutableStateOf(Configs.VideoPlayerCore.MEDIA3)
    var videoPlayerCore: Configs.VideoPlayerCore
        get() = _videoPlayerCore
        set(value) {
            _videoPlayerCore = value
            Configs.videoPlayerCore = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerRenderMode by mutableStateOf(Configs.VideoPlayerRenderMode.SURFACE_VIEW)
    var videoPlayerRenderMode: Configs.VideoPlayerRenderMode
        get() = _videoPlayerRenderMode
        set(value) {
            _videoPlayerRenderMode = value
            Configs.videoPlayerRenderMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerUserAgent by mutableStateOf("")
    var videoPlayerUserAgent: String
        get() = _videoPlayerUserAgent
        set(value) {
            _videoPlayerUserAgent = value
            Configs.videoPlayerUserAgent = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerHeaders by mutableStateOf("")
    var videoPlayerHeaders: String
        get() = _videoPlayerHeaders
        set(value) {
            _videoPlayerHeaders = value
            Configs.videoPlayerHeaders = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerLoadTimeout by mutableLongStateOf(0)
    var videoPlayerLoadTimeout: Long
        get() = _videoPlayerLoadTimeout
        set(value) {
            _videoPlayerLoadTimeout = value
            Configs.videoPlayerLoadTimeout = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerStuckReconnectSec by mutableStateOf(0)
    var videoPlayerStuckReconnectSec: Int
        get() = _videoPlayerStuckReconnectSec
        set(value) {
            _videoPlayerStuckReconnectSec = value
            Configs.videoPlayerStuckReconnectSec = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerBlackScreenOnSwitch by mutableStateOf(true)
    var videoPlayerBlackScreenOnSwitch: Boolean
        get() = _videoPlayerBlackScreenOnSwitch
        set(value) {
            _videoPlayerBlackScreenOnSwitch = value
            Configs.videoPlayerBlackScreenOnSwitch = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerAudioLoudnessEqualization by mutableStateOf(false)
    var videoPlayerAudioLoudnessEqualization: Boolean
        get() = _videoPlayerAudioLoudnessEqualization
        set(value) {
            _videoPlayerAudioLoudnessEqualization = value
            Configs.videoPlayerAudioLoudnessEqualization = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewCore by mutableStateOf(Configs.WebviewCore.SYSTEM)
    var webviewCore: Configs.WebviewCore
        get() = _webviewCore
        set(value) {
            _webviewCore = value
            Configs.webviewCore = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewReplaceSystem by mutableStateOf(false)
    var webviewReplaceSystem: Boolean
        get() = _webviewReplaceSystem
        set(value) {
            _webviewReplaceSystem = value
            Configs.webviewReplaceSystem = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewLoadTimeoutSec by mutableStateOf(Configs.DEFAULT_WEBVIEW_LOAD_TIMEOUT_SEC)
    var webviewLoadTimeoutSec: Int
        get() = _webviewLoadTimeoutSec
        set(value) {
            _webviewLoadTimeoutSec = value
            Configs.webviewLoadTimeoutSec = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewLoadingStyle by mutableStateOf(Configs.WebviewLoadingStyle.DEFAULT)
    var webviewLoadingStyle: Configs.WebviewLoadingStyle
        get() = _webviewLoadingStyle
        set(value) {
            _webviewLoadingStyle = value
            Configs.webviewLoadingStyle = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewResolution by mutableStateOf(Configs.WebviewResolution.SUPER)
    var webviewResolution: Configs.WebviewResolution
        get() = _webviewResolution
        set(value) {
            _webviewResolution = value
            Configs.webviewResolution = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewScale by mutableStateOf(0)
    var webviewScale: Int
        get() = _webviewScale
        set(value) {
            _webviewScale = value
            Configs.webviewScale = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewUserAgentPreset by mutableStateOf(Configs.WebviewUaPreset.SYSTEM)
    var webviewUserAgentPreset: Configs.WebviewUaPreset
        get() = _webviewUserAgentPreset
        set(value) {
            _webviewUserAgentPreset = value
            Configs.webviewUserAgentPreset = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewLoadImage by mutableStateOf(true)
    var webviewLoadImage: Boolean
        get() = _webviewLoadImage
        set(value) {
            _webviewLoadImage = value
            Configs.webviewLoadImage = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _webviewLayerAcceleration by mutableStateOf(Configs.WebviewLayerAcceleration.OFF)
    var webviewLayerAcceleration: Configs.WebviewLayerAcceleration
        get() = _webviewLayerAcceleration
        set(value) {
            _webviewLayerAcceleration = value
            Configs.webviewLayerAcceleration = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerDisplayMode by mutableStateOf(VideoPlayerDisplayMode.ORIGINAL)
    var videoPlayerDisplayMode: VideoPlayerDisplayMode
        get() = _videoPlayerDisplayMode
        set(value) {
            _videoPlayerDisplayMode = value
            Configs.videoPlayerDisplayMode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerForceAudioSoftDecode by mutableStateOf(false)
    var videoPlayerForceAudioSoftDecode: Boolean
        get() = _videoPlayerForceAudioSoftDecode
        set(value) {
            _videoPlayerForceAudioSoftDecode = value
            Configs.videoPlayerForceAudioSoftDecode = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerStopPreviousMediaItem by mutableStateOf(false)
    var videoPlayerStopPreviousMediaItem: Boolean
        get() = _videoPlayerStopPreviousMediaItem
        set(value) {
            _videoPlayerStopPreviousMediaItem = value
            Configs.videoPlayerStopPreviousMediaItem = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _videoPlayerSkipMultipleFramesOnSameVSync by mutableStateOf(false)
    var videoPlayerSkipMultipleFramesOnSameVSync: Boolean
        get() = _videoPlayerSkipMultipleFramesOnSameVSync
        set(value) {
            _videoPlayerSkipMultipleFramesOnSameVSync = value
            Configs.videoPlayerSkipMultipleFramesOnSameVSync = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _vodAutoSkipMarkers by mutableStateOf(true)
    var vodAutoSkipMarkers: Boolean
        get() = _vodAutoSkipMarkers
        set(value) {
            _vodAutoSkipMarkers = value
            Configs.vodAutoSkipMarkers = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _themeAppCurrent by mutableStateOf<AppThemeDef?>(null)
    var themeAppCurrent: AppThemeDef?
        get() = _themeAppCurrent
        set(value) {
            _themeAppCurrent = value
            Configs.themeAppCurrent = value
            afterSetWhenCloudSyncAutoPull()
        }

    private var _cloudSyncAutoPull by mutableStateOf(false)
    var cloudSyncAutoPull: Boolean
        get() = _cloudSyncAutoPull
        set(value) {
            _cloudSyncAutoPull = value
            Configs.cloudSyncAutoPull = value
        }

    private var _cloudSyncProvider by mutableStateOf(CloudSyncProvider.GITHUB_GIST)
    var cloudSyncProvider: CloudSyncProvider
        get() = _cloudSyncProvider
        set(value) {
            _cloudSyncProvider = value
            Configs.cloudSyncProvider = value
        }

    private var _cloudSyncGithubGistId by mutableStateOf("")
    var cloudSyncGithubGistId: String
        get() = _cloudSyncGithubGistId
        set(value) {
            _cloudSyncGithubGistId = value
            Configs.cloudSyncGithubGistId = value
        }

    private var _cloudSyncGithubGistToken by mutableStateOf("")
    var cloudSyncGithubGistToken: String
        get() = _cloudSyncGithubGistToken
        set(value) {
            _cloudSyncGithubGistToken = value
            Configs.cloudSyncGithubGistToken = value
        }

    private var _cloudSyncGiteeGistId by mutableStateOf("")
    var cloudSyncGiteeGistId: String
        get() = _cloudSyncGiteeGistId
        set(value) {
            _cloudSyncGiteeGistId = value
            Configs.cloudSyncGiteeGistId = value
        }

    private var _cloudSyncGiteeGistToken by mutableStateOf("")
    var cloudSyncGiteeGistToken: String
        get() = _cloudSyncGiteeGistToken
        set(value) {
            _cloudSyncGiteeGistToken = value
            Configs.cloudSyncGiteeGistToken = value
        }

    private var _cloudSyncNetworkUrl by mutableStateOf("")
    var cloudSyncNetworkUrl: String
        get() = _cloudSyncNetworkUrl
        set(value) {
            _cloudSyncNetworkUrl = value
            Configs.cloudSyncNetworkUrl = value
        }

    private var _cloudSyncLocalFilePath by mutableStateOf("")
    var cloudSyncLocalFilePath: String
        get() = _cloudSyncLocalFilePath
        set(value) {
            _cloudSyncLocalFilePath = value
            Configs.cloudSyncLocalFilePath = value
        }

    private var _cloudSyncWebDavUrl by mutableStateOf("")
    var cloudSyncWebDavUrl: String
        get() = _cloudSyncWebDavUrl
        set(value) {
            _cloudSyncWebDavUrl = value
            Configs.cloudSyncWebDavUrl = value
        }

    private var _cloudSyncWebDavUsername by mutableStateOf("")
    var cloudSyncWebDavUsername: String
        get() = _cloudSyncWebDavUsername
        set(value) {
            _cloudSyncWebDavUsername = value
            Configs.cloudSyncWebDavUsername = value
        }

    private var _cloudSyncWebDavPassword by mutableStateOf("")
    var cloudSyncWebDavPassword: String
        get() = _cloudSyncWebDavPassword
        set(value) {
            _cloudSyncWebDavPassword = value
            Configs.cloudSyncWebDavPassword = value
        }

    private var _feiyangAllInOneFilePath by mutableStateOf("")
    var feiyangAllInOneFilePath: String
        get() = _feiyangAllInOneFilePath
        set(value) {
            _feiyangAllInOneFilePath = value
            Configs.feiyangAllInOneFilePath = value
            afterSetWhenCloudSyncAutoPull()
        }

    private fun afterSetWhenCloudSyncAutoPull() {
        // if (_cloudSyncAutoPull) Snackbar.show("云同步：自动拉取已启用")
    }

    init {
        runCatching { refresh() }

        // 删除过期的预约
        _epgChannelReserveList = EpgProgrammeReserveList(
            _epgChannelReserveList.filter {
                System.currentTimeMillis() < it.startAt + 60 * 1000
            }
        )
    }

    fun refresh() {
        _appBootLaunch = Configs.appBootLaunch
        _appBootLaunchDelaySec = Configs.appBootLaunchDelaySec
        _appLastLatestVersion = Configs.appLastLatestVersion
        _appAgreementAgreed = Configs.appAgreementAgreed
        _appStartupScreen = Configs.appStartupScreen
        _debugDeveloperMode = Configs.debugDeveloperMode
        _debugShowFps = Configs.debugShowFps
        _debugShowVideoPlayerMetadata = Configs.debugShowVideoPlayerMetadata
        _debugShowLayoutGrids = Configs.debugShowLayoutGrids
        _iptvSourceCacheTime = Configs.iptvSourceCacheTime
        _iptvSourceCurrent = Configs.iptvSourceCurrent
        _iptvSourceList = Configs.iptvSourceList
        _vodSourceCurrent = Configs.vodSourceCurrent
        _vodSourceList = Configs.vodSourceList
        _vodPlayHistory = Configs.vodPlayHistory
        _iptvChannelGroupHiddenList = Configs.iptvChannelGroupHiddenList
        _iptvChannelHiddenList = Configs.iptvChannelHiddenList
        _iptvHybridMode = Configs.iptvHybridMode
        _iptvSimilarChannelMerge = Configs.iptvSimilarChannelMerge
        _iptvAggregateMode = Configs.iptvAggregateMode
        _iptvAggregateSourceNames = Configs.iptvAggregateSourceNames
        _iptvAggregateChannels = Configs.iptvAggregateChannels
        _iptvChannelLogoProvider = Configs.iptvChannelLogoProvider
        _iptvChannelLogoOverride = Configs.iptvChannelLogoOverride
        _iptvChannelFavoriteEnable = Configs.iptvChannelFavoriteEnable
        _iptvChannelFavoriteListVisible = Configs.iptvChannelFavoriteListVisible
        _iptvChannelFavoriteList = Configs.iptvChannelFavoriteList
        _iptvChannelLastPlay = Configs.iptvChannelLastPlay
        _iptvChannelLinePlayableHostList = Configs.iptvChannelLinePlayableHostList
        _iptvChannelLinePlayableUrlList = Configs.iptvChannelLinePlayableUrlList
        _iptvChannelChangeFlip = Configs.iptvChannelChangeFlip
        _iptvLineAutoQuality = Configs.iptvLineAutoQuality
        _iptvLinePreviewPromote = Configs.iptvLinePreviewPromote
        _iptvLowResFallback = Configs.iptvLowResFallback
        _iptvSwitchChannelWhenAllLinesFail = Configs.iptvSwitchChannelWhenAllLinesFail
        _lineSortPolicy = Configs.lineSortPolicy
        _iptvChannelNoSelectEnable = Configs.iptvChannelNoSelectEnable
        _iptvChannelChangeListLoop = Configs.iptvChannelChangeListLoop
        _epgEnable = Configs.epgEnable
        _epgTimezoneWarningMode = Configs.epgTimezoneWarningMode
        _epgTimeShiftMode = Configs.epgTimeShiftMode
        _epgSourceCurrent = Configs.epgSourceCurrent
        _epgSourceList = Configs.epgSourceList
        _epgRefreshTimeThreshold = Configs.epgRefreshTimeThreshold
        _epgSourceFollowIptv = Configs.epgSourceFollowIptv
        _epgChannelReserveList = Configs.epgChannelReserveList
        _uiShowEpgProgrammeProgress = Configs.uiShowEpgProgrammeProgress
        _uiShowEpgProgrammePermanentProgress = Configs.uiShowEpgProgrammePermanentProgress
        _uiShowChannelLogo = Configs.uiShowChannelLogo
        _uiShowChannelPreview = Configs.uiShowChannelPreview
        _uiShowRecentWatching = Configs.uiShowRecentWatching
        _uiShowHomeCarousel = Configs.uiShowHomeCarousel
        _uiShowHomeRecommend = Configs.uiShowHomeRecommend
        _uiHomeSectionOrder = Configs.uiHomeSectionOrder
        _uiHomeSectionHidden = Configs.uiHomeSectionHidden
        _vodCacheTtlHours = Configs.vodCacheTtlHours
        _uiUseClassicPanelScreen = Configs.uiUseClassicPanelScreen
        _uiDensityScaleRatio = Configs.uiDensityScaleRatio
        _uiFontScaleRatio = Configs.uiFontScaleRatio
        _uiTimeShowMode = Configs.uiTimeShowMode
        _uiFocusOptimize = Configs.uiFocusOptimize
        _uiStartupPrefetchVod = Configs.uiStartupPrefetchVod
        _uiScreenAutoCloseDelay = Configs.uiScreenAutoCloseDelay
        _uiTempChannelScreenShowSec = Configs.uiTempChannelScreenShowSec
        _httpTokenRequired = Configs.httpTokenRequired
        _updateAuto = Configs.updateAuto
        _updateForceRemind = Configs.updateForceRemind
        _updateReleaseBaseUrl = Configs.updateReleaseBaseUrl
        _updateDownloadMirror = Configs.updateDownloadMirror
        _appRepoUrl = Configs.appRepoUrl
        _githubProxy = Configs.githubProxy
        _nodeProxyUrl = Configs.nodeProxyUrl
        _subscriptionCompatMode = Configs.subscriptionCompatMode
        _mediaStreamRules = Configs.mediaStreamRules
        _videoPlayerCore = Configs.videoPlayerCore
        _videoPlayerRenderMode = Configs.videoPlayerRenderMode
        _videoPlayerUserAgent = Configs.videoPlayerUserAgent
        _videoPlayerHeaders = Configs.videoPlayerHeaders
        _videoPlayerLoadTimeout = Configs.videoPlayerLoadTimeout
        _videoPlayerStuckReconnectSec = Configs.videoPlayerStuckReconnectSec
        _videoPlayerBlackScreenOnSwitch = Configs.videoPlayerBlackScreenOnSwitch
        _videoPlayerAudioLoudnessEqualization = Configs.videoPlayerAudioLoudnessEqualization
        _webviewCore = Configs.webviewCore
        _webviewReplaceSystem = Configs.webviewReplaceSystem
        _webviewLoadTimeoutSec = Configs.webviewLoadTimeoutSec
        _webviewLoadingStyle = Configs.webviewLoadingStyle
        _webviewResolution = Configs.webviewResolution
        _webviewScale = Configs.webviewScale
        _webviewUserAgentPreset = Configs.webviewUserAgentPreset
        _webviewLoadImage = Configs.webviewLoadImage
        _webviewLayerAcceleration = Configs.webviewLayerAcceleration
        _videoPlayerDisplayMode = Configs.videoPlayerDisplayMode
        _videoPlayerForceAudioSoftDecode = Configs.videoPlayerForceAudioSoftDecode
        _videoPlayerStopPreviousMediaItem = Configs.videoPlayerStopPreviousMediaItem
        _videoPlayerSkipMultipleFramesOnSameVSync = Configs.videoPlayerSkipMultipleFramesOnSameVSync
        _vodAutoSkipMarkers = Configs.vodAutoSkipMarkers
        _themeAppCurrent = Configs.themeAppCurrent
        _cloudSyncAutoPull = Configs.cloudSyncAutoPull
        _cloudSyncProvider = Configs.cloudSyncProvider
        _cloudSyncGithubGistId = Configs.cloudSyncGithubGistId
        _cloudSyncGithubGistToken = Configs.cloudSyncGithubGistToken
        _cloudSyncGiteeGistId = Configs.cloudSyncGiteeGistId
        _cloudSyncGiteeGistToken = Configs.cloudSyncGiteeGistToken
        _cloudSyncNetworkUrl = Configs.cloudSyncNetworkUrl
        _cloudSyncLocalFilePath = Configs.cloudSyncLocalFilePath
        _cloudSyncWebDavUrl = Configs.cloudSyncWebDavUrl
        _cloudSyncWebDavUsername = Configs.cloudSyncWebDavUsername
        _cloudSyncWebDavPassword = Configs.cloudSyncWebDavPassword
        _feiyangAllInOneFilePath = Configs.feiyangAllInOneFilePath
    }

    companion object {
        var instance: SettingsViewModel? = null
    }
}

val settingsVM: SettingsViewModel
    @Composable get() = SettingsViewModel.instance ?: viewModel<SettingsViewModel>().also {
        SettingsViewModel.instance = it
    }
