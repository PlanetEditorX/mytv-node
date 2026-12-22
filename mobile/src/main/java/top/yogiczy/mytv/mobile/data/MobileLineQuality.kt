package top.yogiczy.mytv.mobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.utils.LineSorter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * 手机版线路质量（轻量版）。
 *
 * TV 版用 OkHttp 全量探测 + 后台优选；手机版只需要「进频道前挑一条最合适的线路」，
 * 所以这里只做一次 2.5 秒内的短探测：拿到首包延迟，顺带从 HLS 主列表解析最大分辨率。
 * 探测失败/超时不会进候选黑名单，只是按「未知」处理（手机网络抖动比 TV 频繁）。
 */
object MobileLineQuality {

    private const val PROBE_TIMEOUT_MS = 2_500
    private const val TTL_MS = 10 * 60 * 1000L
    private const val UA = "MyTVMobile/1.0 (Android)"

    private val resolutionRegex = Regex("RESOLUTION=(\\d+)x(\\d+)", RegexOption.IGNORE_CASE)

    data class Entry(
        val url: String,
        val latencyMs: Long,
        val height: Int,
        val at: Long,
    )

    private val map = ConcurrentHashMap<String, Entry>()

    fun entryOf(url: String): Entry? {
        val entry = map[url] ?: return null
        if (System.currentTimeMillis() - entry.at > TTL_MS) return null
        return entry
    }

    fun latencyOf(line: ChannelLine): Long = entryOf(line.url)?.latencyMs?.takeIf { it > 0 } ?: -1L

    /** 清晰度档：优先用探测到的高度，其次从名称/URL 猜，都拿不到按未知 */
    fun tierOf(line: ChannelLine): Int {
        val height = entryOf(line.url)?.height?.takeIf { it > 0 }
            ?: LineSorter.heuristicHeight(line)
        return LineSorter.tierOfHeight(height)
    }

    /** 短探测：失败只是不入缓存，不阻塞播放选择 */
    suspend fun probe(line: ChannelLine) {
        if (line.url.startsWith("webview://")) return
        val result = withContext(Dispatchers.IO) { runCatching { doProbe(line.url) }.getOrNull() }
            ?: return
        map[line.url] = result
    }

    /** 进播放页后后台补几条候选数据，下次进频道就能按实测排序 */
    suspend fun probeAll(lines: List<ChannelLine>, limit: Int = 4) {
        lines.asSequence()
            .filterNot { it.url.startsWith("webview://") }
            .take(limit)
            .forEach { probe(it) }
    }

    private fun doProbe(url: String): Entry? {
        var connection: HttpURLConnection? = null
        return try {
            val startedAt = System.currentTimeMillis()
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = PROBE_TIMEOUT_MS
                readTimeout = PROBE_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Range", "bytes=0-65535")
            }
            val code = connection.responseCode
            if (code !in 200..299) return null
            val body = connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                val text = StringBuilder()
                var total = 0
                while (total < 64 * 1024) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    text.append(String(buffer, 0, read, Charsets.ISO_8859_1))
                    if (System.currentTimeMillis() - startedAt >= PROBE_TIMEOUT_MS) break
                }
                text.toString()
            }
            val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
            if (body.isEmpty()) return null
            val height = resolutionRegex.findAll(body)
                .mapNotNull { it.groupValues.getOrNull(2)?.toIntOrNull() }
                .maxOrNull() ?: 0
            Entry(url = url, latencyMs = elapsed, height = height, at = System.currentTimeMillis())
        } catch (_: Exception) {
            null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    fun clear() = map.clear()
}

/**
 * 手机版默认线路选择：与 TV 同一套排序口径，只是把网页线路排除（手机不内嵌网页播放）。
 */
object MobileLinePicker {

    fun defaultIndex(channel: Channel): Int {
        val lines = channel.lineList.toList()
        if (lines.isEmpty()) return 0
        val candidates = lines.indices.filterNot { lines[it].url.startsWith("webview://") }
        if (candidates.isEmpty()) return 0
        return LineSorter.bestIndex(
            lines = lines,
            candidates = candidates,
            policy = MobileConfigs.lineSortPolicy,
            latencyOf = { MobileLineQuality.latencyOf(it) },
            tierOf = { MobileLineQuality.tierOf(it) },
        ) ?: candidates.first()
    }
}
