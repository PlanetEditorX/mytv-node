package top.yogiczy.mytv.core.data.network

import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/**
 * 应用级出站代理。安装一次默认 [ProxySelector]，
 * OkHttp / HttpURLConnection 新建连接时会自动使用。
 */
object AppProxy {
    private data class Parsed(val proxy: Proxy, val user: String, val pass: String)

    private val parsed = ConcurrentHashMap<String, Parsed>()
    private val auth = ConcurrentHashMap<String, Pair<String, String>>()

    @Volatile
    private var globalUrl: String = ""

    @Volatile
    private var rules: List<Pair<Regex, String>> = emptyList()

    @Volatile
    private var installed = false

    fun configure(globalProxyUrl: String, rulesText: String) {
        globalUrl = normalize(globalProxyUrl)
        rules = rulesText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { line ->
                val index = line.indexOfFirst { it.isWhitespace() }
                if (index <= 0) return@mapNotNull null
                val pattern = line.substring(0, index)
                val proxy = normalize(line.substring(index).trim())
                val regex = runCatching { Regex(pattern) }.getOrNull() ?: return@mapNotNull null
                regex to proxy
            }
            .toList()
        install()
    }

    private fun normalize(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.contains("://")) trimmed else "http://$trimmed"
    }

    private fun parse(value: String): Parsed? {
        if (value.isBlank()) return null
        parsed[value]?.let { return it }
        val result = runCatching {
            val uri = URI(value)
            val host = uri.host ?: return@runCatching null
            val port = if (uri.port > 0) uri.port else if (uri.scheme == "https") 443 else 1080
            val type = if (uri.scheme.startsWith("socks")) Proxy.Type.SOCKS else Proxy.Type.HTTP
            val user = uri.rawUserInfo?.substringBefore(":", "").orEmpty()
            val pass = uri.rawUserInfo?.substringAfter(":", "").orEmpty()
            val decodedUser = URLDecoder.decode(user, "UTF-8")
            val decodedPass = URLDecoder.decode(pass, "UTF-8")
            if (decodedUser.isNotBlank()) auth["$host:$port"] = decodedUser to decodedPass
            Parsed(Proxy(type, InetSocketAddress(host, port)), decodedUser, decodedPass)
        }.getOrNull() ?: return null
        parsed[value] = result
        return result
    }

    private fun selectFor(uri: URI): Parsed? {
        val target = uri.toString()
        for ((regex, proxyUrl) in rules) {
            if (regex.containsMatchIn(target)) parse(proxyUrl)?.let { return it }
        }
        return parse(globalUrl)
    }

    private fun install() {
        if (installed) return
        installed = true
        ProxySelector.setDefault(
            object : ProxySelector() {
                override fun select(uri: URI?): List<Proxy> {
                    val hit = uri?.let { runCatching { selectFor(it) }.getOrNull() }
                    return listOf(hit?.proxy ?: Proxy.NO_PROXY)
                }

                override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: java.io.IOException?) = Unit
            },
        )
        Authenticator.setDefault(
            object : Authenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication? {
                    if (requestorType != RequestorType.PROXY) return null
                    val pair = auth["$requestingHost:$requestingPort"] ?: return null
                    return PasswordAuthentication(pair.first, pair.second.toCharArray())
                }
            },
        )
    }
}
