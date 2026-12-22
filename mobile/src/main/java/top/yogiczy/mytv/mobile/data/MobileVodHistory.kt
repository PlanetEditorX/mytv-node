package top.yogiczy.mytv.mobile.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.utils.SP

/**
 * 手机版影视续播记录（本地 SP，最多 50 条）。
 *
 * key 用「类型 + 条目 id」：换源后同一部片仍能续播。
 */
@Serializable
data class MobileVodHistory(
    val key: String = "",
    val id: String = "",
    val title: String = "",
    val type: String = "TV",
    val poster: String = "",
    val sourceName: String = "",
    val siteName: String = "",
    val lineIndex: Int = 0,
    val episodeIndex: Int = 0,
    val episodeName: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L,
)

object MobileVodHistoryStore {
    private const val KEY = "MOBILE_VOD_HISTORY"
    private const val MAX_ENTRIES = 50
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun load(): List<MobileVodHistory> = runCatching {
        val raw = SP.getString(KEY, "[]")
        json.decodeFromString<List<MobileVodHistory>>(raw)
    }.getOrDefault(emptyList())

    private fun save(list: List<MobileVodHistory>) {
        runCatching { SP.putString(KEY, json.encodeToString(list)) }
    }

    fun all(): List<MobileVodHistory> = load().sortedByDescending { it.updatedAt }

    fun find(type: VodType, id: String): MobileVodHistory? =
        load().firstOrNull { it.key == "${type.name}:$id" }

    fun record(entry: MobileVodHistory) {
        val list = load().filterNot { it.key == entry.key }.toMutableList()
        list.add(0, entry.copy(updatedAt = System.currentTimeMillis()))
        save(list.take(MAX_ENTRIES))
    }

    fun clear() = save(emptyList())
}
