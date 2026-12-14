package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Text
import com.mytvnode.node.NodeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.util.utils.humanizeMs
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.utlis.HttpServer

@Composable
fun SettingsNetworkScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 网络") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            var proxy by remember { mutableStateOf("") }
            var nodeUrl by remember { mutableStateOf("") }

            LaunchedEffect(Unit) {
                nodeUrl = runCatching { HttpServer.pageUrl("/node") }.getOrDefault("")
                proxy = withContext(Dispatchers.IO) { NodeConfig.readProxy(context) }
            }

            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "出站代理（聚合服务）",
                supportingContent = buildString {
                    append(if (proxy.isBlank()) "未设置" else proxy)
                    append("　只影响内嵌聚合服务抓源，不改电视系统网络")
                    append(
                        if (nodeUrl.isBlank()) "　先打开一次「数据推送」页再进这里"
                        else "　用手机打开进阶设置修改"
                    )
                },
                trailingContent = "手机设置",
                link = true,
                onSelect = {
                    if (nodeUrl.isBlank()) {
                        Snackbar.show("设置服务未启动，先打开一次「数据推送」页")
                        return@SettingsListItem
                    }
                    val opened = runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(nodeUrl)
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.isSuccess
                    if (!opened) Snackbar.show("这台设备没有浏览器，请在手机/电脑输入：$nodeUrl")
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
private fun SettingsNetworkScreenPreview() {
    MyTvTheme {
        SettingsNetworkScreen()
    }
}
