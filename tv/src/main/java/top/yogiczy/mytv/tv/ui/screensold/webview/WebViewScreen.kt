package top.yogiczy.mytv.tv.ui.screensold.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import androidx.appcompat.widget.AppCompatDrawableManager.preload
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Text
import com.tencent.smtt.export.external.interfaces.WebResourceResponse
import com.tencent.smtt.sdk.WebView
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelSwitchScreen
import top.yogiczy.mytv.tv.ui.utils.X5CoreManager
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.screensold.webview.components.WebViewPlaceholder
import java.io.ByteArrayInputStream

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewScreen(
    modifier: Modifier = Modifier,
    urlProvider: () -> String = { "webview://https://tv.cctv.com/live/index.shtml" },
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    onVideoResolutionChanged: (width: Int, height: Int) -> Unit = { _, _ -> },
    onPlaybackFailed: () -> Unit = {},
    onPlaybackState: (playing: Boolean, positionMs: Long, durationMs: Long) -> Unit =
        { _, _, _ -> },
) {
    // 央视 / 央视频的网页播放器认 URL 上的 resolution 参数，拼上去让页面默认选到这个清晰度，
    // 不然盒子会落到站点默认（往往是低码率），画面看起来糊。
    val url = WebViewManager.withResolution(urlProvider().removePrefix("webview://"))
    var placeholderVisible by remember { mutableStateOf(true) }
    // 进度 / 黑屏模式下，遮罩要一直盖到视频真的有画面为止。
    // onPageFinished 只说明 DOM 加载完了，视频往往还在起播；那时撤掉遮罩，
    // 就会先闪一段网页内容，再跳成视频。
    var videoReady by remember { mutableStateOf(false) }

    val context = LocalContext.current
    // 装了 X5 就直接用，没装就走系统 WebView。
    // 内核是不是可用要先问一次 TBS（已装但没加载时它自己也不知道），所以是异步的；
    // 判断完成前只显示「正在打开网页源」，避免先建一个系统 WebView 再拆掉重来。
    var useX5 by remember { mutableStateOf(false) }
    var coreChecked by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        if (Configs.webviewCore == Configs.WebviewCore.X5) {
            // ensureReady：已装就直接加载；发布包内置内核则自动释放安装；
            // 本地有 x5core.apk 也能装。返回 false 才退回系统 WebView。
            X5CoreManager.ensureReady(context) { ready ->
                useX5 = ready
                coreChecked = true
            }
        } else {
            // 用户选的就是系统 WebView，不用等 TBS
            coreChecked = true
        }
    }

    // 切台（url 变化）时立刻重新盖住，别让上一条线路的视频就绪状态
    // 把新线路还没起播时的网页内容漏出来。
    LaunchedEffect(url) {
        placeholderVisible = true
        videoReady = false
        loadProgress = 0
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (useX5 && coreChecked) {
            AndroidView(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .background(Color.Black),
                factory = {
                    X5WebView(it).apply {
                        webViewClient = X5WebviewClient(
                            onPageStarted = {
                                placeholderVisible = true
                                // 页面重新加载（含切台、页面自己跳线）：遮罩重新盖上等新视频
                                videoReady = false
                            },
                            onPageFinished = { placeholderVisible = false },
                        )
                        webChromeClient = object : com.tencent.smtt.sdk.WebChromeClient() {
                            override fun onProgressChanged(view: com.tencent.smtt.sdk.WebView?, p: Int) {
                                loadProgress = p
                            }
                        }

                        setBackgroundColor(Color.Black.toArgb())
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )

                        settings.javaScriptEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.domStorageEnabled = true
                        settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                        settings.loadsImagesAutomatically = Configs.webviewLoadImage
                        settings.blockNetworkImage = !Configs.webviewLoadImage
                        settings.userAgentString =
                            (Configs.webviewUserAgentPreset.userAgent ?: Configs.WEBVIEW_UA_WINDOWS)
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        // 0 = 自适应（交给页面自己撑满）；其余按百分比缩放。
                        // 注意 setInitialScale 在 WebView 上，不在 WebSettings 上（两套内核都一样）。
                        if (Configs.webviewScale > 0) setInitialScale(Configs.webviewScale)
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportZoom(false)
                        settings.displayZoomControls = false
                        settings.builtInZoomControls = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.mediaPlaybackRequiresUserGesture = false

                        isHorizontalScrollBarEnabled = false
                        isVerticalScrollBarEnabled = false
                        isClickable = false
                        isFocusable = false
                        isFocusableInTouchMode = false

                        addJavascriptInterface(
                            WebViewInterface(
                                onVideoResolutionChanged = onVideoResolutionChanged,
                                onPlaybackFailed = onPlaybackFailed,
                                onVideoReady = { videoReady = true },
                                onPlaybackState = onPlaybackState,
                            ), "Android"
                        )

                        // 图层加速：部分盒子上硬件加速会花屏，给个手动开关
                        setLayerType(
                            when (Configs.webviewLayerAcceleration) {
                                Configs.WebviewLayerAcceleration.HARDWARE -> View.LAYER_TYPE_HARDWARE
                                Configs.WebviewLayerAcceleration.SOFTWARE -> View.LAYER_TYPE_SOFTWARE
                                Configs.WebviewLayerAcceleration.OFF -> View.LAYER_TYPE_NONE
                            },
                            null
                        )
                    }
                },
                // AndroidView 的 update 每次重组都会调用；现在遮罩状态、进度都会触发重组，
                // 不去重就会把页面反复 loadUrl，永远停在「刚加载完、视频还没起播」的空窗。
                update = { view ->
                    if (view.tag != url) {
                        view.tag = url
                        view.loadUrl(url)
                    }
                },
            )
        } else if (coreChecked) {
            AndroidView(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .background(Color.Black),
                factory = {
                    SystemWebView(it).apply {
                        webViewClient = SystemWebviewClient(
                            onPageStarted = {
                                placeholderVisible = true
                                // 页面重新加载（含切台、页面自己跳线）：遮罩重新盖上等新视频
                                videoReady = false
                            },
                            onPageFinished = { placeholderVisible = false },
                        )
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onProgressChanged(view: android.webkit.WebView?, p: Int) {
                                loadProgress = p
                            }
                        }

                        setBackgroundColor(Color.Black.toArgb())
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )

                        settings.javaScriptEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.domStorageEnabled = true
                        settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                        settings.loadsImagesAutomatically = Configs.webviewLoadImage
                        settings.blockNetworkImage = !Configs.webviewLoadImage
                        settings.userAgentString =
                            (Configs.webviewUserAgentPreset.userAgent ?: Configs.WEBVIEW_UA_WINDOWS)
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        // 0 = 自适应（交给页面自己撑满）；其余按百分比缩放。
                        // 注意 setInitialScale 在 WebView 上，不在 WebSettings 上（两套内核都一样）。
                        if (Configs.webviewScale > 0) setInitialScale(Configs.webviewScale)
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportZoom(false)
                        settings.displayZoomControls = false
                        settings.builtInZoomControls = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.mediaPlaybackRequiresUserGesture = false

                        isHorizontalScrollBarEnabled = false
                        isVerticalScrollBarEnabled = false
                        isClickable = false
                        isFocusable = false
                        isFocusableInTouchMode = false

                        addJavascriptInterface(
                            WebViewInterface(
                                onVideoResolutionChanged = onVideoResolutionChanged,
                                onPlaybackFailed = onPlaybackFailed,
                                onVideoReady = { videoReady = true },
                                onPlaybackState = onPlaybackState,
                            ), "Android"
                        )

                        // 图层加速：部分盒子上硬件加速会花屏，给个手动开关
                        setLayerType(
                            when (Configs.webviewLayerAcceleration) {
                                Configs.WebviewLayerAcceleration.HARDWARE -> View.LAYER_TYPE_HARDWARE
                                Configs.WebviewLayerAcceleration.SOFTWARE -> View.LAYER_TYPE_SOFTWARE
                                Configs.WebviewLayerAcceleration.OFF -> View.LAYER_TYPE_NONE
                            },
                            null
                        )
                    }
                },
                // AndroidView 的 update 每次重组都会调用；现在遮罩状态、进度都会触发重组，
                // 不去重就会把页面反复 loadUrl，永远停在「刚加载完、视频还没起播」的空窗。
                update = { view ->
                    if (view.tag != url) {
                        view.tag = url
                        view.loadUrl(url)
                    }
                },
            )
        }

        // 加载风格：
        // - 默认：DOM 加载完就撤占位（用户本来就想看网页骨架）；
        // - 只显示进度 / 只显示黑屏：除了 DOM 加载完，还必须等视频出首帧，
        //   否则中间那段空窗会露出网页内容，再突然跳成视频。
        val coverScreen = !coreChecked || placeholderVisible || !videoReady
        when (Configs.webviewLoadingStyle) {
            Configs.WebviewLoadingStyle.DEFAULT -> {
                Visibility({ !coreChecked || placeholderVisible }) { WebViewPlaceholder() }
            }

            Configs.WebviewLoadingStyle.PERCENT -> {
                Visibility({ coverScreen }) {
                    ChannelSwitchScreen(
                        channelProvider = channelProvider,
                        channelLineIdxProvider = channelLineIdxProvider,
                        progressProvider = { loadProgress },
                    )
                }
            }

            Configs.WebviewLoadingStyle.BLACK -> {
                Visibility({ coverScreen }) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black))
                }
            }
        }
    }
}

