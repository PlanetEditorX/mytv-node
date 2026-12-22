package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.util.utils.humanizeMs
import top.yogiczy.mytv.tv.ai.Diagnostics
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsSectionHeader
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import java.io.File

@Composable
fun SettingsDebugScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toLogScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 调试与日志") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item { SettingsSectionHeader("调试开关") }

        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "开发者模式",
                trailingContent = {
                    Switch(settingsViewModel.debugDeveloperMode, null)
                },
                onSelect = {
                    settingsViewModel.debugDeveloperMode = !settingsViewModel.debugDeveloperMode
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "显示FPS",
                supportingContent = "在屏幕左上角显示fps和柱状图",
                trailingContent = {
                    Switch(settingsViewModel.debugShowFps, null)
                },
                onSelect = {
                    settingsViewModel.debugShowFps = !settingsViewModel.debugShowFps
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "显示播放器信息",
                supportingContent = "显示播放器详细信息（编码、解码器、采样率等）",
                trailingContent = {
                    Switch(settingsViewModel.debugShowVideoPlayerMetadata, null)
                },
                onSelect = {
                    settingsViewModel.debugShowVideoPlayerMetadata =
                        !settingsViewModel.debugShowVideoPlayerMetadata
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "显示布局网格",
                trailingContent = {
                    Switch(settingsViewModel.debugShowLayoutGrids, null)
                },
                onSelect = {
                    settingsViewModel.debugShowLayoutGrids =
                        !settingsViewModel.debugShowLayoutGrids
                },
            )
        }

        item { SettingsSectionHeader("日志与诊断") }

        item {
            SettingsListItem(
                headlineContent = "运行日志",
                supportingContent = "查看应用内最近日志",
                onSelect = toLogScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "导出诊断包",
                supportingContent = "状态/事件/EPG 健康度/聚合服务运行信息 zip",
                onSelect = {
                    coroutineScope.launch(Dispatchers.IO) {
                        val bytes = Diagnostics.build()
                        val file = File(context.getExternalFilesDir(null), "mytv-diagnostics.zip")
                        file.writeBytes(bytes)
                        withContext(Dispatchers.Main) {
                            Snackbar.show("诊断包已导出：${file.absolutePath}")
                        }
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "HTTP请求重试次数",
                supportingContent = "影响直播源、节目单数据获取；固定值，避免调得过密被源站限流",
                trailingContent = Constants.NETWORK_RETRY_COUNT.toString(),
                locK = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "HTTP请求重试间隔时间",
                supportingContent = "影响直播源、节目单数据获取；固定值",
                trailingContent = Constants.NETWORK_RETRY_INTERVAL.humanizeMs(),
                locK = true,
            )
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsDebugScreenPreview() {
    MyTvTheme {
        SettingsDebugScreen()
    }
}
