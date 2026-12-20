package top.yogiczy.mytv.tv.utlis

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Animeko json-api 源的播放代理（自写 socket，精确透传 Range）。
 *
 * 为什么不用 AsyncHttpServer.sendStream：它对上游 206 分块长度处理不严，
 * 大偏移 Range 会 500/断流。这里直接写 socket，保证 Content-Length 与实际字节一致。
 *
 * 端口：127.0.0.1:18701  路径：/stream?src=<源>&id=<剧集id>
 */
object JsonApiStream {

    private const val TAG = "JsonApiStream"
    private const val PORT = 18701
    private const val UA = "Mozilla/5.0 (Linux; Android 9) Chrome/120 Mobile Safari/537.36"

    private val started = AtomicBoolean(false)

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun url(src: String, id: String): String =
        "http://127.0.0.1:$PORT/stream?src=$src&id=" + java.net.URLEncoder.encode(id, "UTF-8")

    fun startOnce() {
        if (!started.compareAndSet(false, true)) return
        Thread({
            runCatching {
                ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1")).use { ss ->
                    Log.i(TAG, "listening 127.0.0.1:$PORT")
                    while (true) {
                        val sock = ss.accept()
                        Thread { serve(sock) }.start()
                    }
                }
            }.onFailure { Log.e(TAG, "server err $it") }
        }, "jsonapi-stream").start()
    }

    private fun serve(sock: Socket) {
        sock.use { s ->
            runCatching {
                val input = s.getInputStream().bufferedReader()
                val requestLine = input.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                var range: String? = null
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", true)) range = line.substringAfter(":").trim()
                }
                val target = parts[1]
                val query = target.substringAfter('?', "")
                val q = query.split("&").mapNotNull {
                    if (!it.contains("=")) null
                    else it.substringBefore("=") to java.net.URLDecoder.decode(it.substringAfter("="), "UTF-8")
                }.toMap()
                val src = q["src"] ?: "aniwatch"
                val id = q["id"] ?: ""

                val out = BufferedOutputStream(s.getOutputStream())
                if (id.isBlank()) {
                    writeSimple(out, 400, "no id")
                    return
                }
                val upstream = JsonApiSources.play(src, id)
                if (upstream.isNullOrBlank()) {
                    writeSimple(out, 502, "no media")
                    return
                }

                val builder = Request.Builder().url(upstream)
                    .header("User-Agent", UA)
                    .header("Referer", "https://www.aniwatch.top/")
                    .header("Cookie", "b=b1")
                if (!range.isNullOrBlank()) builder.header("Range", range)

                http.newCall(builder.build()).execute().use { up ->
                    val body = up.body
                    if (body == null) {
                        writeSimple(out, 502, "empty body")
                        return
                    }
                    val headers = StringBuilder()
                    headers.append("HTTP/1.0 ").append(up.code).append(" ")
                        .append(if (up.code == 206) "Partial Content" else "OK").append("\r\n")
                    headers.append("Content-Type: ")
                        .append(up.header("Content-Type") ?: "application/octet-stream").append("\r\n")
                    up.header("Content-Range")?.let { headers.append("Content-Range: ").append(it).append("\r\n") }
                    headers.append("Accept-Ranges: bytes\r\n")
                    val len = body.contentLength()
                    if (len >= 0) headers.append("Content-Length: ").append(len).append("\r\n")
                    headers.append("Connection: close\r\n\r\n")
                    out.write(headers.toString().toByteArray())
                    out.flush()

                    val ins: InputStream = body.byteStream()
                    val buf = ByteArray(128 * 1024)
                    var sent = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        if (len >= 0 && sent + n > len) {
                            out.write(buf, 0, (len - sent).toInt())
                            sent = len
                            break
                        }
                        out.write(buf, 0, n)
                        sent += n
                        if (len >= 0 && sent >= len) break
                    }
                    out.flush()
                    Log.i(TAG, "done $src/$id bytes=$sent range=$range")
                }
            }.onFailure { Log.w(TAG, "serve err $it") }
        }
    }

    private fun writeSimple(out: BufferedOutputStream, code: Int, msg: String) {
        val body = msg.toByteArray()
        out.write(
            ("HTTP/1.0 $code ERR\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        out.write(body)
        out.flush()
    }
}
