package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import top.yogiczy.mytv.core.util.utils.humanizeMs
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.tv.ui.utils.Configs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DecimalFormat

@Composable
fun SettingsUiScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toUiTimeShowModeScreen: () -> Unit = {},
    toUiScreenAutoCloseDelayScreen: () -> Unit = {},
    toUiDensityScaleRatioScreen: () -> Unit = {},
    toUiFontScaleRatioScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 界面") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            val showProgress = settingsViewModel.uiShowEpgProgrammeProgress

            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "节目进度",
                supportingContent = "在频道底部显示当前节目进度条",
                trailingContent = { Switch(showProgress, null) },
                onSelect = {
                    settingsViewModel.uiShowEpgProgrammeProgress = !showProgress
                },
            )
        }

        item {
            val showProgress = settingsViewModel.uiShowEpgProgrammePermanentProgress

            SettingsListItem(
                headlineContent = "常驻节目进度",
                supportingContent = "在播放器底部显示当前节目进度条",
                trailingContent = {
                    Switch(showProgress, null)
                },
                onSelect = {
                    settingsViewModel.uiShowEpgProgrammePermanentProgress = !showProgress
                },
            )
        }

        item {
            val showChannelLogo = settingsViewModel.uiShowChannelLogo

            SettingsListItem(
                headlineContent = "台标显示",
                trailingContent = {
                    Switch(showChannelLogo, null)
                },
                onSelect = {
                    settingsViewModel.uiShowChannelLogo = !showChannelLogo
                },
            )
        }

        item {
            val showChannelPreview = settingsViewModel.uiShowChannelPreview

            SettingsListItem(
                headlineContent = "频道预览",
                trailingContent = {
                    Switch(showChannelPreview, null)
                },
                onSelect = {
                    settingsViewModel.uiShowChannelPreview = !showChannelPreview
                },
            )
        }

    HOME_LAYOUT_SECTIONS.forEach { section ->
        item {
            HomeSectionOrderItem(
                title = "${section.second}位置",
                order = settingsViewModel.uiHomeSectionOrder,
                section = section.first,
                onMove = { settingsViewModel.moveHomeSection(section.first, it) },
            )
        }
        item {
            HomeSectionVisibilityItem(
                title = "显示${section.second}",
                visible = section.first !in settingsViewModel.uiHomeSectionHidden.split(","),
                canHide = section.first != "nav",
                onToggle = { settingsViewModel.toggleHomeSectionHidden(section.first) },
            )
        }
    }

    item {
        val hours = settingsViewModel.vodCacheTtlHours
        SettingsListItem(
            headlineContent = "点播数据缓存",
            supportingContent = "番剧/影视列表与详情缓存，减少来回切换时重复请求",
            trailingContent = { Text(if (hours == 0) "不缓存" else "${hours} 小时") },
            onSelect = {
                settingsViewModel.vodCacheTtlHours = when (hours) {
                    0 -> 1
                    1 -> 3
                    3 -> 6
                    6 -> 12
                    12 -> 24
                    else -> 0
                }
            },
        )
    }

        item {
            val prefetch = settingsViewModel.uiStartupPrefetchVod

            SettingsListItem(
                headlineContent = "启动预取影视目录",
                supportingContent = "冷启动后台预取电视剧/电影/番剧首页三行；关闭后滚动到可视区才请求",
                trailingContent = {
                    Switch(prefetch, null)
                },
                onSelect = {
                    settingsViewModel.uiStartupPrefetchVod = !prefetch
                },
            )
        }

        item {
            var sizeTick by remember { mutableIntStateOf(0) }
        var cacheBytes by remember { mutableStateOf(0L) }
        LaunchedEffect(sizeTick) {
            cacheBytes = withContext(Dispatchers.IO) { VodCatalog.cacheSizeBytes() }
        }
        SettingsListItem(
            headlineContent = "点播缓存占用",
            supportingContent = "目录、详情与线路结果；清理后下次打开影视页会重新拉取",
            trailingContent = { Text(humanizeBytes(cacheBytes) + " · 清理") },
            onSelect = {
                VodCatalog.clearCache()
                sizeTick += 1
            },
        )
    }

    item {
        val useClassicPanelScreen = settingsViewModel.uiUseClassicPanelScreen


            SettingsListItem(
                headlineContent = "经典选台界面",
                supportingContent = "将选台界面替换为经典三段式结构",
                trailingContent = {
                    Switch(useClassicPanelScreen, null)
                },
                onSelect = {
                    settingsViewModel.uiUseClassicPanelScreen = !useClassicPanelScreen
                },
            )
        }

        item {
            val timeShowMode = settingsViewModel.uiTimeShowMode

            SettingsListItem(
                headlineContent = "时间显示",
                trailingContent = { Text(timeShowMode.label) },
                onSelect = toUiTimeShowModeScreen,
                link = true,
            )
        }

        item {
            val delay = settingsViewModel.uiScreenAutoCloseDelay

            SettingsListItem(
                headlineContent = "超时自动关闭界面",
                trailingContent = when (delay) {
                    Long.MAX_VALUE -> "不关闭"
                    else -> delay.humanizeMs()
                },
                onSelect = toUiScreenAutoCloseDelayScreen,
                link = true,
            )
        }

        item {
            val sec = settingsViewModel.uiTempChannelScreenShowSec
            val options = Configs.tempChannelScreenShowSecOptions

            SettingsListItem(
                headlineContent = "频道信息显示时长",
                supportingContent = "切台后底部节目信息停留多久；网页源首帧慢，可调长",
                trailingContent = "${sec}秒",
                onSelect = {
                    val idx = options.indexOf(sec).coerceAtLeast(0)
                    settingsViewModel.uiTempChannelScreenShowSec = options[(idx + 1) % options.size]
                },
            )
        }

        item {
            val scaleRatio = settingsViewModel.uiDensityScaleRatio

            SettingsListItem(
                headlineContent = "界面整体缩放比例",
                trailingContent = when (scaleRatio) {
                    0f -> "自适应"
                    else -> "×${DecimalFormat("#.#").format(scaleRatio)}"
                },
                onSelect = toUiDensityScaleRatioScreen,
                link = true,
            )
        }

        item {
            val scaleRatio = settingsViewModel.uiFontScaleRatio

            SettingsListItem(
                headlineContent = "界面字体缩放比例",
                trailingContent = "×${DecimalFormat("#.#").format(scaleRatio)}",
                onSelect = toUiFontScaleRatioScreen,
                link = true,
            )
        }

        item {
            val focusOptimize = settingsViewModel.uiFocusOptimize

            SettingsListItem(
                headlineContent = "焦点优化",
                supportingContent = "关闭后可解决触摸设备在部分场景下闪退",
                trailingContent = {
                    Switch(focusOptimize, null)
                },
                onSelect = {
                    settingsViewModel.uiFocusOptimize = !focusOptimize
                },
            )
        }
    }
}

