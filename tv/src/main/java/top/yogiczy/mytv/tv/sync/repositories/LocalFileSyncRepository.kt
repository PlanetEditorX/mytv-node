package top.yogiczy.mytv.tv.sync.repositories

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

    val file by lazy {
        val raw = path.trim()
        if (raw.isEmpty()) {
            // 没填路径时落到应用私有目录，避免 File("all_configs.json") 写到不可写的工作目录导致推送失败
            return@lazy File(Globals.fileDir, "cloud-sync/all_configs.json")
        }
        val normalized = raw.removePrefix("file://").trim()
        val lastSegment = normalized.trimEnd('/').substringAfterLast('/')
        val hasFileName = lastSegment.contains(".")
        if (hasFileName) File(normalized)
        else File(normalized.ensureSuffix("/") + "all_configs.json")
    }

    override suspend fun push(data: CloudSyncData): Boolean = withContext(Dispatchers.IO) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(Globals.json.encodeToString(data))
            true
        } catch (ex: Exception) {
            log.e("推送云端失败", ex)
            throw Exception("推送云端失败：${ex.message}", ex)
        }
    }

    override suspend fun pull() = withContext(Dispatchers.IO) {
        try {
            if (!file.exists()) return@withContext CloudSyncData.EMPTY
            val text = file.readText()
            Globals.json.decodeFromString<CloudSyncData>(text)
        } catch (ex: Exception) {
            log.e("拉取云端失败", ex)
            throw Exception("拉取云端失败：${ex.message}", ex)
        }
    }
}