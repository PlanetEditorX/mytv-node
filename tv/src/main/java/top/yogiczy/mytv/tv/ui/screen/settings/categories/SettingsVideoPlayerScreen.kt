package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import top.yogiczy.mytv.core.util.utils.headersValid
import top.yogiczy.mytv.core.util.utils.humanizeMs
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsSectionHeader
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.X5CoreManager

@Composable
fun SettingsVideoPlayerScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toVideoPlayerCoreScreen: () -> Unit = {},
    toVideoPlayerRenderModeScreen: () -> Unit = {},
    toVideoPlayerDisplayModeScreen: () -> Unit = {},
    toVideoPlayerLoadTimeoutScreen: () -> Unit = {},
    toVideoPlayerStuckReconnectScreen: () -> Unit = {},
    toWebViewCoreScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    // 网页内核状态要现问一次，否则首次进来看不到是不是已经装过
    LaunchedEffect(Unit) { X5CoreManager.refresh(context) }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 播放器") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item { SettingsSectionHeader("画面与声音") }

        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "内核",
                trailingContent = settingsViewModel.videoPlayerCore.label,
                onSelect = toVideoPlayerCoreScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "渲染方式",
                trailingContent = settingsViewModel.videoPlayerRenderMode.label,
                onSelect = toVideoPlayerRenderModeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "全局显示模式",
                trailingContent = settingsViewModel.videoPlayerDisplayMode.label,
                onSelect = toVideoPlayerDisplayModeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "音量均衡",
                supportingContent = "拉平各台忽大忽小的响度，不用切一个台调一次音量",
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerAudioLoudnessEqualization, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerAudioLoudnessEqualization =
                        !settingsViewModel.videoPlayerAudioLoudnessEqualization
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "强制音频软解",
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerForceAudioSoftDecode, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerForceAudioSoftDecode =
                        !settingsViewModel.videoPlayerForceAudioSoftDecode
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "停止上一媒体项",
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerStopPreviousMediaItem, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerStopPreviousMediaItem =
                        !settingsViewModel.videoPlayerStopPreviousMediaItem
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "跳过多帧渲染",
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerSkipMultipleFramesOnSameVSync, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerSkipMultipleFramesOnSameVSync =
                        !settingsViewModel.videoPlayerSkipMultipleFramesOnSameVSync
                },
            )
        }

        item { SettingsSectionHeader("换台与线路") }

        item {
            SettingsListItem(
                headlineContent = "换台时显示频道信息",
                supportingContent = "首帧出来前用频道信息卡遮住上一个台的残影",
                trailingContent = {
                    Switch(settingsViewModel.videoPlayerBlackScreenOnSwitch, null)
                },
                onSelect = {
                    settingsViewModel.videoPlayerBlackScreenOnSwitch =
                        !settingsViewModel.videoPlayerBlackScreenOnSwitch
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "后台线路优选",
                supportingContent = "播放稳定后后台测速；遇到更清晰且稳定的线路自动切换，卡住自动回退",
                trailingContent = {
                    Switch(settingsViewModel.iptvLineAutoQuality, null)
                },
                onSelect = {
                    settingsViewModel.iptvLineAutoQuality =
                        !settingsViewModel.iptvLineAutoQuality
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "高清源预播转正",
                supportingContent = "实验：后台静音真实播放 1080 源，稳定 30 秒后直接转正无黑屏；失败自动回退",
                trailingContent = {
                    Switch(settingsViewModel.iptvLinePreviewPromote, null)
                },
                onSelect = {
                    settingsViewModel.iptvLinePreviewPromote =
                        !settingsViewModel.iptvLinePreviewPromote
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "低清源仅作兜底",
                supportingContent = "开启高清源预播转正后生效：720/480 线路只在预览源与高清源都失效后才启用",
                trailingContent = {
                    Switch(settingsViewModel.iptvLowResFallback, null)
                },
                onSelect = {
                    settingsViewModel.iptvLowResFallback =
                        !settingsViewModel.iptvLowResFallback
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "全部线路失败后切换下一频道",
                supportingContent = if (settingsViewModel.iptvSwitchChannelWhenAllLinesFail) {
                    "当前频道所有线路都失败时自动尝试下一频道，所有频道都失败才暂停"
                } else {
                    "当前频道所有线路都失败时直接停在网络异常页，10 分钟后重试"
                },
                trailingContent = {
                    Switch(settingsViewModel.iptvSwitchChannelWhenAllLinesFail, null)
                },
                onSelect = {
                    settingsViewModel.iptvSwitchChannelWhenAllLinesFail =
                        !settingsViewModel.iptvSwitchChannelWhenAllLinesFail
                },
            )
        }

        item {
            val policy = settingsViewModel.lineSortPolicy
            SettingsListItem(
                headlineContent = "线路排序策略",
                supportingContent = when (policy) {
                    Configs.LineSortPolicy.QUALITY ->
                        "画质优先：清晰度高在前，同清晰度低延迟在前；网页线路排在最高清晰度低延迟之后"
                    Configs.LineSortPolicy.LATENCY ->
                        "延迟优先：不看画质，按延迟从低到高；网页线路没有可测延迟，排在最后"
                },
                trailingContent = policy.label,
                onSelect = {
                    settingsViewModel.lineSortPolicy = when (policy) {
                        Configs.LineSortPolicy.QUALITY -> Configs.LineSortPolicy.LATENCY
                        Configs.LineSortPolicy.LATENCY -> Configs.LineSortPolicy.QUALITY
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "加载超时",
                supportingContent = "影响超时换源、断线重连",
                trailingContent = settingsViewModel.videoPlayerLoadTimeout.humanizeMs(),
                onSelect = toVideoPlayerLoadTimeoutScreen,
                link = true,
            )
        }

        item {
            val sec = settingsViewModel.videoPlayerStuckReconnectSec

            SettingsListItem(
                headlineContent = "画面卡住时自动重连",
                supportingContent = "播放长时间不动时重新加载当前线路",
                trailingContent = if (sec <= 0) "关闭" else "${sec} 秒",
                onSelect = toVideoPlayerStuckReconnectScreen,
                link = true,
            )
        }

        item {
            val enable = settingsViewModel.iptvChannelNoSelectEnable

            SettingsListItem(
                headlineContent = "数字选台",
                supportingContent = "通过数字键选择频道",
                trailingContent = {
                    Switch(enable, null)
                },
                onSelect = {
                    settingsViewModel.iptvChannelNoSelectEnable = !enable
                },
            )
        }

        item {
            val flip = settingsViewModel.iptvChannelChangeFlip

            SettingsListItem(
                headlineContent = "换台反转",
                supportingContent = if (flip) "方向键上：下一个频道；方向键下：上一个频道"
                else "方向键上：上一个频道；方向键下：下一个频道",
                trailingContent = {
                    Switch(flip, null)
                },
                onSelect = {
                    settingsViewModel.iptvChannelChangeFlip = !flip
                },
            )
        }

        item {
            val loop = settingsViewModel.iptvChannelChangeListLoop

            SettingsListItem(
                headlineContent = "换台列表首尾循环",
                trailingContent = {
                    Switch(loop, null)
                },
                onSelect = {
                    settingsViewModel.iptvChannelChangeListLoop = !loop
                },
            )
        }

        item { SettingsSectionHeader("点播") }

        item {
            SettingsListItem(
                headlineContent = "自动跳过片头片尾",
                supportingContent = "在播放页「设置 → 片头片尾」标记后生效，按剧集保存、换源不丢",
                trailingContent = {
                    Switch(settingsViewModel.vodAutoSkipMarkers, null)
                },
                onSelect = {
                    settingsViewModel.vodAutoSkipMarkers = !settingsViewModel.vodAutoSkipMarkers
                },
            )
        }

        item { SettingsSectionHeader("网页源") }

        item {
            SettingsListItem(
                headlineContent = "网页源播放",
                supportingContent = "网页内核、加载样式、缩放与 UA",
                trailingContent = if (X5CoreManager.installedVersion > 0) "X5 ${X5CoreManager.installedVersion}"
                else "系统",
                onSelect = toWebViewCoreScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "自定义ua",
                trailingContent = settingsViewModel.videoPlayerUserAgent,
                remoteConfig = true,
            )
        }

        item {
            val isValid = settingsViewModel.videoPlayerHeaders.headersValid()

            SettingsListItem(
                headlineContent = "自定义headers",
                supportingContent = settingsViewModel.videoPlayerHeaders,
                remoteConfig = true,
                trailingIcon = if (!isValid) Icons.Default.ErrorOutline else null,
            )
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsVideoPlayerScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerScreen(
            settingsViewModel = SettingsViewModel().apply {
                videoPlayerUserAgent =
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Safari/537.36"
                videoPlayerHeaders = "Accept: "
            }
        )
    }
}
