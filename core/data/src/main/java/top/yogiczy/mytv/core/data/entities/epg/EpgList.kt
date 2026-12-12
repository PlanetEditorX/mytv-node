package top.yogiczy.mytv.core.data.entities.epg

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.Epg.Companion.recentProgramme
import top.yogiczy.mytv.core.data.utils.ChannelAlias
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.LruMutableCache
import kotlin.time.measureTimedValue

/**
 * 频道节目单列表
 */
@Serializable
@Immutable
data class EpgList(
    val value: List<Epg> = emptyList(),
) : List<Epg> by value {
    /**
     * 归一化频道名 → 节目单 的索引，只在精确匹配失败时才构建一次。
     *
     * 直播源里的频道名（`CCTV1综合` / `CCTV-1 综合 HD`）和频道表的 `epgName`
     * （`ChannelAlias.standardChannelName` 归一后的 `CCTV1`）不是同一个写法，
     * 节目单里的 `<channel id>` 又往往是原始台名。只做 equals 匹配的话，
     * 节目单一律匹配成空，界面就只剩内置服务兜底的「00:00—23:59 精彩节目」。
     *
     * 这里把节目单侧的台名也过一遍同样的归一化，两边都在标准名上比较。
     * 惰性构建：没人真的需要节目单时不付这份开销；`EpgList` 每次刷新都是新实例，索引随之重建。
     */
    private val normalizedIndex: Map<String, Epg> by lazy {
        val index = HashMap<String, Epg>()
        // 这里不能用 buildMap { forEach { ... } }：buildMap 的接收者是 MutableMap，
        // 它的 forEach 是 (key, value) 两参版本，会把 Epg 当成 Entry 传进来。
        for (epg in value) {
            for (name in epg.channelList) {
                val key = ChannelAlias.standardChannelName(name).lowercase()
                if (key.isNotBlank()) index.putIfAbsent(key, epg)
            }
        }
        index
    }

    /** 按归一化台名查节目单；[name] 传频道表里的 `epgName` 或频道名均可 */
    fun findByNormalizedName(name: String): Epg? {
        if (name.isBlank()) return null
        return normalizedIndex[name.lowercase()]
    }

    companion object {
        private val log = Logger.create("EpgList")
        private val matchCache = LruMutableCache<String, Epg>(64)

        fun EpgList.recentProgramme(channel: Channel): EpgProgrammeRecent? {
            if (isEmpty()) return null

            return match(channel)?.recentProgramme()
        }

        fun EpgList.match(channel: Channel): Epg? {
            if (isEmpty()) return null

            return matchCache.getOrPut(channel.epgName) {
                val t = measureTimedValue {
                    // 先精确匹配（同名字段最可靠），失败再走归一化索引兜底
                    firstOrNull { epg ->
                        epg.channelList.any { it.equals(channel.epgName, ignoreCase = true) }
                    } ?: findByNormalizedName(channel.epgName)
                    ?: Epg()
                }
                log.v("match(${matchCache.size()}): ${channel.epgName}", null, t.duration)

                t.value
            }
        }

        fun clearCache() {
            matchCache.evictAll()
        }

        fun example(channelList: ChannelList): EpgList {
            return EpgList(channelList.map(Epg.Companion::example))
        }

        private val semaphore = Semaphore(1)
        suspend fun <T> action(action: () -> T): T {
            return semaphore.withPermit {
                withContext(Dispatchers.Default) { action() }
            }
        }
    }
}