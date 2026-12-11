package top.yogiczy.mytv.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import com.tencent.smtt.sdk.WebView
import com.tencent.smtt.sdk.WebViewClient
import top.yogiczy.mytv.tv.ui.utils.X5CoreManager

/**
 * 腾讯官方 TBS 调试页入口。
 *
 * 为什么需要它：应用内 SDK 的 TbsDownloader.startDownload 在这类电视盒子上会被服务端
 * 判成「不给这个应用下发内核」（0.4 秒返回 -124，tbs_download_config.xml 里内核列表为空），
 * 而同一台机器打开 debugtbs.qq.com 点「安装线上内核」却能正常下载安装（WebViewTV 3.0.1
 * 实测）。两条路走的是腾讯服务端的不同通道，调试通道在这台设备上是通的。
 *
 * 必须用 com.tencent.smtt.sdk.WebView（X5 WebView）加载，不能用系统 android.webkit.WebView
 * 或直接开浏览器 —— 页面里的「安装线上内核」按钮依赖 X5 WebView 注入的 TBS JS bridge。
 * 没装内核时 X5 WebView 会 fallback 到系统 WebView，但 SDK 仍会注入 bridge，这正是微信 /
 * WebViewTV 首次装内核用的同一套流程。
 *
 * 装完内核要重启应用才会生效，页面自身也会提示。
 */
class TbsDebuggingActivity : ComponentActivity() {
    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val view = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            webViewClient = WebViewClient()

            settings.apply {
                // 「安装线上内核」是页面里的 JS 调 TBS bridge，不打开脚本就点不动
                javaScriptEnabled = true
                domStorageEnabled = true
            }

            loadUrl(DEBUG_URL)
        }
        webView = view
        setContentView(view)

        // 进调试页前先初始化一次 TBS，让 SDK 把 JS bridge 挂到 X5 WebView 上。
        // 只 init、不 download —— 下载完全交给页面按钮，绕开会返回 -124 的那条通道。
        X5CoreManager.initForDebug(applicationContext)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 返回键：页面能回退就回退，退到头再关 Activity
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (webView?.canGoBack() == true) {
                webView?.goBack()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        webView?.apply {
            stopLoading()
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    companion object {
        const val DEBUG_URL = "https://debugtbs.qq.com"
    }
}
