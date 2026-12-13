package top.yogiczy.mytv.tv.ui.screensold.channelline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.network.TrustAllSSLSocketFactory
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/** 线路探测结果：分辨率高度 + 首包延迟 */
data class LineQuality(
    val url: String,
    val latencyMs: Long,
    val height: Int,
)

/**
 * 按需线路探测：只在用户点「自动排序」时对当前频道的线路跑一次。
 *
 * - 拉一次播放列表，测耗时（近似首包延迟）；
 * - 若返回的是 HLS 主列表，解析其中最大的 RESOLUTION 高度作为分辨率；
 * - 拿不到（超时/非 HLS）时 latency = -1、height = 0，排序时排到最后。
 *
 * 必须带硬超时：线上不少源会挂起不返回，没有超时会让「自动排序」永远卡在「排序中」。
 */
object LineQualityProbe {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .sslSocketFactory(
                TrustAllSSLSocketFactory.sslSocketFactory,
                TrustAllSSLSocketFactory.trustManager,
            )
            .hostnameVerifier { _, _ -> true }
            .followRedirects(true)
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    suspend fun probe(line: ChannelLine): LineQuality = withContext(Dispatchers.IO) {
        var height = 0
        var latency = -1L
        val ok = runCatching {
            val builder = Request.Builder().url(line.playableUrl)
            val ua = line.httpUserAgent
            if (!ua.isNullOrBlank()) {
                builder.header("User-Agent", ua)
            }
            val request = builder.build()
            latency = measureTimeMillis {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val text = response.body?.string() ?: ""
                    height = parseMaxHeight(text)
                }
            }
        }.isSuccess
        if (!ok) LineQuality(line.url, -1L, 0) else LineQuality(line.url, latency, height)
    }

    private fun parseMaxHeight(playlist: String): Int {
        if (!playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)) return 0
        val regex = Regex("RESOLUTION\\s*=\\s*\\d+\\s*x\\s*(\\d+)", RegexOption.IGNORE_CASE)
        return regex.findAll(playlist)
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
            .maxOrNull() ?: 0
    }
}
