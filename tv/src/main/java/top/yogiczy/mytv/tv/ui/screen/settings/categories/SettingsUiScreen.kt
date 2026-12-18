package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.runtime.Composable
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
import top.yogiczy.mytv.tv.ui.utils.Configs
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

    item {
        val showRecent = settingsViewModel.uiShowRecentWatching

        SettingsListItem(
            headlineContent = "主界面最近观看",
            supportingContent = "关闭后主界面不再显示最近观看与播放进度",
            trailingContent = {
                Switch(showRecent, null)
            },
            onSelect = {
                settingsViewModel.uiShowRecentWatching = !showRecent
            },
        )
    }

    item {
        val showCarousel = settingsViewModel.uiShowHomeCarousel

        SettingsListItem(
            headlineContent = "本季热门轮播",
            supportingContent = "关闭后主界面不再显示顶部大图轮播",
            trailingContent = {
                Switch(showCarousel, null)
            },
            onSelect = {
                settingsViewModel.uiShowHomeCarousel = !showCarousel
            },
        )
    }

    item {
        val showRecommend = settingsViewModel.uiShowHomeRecommend

        SettingsListItem(
            headlineContent = "首页推荐内容",
            supportingContent = "关闭后只保留导航、最近观看和轮播",
            trailingContent = {
                Switch(showRecommend, null)
            },
            onSelect = {
                settingsViewModel.uiShowHomeRecommend = !showRecommend
            },
        )
    }

    item {
        HomeSectionOrderItem(
            title = "最近观看位置",
            order = settingsViewModel.uiHomeSectionOrder,
            section = "recent",
            onMove = { settingsViewModel.moveHomeSection("recent", it) },
        )
    }

    item {
        HomeSectionOrderItem(
            title = "本季热门位置",
            order = settingsViewModel.uiHomeSectionOrder,
            section = "carousel",
            onMove = { settingsViewModel.moveHomeSection("carousel", it) },
        )
    }

    item {
        HomeSectionOrderItem(
            title = "推荐内容位置",
            order = settingsViewModel.uiHomeSectionOrder,
            section = "rows",
            onMove = { settingsViewModel.moveHomeSection("rows", it) },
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

@Composable
private fun HomeSectionOrderItem(
    title: String,
    order: String,
    section: String,
    onMove: (Int) -> Unit,
) {
    val labels = mapOf(
        "nav" to "导航",
        "recent" to "最近观看",
        "carousel" to "本季热门",
        "rows" to "推荐内容",
    )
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