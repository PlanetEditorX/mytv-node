package top.yogiczy.mytv.tv.ui.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tencent.smtt.sdk.QbSdk
import com.tencent.smtt.sdk.TbsDownloader
import com.tencent.smtt.sdk.TbsListener
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.File

/**
 * X5（TBS）网页内核的手动管理。
 *
 * 为什么需要它：网页线路靠 WebView 跑 CCTV / 央视频的播放器脚本，而这批 Android TV
 * 盒子上的系统 WebView 常停在 Chromium 60 出头的老版本，页面里用到的语法直接报错，
 * 表现就是「网页源能列出来、点进去永远黑屏」。X5 内核自带一套新得多的 Blink，
 * 换掉内核之后这些页面才能起来。
 *
 * 为什么不打包进 APK：内核本体 60MB 上下，装机率不高、还会拖慢每次发版。
 * 这里做成用户手动触发下载，装到应用私有目录（Android 9 上仍允许 dlopen），
 * 不碰 /system，也不影响不用网页源的用户。
 *
 * 注意：内置的 TBS SDK 是纯 API 层，真正的内核由腾讯服务端下发。
 * 如果设备连不上腾讯的下载服务器，这里会把具体错误码抛到界面上，不会静默失败。
 */
object X5CoreManager {

    private val log = Logger.create("X5CoreManager")
    private val main = Handler(Looper.getMainLooper())

    /** 手动管理流程所处的阶段 */
    enum class Phase(val label: String) {
        /** 没装，也没在下载 */
        IDLE("未安装"),

        /** 正在从腾讯服务器拉内核包 */
        DOWNLOADING("正在下载"),

        /** 包已到手，正在解压安装 */
        INSTALLING("正在安装"),

        /** 已安装可用 */
        READY("已安装"),

        /** 上一次操作失败 */
        FAILED("安装失败"),
    }

    // 委托属性不允许 private set，这里用 backing field 包一层
    private var _phase by mutableStateOf(Phase.IDLE)
    private var _progress by mutableStateOf(0)
    private var _message by mutableStateOf("")
    private var _installedVersion by mutableStateOf(0)

    /** 手动管理流程所处的阶段 */
    var phase: Phase
        get() = _phase
        private set(value) {
            _phase = value
        }

    /** 下载 / 安装进度 0-100 */
    var progress: Int
        get() = _progress
        private set(value) {
            _progress = value
        }

    /** 失败原因或状态备注，展示给用户的一句话 */
    var message: String
        get() = _message
        private set(value) {
            _message = value
        }

    /** 已装内核版本号，0 表示没有 */
    var installedVersion: Int
        get() = _installedVersion
        private set(value) {
            _installedVersion = value
        }

    private var listenerBound = false

    /** 系统 WebView 版本，用来和 X5 对比着展示 */
    fun systemWebViewVersion(): String {
        // getCurrentWebViewPackage 是 API 26 才有的，低版本只能给个大致说法
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return "系统自带"
        return runCatching {
            android.webkit.WebView.getCurrentWebViewPackage()?.versionName ?: "未知"
        }.getOrDefault("未知")
    }

    /** 内核是否随 APK 打包内置（正常发版不带，只有内置版才有） */
    private fun hasBundledCore(): Boolean = runCatching {
        File(Globals.nativeLibraryDir, "libtbs.libmttwebview.so.so").exists()
    }.getOrDefault(false)

    /**
     * X5 内核当前能不能直接用。
     *
     * `QbSdk.canLoadX5` 在初始化之前会返回 false，所以这里再兜一层内置内核的判断，
     * 免得已经装好了却因为没初始化而退回系统 WebView。
     */
    fun isReady(context: Context): Boolean {
        if (hasBundledCore()) return true
        return runCatching { QbSdk.canLoadX5(context) }.getOrDefault(false)
    }

    /** 刷新已装版本，进入设置页时调用 */
    fun refresh(context: Context) {
        installedVersion = runCatching { QbSdk.getTbsVersion(context) }.getOrDefault(0)

        if (installedVersion > 0 && phase != Phase.DOWNLOADING && phase != Phase.INSTALLING) {
            phase = Phase.READY
            progress = 100
        } else if (installedVersion == 0 && phase == Phase.READY) {
            // 用户可能在应用外把内核清了，状态跟上
            phase = Phase.IDLE
            progress = 0
        }
    }

