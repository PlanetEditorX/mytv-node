package top.yogiczy.mytv.mobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mytvnode.node.NodeStatus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository

/**
 * 手机版频道数据源：优先用用户自填的 M3U，否则用内嵌聚合服务（127.0.0.1:<port>）。
 *
 * 结果放进 Compose 状态里，频道页与收藏页共享同一份，切 tab 不重复拉取。
 */
object MobileChannels {
    private const val CACHE_TIME_MS = 10 * 60 * 1000L
    /** 少于这个数量就当成「清单还没生成好」，不算有效结果 */
    private const val MIN_CHANNELS = 10
    private val mutex = Mutex()

    var groups by mutableStateOf(ChannelGroupList())
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    @Volatile
    private var loadedAt = 0L

    val allChannels: List<Channel>
        get() = groups.flatMap { it.channelList }

    fun channelKey(channel: Channel): String =
        channel.standardName.ifBlank { channel.name }

    fun findByKey(key: String): Channel? = allChannels.firstOrNull { channelKey(it) == key }

    /** 当前使用的源地址（给设置页展示用） */
    fun sourceUrl(): String {
        val custom = MobileConfigs.sourceUrl
        return if (custom.isNotBlank()) custom else NodeStatus.M3U_URL
    }

    suspend fun load(force: Boolean = false): ChannelGroupList = mutex.withLock {
        val fresh = !force && groups.isNotEmpty() &&
            System.currentTimeMillis() - loadedAt < CACHE_TIME_MS
        if (fresh) return@withLock groups

        loading = true
        error = null
        try {
            val repository = IptvRepository(IptvSource(name = "直播源", url = sourceUrl()))
            val result = repository.getChannelGroupList(CACHE_TIME_MS)
            val total = result.sumOf { it.channelList.size }
            // 聚合服务首次生成清单前会返回「获取失败」之类的占位文本，别把它当频道渲染
            if (total < MIN_CHANNELS) {
                // 占位内容会被 FileCacheRepository 缓存 10 分钟，下次重拉前先丢掉，否则一直读到坏缓存
                runCatching { repository.clearCache() }
                error = "聚合服务正在生成播放列表，稍等片刻…"
                return@withLock groups
            }
            groups = result
            loadedAt = System.currentTimeMillis()
            result
        } catch (ex: Exception) {
            if (groups.isEmpty()) error = ex.message ?: "加载直播源失败"
            groups
        } finally {
            loading = false
        }
    }

    /** 清掉源缓存后重新拉取 */
    suspend fun reload() {
        runCatching { IptvRepository.clearAllCache() }
        load(force = true)
    }
}
