package top.yogiczy.mytv.tv.ui

import androidx.annotation.IntRange
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.entities.vod.VodType
import java.util.Calendar
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.allinone.AllInOne
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource.Companion.needExternalStoragePermission
import top.yogiczy.mytv.tv.ui.material.Padding
import top.yogiczy.mytv.tv.ui.material.PopupHandleableApplication
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarType
import top.yogiczy.mytv.tv.ui.material.SnackbarUI
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.screen.main.MainScreen
import top.yogiczy.mytv.tv.ui.screen.monitor.MonitorPopup
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.DESIGN_WIDTH
import top.yogiczy.mytv.tv.ui.theme.SAFE_AREA_HORIZONTAL_PADDING
import top.yogiczy.mytv.tv.ui.theme.SAFE_AREA_VERTICAL_PADDING
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.rememberReadExternalStoragePermission
import java.io.File

/** 与首页三档 shelf 的条数保持一致，预取命中后首页直接拿内存快照 */
private const val VOD_PREFETCH_COUNT = 12

/** 应用级后台预取作用域：不随某个页面销毁，也不占用主线程 */
private val vodPrefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val vodPrefetchStarted = java.util.concurrent.atomic.AtomicBoolean(false)

/**
 * 启动后台预取首页三档影视目录（电视剧 / 电影 / 番剧）。
 * 只触发一次；失败在 [VodCatalog.prefetch] 内吞掉并记日志，不阻塞首帧。
 */
private fun startVodPrefetchIfNeeded() {
    if (!Configs.uiStartupPrefetchVod) return
    if (!vodPrefetchStarted.compareAndSet(false, true)) return
    listOf(VodType.TV, VodType.MOVIE, VodType.ANIME).forEach { type ->
        vodPrefetchScope.launch {
            VodCatalog.prefetch(type, count = VOD_PREFETCH_COUNT)
        }
    }

    // 首页下半段的番剧榜单/年份榜与站点推荐不是 recommend 的 key，单独预热，避免首次滚到才加载
    val year = Calendar.getInstance().get(Calendar.YEAR).toString()
    vodPrefetchScope.launch {
        runCatching { VodCatalog.animeRank(0, 20) }
        runCatching { VodCatalog.animeSchedule() }
        runCatching { VodCatalog.animeByYear(year, 0, 20, "heat") }
    }

    val siteSources = (
        Configs.vodSourceList.toList() +
            listOfNotNull(Configs.vodSourceCurrent.takeIf { it.url.isNotBlank() }) +
            BUILTIN_VOD_CMS_SOURCES.filter { it.name !in Configs.vodBuiltinDisabled }
        ).distinctBy { it.key }.take(4)
    siteSources.forEach { source ->
        vodPrefetchScope.launch {
            runCatching { VodCatalog.siteRecommend(source, 20) }
        }
    }
}

@Composable
fun App(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val doubleBackPressedExitState = rememberDoubleBackPressedExitState()

    LaunchedEffect(Unit) { startVodPrefetchIfNeeded() }

    CompositionLocalProvider(
        LocalDensity provides Density(
            density = LocalDensity.current.density * when (settingsViewModel.uiDensityScaleRatio) {
                0f -> configuration.screenWidthDp.toFloat() / DESIGN_WIDTH
                else -> settingsViewModel.uiDensityScaleRatio
            },
            fontScale = LocalDensity.current.fontScale * settingsViewModel.uiFontScaleRatio,
        ),
    ) {
        PopupHandleableApplication {
            MainScreen(
                modifier = modifier,
                onBackPressed = {
                    if (doubleBackPressedExitState.allowExit) {
                        onBackPressed()
                    } else {
                        doubleBackPressedExitState.backPress()
                        Snackbar.show("再按一次退出")
                    }
                },
            )
        }

        SnackbarUI()
        Visibility({ settingsViewModel.debugShowFps }) { MonitorPopup() }
        Visibility({ settingsViewModel.debugShowLayoutGrids }) { PreviewWithLayoutGrids { } }
    }

    if (settingsViewModel.iptvSourceCurrent.needExternalStoragePermission()) {
        val (hasPermission, requestPermission) = rememberReadExternalStoragePermission()
        LaunchedEffect(Unit) { if (!hasPermission) requestPermission() }
    }

    LaunchedEffect(settingsViewModel.iptvSourceCurrent) {
        if (settingsViewModel.feiyangAllInOneFilePath.isNotBlank()) {
            AllInOne.start(
                context,
                settingsViewModel.feiyangAllInOneFilePath,
                onFail = {
                    Snackbar.show("二进制 启动失败", type = SnackbarType.ERROR)
                },
                onUnsupported = {
                    Snackbar.show("二进制 不支持当前平台", type = SnackbarType.ERROR)
                },
            )
        }
    }
}

/**
 * 退出应用二次确认
 */
class DoubleBackPressedExitState internal constructor(
    @IntRange(from = 0)
    private val resetSeconds: Int,
) {
    private var _allowExit by mutableStateOf(false)
    val allowExit get() = _allowExit

    fun backPress() {
        _allowExit = true
        channel.trySend(resetSeconds)
    }

    private val channel = Channel<Int>(Channel.CONFLATED)

    @OptIn(FlowPreview::class)
    suspend fun observe() {
        channel.consumeAsFlow()
            .debounce { it.toLong() * 1000 }
            .collect { _allowExit = false }
    }
}

/**
 * 退出应用二次确认状态
 */
@Composable
fun rememberDoubleBackPressedExitState(@IntRange(from = 0) resetSeconds: Int = 2) =
    remember { DoubleBackPressedExitState(resetSeconds = resetSeconds) }
        .also { LaunchedEffect(it) { it.observe() } }

val ParentPadding = PaddingValues(
    vertical = SAFE_AREA_VERTICAL_PADDING.dp,
    horizontal = SAFE_AREA_HORIZONTAL_PADDING.dp,
)

@Composable
fun rememberChildPadding(direction: LayoutDirection = LocalLayoutDirection.current) =
    remember {
        Padding(
            start = ParentPadding.calculateStartPadding(direction),
            top = ParentPadding.calculateTopPadding(),
            end = ParentPadding.calculateEndPadding(direction),
            bottom = ParentPadding.calculateBottomPadding()
        )
    }
