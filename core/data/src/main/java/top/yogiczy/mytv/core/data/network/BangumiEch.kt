package top.yogiczy.mytv.core.data.network

import android.net.http.X509TrustManagerExtensions
import android.util.Base64
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.conscrypt.Conscrypt
import org.conscrypt.DomainEncryptionMode
import org.conscrypt.NetworkSecurityPolicy
import org.conscrypt.metrics.CertificateTransparencyVerificationReason
import top.yogiczy.mytv.core.data.utils.Loggable
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.UnknownHostException
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Bangumi 加密直连（ECH）：绕过对 `*.bgm.tv` 的 DNS 污染与明文 SNI 阻断。
 *
 * 做法与 izuko-tv 的 `ConscryptEchTransport` 一致：
 *  - 不走系统 DNS：`api.bgm.tv` / `lain.bgm.tv` 一律解析成 Cloudflare 边缘地址（下方 [ADDRESSES]）；
 *  - 系统自带 TLS 不支持 ECH，改用随包 Conscrypt 握手，外层 SNI 只露出 `cloudflare-ech.com`，
 *    真实域名放在加密的 ECH 内层；Cloudflare 解密后按真实 Host 转发到 Bangumi；
 *  - 信任管理器暴露 `getNetworkSecurityPolicy() = REQUIRED`，强制发 ECH，配置过期导致握手被拒时
 *    自动经 DoH（AliDNS / 360 / Cloudflare / Google）重新拉取 Cloudflare 公共 ECH 配置并重试一次；
 *  - 证书仍按真实域名用系统 CA 校验，不降低安全性。
 *
 * 本对象只服务 `*.bgm.tv`（接口与封面图）；调用方失败时可回退普通直连，不影响其他域名。
 */
object BangumiEch : Loggable("BangumiEch") {

    /** 随包兜底 ECH 配置（Cloudflare 数小时轮换一次，首次使用会经 DoH 换新）。 */
    private const val BUNDLED_CONFIG =
        "AEX+DQBBMQAgACA/y247e5JDoD0Lch7mj0p0Uie7Z8Z/LCbpIDyspl9aNAAEAAEAAQASY2xvdWRmbGFyZS1lY2guY29tAAA="

    /** Cloudflare 边缘地址，按顺序解析（任一地址都能按握手里的真实域名把请求交给 Bangumi）。 */
    private val ADDRESSES = listOf("172.67.134.140", "104.21.6.61", "172.67.73.67", "104.26.8.23")

    /** 拉 Cloudflare 公共 ECH 配置（`crypto.cloudflare.com` 的 HTTPS type=65 记录）的 DoH，按顺序问。 */
    private val DOH_ENDPOINTS = listOf(
        "https://dns.alidns.com/resolve?name=crypto.cloudflare.com&type=65",
        "https://doh.360.cn/resolve?name=crypto.cloudflare.com&type=65",
        "https://cloudflare-dns.com/dns-query?name=crypto.cloudflare.com&type=HTTPS",
        "https://dns.google/resolve?name=crypto.cloudflare.com&type=65",
    )

    /** DoH JSON 里的 `ech="..."` / `ech=\"...\"`。 */
    private val ECH_PARAM = Regex("""ech=(?:\\")?([A-Za-z0-9+/]+=*)""")

    private const val CONFIG_FETCH_GAP_MS = 30_000L

    private val lock = Any()

    @Volatile
    private var currentConfig: ByteArray = Base64.decode(BUNDLED_CONFIG, Base64.DEFAULT)

    @Volatile
    private var lastFetchAt: Long = 0L

