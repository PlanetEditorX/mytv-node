package top.yogiczy.mytv.core.data.repositories.vod

import kotlinx.serialization.Serializable
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.File

/**
 * 「这部片在哪个源上能播」的记忆。
 *
 * 用户不关心具体哪个采集站出画，只关心点了就能看；所以把探测/播放成功过的源记下来，
 * 下次打开同一部片优先用它，避免每次都把十几个源从头测一遍。
 *
 * - 成功记录 24 小时内优先；7 天后清掉
 * - 失败记录做冷却（10 分钟 × 失败次数，上限 60 分钟），冷却期内不优先尝试
 */
object VodSourceMemory {
    private val log = Logger.create("VodSourceMemory")

    private const val SUCCESS_PREFER_MS = 24L * 60L * 60L * 1000L
    private const val ENTRY_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val FAIL_COOLDOWN_BASE_MS = 10L * 60L * 1000L
    private const val FAIL_COOLDOWN_MAX_MS = 60L * 60L * 1000L

    @Serializable
    data class Entry(
        val key: String = "",
        val title: String = "",
        val type: String = "",
        val sourceName: String = "",
        val siteName: String = "",
        val lastSuccessAt: Long = 0L,
        val lastFailAt: Long = 0L,
        val failCount: Int = 0,
        val episodeCount: Int = 0,
        val latencyMs: Long = 0L,
    )

    @Serializable
    private data class Store(val entries: List<Entry> = emptyList())

    private val mutex = Any()
    private var loaded = false
    private val entries = LinkedHashMap<String, Entry>()

    /** 测试钩子：允许替换存储目录与时钟（生产默认走 Globals.fileDir / 系统时间） */
    @Volatile
    internal var storageDirOverride: File? = null

    @Volatile
    internal var clock: () -> Long = { System.currentTimeMillis() }

    internal fun resetForTest(dir: File?) {
        synchronized(mutex) {
            storageDirOverride = dir
            entries.clear()
            loaded = true
            if (dir != null) save()
        }
    }

    private fun file(): File = File(storageDirOverride ?: Globals.fileDir, "vod_source_memory.json")

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        runCatching {
            val f = file()
            if (!f.isFile) return@runCatching
            val store = Globals.json.decodeFromString(Store.serializer(), f.readText())
            store.entries.forEach { entries[it.key] = it }
        }.onFailure { log.w("读取源记忆失败", it) }
    }

    private fun save() = runCatching {
        val store = Store(entries.values.toList())
        file().writeText(Globals.json.encodeToString(Store.serializer(), store))
    }.onFailure { log.w("写入源记忆失败", it) }

    private fun entryKey(title: String, type: VodType, result: VodPlayResult): String =
        "${type.name}|${normalizeTitle(title)}|${result.sourceName}|${result.siteName}"

    private fun normalizeTitle(text: String): String = text.replace(Regex("[\\s\\p{Punct}，。、·：；（）()【】《》]+"), "").lowercase()

    /** 数字越小越优先：0 近期成功 / 1 久远成功 / 2 未知 / 3 冷却中 */
    fun rank(title: String, type: VodType, result: VodPlayResult): Int {
        synchronized(mutex) { ensureLoaded() }
        val now = clock()
        val entry = synchronized(mutex) { entries[entryKey(title, type, result)] } ?: return 2
        val cooling = entry.lastFailAt > entry.lastSuccessAt &&
            now - entry.lastFailAt < cooldownMs(entry.failCount)
        return when {
            cooling -> 3
            entry.lastSuccessAt > 0 && now - entry.lastSuccessAt <= SUCCESS_PREFER_MS -> 0
            entry.lastSuccessAt > 0 -> 1
            else -> 2
        }
    }

    fun recordSuccess(title: String, type: VodType, result: VodPlayResult, latencyMs: Long) {
        val key = entryKey(title, type, result)
        synchronized(mutex) {
            ensureLoaded()
            val old = entries[key]
            entries[key] = Entry(
                key = key,
                title = title,
                type = type.name,
                sourceName = result.sourceName,
                siteName = result.siteName,
                lastSuccessAt = clock(),
                lastFailAt = old?.lastFailAt ?: 0L,
                failCount = 0,
                episodeCount = result.lines.maxOfOrNull { it.episodes.size } ?: 0,
                latencyMs = latencyMs,
            )
            prune()
            save()
        }
    }

    fun recordFailure(title: String, type: VodType, result: VodPlayResult) {
        val key = entryKey(title, type, result)
        synchronized(mutex) {
            ensureLoaded()
            val old = entries[key]
            entries[key] = Entry(
                key = key,
                title = title,
                type = type.name,
                sourceName = result.sourceName,
                siteName = result.siteName,
                lastSuccessAt = old?.lastSuccessAt ?: 0L,
                lastFailAt = clock(),
                failCount = (old?.failCount ?: 0) + 1,
                episodeCount = old?.episodeCount ?: 0,
                latencyMs = old?.latencyMs ?: 0L,
            )
            prune()
            save()
        }
    }

    /** 按记忆排序：近期成功的源排前面，冷却中的源排最后 */
    fun sort(title: String, type: VodType, results: List<VodPlayResult>): List<VodPlayResult> =
        results.sortedBy { rank(title, type, it) }

    fun clear() {
        synchronized(mutex) {
            entries.clear()
            loaded = true
            save()
        }
    }

    fun debugSnapshot(): List<Entry> = synchronized(mutex) {
        ensureLoaded()
        entries.values.toList()
    }

    private fun cooldownMs(failCount: Int): Long =
        (FAIL_COOLDOWN_BASE_MS * failCount.coerceAtLeast(1)).coerceAtMost(FAIL_COOLDOWN_MAX_MS)

    private fun prune() {
        val now = clock()
        entries.entries.removeAll { (_, e) ->
            val last = maxOf(e.lastSuccessAt, e.lastFailAt)
            last > 0 && now - last > ENTRY_TTL_MS
        }
    }
}
