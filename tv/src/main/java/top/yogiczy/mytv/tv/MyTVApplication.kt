package top.yogiczy.mytv.tv

import android.app.Application
import android.content.Intent
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.util.DebugLogger
import io.sentry.Hint
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import top.yogiczy.mytv.core.data.AppData
import top.yogiczy.mytv.core.data.network.BangumiEch
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.tv.utlis.PushServer
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.WebViewUpgradeManager
import kotlin.system.exitProcess

class MyTVApplication : Application(), ImageLoaderFactory {
    private var coilLoader: ImageLoader? = null
    override fun onCreate() {
        super.onCreate()

        initSentry()
        crashHandle()
        AppData.init(applicationContext)
        UnsafeTrustManager.enableUnsafeTrustManager()

        // 必须在任何 WebView 实例化之前完成：晚一步 WebViewFactory 已经把系统内核
        // 的 provider 缓存住了，替换就无效（WebViewUpgrade 的硬约束）。
        // Configs 依赖 SP，所以只能排在 AppData.init 之后；此后的初始化都不建 WebView。
        WebViewUpgradeManager.applyEarly(this)

        // 加速前缀存在 SP 里，core 的发行版解析器读 Globals，启动时回填一次
        Configs.restoreGithubProxy()
        Configs.restoreVodProxy()

        // 局域网远程推送（5003），与当贝市场的 5002 互不影响
        PushServer.start(this)

        // 内嵌聚合服务：注入本机订阅源 + 拉起 Node 常驻服务（仅主进程）
        NodeIntegration.bootstrap(this)
    }

    override fun newImageLoader(): ImageLoader {
        // 豆瓣 / Bangumi 图片有防盗链，补 Referer/UA；其余图片不额外加头，避免影响直播台标等源。
        val imageClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request0 = chain.request()
                val host = request0.url.host
                val referer = when {
                    host.endsWith("doubanio.com") || host.endsWith("douban.com") -> "https://m.douban.com/"
                    // Bangumi 封面（lain.bgm.tv 等）：不认应用 UA 之外的匿名抓取，补站内 Referer
                    host.endsWith("bgm.tv") -> "https://bgm.tv/"
                    else -> null
                }
                val request = if (referer != null) {
                    request0.newBuilder()
                        .header("Referer", referer)
                        .header(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                                    "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
                        )
                        .build()
                } else {
                    request0
                }
                // Bangumi 封面域名在大陆被 DNS 污染 / SNI 阻断：走 ECH 加密直连取图，失败再回退普通直连。
                // 封面若还是 http 明文，先升成 https（80 端口会被 reset，且 ECH 只对 TLS 生效）。
                if (host.endsWith("bgm.tv")) {
                    val echRequest = if (request.url.scheme == "http") {
                        request.newBuilder().url(request.url.newBuilder().scheme("https").build()).build()
                    } else {
                        request
                    }
                    BangumiEch.executeForImage(echRequest)?.let { response -> return@addInterceptor response }
                }
                chain.proceed(request)
            }
            .build()

        val loader = ImageLoader(this).newBuilder()
            .okHttpClient(imageClient)
            .logger(DebugLogger())
            .components {
                add(SvgDecoder.Factory())
            }
            .crossfade(true)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder(this)
                    // 内存缓存压到 12%：长时播放/切台场景下 Java 堆本来就紧
                    .maxSizePercent(0.12)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(150L * 1024 * 1024)
                    .build()
            }
            .build()
        coilLoader = loader
        return loader
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            // 图片缓存是最大一块可回收内存，低内存时优先释放
            runCatching { coilLoader?.memoryCache?.clear() }
        }
    }

    private fun initSentry() {
        SentryAndroid.init(this) { options ->
            options.environment = BuildConfig.BUILD_TYPE
            options.dsn = BuildConfig.SENTRY_DSN
            options.tracesSampleRate = 1.0
            options.beforeSend =
                SentryOptions.BeforeSendCallback { event: SentryEvent, _: Hint ->
                    if (event.level == null) event.level = SentryLevel.FATAL

                    if (BuildConfig.DEBUG) return@BeforeSendCallback null
                    if (SentryLevel.ERROR != event.level && SentryLevel.FATAL != event.level) return@BeforeSendCallback null
                    if (event.exceptions?.any { ex -> ex.type?.contains("Http") == true } == true) return@BeforeSendCallback null

                    event
                }
        }

        @Suppress("UnstableApiUsage")
        Sentry.withScope { scope ->
            Globals.deviceId = scope.options.distinctId ?: ""
        }
    }

    private fun crashHandle() {
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            throwable.printStackTrace()
            Sentry.captureException(throwable)

            val intent = Intent(this, CrashHandlerActivity::class.java).apply {
                putExtra("error_message", throwable.message)
                putExtra("error_stacktrace", throwable.stackTraceToString())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            startActivity(intent)

            android.os.Process.killProcess(android.os.Process.myPid())
            exitProcess(1)
        }
    }
}