    /** 拉 DoH 用普通客户端（DoH 域名在国内可达，不走 ECH）。 */
    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxySelector(AppProxy.selector)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val echClientLazy: Result<OkHttpClient> by lazy {
        runCatching {
            check(Conscrypt.isAvailable()) { "Conscrypt 原生库不可用" }
            val platformTrust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(null as KeyStore?) }
                .trustManagers
                .filterIsInstance<X509TrustManager>()
                .first()
            val conscryptFactory = SSLContext.getInstance("TLS", Conscrypt.newProvider())
                .apply { init(null, arrayOf<EchRequiredTrustManager>(EchRequiredTrustManager(platformTrust)), null) }
                .socketFactory
            OkHttpClient.Builder()
                .proxySelector(AppProxy.selector)
                .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
                .dns(EchDns())
                .sslSocketFactory(EchSocketFactory(conscryptFactory), platformTrust)
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build()
        }.onFailure { log.e("ECH 客户端初始化失败", it) }
    }

    private fun echClient(): OkHttpClient =
        echClientLazy.getOrElse { throw IOException("ECH 不可用：${it.message}", it) }

    /** 阻塞执行一次走 ECH 的请求；若 ECH 握手被拒（配置过期）会刷新配置后重试一次。仅用于 `*.bgm.tv`。 */
    fun executeBlocking(request: Request): Response {
        ensureConfig()
        val failedConfig = currentConfig
        return try {
            echClient().newCall(request).execute()
        } catch (e: IOException) {
            if (shouldRetryWithFreshConfig(e) && fetchConfig(rejected = failedConfig)) {
                val fresh = currentConfig
                if (!fresh.contentEquals(failedConfig)) {
                    log.i("ECH 握手失败，已换新配置重试：${request.url}")
                    echClient().newCall(request).execute()
                } else {
                    throw e
                }
            } else {
                throw e
            }
        }
    }

    /**
     * 封面图（Coil 拦截器）用：成功返回响应，失败返回 null 让调用方回退普通直连。
     * 仅当响应非 2xx 时也视为失败并关闭响应。
     */
    fun executeForImage(request: Request): Response? = runCatching {
        val response = executeBlocking(request)
        if (response.isSuccessful) {
            response
        } else {
            response.close()
            null
        }
    }.onFailure {
        log.d("ECH 图片请求失败 ${request.url}：${it.message}")
    }.getOrNull()

    /** 供 BangumiRepository 等使用的挂起式文本请求（内部切到 IO 线程阻塞执行）。 */
    suspend fun requestText(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        when (method.uppercase()) {
            "POST" -> builder.post((body ?: "").toRequestBody("application/json".toMediaType()))
            "HEAD" -> builder.head()
            else -> builder.get()
        }
        val request = builder.build()
        executeBlocking(request).use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}：${text.take(160)}")
            }
            selfCheckOnce()
            text
        }
    }

    private fun shouldRetryWithFreshConfig(e: IOException): Boolean {
        val chain = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
        if (chain.any { it is SSLException }) return true
        return chain.any {
            val message = it.message.orEmpty()
            message.contains("handshake", ignoreCase = true) ||
                message.contains("SSL", ignoreCase = true) ||
                message.contains("ECH", ignoreCase = true)
        }
    }

    /** 首次使用前同步拉一次新配置（国内 DoH 通常几百毫秒；失败则先用内置配置）。 */
    private fun ensureConfig() {
        if (System.currentTimeMillis() - lastFetchAt < CONFIG_FETCH_GAP_MS) return
        synchronized(lock) {
            if (System.currentTimeMillis() - lastFetchAt < CONFIG_FETCH_GAP_MS) return
            lastFetchAt = System.currentTimeMillis()
            fetchConfig(rejected = null)
        }
    }

    /**
     * 问各 DoH 要一份 ECH 配置。返回 `true` 表示拿到了与原来不同的配置。
     * [rejected] 是刚才握手被拒的那份：某家 DoH 还答这一份就跳过它，换下一家。
     */
    private fun fetchConfig(rejected: ByteArray?): Boolean {
        synchronized(lock) {
            for (endpoint in DOH_ENDPOINTS) {
                val text = runCatching {
                    dohClient.newCall(
                        Request.Builder()
                            .url(endpoint)
                            .header("Accept", "application/dns-json")
                            .build()
                    ).execute().use { response ->
                        if (response.isSuccessful) response.body?.string() else null
                    }
                }.onFailure {
                    log.d("ECH DoH 请求失败 $endpoint：${it.message}")
                }.getOrNull() ?: continue

                val config = parseDohAnswer(text) ?: continue
                if (rejected != null && config.contentEquals(rejected)) {
                    log.i("ECH DoH $endpoint 返回刚被拒的配置，换下一家")
                    continue
                }
                val changed = !config.contentEquals(currentConfig)
                currentConfig = config
                log.i("ECH 配置更新：$endpoint changed=$changed")
                return changed
            }
            log.w("ECH 配置刷新失败：所有 DoH 都不可用，继续用当前配置")
            return false
        }
    }

    private val selfChecked = AtomicBoolean(false)

    /** 首次成功请求后自检一次并写日志：`sni=encrypted` 才说明 ECH 真正生效（而不是退回明文 SNI）。 */
    private fun selfCheckOnce() {
        if (!selfChecked.compareAndSet(false, true)) return
        Thread({
            val result = runCatching {
                val request = Request.Builder().url("https://api.bgm.tv/cdn-cgi/trace").build()
                echClient().newCall(request).execute().use { response ->
                    response.body?.string().orEmpty().lines()
                        .filter { line -> SELF_CHECK_FIELDS.any { line.startsWith("$it=") } }
                        .joinToString(" ")
                }
            }
            log.i("ECH 自检：${result.getOrElse { "失败 ${it.message}" }}")
        }, "ech-self-check").apply { isDaemon = true }.start()
    }

    private val SELF_CHECK_FIELDS = listOf("h", "tls", "http", "sni")

    /** 一律解析成清单里的 Cloudflare 地址，不查系统 DNS（防止对 bgm.tv 的 DNS 污染）。 */
    private class EchDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = ADDRESSES.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
            if (addresses.isEmpty()) throw UnknownHostException("No ECH address for $hostname")
            return addresses
        }
    }

    /** 每个连接都注入当前的 ECH 配置；OkHttp 只用「包住已连上的套接字」这个入口建 TLS 连接。 */
    private class EchSocketFactory(private val delegate: SSLSocketFactory) : SSLSocketFactory() {
        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
            (delegate.createSocket(s, host, port, autoClose) as SSLSocket)
                .also { Conscrypt.setEchConfigList(it, currentConfig) }

        override fun createSocket(): Socket = delegate.createSocket()
        override fun createSocket(host: String, port: Int): Socket = delegate.createSocket(host, port)
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            delegate.createSocket(host, port, localHost, localPort)
        override fun createSocket(host: InetAddress, port: Int): Socket = delegate.createSocket(host, port)
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            delegate.createSocket(address, port, localAddress, localPort)

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites
    }

    /** 仅用于测试/诊断：ECH 客户端是否初始化成功。 */
    val available: Boolean
        get() = echClientLazy.isSuccess

    /** 从 DoH JSON 里取出 ECH 配置（base64 解码后的 ECHConfigList）；失败返回 null。 */
    fun parseDohAnswer(body: String): ByteArray? {
        val encoded = ECH_PARAM.find(body)?.groupValues?.get(1) ?: return null
        return runCatching { Base64.decode(encoded, Base64.DEFAULT) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
    }
}

