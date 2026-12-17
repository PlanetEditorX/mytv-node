package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.tv.ai.Diagnostics
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.utlis.AccessToken
import top.yogiczy.mytv.tv.utlis.HttpServer
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * AI Bridge：内嵌 HTTP 服务的令牌、开关与接口清单。
 *
 * 这些信息原先散在「调试」和日志里，手机端配置时经常找不到。独立成页后
 * 可以在一屏里看到地址、令牌、鉴权开关，并直接导出诊断包。
 */
@Composable
fun SettingsAiBridgeScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var token by remember { mutableStateOf(runCatching { AccessToken.value }.getOrDefault("-")) }
    var tokenRequired by remember { mutableStateOf(Configs.httpTokenRequired) }
    var serverAlive by remember { mutableStateOf(HttpServer.isServing) }
    val lanIp = remember { findLanIpv4() }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 应用 / AI Bridge") },
        onBackPressed = onBackPressed,
    ) { _ ->
        item {
            SettingsListItem(
                headlineContent = "服务状态",
                supportingContent = "内嵌 HTTP 服务（端口 10481），提供状态、语义树与遥控动作",
                trailingContent = { Text(if (serverAlive) "运行中" else "未监听") },
                onSelect = { serverAlive = HttpServer.isServing },
                link = true,
            )
        }

        item {
            val url = "http://${lanIp ?: "设备IP"}:10481"
            SettingsListItem(
                headlineContent = "局域网地址",
                supportingContent = "手机/电脑浏览器打开管理台；接口路径 /v1/state、/v1/ui/tree、/v1/actions",
                trailingContent = { Text(url) },
                onSelect = {},
            )
        }

        item {
            SettingsListItem(
                headlineContent = "访问令牌",
                supportingContent = "请求加 ?t=令牌 或请求头 X-Auth-Token；点一下生成新令牌，旧地址立即失效",
                trailingContent = { Text(token) },
                onSelect = {
                    token = AccessToken.rotate()
                    Snackbar.show("已生成新令牌：$token")
                },
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "管理页需要密钥",
                supportingContent = if (tokenRequired) {
                    "关闭后同一局域网内所有人可直接访问（仅调试用）"
                } else {
                    "当前对所有请求免令牌，注意局域网安全"
                },
                trailingContent = {
                    Switch(
                        checked = tokenRequired,
                        onCheckedChange = null,
                    )
                },
                onSelect = {
                    tokenRequired = !tokenRequired
                    Configs.httpTokenRequired = tokenRequired
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "导出诊断包",
                supportingContent = "状态/事件/EPG 健康度/聚合服务运行信息 zip",
                onSelect = {
                    coroutineScope.launch(Dispatchers.IO) {
                        val bytes = Diagnostics.build()
                        val file = File(
                            context.getExternalFilesDir(null),
                            "mytv-diagnostics.zip",
                        )
                        file.writeBytes(bytes)
                        withContext(Dispatchers.Main) {
                            Snackbar.show("诊断包已导出：${file.absolutePath}")
                        }
                    }
                },
            )
        }
    }
}

private fun findLanIpv4(): String? = runCatching {
    java.util.Collections.list(NetworkInterface.getNetworkInterfaces())
        .asSequence()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.asSequence() }
        .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
        ?.hostAddress
}.getOrNull()

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsAiBridgeScreenPreview() {
    MyTvTheme {
        SettingsAiBridgeScreen()
    }
}
