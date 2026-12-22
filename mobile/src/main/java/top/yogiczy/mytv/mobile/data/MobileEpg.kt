package top.yogiczy.mytv.mobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mytvnode.node.NodeStatus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository

/**
 * 手机版节目单：直接用内嵌聚合服务产的 XMLTV（127.0.0.1:<port>/playback.xml）。
 *
 * 列表页只取「正在播出 / 下一档」，10 分钟刷新一次；失败不影响频道列表。
 */
object MobileEpg {
    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private val mutex = Mutex()

    var epgList by mutableStateOf(EpgList())
        private set

    var error by mutableStateOf<String?>(null)
        private set

    @Volatile
    private var loadedAt = 0L

    suspend fun load(force: Boolean = false): EpgList = mutex.withLock {
        val fresh = !force && epgList.isNotEmpty() &&
            System.currentTimeMillis() - loadedAt < CACHE_TTL_MS
        if (fresh) return@withLock epgList

        try {
            val repository = EpgRepository(
                EpgSource(name = "内置节目单", url = NodeStatus.EPG_URL),
            )
            val list = repository.getEpgList(allowRefresh = force)
            if (list.isNotEmpty()) {
                epgList = list
                loadedAt = System.currentTimeMillis()
                error = null
            }
            list
        } catch (ex: Exception) {
            error = ex.message ?: "节目单加载失败"
            epgList
        }
    }

    /** 频道正在播出/下一档；无匹配返回 null */
    fun nowAndNext(channel: Channel): Pair<String, String>? {
        val recent = epgList.recentProgramme(channel) ?: return null
        val now = recent.now?.title.orEmpty()
        val next = recent.next?.title.orEmpty()
        if (now.isBlank() && next.isBlank()) return null
        return now to next
    }
}