private class SystemWebviewClient(
    private val onPageStarted: () -> Unit,
    private val onPageFinished: () -> Unit,
) : android.webkit.WebViewClient() {

    override fun onPageStarted(view: android.webkit.WebView?, url: String?, favicon: Bitmap?) {
        onPageStarted()
        super.onPageStarted(view, url, favicon)
    }

    override fun onPageFinished(view: android.webkit.WebView, url: String) {
        view.evaluateJavascript(WebViewManager.preload) {
            onPageFinished()
        }
    }

    override fun shouldInterceptRequest(
        view: android.webkit.WebView?,
        request: WebResourceRequest?
    ): android.webkit.WebResourceResponse? {
        val url = request?.url.toString()
        if (WebViewManager.requestBlocking.any { it.containsMatchIn(url) }) {
            return android.webkit.WebResourceResponse(
                "text/plain",
                "UTF-8",
                ByteArrayInputStream("".toByteArray(Charsets.UTF_8))
            )
        }

        return null
    }
}

private class SystemWebView(context: Context) : android.webkit.WebView(context) {
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean {
        return false
    }
}

private class X5WebviewClient(
    private val onPageStarted: () -> Unit,
    private val onPageFinished: () -> Unit,
) : com.tencent.smtt.sdk.WebViewClient() {

    override fun onPageStarted(
        view: com.tencent.smtt.sdk.WebView?,
        url: String?,
        favicon: Bitmap?,
    ) {
        onPageStarted()
        super.onPageStarted(view, url, favicon)
    }

    override fun onPageFinished(view: com.tencent.smtt.sdk.WebView, url: String) {
        view.evaluateJavascript(WebViewManager.preload) {
            onPageFinished()
        }
    }

    override fun shouldInterceptRequest(p0: WebView?, url: String): WebResourceResponse? {
        if (WebViewManager.requestBlocking.any { it.containsMatchIn(url) }) {
            return WebResourceResponse(
                "text/plain",
                "UTF-8",
                ByteArrayInputStream("".toByteArray(Charsets.UTF_8))
            )
        }

        return null
    }
}

