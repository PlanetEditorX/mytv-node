package top.yogiczy.mytv.tv.ui.screensold.channelline

import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.network.TrustAllSSLSocketFactory
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/** 线路探测结果：分辨率高度 + 首包延迟 + 是否成功 */
data class LineQuality(
    val url: String,
    val latencyMs: Long,
    val height: Int,
    val ok: Boolean = latencyMs >= 0L,
    val at: Long = System.currentTimeMillis(),
)

/**
 * 线路质量探测。
 *
 * - 拉一次播放列表，测耗时（近似首包延迟）；
 * - 若返回的是 HLS 主列表，解析其中最大的 RESOLUTION 高度作为分辨率；
 * - 非主列表（媒体列表）拿不到高度，返回 height=0 但 ok=true；
 * - 拿不到（超时/HTTP 失败）时 latency=-1、height=0、ok=false。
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
        if (!ok) {
            LineQuality(line.url, -1L, 0, ok = false)
        } else {
            LineQuality(line.url, latency, height, ok = true)
        }
    }

    /**
     * 连续探测多次，全部成功才算稳定。
     *
     * 后台优选不能只看一次：线路刚返回一个播放列表不代表能持续出流。
     * 延迟取多次中的最差值，清晰度取最大值（HLS 主列表可能有多个码率档）。
     */
    suspend fun probeStable(
        line: ChannelLine,
        attempts: Int = 2,
        gapMs: Long = 4_000L,
    ): LineQuality {
        var maxHeight = 0
        var worstLatency = -1L

        repeat(attempts.coerceAtLeast(1)) { index ->
            val result = probe(line)
            if (!result.ok) {
                return LineQuality(line.url, -1L, 0, ok = false)
            }
            if (result.height > maxHeight) maxHeight = result.height
            if (result.latencyMs > worstLatency) worstLatency = result.latencyMs

            if (index < attempts - 1 && gapMs > 0) delay(gapMs)
        }

        return LineQuality(line.url, worstLatency, maxHeight, ok = true)
    }

    private fun parseMaxHeight(playlist: String): Int {
        if (!playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)) return 0
        val regex = Regex("RESOLUTION\\s*=\\s*\\d+\\s*x\\s*(\\d+)", RegexOption.IGNORE_CASE)
        return regex.findAll(playlist)
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
            .maxOrNull() ?: 0
    }
}
