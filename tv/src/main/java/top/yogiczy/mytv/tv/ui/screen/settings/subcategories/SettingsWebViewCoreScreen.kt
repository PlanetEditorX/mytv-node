package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import android.content.Context
import android.content.Intent
import java.io.File
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import top.yogiczy.mytv.tv.TbsDebuggingActivity
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.WebViewUpgradeManager
import top.yogiczy.mytv.tv.ui.utils.X5CoreManager
import top.yogiczy.mytv.tv.utlis.RemoteDebug
import top.yogiczy.mytv.tv.utlis.HttpServer
import kotlinx.coroutines.launch

/**
 * 网页源播放设置。
 *
 * 网页线路走 WebView 跑各个台的播放器脚本，能不能播很大程度取决于两件事：
 * 用的是哪套内核，以及页面被喂了什么参数。这里把这两类都摊开给用户调。
 *
 * 系统 WebView 在不少电视盒子上还停在 Chromium 60 出头，脚本直接语法报错，
 * 所以另给一条 X5（腾讯 TBS）的路子 —— 内核不随包发布，用的人自己下。
 */
@Composable
fun SettingsWebViewCoreScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) { X5CoreManager.refresh(context) }

    val phase = X5CoreManager.phase
    val progressValue = X5CoreManager.progress
    val message = X5CoreManager.message
    val x5Version = X5CoreManager.installedVersion
    val core = settingsViewModel.webviewCore

    // 替换系统 WebView：内核 APK 放私有目录，重启应用后在 Application 里挂上去
    var apkPresent by remember { mutableStateOf(WebViewUpgradeManager.hasApk(context)) }
    var remoteDebugEnabled by remember { mutableStateOf(RemoteDebug.isEnabled(context)) }
    var downloading by remember { mutableStateOf(false) }
    var downloadPercent by remember { mutableIntStateOf(0) }
    var downloadMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    // 内核信息不要在组合阶段去问 WebViewUpgrade：它的静态方法会去碰 WebViewFactory，
    // WebView 还没初始化时会抛，异常顺着 draw 阶段冒出来直接把进程干掉（v1.0.12 实测崩溃）。
    // 统一在这里读一次，读失败就当作拿不到。
    var systemKernel by remember { mutableStateOf("") }
    var inUseKernel by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        systemKernel = runCatching {
            val name = WebViewUpgradeManager.systemPackageName()
            val version = WebViewUpgradeManager.systemVersion()
            listOf(name, version).filter { it.isNotBlank() }.joinToString(" ")
        }.getOrDefault("")
        inUseKernel = runCatching {
            val name = WebViewUpgradeManager.upgradedPackageName()
            val version = WebViewUpgradeManager.upgradedVersion()
            if (version.isBlank()) "" else listOf(name, version).filter { it.isNotBlank() }.joinToString(" ")
        }.getOrDefault("")
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 播放器 / 网页源播放") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "网页内核",
                supportingContent = "页面播放脚本用哪套内核跑",
                trailingContent = core.label,
            )
        }

        item {
            SettingsListItem(
                headlineContent = "  Android（系统 WebView）",
                supportingContent = "免下载；版本 ${X5CoreManager.systemWebViewVersion()}，太老时页面会报错黑屏",
                trailingContent = if (core == Configs.WebviewCore.SYSTEM) "使用中" else "",
                onSelect = { settingsViewModel.webviewCore = Configs.WebviewCore.SYSTEM },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "  TBS X5",
                supportingContent = if (x5Version > 0) {
                    "已装版本 $x5Version，Blink 内核较新，页面兼容性更好"
                } else {
                    "需先在下方下载内核（约 60MB），装好后再选它"
                },
                trailingContent = when {
                    core == Configs.WebviewCore.X5 -> "使用中"
                    x5Version > 0 -> ""
                    else -> "未安装"
                },
                onSelect = {
                    // 没装内核就点选，给个明确提示而不是静默退回系统内核
                    if (x5Version > 0) {
                        settingsViewModel.webviewCore = Configs.WebviewCore.X5
                    } else {
                        X5CoreManager.download(context)
                    }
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
                    X5CoreManager.Phase.IDLE -> "从腾讯服务器下载，装到应用私有目录，不写系统分区"
                    // 卡在 0% 时把诊断信息显示出来，别让用户对着 0% 干等
                    X5CoreManager.Phase.DOWNLOADING ->
                        if (progressValue == 0 && message.isNotBlank()) message
                        else "已下载 $progressValue%，请勿退出"
                    X5CoreManager.Phase.INSTALLING -> "正在解压安装，请稍候"
                    X5CoreManager.Phase.READY -> "内核可用，可随时清掉重装"
                    X5CoreManager.Phase.FAILED -> message.ifBlank { "上次下载没有成功" }
                },
                trailingContent = when (phase) {
                    X5CoreManager.Phase.DOWNLOADING -> "$progressValue%"
                    X5CoreManager.Phase.INSTALLING -> "安装中"
                    X5CoreManager.Phase.READY -> "已完成"
                    else -> ""
                },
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

        item {
            SettingsListItem(
                headlineContent = "通过调试页安装 X5 内核",
                supportingContent = if (x5Version > 0) {
                    "打开腾讯官方调试页，可重装或换内核版本；装完重启应用生效"
                } else {
                    "应用内下载拿不到内核时走这条：进腾讯调试页点「安装线上内核」，装完重启"
                },
                trailingContent = "备用通道",
                onSelect = {
                    runCatching {
                        context.startActivity(Intent(context, TbsDebuggingActivity::class.java))
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "从本地文件安装 X5 内核",
                supportingContent = "读取应用私有目录里的 x5core.apk 离线安装，不需要腾讯服务端下发。用于验证内置内核方案",
                onSelect = if (phase == X5CoreManager.Phase.DOWNLOADING ||
                    phase == X5CoreManager.Phase.INSTALLING
                ) null else ({
                    val path = context.getExternalFilesDir(null)?.let { File(it, "x5core.apk").absolutePath }
                        ?: "/sdcard/Android/data/com.mytvnode.app/files/x5core.apk"
                    X5CoreManager.installLocal(context, path, 46270)
                }),
            )
        }

        if (x5Version > 0) {
            item {
                SettingsListItem(
                    headlineContent = "清除 X5 内核",
                    supportingContent = "删掉已装内核；正选着 X5 的话会自动退回系统 WebView",
                    onSelect = {
                        X5CoreManager.clear(context)
                        settingsViewModel.webviewCore = Configs.WebviewCore.SYSTEM
                    },
                )
            }
        }

        // ---------------- 替换系统 WebView ----------------

        item {
            Text(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                text = "替换系统WebView",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }

        item {
            SettingsListItem(
                headlineContent = "替换系统WebView",
                supportingContent = "用私有目录里的内核 APK 顶替系统那份，重启应用生效；" +
                        "不改系统分区、不需要 root",
                trailingContent = {
                    Switch(settingsViewModel.webviewReplaceSystem, null)
                },
                onSelect = {
                    settingsViewModel.webviewReplaceSystem =
                        !settingsViewModel.webviewReplaceSystem
                },
            )
        }

        item {
            val usingUpgraded = inUseKernel.isNotBlank() && settingsViewModel.webviewReplaceSystem

            SettingsListItem(
                headlineContent = "当前内核",
                supportingContent = if (usingUpgraded) {
                    "正在用 $inUseKernel（系统自带 ${systemKernel.ifBlank { "未知" }}）"
                } else {
                    "系统自带 ${systemKernel.ifBlank { "未知" }}；" +
                            "下载内核并开启替换后重启应用才生效"
                },
                trailingContent = if (usingUpgraded) "已替换" else "系统",
            )
        }

        item {
            SettingsListItem(
                headlineContent = when {
                    downloading -> "正在下载内核"
                    apkPresent -> "重新下载内核"
                    else -> "下载内核"
                },
                supportingContent = when {
                    downloading && downloadPercent == 0 && downloadMessage.isNotBlank() -> downloadMessage
                    downloading -> "已下载 $downloadPercent%，请不要退出"
                    downloadMessage.isNotBlank() -> downloadMessage
                    apkPresent -> "已存好 ${WebViewUpgradeManager.APK_VERSION}，" +
                            "约 53MB，占的是应用私有空间"
                    else -> "Bromite SystemWebView ${WebViewUpgradeManager.APK_VERSION}" +
                            "（Chromium 108 / armv7 / 约 53MB），下完重启应用生效"
                },
                trailingContent = if (downloading) "$downloadPercent%" else "",
                onSelect = if (downloading) null else ({
                    downloadMessage = ""
                    downloadPercent = 0
                    downloading = true
                    scope.launch {
                        val result = WebViewUpgradeManager.download(context) {
                            downloadPercent = it
                        }
                        downloading = false
                        apkPresent = WebViewUpgradeManager.hasApk(context)
                        downloadMessage = result.fold(
                            onSuccess = { "下载完成，重启应用后生效" },
                            onFailure = { "下载失败：${it.message ?: it.javaClass.simpleName}" },
                        )
                    }
                }),
            )
        }

        if (apkPresent) {
            item {
                SettingsListItem(
                    headlineContent = "删除已下载内核",
                    supportingContent = "删掉后重启应用就回到系统自带 WebView",
                    onSelect = {
                        WebViewUpgradeManager.clear(context)
                        apkPresent = false
                        downloadMessage = "已删除，重启应用后回到系统内核"
                    },
                )
            }
        }

        // ---------------- 加载与显示 ----------------

        item {
            Text(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                text = "加载与显示",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }

        item {
            val options = listOf(5, 10, 15, 20, 30)
            val current = settingsViewModel.webviewLoadTimeoutSec

            SettingsListItem(
                headlineContent = "WebView 加载超时",
                supportingContent = "超过这个时间还起不来就当这条网页线路播不了，自动切回直播源",
                trailingContent = "${current} 秒",
                onSelect = {
                    settingsViewModel.webviewLoadTimeoutSec =
                        options.nextOf(current)
                },
            )
        }

        item {
            val current = settingsViewModel.webviewLoadingStyle

            SettingsListItem(
                headlineContent = "加载风格",
                supportingContent = "加载过程中盖住页面：直接看网页骨架 / 只看百分比 / 只留黑屏",
                trailingContent = current.label,
                onSelect = {
                    settingsViewModel.webviewLoadingStyle =
                        Configs.WebviewLoadingStyle.entries.nextOf(current)
                },
            )
        }

        item {
            val current = settingsViewModel.webviewResolution

            SettingsListItem(
                headlineContent = "网页清晰度",
                supportingContent = "网页源画面模糊时调高；自动交给站点自己选码率",
                trailingContent = current.label,
                onSelect = {
                    settingsViewModel.webviewResolution =
                        Configs.WebviewResolution.entries.nextOf(current)
                },
            )
        }

        item {
            val current = settingsViewModel.webviewScale

            SettingsListItem(
                headlineContent = "网页缩放",
                supportingContent = "页面太大或太小、按钮点不到时调",
                trailingContent = if (current <= 0) "自适应" else "$current%",
                onSelect = {
                    settingsViewModel.webviewScale =
                        Configs.webviewScaleOptions.nextOf(current)
                },
            )
        }

        item {
            val current = settingsViewModel.webviewUserAgentPreset

            SettingsListItem(
                headlineContent = "网页 UA",
                supportingContent = "部分台只给桌面浏览器出播放器，伪装成桌面更容易起来",
                trailingContent = current.label,
                onSelect = {
                    settingsViewModel.webviewUserAgentPreset =
                        Configs.WebviewUaPreset.entries.nextOf(current)
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "加载网页图片",
                supportingContent = "关掉后不加载页面图片，加载更快、更省流量",
                trailingContent = {
                    Switch(settingsViewModel.webviewLoadImage, null)
                },
                onSelect = {
                    settingsViewModel.webviewLoadImage = !settingsViewModel.webviewLoadImage
                },
            )
        }

        item {
            val current = settingsViewModel.webviewLayerAcceleration

            SettingsListItem(
                headlineContent = "图层加速",
                supportingContent = "硬件加速在部分盒子上会花屏或黑块，可切软件渲染试试",
                trailingContent = current.label,
                onSelect = {
                    settingsViewModel.webviewLayerAcceleration =
                        Configs.WebviewLayerAcceleration.entries.nextOf(current)
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "清除 WebView 缓存",
                supportingContent = "清内核缓存与本地存储，Cookie 保留，不会掉登录态",
                onSelect = { clearWebViewCache(context) },
            )
        }

        // ---------------- 远程调试 ----------------

        item {
            Text(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                text = "远程调试",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }

        item {
            SettingsListItem(
                headlineContent = "远程控制与日志",
                supportingContent = if (remoteDebugEnabled) {
                    "已开启。同网段用设置里的令牌访问 ${HttpServer.serverUrl}/api/debug/*；" +
                            "可读系统日志/界面文字、发按键。不用时请关掉"
                } else {
                    "默认关闭。开启后无需 adb 就能读日志、看界面、发按键；" +
                            "仍需令牌鉴权，仅本设备生效、不随云同步"
                },
                trailingContent = {
                    Switch(remoteDebugEnabled, null)
                },
                onSelect = {
                    remoteDebugEnabled = !remoteDebugEnabled
                    RemoteDebug.setEnabled(context, remoteDebugEnabled)
                },
            )
        }

        item {
            Text(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                text = buildString {
                    appendLine("· 内核装在应用私有目录，不写系统分区，卸载应用即一并清除。")
                    appendLine("· 换了内核或图层加速后，退出重进一次播放页即可生效。")
                    append("· 不用网页源的话这些都不用管，直播源线路走播放器内核，与此无关。")
                },
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
    }
}

/** 循环取值：TV 上一直按右键就能挨个试，比进子页快 */
private fun <T> List<T>.nextOf(current: T): T {
    if (isEmpty()) return current
    val idx = indexOf(current)
    return this[if (idx < 0) 0 else (idx + 1) % size]
}

/**
 * 清缓存但保留 Cookie。
 *
 * 网页源的登录态/偏好多数存在 Cookie 里，上游也明确只清缓存与本地存储，
 * 这里跟着来：清掉的是一堆过期页面和 localStorage，不是账号。
 */
private fun clearWebViewCache(context: Context) {
    runCatching {
        android.webkit.WebStorage.getInstance().deleteAllData()
        android.webkit.WebView(context).apply {
            clearCache(true)
            clearFormData()
            clearHistory()
            destroy()
        }
    }

    runCatching {
        com.tencent.smtt.sdk.WebView(context).apply {
            clearCache(true)
            clearFormData()
            clearHistory()
            destroy()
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