private class X5WebView(context: Context) : com.tencent.smtt.sdk.WebView(context) {
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean {
        return false
    }
}

private class WebViewInterface(
    private val onVideoResolutionChanged: (width: Int, height: Int) -> Unit = { _, _ -> },
    private val onPlaybackFailed: () -> Unit = {},
    private val onVideoReady: () -> Unit = {},
    private val onPlaybackState: (playing: Boolean, positionMs: Long, durationMs: Long) -> Unit =
        { _, _, _ -> },
) {
    @JavascriptInterface
    fun changeVideoResolution(width: Int, height: Int) {
        onVideoResolutionChanged(width, height)
    }

    /**
     * 页面轮询上报 <video> 的真实播放状态。
     *
     * 没有这条，网页线路在原生侧永远是「未播放、进度 0」：
     * AI Bridge 看不到是否在播，直播看门狗也会直接跳过网页线路。
     */
    @JavascriptInterface
    fun playbackState(playing: Boolean, positionMs: Long, durationMs: Long) {
        onPlaybackState(playing, positionMs, durationMs)
    }

    /**
     * 视频已经有首帧了，进度 / 黑屏遮罩可以撤掉。
     *
     * 只有 DOM 加载完（onPageFinished）不足以判断：网页播放器往往还要再等几秒
     * 才拿到视频流。提前撤遮罩就会先露出网页骨架，再突然跳成视频。
     */
    @JavascriptInterface
    fun videoReady() {
        onVideoReady()
    }

    /**
     * 页面自己都播不出来时上报。
     *
     * WebView 线路不走 ExoPlayer，没有 onError 可挂，页面失败就是一片黑，
     * 用户只能以为 App 坏了。这里让脚本把失败报回来，由播放层自动跳到下一条线路。
     */
    @JavascriptInterface
    fun playbackFailed() {
        onPlaybackFailed()
    }

    /**
     * 页面脚本把关键状态回写到 logcat。
     *
     * 注入脚本在网页里跑，出问题（找不到 video、被 iframe 挡住、样式没打上）时
     * 从原生侧完全看不见，只能黑盒猜。留一个只写日志的通道，排查时直接用。
     */
    @JavascriptInterface
    fun log(message: String) {
        Logger.create("WebViewJS").d(message)
    }
}

object WebViewManager {

    private val log = Logger.create("WebViewManager")