    /**
     * 进网页线路前确认内核可用。
     *
     * `QbSdk.canLoadX5` 只有初始化之后才准，所以已装内核但还没加载的情况要再 init 一次。
     * 这一步只在本地已有内核时执行，不会触发下载 —— 想下载得用户自己点「下载 X5 内核」。
     */
    fun prepare(context: Context, onReady: (Boolean) -> Unit) {
        val app = context.applicationContext

        main.post {
            if (isReady(app)) {
                markReady(app)
                onReady(true)
                return@post
            }

            val version = runCatching { QbSdk.getTbsVersion(app) }.getOrDefault(0)
            installedVersion = version
            if (version <= 0) {
                onReady(false)
                return@post
            }

            log.d("已装内核 $version，正在加载")
            bindListener()
            runCatching {
                QbSdk.initX5Environment(app, object : QbSdk.PreInitCallback {
                    override fun onCoreInitFinished() = Unit

                    override fun onViewInitFinished(loaded: Boolean) {
                        log.d("内核加载结果 loaded=$loaded")
                        main.post {
                            if (loaded) markReady(app)
                            onReady(loaded)
                        }
                    }
                })
            }.onFailure {
                log.e("加载已装内核失败", it)
                main.post { onReady(false) }
            }
        }
    }

    /**
     * 从本地内核文件（.tbs / 改名 .apk）安装 X5，不依赖腾讯服务端下发。
     *
     * 包名不在腾讯白名单的设备上 startDownload 会返回 -124、调试页也拿不到内核，
     * 但内核 .tbs 本质是带腾讯签名的 APK，可以从官方直链下好后本地安装。
     * installLocalTbsCore 是这类离线安装验证过可用的 API（installLocalQbApk 新版参数未知）。
     * 安装前必须 reset，否则可能不生效。
     */
    fun installLocal(context: Context, path: String, version: Int = 46298) {
        if (phase == Phase.DOWNLOADING || phase == Phase.INSTALLING) return
        val app = context.applicationContext
        main.post {
            phase = Phase.INSTALLING
            progress = 0
            message = "正在从本地文件安装内核…"
            log.i("本地安装 X5：$path version=$version")

            // TBS 用 AssetManager.addAssetPath 打开内核包，sdcard 公共目录会报
            // "Failed to open APK ... I/O error"，必须先复制进应用私有目录。
            val privateFile = File(app.filesDir, "x5core.apk")
            runCatching {
                File(path).copyTo(privateFile, overwrite = true)
                log.i("内核已复制到私有目录：${privateFile.absolutePath} (${privateFile.length()} bytes)")
                QbSdk.reset(app)
                QbSdk.installLocalTbsCore(app, version, privateFile.absolutePath)
            }.onFailure {
                log.e("本地安装调用失败", it)
                phase = Phase.FAILED
                message = "本地安装失败：${it.message ?: it.javaClass.simpleName}"
                return@post
            }

            // 安装是异步的，轮询版本直到出来或超时（低配盒子写入慢，给 40 秒）
            var tick = 0
            val poll = object : Runnable {
                override fun run() {
                    val v = runCatching { QbSdk.getTbsVersion(app) }.getOrDefault(0)
                    progress = (tick * 100 / 40).coerceIn(0, 95)
                    if (v > 0) {
                        log.i("本地安装完成，版本 $v，开始加载")
                        bindListener()
                        runCatching {
                            QbSdk.initX5Environment(app, object : QbSdk.PreInitCallback {
                                override fun onCoreInitFinished() = Unit
                                override fun onViewInitFinished(loaded: Boolean) {
                                    log.d("本地内核加载结果 loaded=$loaded version=$v")
                                    main.post {
                                        if (loaded) markReady(app) else {
                                            phase = Phase.FAILED
                                            message = "内核已装到版本 $v，但加载未成功"
                                        }
                                    }
                                }
                            })
                        }
                        return
                    }
                    if (tick++ >= 40) {
                        phase = Phase.FAILED
                        message = "本地安装 40 秒未完成，请检查文件路径和可读性"
                        log.e("本地安装超时")
                        return
                    }
                    main.postDelayed(this, 1_000L)
                }
            }
            main.postDelayed(poll, 1_000L)
        }
    }

