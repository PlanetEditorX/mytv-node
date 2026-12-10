package top.yogiczy.mytv.core.util.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object Downloader {
    /**
     * OkHttp 默认读写超时只有 10s，慢网络上连第一个字节都等不到就判失败。
     * 这里 connect 放宽到 15s、read 到 30s，且不设 callTimeout —— 大文件总时长本来不可预估。
     */
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** 所有候选地址都失败。带上逐条原因，日志里能直接看出是超时还是 HTTP 码 */
    class AllSourcesFailedException(val failures: List<Pair<String, String>>) : Exception(
        failures.joinToString("；") { (url, reason) -> "$url -> $reason" }
    )

    suspend fun downloadTo(url: String, filePath: String, onProgressCb: ((Int) -> Unit)? = null) =
        downloadToAny(listOf(url), filePath, onProgressCb)

    /**
     * 依次尝试多个地址，返回第一个成功写盘的地址。
     *
     * 更新包下载要用这个：GitHub 直连在部分网络里被 DNS 污染/阻断（表现为 read timeout），
     * 自动回退镜像前缀比让用户自己配代理可靠得多。
     *
     * 每次失败都删掉半截文件——否则下一个源会把字节追加到坏包后面，装出来必然失败。
     */
    suspend fun downloadToAny(
        urls: List<String>,
        filePath: String,
        onProgressCb: ((Int) -> Unit)? = null,
        onRetry: ((url: String, index: Int, total: Int, cause: Throwable) -> Unit)? = null,
    ): String = withContext(Dispatchers.IO) {
        require(urls.isNotEmpty()) { "没有可用的下载地址" }

        val target = File(filePath)
        val failures = mutableListOf<Pair<String, String>>()

        for ((index, url) in urls.withIndex()) {
            try {
                downloadSingle(url, target, onProgressCb)
                return@withContext url
            } catch (ex: Exception) {
                failures += url to (ex.message ?: ex::class.java.simpleName)
                runCatching { if (target.exists()) target.delete() }
                onRetry?.invoke(url, index, urls.size, ex)
            }
        }

        throw AllSourcesFailedException(failures)
    }

    private fun downloadSingle(url: String, target: File, onProgressCb: ((Int) -> Unit)?) {
        val request = Request.Builder().url(url).build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("HTTP ${response.code}")
            }

            val body = response.body ?: throw Exception("响应为空")
            val total = body.contentLength()
            var written = 0L
            val buffer = ByteArray(64 * 1024)

            // 流式写盘：原来 body.bytes() 把整个包读进内存，88MB 的包在中低端电视上必炸
            FileOutputStream(target).use { out ->
                body.byteStream().use { input ->
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val percent = (written * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                CoroutineScope(Dispatchers.IO).launch { onProgressCb?.invoke(percent) }
                            }
                        }
                    }
                }
                out.flush()
            }

            if (total > 0 && written != total) {
                throw Exception("下载不完整 $written/$total")
            }
        }
    }
}
