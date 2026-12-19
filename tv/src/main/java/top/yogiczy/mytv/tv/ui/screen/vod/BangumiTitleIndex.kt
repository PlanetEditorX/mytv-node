package top.yogiczy.mytv.tv.ui.screen.vod

import android.content.Context
import com.github.promeg.pinyinhelper.Pinyin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * PandaTv 的标题索引（拼音首字母 → 采集站标题）。
 * 用来把 Bangumi 标题对齐到采集站实际使用的名字，例如
 * 「超辉夜姬」→「超时空辉夜姬」。
 */
object BangumiTitleIndex {
    private data class Entry(val key: String, val title: String, val compact: String)

    @Volatile
    private var entries: List<Entry> = emptyList()

    @Volatile
    private var loaded = false

    suspend fun aliases(context: Context, query: String, limit: Int = 8): List<String> =
        withContext(Dispatchers.IO) {
            load(context)
            val compact = normalize(query)
            val initials = initialsOf(query)
            if (compact.length < 2 || initials.length < 2) return@withContext emptyList()
            val suffix = compact.takeLast(2)

            entries.asSequence()
                .mapNotNull { entry ->
                    val score = when {
                        entry.key == initials -> 100
                        entry.key.endsWith(initials) || initials.endsWith(entry.key) -> 86
                        initials.length >= 3 && entry.key.contains(initials) -> 74
                        compact.length >= 2 && entry.compact.contains(suffix) -> 62
                        compact.length >= 3 && entry.compact.contains(compact.takeLast(3)) -> 70
                        else -> 0
                    }
                    if (score <= 0 || entry.compact == compact) null else score to entry.title
                }
                .sortedByDescending { it.first }
                .map { it.second.trimEnd { ch -> ch in "!！?？.。 " } }
                .filter { it.isNotBlank() }
                .distinct()
                .take(limit)
                .toList()
        }

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val list = ArrayList<Entry>(48_000)
            runCatching {
                context.assets.open("panda-titles.tsv").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (line.isBlank() || line.startsWith("#")) return@forEach
                        val parts = line.split('\t')
                        val title = parts.getOrNull(2)?.trim().orEmpty()
                        if (title.isBlank()) return@forEach
                        val key = (parts.getOrNull(0)?.trim().orEmpty()
                            .ifBlank { parts.getOrNull(1)?.replace("|", "").orEmpty() })
                        if (key.isBlank()) return@forEach
                        list += Entry(key.lowercase(), title, normalize(title))
                    }
                }
            }
            entries = list
            loaded = true
        }
    }

    private fun normalize(text: String): String {
        val builder = StringBuilder(text.length)
        text.lowercase().forEach { ch ->
            if (ch.isLetterOrDigit()) builder.append(ch)
        }
        return builder.toString()
    }

    private fun initialsOf(text: String): String {
        val builder = StringBuilder()
        for (ch in normalize(text)) {
            if (ch.code in 0x3040..0x9FFF) {
                Pinyin.toPinyin(ch.toString(), "").firstOrNull()?.let { builder.append(it.lowercase()) }
            } else {
                builder.append(ch)
            }
        }
        return builder.toString().take(12)
    }
}
