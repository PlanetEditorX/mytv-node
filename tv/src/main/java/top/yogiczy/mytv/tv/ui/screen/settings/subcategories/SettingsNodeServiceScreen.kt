package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.mytvnode.node.NodeEngine
import com.mytvnode.node.NodePlaylistRules
import com.mytvnode.node.NodeRuntime
import com.mytvnode.node.NodeServerService
import com.mytvnode.node.NodeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.tv.NodeIntegration
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ai.NodeProjectUpdater
import top.yogiczy.mytv.core.data.utils.SP
import org.json.JSONObject
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * 聚合服务状态。
 *
 * 服务跑在独立进程，这里读它落盘的快照 + 实时探一次端口，把「到底起没起来、
 * 在哪个端口、有几个台」摊开——之前这些信息只能看 logcat。
 *
 * 首轮抓源要一两分钟，期间按 node 进程上报的进度实时刷新（阶段 + 正在抓哪个源 +
 * 已生成几个分组 + 已耗时），不再是一个转圈等到底。
 */
@Composable
fun SettingsNodeServiceScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var port by remember { mutableStateOf(NodeStatus.port) }
    var stateText by remember { mutableStateOf("读取中…") }
    var uptimeText by remember { mutableStateOf("-") }
    var restartCount by remember { mutableStateOf(0) }
    var channelCount by remember { mutableStateOf(-1) }
    var lanIp by remember { mutableStateOf<String?>(null) }
    var progressText by remember { mutableStateOf("读取中…") }
    var progressDetail by remember { mutableStateOf("") }
    var rulesText by remember { mutableStateOf("无") }
    var rulesDetail by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var serviceEnabled by remember {
        mutableStateOf(NodeStatus.explicitEnabled(context) ?: NodeIntegration.engineInstalled(context))
    }
    var engineText by remember { mutableStateOf("读取中…") }

    suspend fun doRefresh() {
        val info = withContext(Dispatchers.IO) { NodeRuntime.read(context) }
        val alive = withContext(Dispatchers.IO) { portOpen(info?.port ?: NodeStatus.port) }
        val count = withContext(Dispatchers.IO) { NodeRuntime.countChannels(context) }
        val progress = withContext(Dispatchers.IO) { NodeRuntime.readProgress(context) }
        val rules = withContext(Dispatchers.IO) { NodePlaylistRules.readCounts(context) }
        val now = System.currentTimeMillis()

        port = info?.port ?: NodeStatus.port
        channelCount = count
        restartCount = info?.restarts ?: 0
        stateText = when {
            alive -> "运行中"
            info?.state == NodeStatus.State.STARTING.name -> "启动中"
            info?.state == NodeStatus.State.FAILED.name -> "启动失败（见运行日志）"
            info == null -> "未启动"
            else -> "已停止"
        }
        uptimeText = info?.uptimeMs()?.takeIf { it > 0 }?.let { humanizeDuration(it) } ?: "-"
        lanIp = withContext(Dispatchers.IO) { findLanIpv4() }

        progressText = describeProgressStage(progress, now)
        progressDetail = describeProgressDetail(progress, now)

        rulesText = if (rules.isEmpty) "无" else "${rules.effectiveTotal} 条"

        val engine = NodeEngine.status(context)
        engineText = if (engine.installed) {
            "v" + engine.version.ifBlank { "?" } + " · " + engine.source.ifBlank { "本地导入" } +
                (if (engine.importedAt > 0L) " · " + formatTime(engine.importedAt) else "") +
                (if (!engine.matchesCompatible) "（与依赖 v" + NodeEngine.compatibleVersion + " 不匹配）" else "")
        } else {
            "未安装 · 建议 v" + NodeEngine.compatibleVersion
        }

        rulesDetail = if (rules.isEmpty) {
            "没有配置任何隐藏规则，频道按源原样显示"
        } else {
            rules.describe() + "。在手机/电脑的管理台「已隐藏」里可逐条恢复"
        }

        // 抓源进度不再变化（已完成或已失败）就停止轮询，别让这个页面一直占着 IO
        busy = progress == null || (!progress.isReady && !progress.isFailed)
    }

    LaunchedEffect(Unit) {
        while (true) {
            doRefresh()
            if (!busy) break
            delay(1500)
        }
    }

    fun refresh() {
        coroutineScope.launch { doRefresh() }
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 应用 / 聚合服务状态") },
        onBackPressed = onBackPressed,
    ) { _ ->
        item {
            SettingsListItem(
                headlineContent = "启用聚合服务",
                supportingContent = "只汇总你自己添加的直播源；服务不内置任何源，关闭后本机源条目会被移除",
                trailingContent = { Switch(serviceEnabled, null) },
                onSelect = {
                    val next = !serviceEnabled
                    serviceEnabled = next
                    NodeIntegration.setServiceEnabled(context, next)
                    Snackbar.show(if (next) "正在启动聚合服务…" else "已停止聚合服务")
                    coroutineScope.launch {
                        delay(600)
                        doRefresh()
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "聚合引擎",
                supportingContent = "APK 只带运行时与依赖；建议导入 v" + NodeEngine.compatibleVersion + " 源码，其他版本可能缺依赖",
                trailingContent = { Text(engineText) },
                onSelect = { openImportPage(context) },
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "导入 / 更新引擎",
                supportingContent = "在手机/电脑浏览器打开：上传源码 zip，或填仓库地址自动下载",
                onSelect = { openImportPage(context) },
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "运行状态",
                supportingContent = "内置直播源聚合服务（Node.js 常驻进程）",
                trailingContent = { Text(stateText) },
                onSelect = { refresh() },
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "抓源进度",
                supportingContent = progressDetail.ifBlank { "点一下刷新" },
                trailingContent = { Text(progressText) },
                onSelect = { refresh() },
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "隐藏规则",
                supportingContent = rulesDetail,
                trailingContent = { Text(rulesText) },
                onSelect = { refresh() },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "监听端口",
                supportingContent = "同机已有服务占用 1905 时会自动换端口",
                trailingContent = { Text("$port") },
                onSelect = { refresh() },
            )
        }

        item {
            val updateUrl = SP.getString("NODE_UPDATE_URL", "")
            val hasUrl = updateUrl.isNotBlank()
            SettingsListItem(
                headlineContent = "从地址导入引擎",
                supportingContent =
                    if (hasUrl) {
                        "已配置：$updateUrl（可带 NODE_UPDATE_SHA256 校验）"
                    } else {
                        "未配置导入地址；可在进阶设置页填写，或直接点上面「导入 / 更新引擎」"
                    },
                trailingContent = { Text(if (hasUrl) "更新" else "未配置") },
                onSelect = {
                    if (!hasUrl) {
                        Snackbar.show("未配置导入地址，点上面「导入 / 更新引擎」用浏览器导入")
                    } else {
                        val args = JSONObject().put("url", updateUrl)
                        SP.getString("NODE_UPDATE_SHA256", "").takeIf { it.isNotBlank() }?.let {
                            args.put("sha256", it)
                        }
                        coroutineScope.launch(Dispatchers.IO) {
                            val result = NodeProjectUpdater.update(context, args)
                            withContext(Dispatchers.Main) {
                                Snackbar.show(
                                    if (result.optBoolean("ok")) {
                                        "引擎已更新，等待聚合服务重启"
                                    } else {
                                        "导入失败：${result.optString("error")}"
                                    },
                                )
                            }
                            refresh()
                        }
                    }
                },
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "原始频道数",
                supportingContent = "抓源生成的清单条数，隐藏规则生效前",
                trailingContent = { Text(if (channelCount >= 0) "${channelCount}条" else "尚未生成") },
                onSelect = { refresh() },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "运行时长",
                supportingContent = "本次启动至今",
                trailingContent = { Text(uptimeText) },
                onSelect = { refresh() },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "重启次数",
                supportingContent = "服务异常退出后自动重启的累计次数",
                trailingContent = { Text("$restartCount") },
                onSelect = { refresh() },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "本机直播源地址",
                trailingContent = { Text("http://127.0.0.1:$port/interface.m3u") },
                onSelect = {},
            )
        }

        item {
            val adminUrl = "http://${lanIp ?: "设备IP"}:$port/admin"

            SettingsListItem(
                headlineContent = "局域网管理台",
                supportingContent = "在手机或电脑浏览器打开，可管理源、频道与节目单",
                trailingContent = { Text(adminUrl) },
                onSelect = {
                    if (lanIp == null) {
                        Snackbar.show("没有检测到局域网地址，请确认已连上 Wi-Fi 或有线网络")
                    } else {
                        val opened = runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(adminUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }.isSuccess
                        if (!opened) {
                            Snackbar.show("这台设备没有浏览器，请在手机/电脑输入：$adminUrl")
                        }
                    }
                },
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "重启聚合服务",
                supportingContent = "服务卡住或换台无响应时用；重启后需重新抓源",
                onSelect = {
                    coroutineScope.launch {
                        Snackbar.show("正在重启聚合服务…")
                        withContext(Dispatchers.IO) {
                            NodeServerService.stop(context)
                            delay(1500)
                            NodeServerService.start(context)
                        }
                        delay(1200)
                        doRefresh()
                    }
                },
            )
        }
    }
}

/** 右侧那格：阶段 + 本阶段耗时 */
private fun describeProgressStage(progress: NodeRuntime.Progress?, now: Long): String =
    when {
        progress == null -> "未开始"
        progress.isFailed -> "失败"
        progress.isReady -> progress.durationSec.takeIf { it > 0 }?.let { "完成 ${it}s" } ?: "完成"
        else -> humanizeDuration(progress.stageElapsedMs(now))
    }

/** 副标题：人话说明 + 计数 */
private fun describeProgressDetail(progress: NodeRuntime.Progress?, now: Long): String {
    if (progress == null) return "服务还没上报进度（未启动或刚拉起）"

    val elapsed = humanizeDuration(progress.roundElapsedMs(now))
    return when (progress.stage) {
        "boot" -> "正在启动聚合服务"
        "fetch" -> "抓取直播源：${progress.detail.ifBlank { "网络抓取中" }}　本轮已 ${elapsed}"
        "build" -> buildString {
            append("生成播放列表")
            if (progress.groups > 0) append("：已完成 ${progress.groups} 个分组")
            if (progress.groupName.isNotBlank()) append("（最近：${progress.groupName}）")
            append("　本轮已 ${elapsed}")
        }
        "ready" -> buildString {
            append("播放列表已生成")
            if (progress.durationSec > 0) append("，上游耗时 ${progress.durationSec}s")
            append("　本轮共 ${elapsed}")
        }
        "fail" -> "抓源失败：${progress.detail.ifBlank { "详见运行日志" }}"
        else -> progress.detail
    }
}

private fun portOpen(port: Int): Boolean = runCatching {
    Socket().use {
        it.connect(InetSocketAddress("127.0.0.1", port), 800)
        true
    }
}.getOrDefault(false)

/** 打开手机/电脑上的「进阶设置」页（引擎导入在那张页面上） */
private fun openImportPage(context: android.content.Context) {
    val url = top.yogiczy.mytv.tv.utlis.HttpServer.pageUrl("/node")
    val opened = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess
    if (!opened) {
        Snackbar.show("这台设备没有浏览器，请在手机/电脑输入：$url")
    }
}

private fun formatTime(ms: Long): String = runCatching {
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(ms))
}.getOrDefault("")

/** 找一个非回环的 IPv4 地址，用于拼局域网管理台地址 */
private fun findLanIpv4(): String? = runCatching {
    java.util.Collections.list(NetworkInterface.getNetworkInterfaces())
        .asSequence()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.asSequence() }
        .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }
        ?.hostAddress
}.getOrNull()

private fun humanizeDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> "${hours}小时${minutes}分"
        minutes > 0 -> "${minutes}分${seconds}秒"
        else -> "${seconds}秒"
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsNodeServiceScreenPreview() {
    MyTvTheme {
        SettingsNodeServiceScreen()
    }
}
