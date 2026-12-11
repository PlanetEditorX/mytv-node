package top.yogiczy.mytv.tv.ui.utils

import android.content.Context
import com.norman.webviewup.lib.UpgradeCallback
import com.norman.webviewup.lib.WebViewUpgrade
import com.norman.webviewup.lib.source.UpgradeFileSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 进程内替换系统 WebView 内核。
 *
 * 为什么不用改固件：本机 `dumpsys webviewupdate` 的 Valid package 只有一个
 * `com.android.webview 66.0.3359.158`，换包名要过 framework-res 的
 * config_webViewPackages 白名单 + 平台签名两道门，改固件风险和收益不成比例。
 *
 * 这里走 WebViewUpgrade（io.github.jonanorman.android.webviewup）：在应用进程内劫持
 * WebViewUpdateService / PackageManager 的 Binder，让系统以为我们目录里的 APK 就是 WebView
 * 内核。APK 不用安装、不用 root、系统分区一个字节都不动。
 *
 * 三个硬约束：
 * 1. 必须在 Application.onCreate 里、**任何 WebView 实例化之前** 调用，晚一步就无效；
 * 2. **只能在主进程调用**。库本身不支持多进程，而 Application.onCreate 每个进程都会跑：
 *    `:node` 进程（node-service）如果也去替换，它会在自己的进程里加载 bromite 的
 *    libwebviewchromium.so，和 node 运行时抢地址空间 → SIGSEGV（实测 tombstone：
 *    name tvnode.app:node，fault addr 0x1，pc 落在 libwebviewchromium.so）。
 *    所以 applyEarly 里必须挡掉非主进程；
 * 3. release 开了 R8，反射会被裁掉且**静默回退系统内核**，proguard-rules.pro 里必须有
 *    `-keep class com.norman.webviewup.lib.** { *; }`。
 */
object WebViewUpgradeManager {
    private val log = Logger.create("WebViewUpgrade")

    /** 内核 APK 存在私有目录的文件名 */
    const val APK_NAME = "system_webview.apk"

    /**
     * Bromite 的 armv7 SystemWebView，包名 com.android.webview，版本 108.0.5359.156。
     * 选它的原因：开源、直接发在 GitHub Release（设备能直连）、armv7 单 ABI 体积 53MB，
     * 而本机系统内核还停在 2018 年的 66.0.3359.158。
     */
    const val APK_VERSION = "108.0.5359.156"
    const val APK_URL =
        "https://github.com/bromite/bromite/releases/download/$APK_VERSION/arm_SystemWebView.apk"

    /** 小于这个大小基本是下载失败留下的半截文件 */
    private const val MIN_VALID_SIZE = 20L * 1024 * 1024

    // 默认的 10 秒读超时下不动：GitHub 会先 302 到 objects.githubusercontent.com，
    // 再传 53MB，实测在电视盒子网络上直接报 timeout。
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun apkFile(context: Context): File = File(File(context.filesDir, "webview"), APK_NAME)

    /** 私有目录里有没有一份完整的内核 APK */
    fun hasApk(context: Context): Boolean = runCatching {
        val f = apkFile(context)
        f.isFile && f.length() > MIN_VALID_SIZE
    }.getOrDefault(false)

    /** 系统当前实际选中的内核包名，如 com.android.webview */
    fun systemPackageName(): String =
        runCatching { WebViewUpgrade.getSystemWebViewPackageName() }.getOrDefault("")

    /** 系统当前实际选中的内核版本，如 66.0.3359.158 */
    fun systemVersion(): String =
        runCatching { WebViewUpgrade.getSystemWebViewPackageVersion() }.getOrDefault("")

    /** 替换成功后正在用的内核版本；没生效时返回空 */
    fun upgradedVersion(): String =
        runCatching { WebViewUpgrade.getUpgradeWebViewVersion() }.getOrDefault("")

    fun upgradedPackageName(): String =
        runCatching { WebViewUpgrade.getUpgradeWebViewPackageName() }.getOrDefault("")

    /** 替换是不是已经在这个进程里生效了 */
    fun isApplied(): Boolean = runCatching { WebViewUpgrade.isCompleted() }.getOrDefault(false)

    /**
     * 当前进程名。`/proc/self/cmdline` 最准；读不到再退回 manifest 里声明的 processName。
     * （不能用 Application.getProcessName()，那是 API 28 才有，本项目 minSdk 23。）
     */
    private fun currentProcessName(context: Context): String = runCatching {
        File("/proc/self/cmdline").readText().substringBefore('\u0000').trim().ifEmpty {
            context.applicationInfo.processName ?: context.packageName
        }
    }.getOrDefault(context.applicationInfo.processName ?: context.packageName)

    /** 只有主进程能做替换，见类注释第 2 条 */
    fun isMainProcess(context: Context): Boolean =
        currentProcessName(context) == context.packageName

    /**
     * 启动时调用：私有目录里有内核、且用户开着开关，就在任何 WebView 创建之前把它挂上去。
     * 必须放在 Application.onCreate 的最前面。
     */
    fun applyEarly(context: Context) {
        // 挡在开关判断之前：非主进程连日志都不要多写，:node 进程每次启动都会走到这里
        if (!isMainProcess(context)) {
            log.d("非主进程（${currentProcessName(context)}），跳过内核替换")
            return
        }
        if (!Configs.webviewReplaceSystem) return
        if (!hasApk(context)) {
            log.d("已开启替换但私有目录没有内核 APK，跳过")
            return
        }

        runCatching {
            WebViewUpgrade.addUpgradeCallback(object : UpgradeCallback {
                override fun onUpgradeProcess(process: Float) = Unit

                override fun onUpgradeComplete() {
                    log.i("内核替换完成：${upgradedPackageName()} ${upgradedVersion()}")
                }

                override fun onUpgradeError(error: Throwable?) {
                    log.e("内核替换失败", error)
                }
            })
            WebViewUpgrade.upgrade(UpgradeFileSource(context, apkFile(context)))
            log.i(
                "已请求替换内核：系统 ${systemPackageName()} ${systemVersion()}" +
                        " → 目标 ${upgradedPackageName()} ${upgradedVersion()}"
            )
        }.onFailure {
            log.e("替换内核抛异常（继续用系统内核）", it)
        }
    }

    /**
     * 下载内核 APK 到私有目录。返回 (进度 0..100, 结果说明)。
     * 不走 download-source 那个依赖：GitHub 会 302 到 objects.githubusercontent.com，
     * 自己发请求更好控制重定向和进度回调。
     */
    suspend fun download(context: Context, onProgress: (Int) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val target = apkFile(context)
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.part")

                val response = http.newCall(Request.Builder().url(APK_URL).build()).execute()
                response.use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val total = resp.body?.contentLength() ?: -1L
                    resp.body?.byteStream()?.use { input ->
                        tmp.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastPercent = -1
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val percent = (done * 100 / total).toInt()
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        onProgress(percent.coerceIn(0, 100))
                                    }
                                }
                            }
                        }
                    }
                }

                if (tmp.length() < MIN_VALID_SIZE) {
                    tmp.delete()
                    error("下载的文件只有 ${tmp.length()} 字节，不像完整内核")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                log.i("内核 APK 下载完成：${target.length() / 1024 / 1024} MB")
                target
            }
        }

    /** 删掉私有目录里的内核，下次启动就回到系统内核 */
    fun clear(context: Context) {
        runCatching {
            apkFile(context).delete()
            log.i("已删除私有目录内核 APK（重启后回到系统内核）")
        }
    }
}