/**
 * 让 Conscrypt 对连接**要求** ECH：
 * Conscrypt 通过反射找信任管理器上的 `getNetworkSecurityPolicy()`，默认查找不到就按「不用 ECH」处理；
 * 返回 `DomainEncryptionMode.REQUIRED` 才会真正发送 ECH 配置，配置被拒时握手失败而不是退回明文 SNI。
 *
 * 只实现 [X509TrustManager] 而不继承 `X509ExtendedTrustManager`（否则 Conscrypt 包一层后方法就丢），
 * 由 Conscrypt 按签名反射调用三参数 `checkServerTrusted`，用系统 [X509TrustManagerExtensions] 按真实域名校验证书。
 */
class EchRequiredTrustManager(private val delegate: X509TrustManager) : X509TrustManager {
    private val extensions = X509TrustManagerExtensions(delegate)

    /** 由 Conscrypt 反射调用；R8 规则里需保留本类全部成员。 */
    fun getNetworkSecurityPolicy(): NetworkSecurityPolicy = RequireEchPolicy

    /** 由 Conscrypt 按签名反射调用（真实域名校验）。 */
    fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, host: String) {
        extensions.checkServerTrusted(chain, authType, host)
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
        delegate.checkClientTrusted(chain, authType)

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
        delegate.checkServerTrusted(chain, authType)

    override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers

    private object RequireEchPolicy : NetworkSecurityPolicy {
        override fun isCertificateTransparencyVerificationRequired(hostname: String): Boolean = false
        override fun getCertificateTransparencyVerificationReason(hostname: String): CertificateTransparencyVerificationReason =
            CertificateTransparencyVerificationReason.UNKNOWN

        override fun getDomainEncryptionMode(hostname: String): DomainEncryptionMode = DomainEncryptionMode.REQUIRED
    }
}

/**
 * `*.bgm.tv` ���±�Ե��ֱַ�����ס�
 *
 * 2026-12 �� api.bgm.tv / lain.bgm.tv �ڲ��ֵ��������� [EDGE_IP]��
 * �� Cloudflare ECH ��ַ��������ʧ�ܣ�����̶��±�Ե IP��SNI ������ʵ������
 * ֤�鰴ϵͳ CA ����У�顣ֻ��Ϊ ECH ʧ�ܺ�������ˡ�
 */
object BangumiDirect : Loggable("BangumiDirect") {
    private const val EDGE_IP = "198.19.10.106"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxySelector(AppProxy.selector)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    if (hostname.endsWith("bgm.tv", ignoreCase = true)) {
                        listOf(InetAddress.getByName(EDGE_IP))
                    } else {
                        Dns.SYSTEM.lookup(hostname)
                    }
            })
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    suspend fun requestText(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        when (method.uppercase()) {
            "POST" -> builder.post((body ?: "").toRequestBody("application/json".toMediaType()))
            "HEAD" -> builder.head()
            else -> builder.get()
        }
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}��${text.take(160)}")
            }
            text
        }
    }
}
