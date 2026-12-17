package top.yogiczy.mytv.tv.ai

import android.content.Context
import com.mytvnode.node.NodeServerService
import com.mytvnode.node.NodeStatus
import org.json.JSONObject
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * 聚合服务项目热更新：下载官方/自建节点源码 zip（不含 node_modules），
 * 校验 sha256（可选）后覆盖 filesDir/node-project，保留 node_modules，重启 :node。
 */
object NodeProjectUpdater {
    private val log = Logger.create("NodeProjectUpdater")
    private const val TIMEOUT_MS = 20_000
    private const val HTTP_OK = 200
    private const val BUFFER = 64 * 1024
    private const val RESTART_DELAY_MS = 800L

    fun update(
        context: Context,
        args: JSONObject,
    ): JSONObject {
        val url = args.optString("url")
        if (url.isBlank()) {
            return JSONObject().put("ok", false).put("error", "missing args.url")
        }
        val expectedSha = args.optString("sha256")
        return runCatching {
            val zipFile = File(context.cacheDir, "node-project-update.zip")
            download(url, zipFile, expectedSha)
            val projectDir = File(context.filesDir, "node-project")
            unzip(zipFile, projectDir)
            zipFile.delete()
            if (!File(projectDir, "app.js").isFile || !File(projectDir, "bootstrap.mjs").isFile) {
                error("更新包缺少 app.js/bootstrap.mjs")
            }
            if (NodeStatus.enabled(context)) {
                NodeServerService.stop(context)
                Thread.sleep(RESTART_DELAY_MS)
                NodeServerService.start(context)
            }
            log.i("聚合服务项目已热更：$url")
            JSONObject().put("ok", true).put("updated", true).put("url", url)
        }.getOrElse { error ->
            log.e("聚合服务项目热更失败：${error.message}", null)
            JSONObject().put("ok", false).put("error", error.message ?: "更新失败")
        }
    }

    private fun download(
        url: String,
        target: File,
        expectedSha: String,
    ) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.instanceFollowRedirects = true
        try {
            if (connection.responseCode != HTTP_OK) {
                error("HTTP ${connection.responseCode}")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (expectedSha.isNotBlank()) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedSha, ignoreCase = true)) {
                    error("sha256 不匹配")
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun unzip(
        zipFile: File,
        projectDir: File,
    ) {
        projectDir.mkdirs()
        val root = projectDir.canonicalFile
        zipFile.inputStream().buffered().use { raw ->
            ZipInputStream(raw).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    if (name.startsWith("node_modules/") || name == "node_modules") {
                        zip.closeEntry()
                        continue
                    }
                    val out = File(projectDir, name)
                    if (!out.canonicalPath.startsWith(root.path + File.separator) &&
                        out.canonicalPath != root.path
                    ) {
                        error("非法压缩包条目：$name")
                    }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it, BUFFER) }
                    }
                    zip.closeEntry()
                }
            }
        }
    }
}
