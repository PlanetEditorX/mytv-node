package top.yogiczy.mytv.tv.ui.screen.settings.categories

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.mytvnode.node.NodeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.util.utils.humanizeMs
import top.yogiczy.mytv.core.data.network.AppProxy
import top.yogiczy.mytv.tv.ui.material.Snackbar

import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.utils.Configs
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
            var globalProxy by remember { mutableStateOf(Configs.globalProxyUrl) }
            var globalRules by remember { mutableStateOf(Configs.globalProxyRules) }
            var editing by remember { mutableStateOf(false) }
            var editingRules by remember { mutableStateOf(false) }
            var draftProxy by remember { mutableStateOf("") }
            var draftRules by remember { mutableStateOf("") }

            if (editing) {
                ProxyEditor(
                    title = "全局代理（http://host:port / socks5://host:port）",
                    value = draftProxy,
                    onValueChange = { draftProxy = it },
                    onSave = {
                        Configs.globalProxyUrl = draftProxy
                        globalProxy = Configs.globalProxyUrl
                        AppProxy.configure(Configs.globalProxyUrl, Configs.globalProxyRules)
                        editing = false
                        Snackbar.show("代理已保存，新请求生效")
                    },
                    onCancel = { editing = false },
                )
            } else if (editingRules) {
                ProxyEditor(
                    title = "代理规则（每行：正则 代理地址）",
                    value = draftRules,
                    multiline = true,
                    onValueChange = { draftRules = it },
                    onSave = {
                        Configs.globalProxyRules = draftRules
                        globalRules = Configs.globalProxyRules
                        AppProxy.configure(Configs.globalProxyUrl, Configs.globalProxyRules)
                        editingRules = false
                        Snackbar.show("代理规则已保存")
                    },
                    onCancel = { editingRules = false },
                )
            } else {
                SettingsListItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    headlineContent = "全局代理服务器",
                    supportingContent = globalProxy.ifBlank {
                        "未设置 · 支持 http:// 和 socks5://，只影响 App 出站请求"
                    },
                    trailingContent = "修改",
                    onSelect = {
                        draftProxy = globalProxy
                        editing = true
                    },
                )
                SettingsListItem(
                    headlineContent = "代理规则",
                    supportingContent = globalRules.lineSequence()
                        .count { it.isNotBlank() }
                        .let { if (it == 0) "没有规则 · 全部使用全局代理" else "$it 条规则" },
                    trailingContent = "修改",
                    onSelect = {
                        draftRules = globalRules
                        editingRules = true
                    },
                )
                SettingsListItem(
                    headlineContent = "HTTPS 加密请求",
                    supportingContent = "走同一个代理；socks5 建议使用 socks5h 让域名也走代理",
                    trailingContent = if (globalProxy.isBlank()) "直连" else "已启用",
                )
            }
        }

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

@Composable
private fun ProxyEditor(
    title: String,
    value: String,
    multiline: Boolean = false,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = !multiline,
            maxLines = if (multiline) 6 else 1,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) keyboard?.show() }
                .background(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                    RoundedCornerShape(10.dp),
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        "输入…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                    )
                }
                inner()
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                SettingsListItem(
                    headlineContent = "保存",
                    trailingContent = "确定",
                    onSelect = onSave,
                )
            }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                SettingsListItem(
                    headlineContent = "取消",
                    trailingContent = "返回",
                    onSelect = onCancel,
                )
            }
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





