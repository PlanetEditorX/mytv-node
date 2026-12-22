package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import top.yogiczy.mytv.tv.ai.EpgHealth
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsSectionHeader
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme

@Composable
fun SettingsEpgScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toEpgSourceScreen: () -> Unit = {},
    toEpgRefreshTimeThresholdScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 节目单") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item { SettingsSectionHeader("源") }

        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "节目单启用",
                supportingContent = "首次加载时可能会较为缓慢",
                trailingContent = { Switch(settingsViewModel.epgEnable, null) },
                onSelect = { settingsViewModel.epgEnable = !settingsViewModel.epgEnable },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "跟随直播源",
                supportingContent = "优先使用直播源中定义的节目单",
                trailingContent = { Switch(settingsViewModel.epgSourceFollowIptv, null) },
                onSelect = {
                    settingsViewModel.epgSourceFollowIptv = !settingsViewModel.epgSourceFollowIptv
                },
            )
        }

        item {
            val currentEpgSource = settingsViewModel.epgSourceCurrent

            SettingsListItem(
                headlineContent = "自定义节目单",
                trailingContent = { Text(currentEpgSource.name) },
                onSelect = toEpgSourceScreen,
                link = true,
            )
        }

        item { SettingsSectionHeader("刷新与时间") }

        item {
            val epgRefreshTimeThreshold = settingsViewModel.epgRefreshTimeThreshold

            SettingsListItem(
                headlineContent = "刷新时间阈值",
                trailingContent = { Text("${epgRefreshTimeThreshold}:00") },
                supportingContent = "时间不到${epgRefreshTimeThreshold}:00节目单将不会刷新",
                onSelect = toEpgRefreshTimeThresholdScreen,
                link = true,
            )
        }

        item {
            val mode = settingsViewModel.epgTimezoneWarningMode
            val label = when (mode) {
                "ALWAYS" -> "始终显示"
                "DEBUG" -> "仅调试"
                else -> "关闭"
            }
            val warning = EpgHealth.warningText

            SettingsListItem(
                headlineContent = "时区告警",
                trailingContent = { Text(label) },
                supportingContent = if (warning != null) {
                    "当前：$warning（按遥控器确认切换模式）"
                } else {
                    "源时区与设备不一致时在直播页提示，默认不显示"
                },
                onSelect = {
                    settingsViewModel.epgTimezoneWarningMode = when (mode) {
                        "OFF" -> "DEBUG"
                        "DEBUG" -> "ALWAYS"
                        else -> "OFF"
                    }
                },
            )
        }

        item {
            val shiftMode = settingsViewModel.epgTimeShiftMode
            val shiftLabel = when (shiftMode) {
                0 -> "不补偿"
                2 -> "+1 小时"
                3 -> "-1 小时"
                else -> "自动（按源时区）"
            }
            SettingsListItem(
                headlineContent = "时区补偿",
                trailingContent = { Text(shiftLabel) },
                supportingContent = "源声明时区与设备不一致时，把节目时间挪回本地时间；央视等 +09:00 源建议自动",
                onSelect = {
                    settingsViewModel.epgTimeShiftMode = when (shiftMode) {
                        1 -> 2
                        2 -> 3
                        3 -> 0
                        else -> 1
                    }
                },
            )
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsEpgScreenPreview() {
    MyTvTheme {
        SettingsEpgScreen()
    }
}
