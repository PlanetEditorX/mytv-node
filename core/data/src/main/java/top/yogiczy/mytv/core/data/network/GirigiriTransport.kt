package top.yogiczy.mytv.core.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.conscrypt.Conscrypt
import top.yogiczy.mytv.core.data.utils.Loggable
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * girigiri 直连传输层。
 *
 * 11 号机对 `m3u8.girigirilove.com` 的握手被 reset，而 190 侧同网段 curl 正常，
 * 说明不是 DNS 或证书问题，而是该站 CDN 对 Android 9 自带 TLS 指纹不友好。
 * 这里用 Conscrypt 重新起一套 TLS 栈（与 BangumiEch 同源做法），并固定 CDN IP，
 * 不启用 ECH：girigiri 没有 HTTPS(65) 记录，ECH 配置无从下发。
 */
object GirigiriTransport : Loggable("GirigiriTransport") {

    private const val HOST_SUFFIX = "girigirilove.com"

    private val ADDRESSES = listOf(
        "91.149.239.136",
        "23.170.40.170",
        "108.181.7.69",
        "173.224.219.166",
    )

    private val platformTrust: X509TrustManager by lazy {
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }
            .trustManagers
            .filterIsInstance<X509TrustManager>()
            .first()
    }

    private val clientLazy: Result<OkHttpClient> by lazy {
        runCatching {
            check(Conscrypt.isAvailable()) { "Conscrypt 原生库不可用" }
            val factory = SSLContext.getInstance("TLS", Conscrypt.newProvider())
                .apply { init(null, arrayOf<X509TrustManager>(platformTrust), null) }
                .socketFactory
            OkHttpClient.Builder()
                .dns(GirigiriDns())
                .sslSocketFactory(factory, platformTrust)
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build()
        }.onFailure { log.e("girigiri Conscrypt 客户端初始化失败", it) }
    }

    private fun client(): OkHttpClient =
        clientLazy.getOrElse { throw IOException("girigiri 传输不可用：${it.message}", it) }

    suspend fun requestText(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        // 设备侧直连必被 reset（已验证系统 TLS 与 Conscrypt 都一样），
        // 先走只读反代可以稳定在 1-2 秒内返回，避免被播放器的 20 秒总超时取消。
        runCatching { proxyText(url) }
            .onFailure { log.w("girigiri 代理失败，改直连：${it.message}") }
            .getOrElse { directText(url, headers) }
    }

    private fun directText(
        url: String,
        headers: Map<String, String>,
    ): String {
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) -> builder.header(key, value) }
        client().newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}：${text.take(160)}")
            }
            return text
        }
    }

    /**
     * 设备侧对 girigiri 的 SNI 握手被 reset，且该站没有 ECH 记录，无法像 Bangumi
     * 那样走加密 SNI。这里退一步用只读公共反代取 JSON，仍然只承载搜索/详情文本。
     */
    private fun proxyText(url: String): String {
        val candidates = listOf(
            "https://r.jina.ai/http://${url.removePrefix("https://").removePrefix("http://")}",
            "https://api.allorigins.win/raw?url=${java.net.URLEncoder.encode(url, "UTF-8")}",
        )
        var lastError: Throwable? = null
        for (proxyUrl in candidates) {
            val result = runCatching {
                val request = Request.Builder().url(proxyUrl).get().build()
                client().newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("代理 HTTP ${response.code}：${raw.take(120)}")
                    }
                    // r.jina.ai 会加一段「Title/URL Source/Markdown Content」头，取正文里的 JSON。
                    val body = raw.substringAfter("Markdown Content:", raw)
                    val start = body.indexOfFirst { it == '{' || it == '[' }
                    if (start < 0) throw IOException("代理返回非 JSON：${raw.take(120)}")
                    body.substring(start).trim()
                }
            }
            result.onSuccess { return it }
            lastError = result.exceptionOrNull()
        }
        throw IOException("所有 girigiri 代理均失败：${lastError?.message}")
    }

    private class GirigiriDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (!hostname.endsWith(HOST_SUFFIX, ignoreCase = true)) {
                return Dns.SYSTEM.lookup(hostname)
            }
            val addresses = ADDRESSES.mapNotNull {
                runCatching { InetAddress.getByName(it) }.getOrNull()
            }
            return addresses.ifEmpty { Dns.SYSTEM.lookup(hostname) }
        }
    }
}
