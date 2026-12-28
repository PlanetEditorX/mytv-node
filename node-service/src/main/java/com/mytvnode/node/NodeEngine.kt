package com.mytvnode.node

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 聚合引擎（第三方服务端源码）的公开门面。
 *
 * APK 只带 node_modules 依赖与 libnode 运行时，不含任何服务端业务源码；
 * 用户通过「导入源码包 / 仓库地址」把引擎装进来，之后由 [NodeServerService] 拉起。
 */
object NodeEngine {

    private const val TIMEOUT_MS = 30_000
    private const val HTTP_OK = 200
    private const val BUFFER = 64 * 1024
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 9) MyTV-Engine-Importer"

    /** APK 内依赖树对应的上游版本（如 5.29.0），导入界面用它做「建议版本」提示 */
    val compatibleVersion: String get() = BuildConfig.ENGINE_COMPAT_VERSION

    data class Status(
        val installed: Boolean = false,
        val version: String = "",
        val source: String = "",
        val importedAt: Long = 0L,
    ) {
        /** 已导入版本是否与 APK 依赖匹配（版本号可能带不带 v，两边都去掉再比） */
        val matchesCompatible: Boolean
            get() = installed && version.isNotBlank() && compatibleVersion.isNotBlank() &&
                version.trimStart('v', 'V') == compatibleVersion.trimStart('v', 'V')

        /** 建议导入的版本（APK 依赖就是按它铺的） */
        val recommendedVersion: String get() = compatibleVersion
    }

    /** 当前引擎状态（"这版 APK 已带依赖" 与 "用户已导入源码" 是两件事） */
    fun status(context: Context): Status {
        val info = NodeProjectInstaller.engineInfo(context) ?: return Status()
        return Status(
            installed = true,
            version = info.version,
            source = info.source,
            importedAt = info.importedAt,
        )
    }

    fun isInstalled(context: Context): Boolean = NodeProjectInstaller.isEngineInstalled(context)

    /** 铺设 node_modules（首次启动/APK 升级后调用，幂等） */
    fun ensureDeps(context: Context) = NodeProjectInstaller.ensureDeps(context)

    /** 清掉旧版本 APK 内置的源码（没有导入标记的那些），依赖保留 */
    fun purgeLegacy(context: Context) = NodeProjectInstaller.purgeLegacy(context)

    /** 从本地 zip 安装源码；调用方负责先停掉 :node 并在成功后重启 */
    fun importZip(context: Context, zipFile: File, sourceLabel: String): Status =
        NodeProjectInstaller.importZip(context, zipFile, sourceLabel).let {
            Status(true, it.version, it.source, it.importedAt)
        }

    /**
     * 从地址安装源码。支持：
     *  - 直接的 zip 地址
     *  - `https://github.com/<owner>/<repo>` / `<owner>/<repo>`（自动转 archive 地址）
     *  - 带 `/tree/<branch>` 的仓库页面地址
     */
    fun importUrl(
        context: Context,
        rawUrl: String,
        expectedSha256: String = "",
        sourceLabel: String = "",
    ): Status {
        val zipFile = File(context.cacheDir, "node-engine-import.zip")
        val label = sourceLabel.ifBlank { "在线：" + discoverZipUrls(rawUrl).first() }
        download(discoverZipUrls(rawUrl), zipFile, expectedSha256)
        return try {
            importZip(context, zipFile, label)
        } finally {
            zipFile.delete()
        }
    }

    /** 移除已导入的源码（依赖保留，重装引擎时不用重新铺依赖） */
    fun remove(context: Context) {
        NodeProjectInstaller.removeEngine(context)
    }

    // ------------------------------------------------------------ 地址与下载

    /**
     * 把用户输入解析成候选 zip 地址。
     *
     * 仓库地址按 GitHub archive 规则拼；分支不确定时 main / master 都试一遍，
     * 依次下载，第一个成功即用。
     */
    internal fun discoverZipUrls(raw: String): List<String> {
        val input = raw.trim()
        if (input.isEmpty()) throw IllegalArgumentException("地址为空")

        if (input.endsWith(".zip")) return listOf(input)

        val repo = parseRepo(input) ?: return listOf(input)
        val base = "https://github.com/${repo.first}/${repo.second}/archive/refs/heads"
        return listOf("$base/main.zip", "$base/master.zip")
    }

    private fun parseRepo(input: String): Pair<String, String>? {
        val normalized = input
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .removeSuffix("/")
            .removeSuffix(".git")

        val parts = normalized.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        if (parts.size > 2 && parts[2] != "tree") return null
        return parts[0] to parts[1]
    }

    private fun download(urls: List<String>, target: File, expectedSha: String) {
        var lastError: Throwable? = null
        for (url in urls) {
            try {
                downloadOne(url, target, expectedSha)
                return
            } catch (t: Throwable) {
                // 校验失败/用户地址错误不换候选；只有分支 404 这类才值得试下一个
                if (t.message?.contains("sha256") == true) throw t
                lastError = t
                // 仓库默认分支不是 main 时会 404，换下一个候选
            }
        }
        throw IllegalStateException(lastError?.message ?: "下载失败", lastError)
    }

    private fun downloadOne(url: String, target: File, expectedSha: String) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", USER_AGENT)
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
                    target.delete()
                    error("sha256 不匹配")
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