private val HOME_LAYOUT_SECTIONS = listOf(
    "nav" to "内容导航",
    "recent" to "最近观看",
    "carousel" to "本季热门轮播",
    "follow" to "追番更新",
    "site" to "站点推荐",
    "animeHot" to "番剧 · 本季热播",
    "animeRank" to "番剧 · 高分经典",
    "tv" to "电视剧",
    "movie" to "电影",
)

@Composable
private fun HomeSectionVisibilityItem(
    title: String,
    visible: Boolean,
    canHide: Boolean,
    onToggle: () -> Unit,
) {
    SettingsListItem(
        headlineContent = title,
        supportingContent = if (canHide) {
            "关闭后该模块不显示在主界面"
        } else {
            "内容导航固定显示，避免隐藏后无法进入其他页面"
        },
        trailingContent = {
            Switch(visible, null)
        },
        onSelect = { if (canHide) onToggle() },
    )
}

@Composable
private fun HomeSectionOrderItem(
    title: String,
    order: String,
    section: String,
    onMove: (Int) -> Unit,
) {
    val labels = HOME_LAYOUT_SECTIONS.toMap()
    val parts = order.split(",").filter { it.isNotBlank() }
    val position = parts.indexOf(section).takeIf { it >= 0 }?.plus(1) ?: 1
    val summary = parts.mapNotNull { labels[it] }.joinToString(" → ")

    SettingsListItem(
        headlineContent = title,
        supportingContent = "当前：$summary；按确定上移一位（循环）",
        trailingContent = { Text("第 $position 位") },
        onSelect = { onMove(-1) },
    )
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsUiScreenPreview() {
    MyTvTheme {
        SettingsUiScreen()
    }
}
private fun humanizeBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val gb = 1024.0 * 1024.0 * 1024.0
    val mb = 1024.0 * 1024.0
    return when {
        bytes >= gb -> DecimalFormat("#0.0").format(bytes / gb) + " GB"
        bytes >= mb -> DecimalFormat("#0.0").format(bytes / mb) + " MB"
        bytes >= 1024L -> (bytes / 1024L).toString() + " KB"
        else -> bytes.toString() + " B"
    }
}