    /**
     * 为腾讯官方调试页做初始化：只把 TBS SDK 的 JS bridge 挂到 X5 WebView 上，
     * 不调用 startDownload —— 后者在这台盒子上会被服务端判成不下发内核（-124）。
     * 真正的内核下载交给调试页里的「安装线上内核」按钮。
     */
    fun initForDebug(context: Context) {
        val app = context.applicationContext
        bindListener()
        runCatching {
            QbSdk.initX5Environment(app, object : QbSdk.PreInitCallback {
                override fun onCoreInitFinished() = Unit
                override fun onViewInitFinished(loaded: Boolean) {
                    if (loaded) main.post { markReady(app) }
                }
            })
        }.onFailure {
            log.e("调试页初始化 TBS 失败", it)
        }
    }

    /**
     * 下载并安装 X5 内核。
     *
     * 调用点必须在主线程（TBS 要求），这里统一 post 到主线程执行，
     * 回调也回主线程再改状态，避免快照状态被后台线程写。
     */
    fun download(context: Context) {
        if (phase == Phase.DOWNLOADING || phase == Phase.INSTALLING) return

        val app = context.applicationContext
        main.post {
            phase = Phase.DOWNLOADING
            progress = 0
            message = ""
            log.i("开始下载 X5 内核")

            // 电视盒子大多走网线，TBS 会把这种网络判成「非 WiFi」而拒绝下载
            runCatching { QbSdk.setDownloadWithoutWifi(true) }

            bindListener()

            runCatching {
                QbSdk.initX5Environment(app, object : QbSdk.PreInitCallback {
                    override fun onCoreInitFinished() {
                        log.d("内核初始化结束，开始下载")
                        // initX5Environment 是异步的，返回时内核初始化还没结束。
                        // 在它后面立刻调 startDownload 会被初始化流程吞掉，一点动静都没有
                        // （实测表现：进度永远 0%，连 TbsListener 都不回调）。所以在这里起下载。
                        startDownloadIfNeeded(app, "初始化完成")
                    }

                    override fun onViewInitFinished(loaded: Boolean) {
                        log.d("内核加载结果 loaded=$loaded")
                        main.post {
                            when {
                                loaded -> markReady(app)
                                // 没加载成功但已经在装了，等安装回调，不要提前判失败
                                phase == Phase.DOWNLOADING -> Unit
                                else -> {
                                    phase = Phase.FAILED
                                    message = "内核没有加载成功。若一直这样，说明这台设备拿不到 X5 内核，" +
                                            "请把「网页内核」切回 Android"
                                }
                            }
                        }
                    }
                })

                // 兜底：个别 ROM 上 onCoreInitFinished 不一定回调，3 秒后还没动静就自己催一次。
                // 两次都是幂等的 —— TBS 内部对同一份内核只保留一个下载任务。
                main.postDelayed({ startDownloadIfNeeded(app, "兜底重试") }, 3_000L)

                // 再没动静就直说，别让用户盯着 0% 干等
                main.postDelayed({
                    if (phase == Phase.DOWNLOADING && progress == 0) {
                        message = "20 秒没有任何进度：服务端没有下发内核。" +
                                "可点「停止下载」再试一次；连续失败说明这台设备拿不到 X5 内核，" +
                                "请在「网页内核」里切回 Android"
                    }
                }, 20_000L)
            }.onFailure {
                log.e("启动 X5 下载失败", it)
                phase = Phase.FAILED
                message = "启动下载失败：${it.message ?: it.javaClass.simpleName}"
            }
        }
    }

    /** 真正触发一次内核下载；已装内核或用户中途关掉时不再重复触发 */
    private fun startDownloadIfNeeded(app: Context, from: String) {
        if (phase != Phase.DOWNLOADING) return

        val version = runCatching { QbSdk.getTbsVersion(app) }.getOrDefault(0)
        if (version > 0) {
            markReady(app)
            return
        }

        runCatching {
            // 电视盒子多走网线，TBS 会把这种网络判成「非 WiFi」而拒绝下载，每次触发前都放开
            QbSdk.setDownloadWithoutWifi(true)
            TbsDownloader.startDownload(app)
        }.onSuccess {
            val canLoad = runCatching { QbSdk.canLoadX5(app) }.getOrDefault(false)
            log.i("已触发下载（$from）version=$version canLoadX5=$canLoad")
        }.onFailure {
            log.e("触发下载失败（$from）", it)
            phase = Phase.FAILED
            message = "触发下载失败：${it.message ?: it.javaClass.simpleName}"
        }
    }

    /** 用户主动中止 */
    fun stop() {
        runCatching { TbsDownloader.stopDownload() }
        phase = Phase.IDLE
        progress = 0
        message = "已停止下载"
        log.i("已停止下载 X5 内核")
    }

