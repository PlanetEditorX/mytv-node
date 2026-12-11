package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.X5CoreManager

/**
 * 网页内核（X5）的手动管理页。
 *
 * 网页源播放依赖页面里的播放器脚本，系统 WebView 版本太老时脚本直接报错，
 * 用户看到的就是「线路能列出来、点开永远黑屏」。这里给一个显式的入口：
 * 需要的人自己下载内核，不需要的人不占体积。
 */
@Composable
fun SettingsWebViewCoreScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) { X5CoreManager.refresh(context) }

    // 读的是 X5CoreManager 里的快照状态，下载进度变化会自然重组
    val phase = X5CoreManager.phase
    val progressValue = X5CoreManager.progress
    val message = X5CoreManager.message
    val x5Version = X5CoreManager.installedVersion

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 播放器 / 网页内核") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "当前内核",
                supportingContent = if (x5Version > 0) {
                    "网页线路用 X5 内核加载，播放器脚本能跑起来"
                } else {
                    "系统自带 WebView 版本偏老，网页线路多半是黑屏"
                },
                trailingContent = {
                    Text(
                        if (x5Version > 0) "X5 $x5Version"
                        else "WebView ${X5CoreManager.systemWebViewVersion()}"
                    )
                },
            )
        }

        item {
            val busy = phase == X5CoreManager.Phase.DOWNLOADING ||
                    phase == X5CoreManager.Phase.INSTALLING

            SettingsListItem(
                headlineContent = when (phase) {
                    X5CoreManager.Phase.IDLE -> "下载 X5 内核"
                    X5CoreManager.Phase.DOWNLOADING -> "正在下载 X5 内核"
                    X5CoreManager.Phase.INSTALLING -> "正在安装 X5 内核"
                    X5CoreManager.Phase.READY -> "重新下载 X5 内核"
                    X5CoreManager.Phase.FAILED -> "重试下载 X5 内核"
                },
                supportingContent = when (phase) {
                    X5CoreManager.Phase.IDLE -> "约 60MB，从腾讯服务器下载，装好网页源才播得出来"
                    X5CoreManager.Phase.DOWNLOADING -> "已下载 $progressValue%，请勿退出"
                    X5CoreManager.Phase.INSTALLING -> "正在解压安装，请稍候"
                    X5CoreManager.Phase.READY -> "内核可用，随时可以清掉重装"
                    X5CoreManager.Phase.FAILED -> message.ifBlank { "上次下载没有成功" }
                },
                trailingContent = {
                    Text(
                        when (phase) {
                            X5CoreManager.Phase.DOWNLOADING -> "$progressValue%"
                            X5CoreManager.Phase.INSTALLING -> "安装中"
                            X5CoreManager.Phase.READY -> "已完成"
                            else -> ""
                        }
                    )
                },
                // 下载/安装期间不给点，避免重复排队
                onSelect = if (busy) null else ({ X5CoreManager.download(context) }),
            )
        }

        if (phase == X5CoreManager.Phase.DOWNLOADING || phase == X5CoreManager.Phase.INSTALLING) {
            item {
                SettingsListItem(
                    headlineContent = "停止下载",
                    supportingContent = "中断这次下载，已下载的部分会被丢弃",
                    onSelect = { X5CoreManager.stop() },
                )
            }
        }

        if (x5Version > 0 || phase == X5CoreManager.Phase.READY) {
            item {
                SettingsListItem(
                    headlineContent = "清除 X5 内核",
                    supportingContent = "删掉已装内核，网页线路退回系统 WebView",
                    onSelect = { X5CoreManager.clear(context) },
                )
            }
        }

        item {
            Text(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                text = buildString {
                    appendLine("· 内核装在应用私有目录，不写系统分区，卸载应用即一并清除。")
                    appendLine("· 首次安装完成后建议重启应用，让新内核彻底生效。")
                    appendLine("· 下载走腾讯的服务器，失败时上面会显示具体错误码，可据此判断是网络还是服务端问题。")
                    append("· 不用网页源的话不需要装它，装了也只影响网页线路，直播源线路照旧走播放器内核。")
                },
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsWebViewCoreScreenPreview() {
    MyTvTheme {
        SettingsWebViewCoreScreen()
    }
}
