package top.yogiczy.mytv.tv.sync.repositories

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Loggable
import top.yogiczy.mytv.core.util.utils.ensureSuffix
import top.yogiczy.mytv.tv.sync.CloudSyncData
import java.io.File

class LocalFileSyncRepository(
    private val path: String
) : CloudSyncRepository, Loggable("LocalFileSyncRepository") {

    private val trimmedPath: String get() = path.trim()

    private val isDefault: Boolean get() = trimmedPath.isEmpty()

    private val isContentUri: Boolean get() = trimmedPath.startsWith("content://")

    private fun fallbackFile(): File = File(Globals.fileDir, "cloud-sync/all_configs.json")

    val file by lazy {
        val raw = trimmedPath
        if (raw.isEmpty()) {
            // 留空默认存公共下载目录，卸载应用也不会被系统删掉
            return@lazy File(DEFAULT_PATH)
        }
        if (raw.startsWith("content://")) return@lazy File(raw)
        val normalized = raw.removePrefix("file://").trim()
        val lastSegment = normalized.trimEnd('/').substringAfterLast('/')
        val hasFileName = lastSegment.contains(".")
        if (hasFileName) File(normalized)
        else File(normalized.ensureSuffix("/") + "all_configs.json")
    }

    override suspend fun push(data: CloudSyncData): Boolean = withContext(Dispatchers.IO) {
        val encoded = Globals.json.encodeToString(data)
        try {
            if (isContentUri) {
                writeContentUri(trimmedPath, encoded)
            } else {
                writeFile(file, encoded)
            }
            true
        } catch (ex: Exception) {
            // 默认公共路径不可写（例如没给存储权限）时退回应用私有目录，至少本次推送成功
            if (isDefault) {
                runCatching {
                    writeFile(fallbackFile(), encoded)
                    log.w("默认路径不可写，已改存应用私有目录：${fallbackFile().absolutePath}", ex)
                }.onSuccess { return@withContext true }
            }
            log.e("推送云端失败", ex)
            throw Exception("推送云端失败：${ex.message}", ex)
        }
    }

    override suspend fun pull() = withContext(Dispatchers.IO) {
        try {
            val text = when {
                isContentUri -> readContentUri(trimmedPath)
                file.exists() -> file.readText()
                isDefault && fallbackFile().exists() -> fallbackFile().readText()
                else -> null
            }
            if (text.isNullOrEmpty()) CloudSyncData.EMPTY
            else Globals.json.decodeFromString<CloudSyncData>(text)
        } catch (ex: Exception) {
            log.e("拉取云端失败", ex)
            throw Exception("拉取云端失败：${ex.message}", ex)
        }
    }

    private fun writeFile(target: File, content: String) {
        target.parentFile?.mkdirs()
        target.writeText(content)
    }

    private fun writeContentUri(uriText: String, content: String) {
        val resolver = Globals.appContext.contentResolver
        val stream = resolver.openOutputStream(Uri.parse(uriText), "wt")
            ?: error("无法打开输出文件")
        stream.use { it.write(content.toByteArray()) }
    }

    private fun readContentUri(uriText: String): String? {
        val resolver = Globals.appContext.contentResolver
        return resolver.openInputStream(Uri.parse(uriText))?.bufferedReader()?.use { it.readText() }
    }

    companion object {
        const val DEFAULT_PATH = "/sdcard/Download/mytv-cloud-configs.json"
    }
}