    /** 清掉已装内核，回到系统 WebView */
    fun clear(context: Context) {
        val app = context.applicationContext

        runCatching { TbsDownloader.stopDownload() }
        runCatching { QbSdk.reset(app) }

        // 内核解压目录和版本标记都在 app_tbs 下，删干净才能重新走一遍下载
        listOf("tbs", "tbs_share").forEach { name ->
            runCatching { app.getDir(name, Context.MODE_PRIVATE).deleteRecursively() }
        }

        installedVersion = 0
        phase = Phase.IDLE
        progress = 0
        message = "内核已清除"
        log.i("已清除 X5 内核")
    }

    private fun markReady(context: Context) {
        installedVersion = runCatching { QbSdk.getTbsVersion(context) }.getOrDefault(0)
        phase = Phase.READY
        progress = 100
        message = ""
        log.i("X5 内核可用，版本 $installedVersion")
    }

    private fun bindListener() {
        if (listenerBound) return
        listenerBound = true

        runCatching {
            QbSdk.setTbsListener(object : TbsListener {
                override fun onDownloadFinish(errorCode: Int) {
                    log.d("下载结束 code=$errorCode")
                    main.post {
                        if (errorCode == 100) {
                            phase = Phase.INSTALLING
                            progress = 100
                        } else {
                            phase = Phase.FAILED
                            progress = 0
                            message = "下载失败：${describeDownloadError(errorCode)}"
                        }
                    }
                }

                override fun onInstallFinish(errorCode: Int) {
                    log.d("安装结束 code=$errorCode")
                    main.post {
                        if (errorCode == 200) {
                            phase = Phase.INSTALLING
                            message = "安装完成，正在加载内核…"
                        } else {
                            phase = Phase.FAILED
                            message = "安装失败：${describeInstallError(errorCode)}"
                        }
                    }
                }

                override fun onDownloadProgress(p: Int) {
                    main.post {
                        // 安装阶段也可能会推进度，别把 100 又打回去
                        if (phase == Phase.DOWNLOADING) progress = p.coerceIn(0, 100)
                    }
                }
            })
        }.onFailure {
            log.e("TBS 监听器注册失败", it)
        }
    }

    /** 下载阶段错误码（100 段） */
    private fun describeDownloadError(code: Int): String = when (code) {
        // 实测：44286 在这台盒子上立刻返回 -124。TBS 自己写的
        // tbs_download_config.xml 里 last_thirdapp_sendrequest_coreversion 是空数组 []
        // 且 tbs_needdownload=false —— 服务端根本没给这个应用下发内核，
        // 同时 retry_interval=86400，24 小时内重试也不会再问一次。
        -124 -> "腾讯服务端没有给这个应用下发内核（返回的内核列表为空），24 小时内重试也不会再请求。" +
                "这台设备用不上 X5，请在上方把「网页内核」切回 Android（$code）"
        110 -> "网络不可用，请检查电视的联网状态（$code）"
        111 -> "腾讯服务器返回异常，服务端可能已停止对第三方应用下发内核（$code）"
        112 -> "读取服务器响应失败（$code）"
        113 -> "写磁盘失败，可能是存储权限或空间不足（$code）"
        114 -> "存储空间不足（$code）"
        115 -> "下载中的文件被清理掉了（$code）"
        117 -> "内核包校验失败（$code）"
        119 -> "本地已有内核，无需下载（$code）"
        120 -> "当前网络被判定为非 WiFi，已尝试放开但仍被拒（$code）"
        122 -> "下载文件长度与声明不一致，可能被网络劫持截断（$code）"
        126 -> "下载重定向次数超限（$code）"
        127 -> "下载地址重定向为空（$code）"
        128 -> "下载过程抛异常（$code）"
        else -> "错误码 $code"
    }

    /** 安装阶段错误码（200 段） */
    private fun describeInstallError(code: Int): String = when (code) {
        201 -> "解压内核包失败（$code）"
        202 -> "安装失败（$code）"
        203 -> "安装时读写异常（$code）"
        206 -> "解压目录异常（$code）"
        207 -> "dexopt 失败（$code）"
        208 -> "存储空间不足（$code）"
        209 -> "复制内核文件失败（$code）"
        210 -> "内核版本与宿主不匹配（$code）"
        else -> "错误码 $code"
    }
}
