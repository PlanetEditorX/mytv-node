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
 *    `:node` 进程（node-service）如果也去替换，它会在自己的进程里加载替换内核的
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
     * Chromium 75 的 armv7 SystemWebView，包名 com.android.webview，与系统内核同包名，
     * 才能在 WebViewUpgrade 里被当成「合法 WebView 包」顶替掉。
     *
     * 为什么不是 Bromite 108：本机 S922X 上 108 硬解直接 `Cannot start the media codec`
     * （Chromium 108 × Amlogic OMX 握手不兼容），页面能跑但画面起不来；75 实测页面跑得动、
     * 硬解正常出帧（见 docs/网页内核方案决策分析.md 4.5 节）。所以下载链钉在 75，
     * 别再改回 108，否则「重新下载内核」就等于把硬解弄坏。
     */
    const val APK_VERSION = "75.0.3770.101"
    const val APK_URL =
        "https://gitee.com/jdy2002/android-webview/releases/download/webview/" +
            "com.android.webview_75.0.3770.101-377010100_minAPI21(armeabi-v7a)(nodpi)_apkmirror.com.apk"

    /** 上面这个包的 MD5，下完必须对上，否则一定不是我们验证过的那个内核 */
    const val APK_MD5 = "5ebaefd5794803326843f1487c80b462"

    /** 精确字节数，用来在下载中途就知道长度对不对（57,379,318 B ≈ 54.7MB） */
    const val APK_SIZE = 57_379_318L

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
     * 下载内核 APK 到私有目录。
     * 不走 download-source 那个依赖：Gitee 会 302 到后端存储，自己发请求更好控制重定向与进度。
     * 下完必须过长度 + MD5 两道校验，校验不过就当失败，绝不写进私有目录。
     */
    suspend fun download(context: Context, onProgress: (Int) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val target = apkFile(context)
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.part")

                var lastError: Throwable? = null
                for (url in APK_MIRRORS) {
                    val attempt = runCatching { fetchTo(url, tmp, onProgress) }
                    // fetchTo 内部已做长度 + MD5 校验，抛错就是这一条链不可用
                    if (attempt.isSuccess) {
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        log.i(
                            "内核 APK 下载完成：${target.length() / 1024 / 1024} MB，" +
                                    "md5 校验通过 ${APK_MD5}（Chromium $APK_VERSION）"
                        )
                        return@runCatching target
                    }
                    lastError = attempt.exceptionOrNull()
                    log.w("内核下载失败，换下一条链：${lastError?.message}")
                }
                runCatching { tmp.delete() }
                throw lastError ?: IllegalStateException("没有可用的下载地址")
            }
        }

    /** 把 [url] 下到 [tmp]，边下边报进度，结束前校验长度与 MD5 */
    private fun fetchTo(url: String, tmp: File, onProgress: (Int) -> Unit) {
        val response = http.newCall(Request.Builder().url(url).build()).execute()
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
        // 长度 + MD5 双校验：源站换包、中间人改写、下到半截都能挡住。
        // 少这一层就会出现「静默装上不是我们验证过的内核」——上次差点又回到硬解跑不起来的 108。
        if (tmp.length() != APK_SIZE) {
            tmp.delete()
            error("文件长度不对：${tmp.length()} 字节，应为 $APK_SIZE")
        }
        val actualMd5 = md5(tmp)
        if (!actualMd5.equals(APK_MD5, ignoreCase = true)) {
            tmp.delete()
            error("md5 校验不通过：$actualMd5，应为 $APK_MD5")
        }
    }

    /**
     * 下载候选地址：主链 + 括号百分号编码的等价写法。
     * 不挂任何「别的版本」做兜底 —— 宁可失败也不能装回硬解跑不起来的包。
     */
    private val APK_MIRRORS = listOf(
        APK_URL,
        APK_URL.replace("(", "%28").replace(")", "%29"),
    )

    /** 流式计算 MD5，54MB 的包不会把整份读进内存 */
    private fun md5(file: File): String = file.inputStream().use { input ->
        val digest = java.security.MessageDigest.getInstance("MD5")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 删掉私有目录里的内核，下次启动就回到系统内核 */
    fun clear(context: Context) {
        runCatching {
            apkFile(context).delete()
            log.i("已删除私有目录内核 APK（重启后回到系统内核）")
        }
    }
}
