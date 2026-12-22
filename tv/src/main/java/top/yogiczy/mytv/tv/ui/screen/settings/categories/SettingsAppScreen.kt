package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.SP
import top.yogiczy.mytv.core.util.utils.FsUtil
import top.yogiczy.mytv.core.util.utils.humanizeBytes
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsSectionHeader
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme

@Composable
fun SettingsAppScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onReload: () -> Unit = {},
    toNodeServiceScreen: () -> Unit = {},
    toAiBridgeScreen: () -> Unit = {},
    toRemotePushScreen: () -> Unit = {},
    toPermissionsScreen: () -> Unit = {},
    toSubscriptionCompatScreen: () -> Unit = {},
    toBootLaunchDelayScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 应用") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item { SettingsSectionHeader("启动") }

        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "开机自启",
                supportingContent = "请确保当前设备支持该功能",
                trailingContent = {
                    Switch(settingsViewModel.appBootLaunch, null)
                },
                onSelect = {
                    settingsViewModel.appBootLaunch = !settingsViewModel.appBootLaunch
                },
            )
        }

        item {
            val delay = settingsViewModel.appBootLaunchDelaySec
            SettingsListItem(
                headlineContent = "开机自启延迟",
                supportingContent = if (delay == 0) {
                    "收到开机广播立即启动；桌面会抢前台的设备建议调大"
                } else {
                    "开机后等 ${delay} 秒再启动，避开系统桌面抢前台"
                },
                trailingContent = if (delay == 0) "不延迟" else "${delay} 秒",
                onSelect = toBootLaunchDelayScreen,
                link = true,
            )
        }

        item {
            val options = listOf("主界面" to Screens.Home.name, "直播" to Screens.Live.name, "电视剧" to "TV", "电影" to "MOVIE", "番剧" to "ANIME")
            val current = settingsViewModel.appStartupScreen
            val currentLabel = options.firstOrNull { it.second == current }?.first ?: "主界面"
            SettingsListItem(
                headlineContent = "启动页",
                supportingContent = "打开应用直接进入所选页面；可选主界面 / 直播 / 电视剧 / 电影 / 番剧",
                trailingContent = currentLabel,
                onSelect = {
                    val index = options.indexOfFirst { it.second == current }.coerceAtLeast(0)
                    settingsViewModel.appStartupScreen = options[(index + 1) % options.size].second
                },
            )
        }

        item { SettingsSectionHeader("服务与工具") }

        item {
            SettingsListItem(
                headlineContent = "聚合服务状态",
                supportingContent = "内置直播源的运行情况，可打开局域网管理台",
                onSelect = toNodeServiceScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "AI Bridge",
                supportingContent = "内嵌 HTTP 服务的地址、令牌与鉴权开关，可导出诊断包",
                onSelect = toAiBridgeScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "远程推送",
                supportingContent = "手机浏览器上传 APK / 视频 / 字幕，电视端手动打开",
                onSelect = toRemotePushScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "订阅兼容模式",
                supportingContent = "地址带 .m3u8 后缀，或全代理转发；导出给第三方播放器时再改",
                trailingContent = settingsViewModel.subscriptionCompatMode.label,
                onSelect = toSubscriptionCompatScreen,
                link = true,
            )
        }

        item { SettingsSectionHeader("存储、权限与重置") }

        item {
            var totalSize by remember { mutableLongStateOf(0L) }
            LaunchedEffect(Unit) {
                FsUtil.getDirSizeFlow(Globals.cacheDir).collect { totalSize = it }
            }

            SettingsListItem(
                headlineContent = "清除直播源与节目单缓存",
                supportingContent = "只清直播源/节目单缓存；点播缓存和网页缓存分别在「点播源」「网页源播放」里清",
                trailingContent = "约 ${totalSize.humanizeBytes()}",
                onSelect = {
                    settingsViewModel.iptvChannelLinePlayableHostList = emptySet()
                    settingsViewModel.iptvChannelLinePlayableUrlList = emptySet()
                    coroutineScope.launch {
                        IptvRepository.clearAllCache()
                        EpgRepository.clearAllCache()

                        Snackbar.show("缓存已清除")
                        onReload()
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "应用权限",
                supportingContent = "应用内安装其他应用、读取外部存储",
                onSelect = toPermissionsScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "恢复初始化",
                onSelect = {
                    SP.clear()
                    Snackbar.show("已恢复初始化")
                    onReload()
                },
            )
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsSystemScreenPreview() {
    MyTvTheme {
        SettingsAppScreen()
    }
}
