package top.yogiczy.mytv.tv.utlis

import android.content.Context
import top.yogiczy.mytv.core.data.utils.Loggable
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 局域网远程推送：参考当贝市场的 5002 端口上传页。
 *
 * - `GET /` 返回最简单的上传页；
 * - `POST /upload`（multipart，字段名 file1）把文件写到应用外部目录 `push/`；
 * - TV 端「设置 / 应用 / 远程推送」列出文件，手动点「打开」走系统安装器/查看器。
 *
 * 不做静默安装：普通应用没有 INSTALL_PACKAGES，安装确认必须由用户点。
 */
object PushServer : Loggable("PushServer") {

    const val PORT = 5003

    private val running = AtomicBoolean(false)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var pushDir: File? = null

    fun start(context: Context) {
        if (!running.compareAndSet(false, true)) return
        val dir = File(context.getExternalFilesDir(null), "push").apply { mkdirs() }
        pushDir = dir
        Thread({
            try {
                ServerSocket(PORT).use { server ->
                    serverSocket = server
                    log.i("远程推送已启动：http://${localIp() ?: "0.0.0.0"}:$PORT/ → ${dir.absolutePath}")
                    while (running.get()) {
                        val socket = runCatching { server.accept() }.getOrNull() ?: break
                        Thread({ handle(socket, dir) }, "push-client").apply { isDaemon = true }.start()
                    }
                }
            } catch (e: Exception) {
                log.e("远程推送启动失败（端口 $PORT）", e)
            } finally {
                running.set(false)
                serverSocket = null
            }
        }, "push-server").apply { isDaemon = true }.start()
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun isRunning(): Boolean = running.get()

    fun url(): String = "http://${localIp() ?: "本机IP"}:$PORT/"

    fun files(): List<File> =
        pushDir?.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun delete(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)

    private fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    private fun handle(socket: Socket, dir: File) {
        socket.use { client ->
            client.soTimeout = 30_000
            runCatching {
                client.receiveBufferSize = 256 * 1024
                client.sendBufferSize = 256 * 1024
            }
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore('?')

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val index = line.indexOf(':')
                if (index > 0) headers[line.substring(0, index).trim().lowercase()] =
                    line.substring(index + 1).trim()
            }

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    val html = INDEX_HTML.toByteArray(Charsets.UTF_8)
                    writeResponse(output, 200, "text/html; charset=utf-8", html)
                }
                method == "POST" && path == "/upload" -> {
                    val contentType = headers["content-type"].orEmpty()
                    val boundary = contentType.substringAfter("boundary=", "").trim('"')
                    val length = headers["content-length"]?.toLongOrNull() ?: -1L
                    if (boundary.isBlank() || length <= 0) {
                        writeResponse(output, 400, "text/plain; charset=utf-8", "bad request".toByteArray())
                        return
                    }
                    if (length > 4L * 1024 * 1024 * 1024) {
                        writeResponse(output, 413, "text/plain; charset=utf-8", "too large".toByteArray())
                        return
                    }
                    val saved = runCatching { saveMultipart(input, dir, boundary) }.getOrNull()
                    if (saved == null) {
                        writeResponse(output, 400, "text/plain; charset=utf-8", "upload failed".toByteArray())
                    } else {
                        log.i("推送文件：${saved.name} (${saved.length()}B)")
                        writeResponse(output, 200, "text/plain; charset=utf-8", "ok".toByteArray())
                    }
                }
                else -> writeResponse(output, 404, "text/plain; charset=utf-8", "not found".toByteArray())
            }
        }
    }

    private fun saveMultipart(input: InputStream, dir: File, boundary: String): File? {
        // 跳过文件 part 的头部，拿到 filename
        var filename = "upload-${System.currentTimeMillis()}"
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            if (line.startsWith("Content-Disposition", ignoreCase = true)) {
                val match = FILENAME_REGEX.find(line)
                if (match != null) filename = match.groupValues[1]
            }
        }
        val safeName = filename.replace('\\', '_').replace('/', '_').replace("..", "_")
            .ifBlank { "upload-${System.currentTimeMillis()}" }
        val target = uniqueFile(dir, safeName)
        val delimiter = "\r\n--$boundary".toByteArray(Charsets.UTF_8)
        // 必须带缓冲：逐字节写 FileOutputStream 会让大文件上传慢几十倍。
        BufferedOutputStream(FileOutputStream(target), 256 * 1024).use { fileOut ->
            copyUntilBoundary(input, fileOut, delimiter)
        }
        if (target.length() == 0L) {
            target.delete()
            return null
        }
        return target
    }

    private fun uniqueFile(dir: File, name: String): File {
        var file = File(dir, name)
        if (!file.exists()) return file
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 2
        while (file.exists()) {
            file = File(dir, "$base($index)$ext")
            index++
        }
        return file
    }

    private fun copyUntilBoundary(input: InputStream, output: OutputStream, delimiter: ByteArray) {
        val buffer = ByteArray(64 * 1024)
        val writeBuffer = ByteArray(64 * 1024)
        var writeLength = 0
        var matched = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) {
                if (writeLength > 0) output.write(writeBuffer, 0, writeLength)
                return
            }
            for (i in 0 until read) {
                val byte = buffer[i]
                if (byte == delimiter[matched]) {
                    matched++
                    if (matched == delimiter.size) {
                        if (writeLength > 0) output.write(writeBuffer, 0, writeLength)
                        return
                    }
                    continue
                }
                if (matched > 0) {
                    for (j in 0 until matched) {
                        if (writeLength == writeBuffer.size) {
                            output.write(writeBuffer, 0, writeLength)
                            writeLength = 0
                        }
                        writeBuffer[writeLength++] = delimiter[j]
                    }
                    matched = 0
                    if (byte == delimiter[0]) {
                        matched = 1
                        continue
                    }
                }
                if (writeLength == writeBuffer.size) {
                    output.write(writeBuffer, 0, writeLength)
                    writeLength = 0
                }
                writeBuffer[writeLength++] = byte
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val buffer = java.io.ByteArrayOutputStream()
        while (true) {
            val value = input.read()
            if (value < 0) return if (buffer.size() == 0) null else buffer.toString("UTF-8")
            if (value == '\n'.code) break
            if (value != '\r'.code) buffer.write(value)
            if (buffer.size() > 16 * 1024) return null
        }
        return buffer.toString("UTF-8")
    }

    private fun writeResponse(
        output: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
    ) {
        val header = buildString {
            append("HTTP/1.1 $code ").append(if (code == 200) "OK" else "ERROR").append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(body)
        output.flush()
    }

    private val FILENAME_REGEX = Regex("filename=\"([^\"]*)\"")

    private val INDEX_HTML = """
<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>mytv 远程推送</title>
<style>
body{font-family:system-ui,-apple-system,"Segoe UI",sans-serif;margin:0;padding:24px;background:#0f1115;color:#e8eaed}
h1{font-size:20px;margin:0 0 8px}
p{color:#9aa0a6;font-size:14px;margin:0 0 18px}
#drop{border:2px dashed #3c4043;border-radius:14px;padding:36px 18px;text-align:center;color:#9aa0a6}
#drop.hover{border-color:#8ab4f8;color:#8ab4f8}
#pick{margin-top:14px;padding:12px 18px;border:0;border-radius:10px;background:#8ab4f8;color:#202124;font-size:16px}
#name{margin-top:12px;font-size:14px;color:#e8eaed;word-break:break-all}
#status{margin-top:12px;font-size:14px}
</style>
</head>
<body>
<h1>mytv 远程推送</h1>
<p>选择 APK、视频、字幕或配置文件，上传后在电视「设置 / 应用 / 远程推送」里手动打开。</p>
<div id="drop">
  <div>把文件拖到这里，或点击选择</div>
  <input id="file" type="file" hidden/>
  <button id="pick">选择文件</button>
  <div id="name"></div>
</div>
<div id="status"></div>
<script>
const fileInput=document.getElementById('file');
const drop=document.getElementById('drop');
const status=document.getElementById('status');
document.getElementById('pick').onclick=()=>fileInput.click();
fileInput.onchange=()=>{ if(fileInput.files[0]) upload(fileInput.files[0]); };
['dragover','dragenter'].forEach(t=>drop.addEventListener(t,e=>{e.preventDefault();drop.classList.add('hover')}));
['dragleave','drop'].forEach(t=>drop.addEventListener(t,e=>{e.preventDefault();drop.classList.remove('hover')}));
drop.addEventListener('drop',e=>{ if(e.dataTransfer.files[0]) upload(e.dataTransfer.files[0]); });
function upload(file){
  document.getElementById('name').textContent=file.name;
  status.textContent='上传中…';
  const xhr=new XMLHttpRequest();
  xhr.open('POST','/upload');
  xhr.upload.onprogress=e=>{ if(e.lengthComputable) status.textContent='上传中 '+Math.round(e.loaded*100/e.total)+'%'; };
  xhr.onload=()=>{ status.textContent = xhr.status===200 ? '上传完成：'+file.name : '上传失败 HTTP '+xhr.status; };
  xhr.onerror=()=>{ status.textContent='上传失败，请确认与电视在同一局域网'; };
  const form=new FormData();
  form.append('file1',file,file.name);
  xhr.send(form);
}
</script>
</body>
</html>
""".trimIndent()
}