    val requestBlocking = """
            // 央视网
            www.cctv.com/newcctv/containingPages/2019whitetop/index.js
            tv.cctv.com/common/pc_nav/index.js
            time.tv.cctv.com/time.php
            res.wx.qq.com/open/js/jweixin-*.js
            alicdn.com/dingding/open-develop/*/dingtalk.js
            img.cctvpic.com/photoAlbum/templet/common/*/configtoolV1.1.js
            player.cntv.cn/creator/swfobject.js
            img.cctvpic.com/photoAlbum/templet/common/*/cctvnew-jquery.tinyscrollbar.js
            img.cctvpic.com/photoAlbum/templet/js/jquery.qrcode.min.js
            img.cctvpic.com/photoAlbum/templet/common/*/shareindex.js
            img.cctvpic.com/photoAlbum/templet/common/*/dianshibao.js
            player.cntv.cn/creator/hlsp2p.js
            img.cctvpic.com/photoAlbum/templet/common/*/zhibo_shoucang.js
            www.cctv.com/newcctv/containingPages/mapjs/index.js
            www.cctv.com/newcctv/containingPages/bottomjs/index.js
            img.cctvpic.com/photoAlbum/templet/common/*/indexPC.js
            js.player.cntv.cn/creator/html5player_analysis_lib.js
            www.cctv.com/js/cntv_Advertise.js
            img.cctvpic.com/photoAlbum/templet/common/*/stylePC.css
            img.cctvpic.com/photoAlbum/templet/common/*/common.css
            img.cctvpic.com/photoAlbum/templet/common/*/style_gq_20190905.css
            img.cctvpic.com/photoAlbum/templet/common/*/zhibo_shoucang.css
            img.cctvpic.com/photoAlbum/templet/common/*/loginstyle.css
            player.cntv.cn/html5Player/images/cctv_html5player_loading.gif
            img.cctvpic.com/*.gif
            img.cctvpic.com/*.jpg
            img.cctvpic.com/*.png
            player.cntv.cn/html5Player/images/*.png

            // 央视频
            yangshipin.cn/assets/*/ysp_account/yspLogin.css
            yangshipin.cn/static/project/test/player/vr/index.css
            yangshipin.cn/css/app.*.css
            yangshipin.cn/css/chunk-vendors.*.css
            yangshipin.cn/css/chunk-*.css
            yangshipin.cn/CCTVVideo/CCTVVideoAssets/v1/js/vconsole.min.js
            yangshipin.cn/static/project/test/player/vr/VR.js
            yangshipin.cn/static/project/test/player/vr/three.js
            yangshipin.cn/static/project/test/player/vr/index.js
            yangshipin.cn/CCTVVideo/cctvh5-trace/cctvh5-trace.min.js
            yangshipin.cn/*.gif
            yangshipin.cn/*.png
            yangshipin.cn/*.svg

            // 山东
            file.iqilu.com/custom/new/public/css/qlqz_headfooter.css
            file.iqilu.com/custom/v/channel/css/wt_pd_v*.css
            file.iqilu.com/custom/v/zhibo/media.css
            web.sdk.qcloud.com/player/tcplayer/release/*/tcplayer.min.css
            file.iqilu.com/custom/new/public/js/jquery-*.min.js
            file.iqilu.com/custom/v/js/bagapi.js
            file.iqilu.com/custom/v/js/jiemudan.js
            file.iqilu.com/custom/v/channel/js/custom.js
            file.iqilu.com/custom/v/js/common.js
            file.iqilu.com/custom/v/channel/*/images/*.jpg
            iqilu.com/vmsimgs/*.jpg
            iqilu.com/vmsimgs/*.png
            file.iqilu.com/custom/v/channel/images/*.jpg

            // 陕西
            res.cnwest.com/t/site/*/tvLive/css/live_pc.css
            res.cnwest.com/t/site/*/tvLive/css/DPlayer.min.css
            res.cnwest.com/t/site/*/public/css/header-footer.css
            res.cnwest.com/t/site/*/snrtv_live/js/jquery.tinyscrollbar.js
            res.cnwest.com/t/site/*/index/js/snrtv.baidu.tj-mod.js
            hm.baidu.com/hm.js
            cnwest.com/static/js/smc-tj-function.js
            cnwest.com/t/site/*/public/images/*.png

            // 江苏
            live.jstv.com/assets/css/chunk-vendors.*.css
            live.jstv.com/assets/css/app.*.css
            live.jstv.com/assets/css/299.*.css
            live.jstv.com/imgs/*.png
            jstv.com/lizhiapp-screenshot/*.jpg

            // 南京
            www.nbs.cn/css/nbs_zixun*.css
            www.nbs.cn/images/*.jpg

            // 北京
            s1.ssl.qhres2.com/*.css
            s1.ssl.qhres2.com/*/layui/layui.all.js
            s2.ssl.qhres2.com/*/swiper4/js/swiper.min.js
            s3.ssl.qhres2.com/*/feb/monitor.js
            s4.ssl.qhres2.com/static/*/v5/modules/footer.js
            s1.ssl.qhres2.com/static/*/v5/modules/totop.js
            s5.ssl.qhres2.com/*/sharejs/js/jquery.share.min.js
            s2.ssl.qhres2.com/static/*/v5/modules/header.js
            s3.ssl.qhres2.com/static/*/v5/common_bundle.js
            zz.bdstatic.com/linksubmit/push.js
            cdn.btime.com/*.jpg
            cdn.btime.com/*.png
            www.brtn.cn/static/img/v5/*.png
            ssl.qhimg.com/d/inn/*/*.png
            qhimg.com/*.png

            // 安徽
            h5.ahtv.cn/themes/default/css/base.css
            h5.ahtv.cn/themes/default/css/common.css
            h5.ahtv.cn/themes/default/css/list-livecon.css
            h5.ahtv.cn/themes/default/css/aliplayer-min.css
            h5.ahtv.cn/themes/default/js/responsive.js
            res.wx.qq.com/open/js/jweixin-*.js
            h5.ahtv.cn/themes/default/js/h5_go.js
            h5.ahtv.cn/themes/default/js/cyberplayer.js
            h5.ahtv.cn/themes/default/js/elderly-h5.min.js
            image.ahtv.cn/*.jpg
            h5.ahtv.cn/themes/default/images/*.png

            // 广西
            www.gxtv.cn/static/web/css/publicCss/2018GXNTV.common.css
            tv.gxtv.cn/static/web/css/newLive/2018Live.main.css
            tv.gxtv.cn/static/Hplus/js/plugins/layer/skin/layer.css
            tv.gxtv.cn/static/Hplus/js/plugins/layer/layer.min.js
            www.gxtv.cn/static/cmcMediaPlayer/cmcMediaPlayer.js
            www.gxtv.cn/static/mediaPlayerCommon.js
            www.gxtv.cn/static/ieVersion.js
            tv.gxtv.cn/static/web/js/gxtv.nicescroll.js
            www.gxtv.cn/static/gxtv-dsj.js
            www.gxtv.cn/static/web/js/publicJs/gxtv.header.js
            www.gxtv.cn/static/web/js/publicJs/gxtv.select.js
            www.gxtv.cn/static/web/js/publicJs/gxtv.footer.js
            tv.gxtv.cn/static/js/rainbow/ParsedQueryString.js
            tv.gxtv.cn/static/js/rainbow/swfobject.js
            tv.gxtv.cn/static/web/images/*.jpg
            tv.gxtv.cn/static/web/images/*.png

            // 湖南
            css.mgtv.com/imgotv-channel/*/live-cast.css
            hitv.com/libs/??vplayer/*/vplayer.css
            css.mgtv.com/imgotv-channel/*/page/live/live-cast.css
            css.mgtv.com/imgotv-channel/*/page/live/live-index.css
            css.mgtv.com/imgotv-member/page/member/member-dialog.css
            css.mgtv.com/imgotv-member/page/vip/vip-dialog.css
            css.mgtv.com/imgotv-member/page/member/member-dialog.css
            honey.mgtv.com/honey-*/lib/iwt*.js
            hitv.com/libs/??es6-shim/*/es6-shim.min.js,es-promise/*/promise.polyfill.min.js,es6-weakmap/*/index.js
            hitv.com/libs/??jquery/*/jquery.min.js,mvp-player/*/mvp.player.min.js
            mgtv.com/act/pcweb_cashier_umd/pcweb-cashier.umd.js
            mgtv.com/sdk/pclive-sdk/latest/ad-sdk.js
            mgtv.com/honey-*/mod/feedback.js
            mgtv.com/imgotv-channel/*/plugin/jquery.scrollpanel.js
            mgtv.com/honey-*/mod/gototop.js
            mgtv.com/honey-*/plugin/stk.js
            js.mgtv.com/imgotv-channel/*/widget/vipdialog.js
            js.mgtv.com/imgotv-channel/*/widget/mvp-player-income.js
            js.mgtv.com/imgotv-channel/6*/widget/mvp-player.js
            mgtv.com/honey-*/plugin/monitor.js
            mgtv.com/honey-*/lib/mba.min.js
            mgtv.com/act/pcweb_cashier_umd/pcweb-cashier.umd.js
            img.mgtv.com/imgotv-channel/*.jpg
            img.mgtv.com/imgotv-channel/*.png
            img.mgtv.com/imgotv-channel/*.svg
            hitv.com/*.png

            // 上海
            live.kankanews.com/css/reset.css
            live.kankanews.com/css/global.css
            live.kankanews.com/css/noSupport.css
            skin.kankanews.com/sensors/sensorsdata.min.js
            skin.kankanews.com/v6/js/libs/jquery-*.min.js
            live.kankanews.com/js/toMpage.js
            live.kankanews.com/js/adSDK.js
            live.kankanews.com/js/noSupport.js
            skin.kankanews.com/*.gif
            skin.kankanews.com/*.png
            statickksmg.com/cont/*.png

            // 浙江
            www.cztv.com/static/api/css/share_style*.css
            www.cztv.com/assets/index-*.css
            www.cztv.com/assets/bottomView-*.css
            www.cztv.com/assets/login-Bit-*.css
            www.cztv.com/assets/index-CMM-*.css
            www.cztv.com/assets/directSeedingTV-*.css
            www.cztv.com/static/api/js/share.js
            apps.bdimg.com/libs/jquery/*/jquery.min.js
            www.cztv.com/static/TCaptcha.js
            cztvcloud.com/*/js/jquery-*.js
            data.volccdn.com/obj/data-static/log-sdk/collect/*/collect-rangers-v*.js
            wap.cztv.com/articles/src/js/count.js
            www.cztv.com/assets/SourceHanSansCN-Bold-*.ttf
            www.cztv.com/assets/SourceHanSansCN-Normal-*.ttf
            www.cztv.com/assets/*.png
            oss.cztv.com/ucc/*.png
        """.trimIndent().lines()
        .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("//") }
        .mapNotNull { rule ->
            runCatching {
                rule.trim()
                    .replace(".", "\\.")
                    .replace("*", ".*")
                    .toRegex()
            }.getOrNull()
        }

    /**
     * 把用户选的清晰度拼进网页源 URL。
     *
     * 央视（tv.cctv.com）的播放器会读 resolution 参数写进 `localStorage.cctv_live_resolution`，
     * 央视频（yangshipin.cn）会拿它去点清晰度菜单里的对应文字。只对这两类站点生效，
     * 其它台原样返回，避免给不认识的站点塞无用参数。
     */
    fun withResolution(url: String): String {
        val target = Configs.webviewResolution
        if (target == Configs.WebviewResolution.AUTO) return url

        val supported = url.contains("tv.cctv.com/live/") || url.contains("yangshipin.cn")
        if (!supported) return url
        if (url.contains("resolution=")) return url

        val separator = if (url.contains("?")) "&" else "?"
        val value = java.net.URLEncoder.encode(target.scriptValue, "UTF-8")
        return "$url$separator" + "resolution=$value"
    }

    private val preloadTemplate = """
function delay(ms) {
  return new Promise(resolve => setTimeout(resolve, ms))
}

// 把页面里的关键状态回写到 logcat（原生侧看不到网页内部，只能靠这个排查）
function mytvLog(message) {
  try {
    if (window.Android && window.Android.log) window.Android.log(String(message))
  } catch (e) {
  }
}

var WebviewVideoPlayerImpl = {
  _videoVolume: 1.0,
  _videoPaused: false,
  _videoWidth: 0,
  _videoHeight: 0,
  _videoStatusTimer: null,
  _failedReported: false,

  // 页面自己都放不出来时回调原生层，让它自动跳到下一条线路。
  // 同一次加载只报一次，避免每秒重试时把事件刷爆。
  _reportFailed() {
    if (this._failedReported) return
    this._failedReported = true
    // 注意：这里不能用可选链 `?.` —— 本机内核是 Chromium 75（V8 7.5），
    // 可选链 / 空值合并是 Chrome 80 才有的语法，写在这里会让整段脚本语法报错、
    // 一行都不执行（注入后全屏、清晰度、失败上报全部静默失效）。
    if (window.Android && window.Android.playbackFailed) window.Android.playbackFailed()
  },

  _resetCss() {
    const stylesheets = document.querySelectorAll('link[rel="stylesheet"], style')
    stylesheets.forEach(sheet => sheet.remove())

    const elements = document.querySelectorAll('*')
    elements.forEach(element => {
      element.removeAttribute('style')
    })
  },

  _getVideoEl() {
    return document.querySelector('video')
  },

  async _waitVideoReady() {
    let waited = 0
    while (waited < 15000) {
      const videoEl = this._getVideoEl()
      if (videoEl) return videoEl
      await delay(100)
      waited += 100
    }
    // 15 秒还拿不到 video：要么播放器在 iframe 里（顶层 document 查不到），
    // 要么页面根本没起播。把这个状态回写，免得黑盒猜。
    mytvLog('waitVideo timeout; iframes=' + document.querySelectorAll('iframe').length)
    return null
  },

  _fullscreenVideo() {
    const videoEl = this._getVideoEl()
    if (!videoEl) return

    // 逐层把「不含 video 的兄弟节点」藏掉：底部节目信息条、推荐位、网页自带播放器控件
    // 都在这里。只按 body 直接子节点藏是不够的 —— 很多站点把整页包在一个 #app 里，
    // 那样一个都不会被隐藏，节目信息就一直挂在画面上。
    let node = videoEl
    while (node && node !== document.body) {
      const parent = node.parentElement
      if (!parent) break

      for (const sibling of Array.from(parent.children)) {
        if (sibling === node) continue
        sibling.style.setProperty('display', 'none', 'important')
      }

      // 祖先容器有 transform / filter / overflow 时，position:fixed 会相对它定位，
      // 表现为「画面位置错了、只占一角」，这里一并抹平。
      parent.style.setProperty('transform', 'none', 'important')
      parent.style.setProperty('filter', 'none', 'important')
      parent.style.setProperty('contain', 'none', 'important')
      parent.style.setProperty('overflow', 'visible', 'important')
      parent.style.setProperty('padding', '0', 'important')
      parent.style.setProperty('margin', '0', 'important')
      parent.style.setProperty('width', '100vw', 'important')
      parent.style.setProperty('height', '100vh', 'important')

      node = parent
    }

    // 老内核（Chromium 75）上 `videoEl.style = '字符串'` 不生效（CSSStyleDeclaration 不接受
    // 整体赋值），必须逐条 setProperty，否则全屏样式根本没打上。
    videoEl.style.setProperty('position', 'fixed', 'important')
    videoEl.style.setProperty('left', '0', 'important')
    videoEl.style.setProperty('top', '0', 'important')
    videoEl.style.setProperty('width', '100vw', 'important')
    videoEl.style.setProperty('height', '100vh', 'important')
    videoEl.style.setProperty('z-index', '2147483647', 'important')
    videoEl.style.setProperty('background', '#000', 'important')
    videoEl.style.setProperty('object-fit', 'contain', 'important')
    videoEl.setAttribute('data-mytv-fullscreen', '1')
  },

  _isVideoFullscreen() {
    const videoEl = this._getVideoEl()
    // 用标记位判断：读 style 在老内核上序列化不一致（比如 'fixed' 带空格），
    // 会误判成「没全屏」→ 每秒重跑初始化 → 反复隐藏/还原元素，画面一直抖。
    return !!videoEl && videoEl.getAttribute('data-mytv-fullscreen') === '1'
  },

  async _initialize() {
    mytvLog('init start host=' + location.host + ' url=' + location.href)

    const beforeInit = WebviewVideoPlayerImpl_hostBeforeInitialize[location.host]
    if (beforeInit) await beforeInit()
    if (!(await this._waitVideoReady())) return

    const hostInit = WebviewVideoPlayerImpl_hostInitialize[location.host]
    const error = hostInit ? await hostInit() : undefined
    mytvLog('init hostInitialize error=' + error)
    if (error) {
      this._reportFailed()
      return
    }

    if (!(await this._waitVideoReady())) return
    // 正常播放时不再 _resetCss()。那一步会把页面所有 stylesheet 和内联样式删光，
    // 播放器布局直接散架（实测表现就是「画面位置错误」）；全屏交给 _fullscreenVideo
    // 用逐层隐藏 + fixed 定位解决，不需要破坏页面。
    this._fullscreenVideo()
    const fsVideoEl = this._getVideoEl()
    mytvLog(
      'init fullscreen attr=' + (fsVideoEl ? fsVideoEl.getAttribute('data-mytv-fullscreen') : 'null') +
      ' size=' + window.innerWidth + 'x' + window.innerHeight
    )

    const videoEl = this._getVideoEl()

    clearInterval(this._videoStatusTimer)
    this._videoStatusTimer = setInterval(() => {
      const videoEl = this._getVideoEl()
      if (!videoEl) return

      videoEl.volume = this._videoVolume

      if (!this._videoPaused && videoEl.paused) {
        videoEl.play()
      }

      const videoWidth = videoEl.videoWidth
      const videoHeight = videoEl.videoHeight

      if (videoWidth != 0 && videoHeight != 0 && (videoWidth !== this._videoWidth || videoHeight !== this._videoHeight)) {
        this._videoWidth = videoWidth
        this._videoHeight = videoHeight
        if (window.Android && window.Android.changeVideoResolution) {
          window.Android.changeVideoResolution(videoWidth, videoHeight)
        }
      }
    }, 500)
  },

  async initialize() {
    while (true) {
      if (!this._isVideoFullscreen()) {
        await this._initialize()
      } else {
        // 已经全屏也要周期性再压一次：网页会自己重新渲染出底部节目信息条、
        // 播放器控件这些节点，压一次之后又被它自己加回来，画面就不干净了。
        // 这些操作都是幂等的，每秒一遍开销可以忽略。
        this._fullscreenVideo()
      }
      await delay(1000)
    }
  },
}

var WebviewVideoPlayerImpl_hostInitialize = {
  'tv.cctv.com': async () => {
    const errorMsgEl = document.getElementById('error_msg_player')
    if (errorMsgEl) {
      WebviewVideoPlayerImpl._resetCss()
      errorMsgEl.style = 'position: fixed; left: -1px; top: -1px; height: calc(2px + 100vh); width: calc(2px + 100vw); z-index: 99999; background: black; color: white; font-size: 3vw; text-align: center; display: flex; justify-content: center; align-items: center;'
      return true
    }
  },

  'yangshipin.cn': async () => {
    const urlParams = new URLSearchParams(window.location.search)
    const resolution = urlParams.get('resolution')

    while (true) {
      const errorMsgEl = document.querySelector('.bright-text')
      const liList = document.querySelector('.bei-list-inner')
      if (errorMsgEl || liList) break

      await delay(100)
    }

    let liList = document.querySelectorAll('.bei-list-inner span')
    for (const li of liList) {
      if (li.innerText.includes(resolution)) {
        li.click()
        break
      }
    }

    while (true) {
      const ysVideoEl = document.querySelector('video')
      if (ysVideoEl && ysVideoEl.videoWidth) break

      const errorMsgEl = document.querySelector('.bright-text')
      if (errorMsgEl) {
        WebviewVideoPlayerImpl._resetCss()
        errorMsgEl.style = 'position: fixed; left: -1px; top: -1px; height: calc(2px + 100vh); width: calc(2px + 100vw); z-index: 99999; background: black; color: white; font-size: 3vw; text-align: center; display: flex; justify-content: center; align-items: center;'

        break
      }

      await delay(100)
    }
  },

  'live.snrtv.com': async () => {
    const urlParams = new URLSearchParams(window.location.search)
    const channel = urlParams.get('channel')

    let liList = document.querySelectorAll('.btnStream > li')
    for (const li of liList) {
      if (li.innerText.includes(channel)) {
        li.click()
        break
      }
    }
  },

  'live.jstv.com': async () => {
    const urlParams = new URLSearchParams(window.location.search)
    const channel = urlParams.get('channel')

    const programMain = document.querySelector('#programMain')
    let liList = (programMain && programMain.querySelectorAll('.swiper-slide')) || []
    for (const li of liList) {
      if (li.innerText.includes(channel)) {
        const imgBox = li.querySelector('.imgBox')
        if (imgBox) imgBox.click()
        break
      }
    }
  },

  'www.nbs.cn': async () => {
    const urlParams = new URLSearchParams(window.location.search)
    const channel = urlParams.get('channel')

    let liList = document.querySelectorAll('.tv_list > .tv_c')
    for (const li of liList) {
      if (li.innerText.includes(channel)) {
        li.click()
        break
      }
    }
  },

  'www.brtn.cn': async () => {
    const urlParams = new URLSearchParams(window.location.search)
    const channel = urlParams.get('channel')

    let liList = document.querySelectorAll('.right_list li')
    for (const li of liList) {
      if (li.innerText.includes(channel)) {
        li.click()
        break
      }
    }
  },

  "web.guangdianyun.tv": async () => {
    while (true) {
      const gdVideoEl = WebviewVideoPlayerImpl._getVideoEl()
      if (gdVideoEl && gdVideoEl.videoWidth) break
      await delay(100)
    }
  },
}

var WebviewVideoPlayerImpl_hostBeforeInitialize = {
  'tv.cctv.com': async () => {
    const urlParams = new URLSearchParams(window.location.search)
    const resolution = urlParams.get('resolution')

    const resolutionValues = {
      "超清": 720,
      "高清": 540,
      "标清": 480,
      "流畅": 360,
    }
    localStorage.setItem('cctv_live_resolution', resolutionValues[resolution] || 'auto')
  },
}

// 进度 / 黑屏遮罩必须盖到视频真出画面才撤：DOM 加载完（onPageFinished）时，
// 网页播放器往往还在起播，提前撤掉就会先闪一段网页内容、再突然跳成视频。
// 这里单独轮询，不挂在 _initialize 后面 —— hostInitialize 可能还要等点清晰度，那段更久。
var mytvVideoReadySent = false
function mytvFindVideo() {
  var v = document.querySelector('video')
  if (v) return v
  // 有些站点把播放器放在同域 iframe 里，顶层 document 找不到
  var frames = document.querySelectorAll('iframe')
  for (var i = 0; i < frames.length; i++) {
    try {
      var doc = frames[i].contentDocument
      if (doc) {
        var fv = doc.querySelector('video')
        if (fv) return fv
      }
    } catch (e) {
      // 跨域 iframe 读不到，忽略
    }
  }
  return null
}
var mytvVideoReadyTimer = setInterval(function () {
  if (mytvVideoReadySent) {
    clearInterval(mytvVideoReadyTimer)
    return
  }
  var v = mytvFindVideo()
  if (!v) return
  var w = v.videoWidth || 0
  var h = v.videoHeight || 0
  // HAVE_CURRENT_DATA(2) + 真实尺寸 ≈ 已经能出画面；只等尺寸会漏掉某些站点
  if (v.readyState >= 2 && w > 0 && h > 0) {
    mytvVideoReadySent = true
    clearInterval(mytvVideoReadyTimer)
    if (window.Android && window.Android.videoReady) window.Android.videoReady()
    mytvLog('videoReady sent ' + w + 'x' + h + ' state=' + v.readyState)
    // 出画面后持续把 <video> 的真实状态回报原生侧：
    // AI Bridge 的 playing/position、直播看门狗都依赖它。
    setInterval(function () {
      try {
        var pv = mytvFindVideo()
        if (!pv) return
        var dur = isFinite(pv.duration) ? Math.round(pv.duration * 1000) : 0
        var pos = Math.round((pv.currentTime || 0) * 1000)
        var playingNow = !pv.paused && !pv.ended && (pv.readyState >= 2)
        if (window.Android && window.Android.playbackState) {
          window.Android.playbackState(playingNow, pos, dur)
        }
      } catch (e) {}
    }, 1000)
  }
}, 200)

WebviewVideoPlayerImpl.initialize()

// 兜底：页面脚本可能一声不响地停在那儿（老 WebView 上很常见），
// 25 秒还没拿到视频分辨率就当这条网页线路播不了。
setTimeout(() => {
  const timeoutVideoEl = WebviewVideoPlayerImpl._getVideoEl()
  if (!timeoutVideoEl || !timeoutVideoEl.videoWidth) {
    WebviewVideoPlayerImpl._reportFailed()
  }
}, 25000)
        """.trimIndent()

    /**
     * 页面脚本 + 兜底超时。
     *
     * 超时时长跟着「WebView 加载超时」配置走，不再写死 25 秒：
     * 慢源可以放宽，快源能收紧，免得黑屏干等。
     */
    val preload: String
        get() = preloadTemplate.replace(
            "}, 25000)",
            "}, ${Configs.webviewLoadTimeoutSec * 1000})"
        )

}