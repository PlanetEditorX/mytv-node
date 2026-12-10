package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme

@Composable
fun SettingsUpdateScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onUpdateNow: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 更新") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "点击更新",
                supportingContent = "检查新版本并下载，完成后弹出安装",
                trailingContent = "立即执行",
                onSelect = onUpdateNow,
            )
        }

        item {
            val auto = settingsViewModel.updateAuto

            SettingsListItem(
                headlineContent = "自动更新",
                supportingContent = if (auto) "启动时发现新版本会自动下载安装"
                else "启动时只提示，不自动下载安装",
                trailingContent = {
                    Switch(auto, null)
                },
                onSelect = {
                    settingsViewModel.updateAuto = !auto
                },
            )
        }

        item {
            val forceRemind = settingsViewModel.updateForceRemind

            SettingsListItem(
                headlineContent = "更新强提醒",
                supportingContent = if (forceRemind) "检测到新版本时会全屏提醒"
                else "检测到新版本时仅消息提示",
                trailingContent = {
                    Switch(forceRemind, null)
                },
                onSelect = {
                    settingsViewModel.updateForceRemind = !forceRemind
                },
            )
        }

        item {
            val mirror = settingsViewModel.updateDownloadMirror

            // 本机实测过：github.com 在部分网络被解析成假 IP，检查更新能过、下载必超时。
            // 这条开关就是给那种网络留的后路，默认开启。
            SettingsListItem(
                headlineContent = "下载镜像回退",
                supportingContent = if (mirror) "直连下载失败时，自动改用加速镜像重试"
                else "只用直连，失败就直接报错",
                trailingContent = {
                    Switch(mirror, null)
                },
                onSelect = {
                    settingsViewModel.updateDownloadMirror = !mirror
                },
            )
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsUpdateScreenPreview() {
    MyTvTheme {
        SettingsUpdateScreen()
    }
}