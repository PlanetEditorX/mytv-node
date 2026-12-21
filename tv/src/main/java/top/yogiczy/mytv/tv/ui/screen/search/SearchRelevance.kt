package top.yogiczy.mytv.tv.ui.screen.search

import com.github.promeg.pinyinhelper.Pinyin
import top.yogiczy.mytv.core.data.entities.vod.VodItem

/**
 * 搜索结果的本地相关性打分（不依赖 Compose，方便单测）。
 *
 * 只做展示层排序/过滤，不改变 [top.yogiczy.mytv.core.data.repositories.vod.VodCatalog.search] 的返回契约：
 * - 有 3 条以上匹配：只展示匹配项（按相关度排序）
 * - 有 1~2 条匹配：匹配项置顶，其余保留
 * - 一条都不匹配：保留原列表，由 UI 标注「相关推荐」
 */
object SearchRelevance {
    const val UNMATCHED = Int.MAX_VALUE

    data class Result(
        val items: List<VodItem>,
        val matchedCount: Int,
        val fallback: Boolean,
    )

    fun rank(keyword: String, items: List<VodItem>): Result {
        if (items.isEmpty()) return Result(emptyList(), 0, false)
        val query = normalize(keyword)
        if (query.isEmpty()) return Result(items, 0, false)

        val scored = items.map { item ->
            item to score(item.title, query)
        }
        val sorted = scored.sortedBy { it.second }
        val matched = scored.count { it.second != UNMATCHED }
        val visible = when {
            matched == 0 -> items
            matched >= 3 -> sorted.filter { it.second != UNMATCHED }.map { it.first }
            else -> sorted.map { it.first }
        }
        return Result(visible, matched, matched == 0)
    }

    /** 0 完全一致 / 1 前缀 / 2 包含 / 3 拼音 / UNMATCHED 不相关 */
    fun score(rawTitle: String, normalizedQuery: String): Int {
        val title = normalize(rawTitle)
        return when {
            title.isEmpty() -> UNMATCHED
            title == normalizedQuery -> 0
            title.startsWith(normalizedQuery) -> 1
            title.contains(normalizedQuery) -> 2
            matchesPinyin(rawTitle, normalizedQuery) -> 3
            else -> UNMATCHED
        }
    }

    fun normalize(text: String): String = buildString(text.length) {
        for (raw in text) {
            val ch = when {
                raw == '\u3000' -> ' '
                raw in '\uFF01'..'\uFF5E' -> (raw.code - 0xFEE0).toChar()
                else -> raw
            }
            if (!ch.isWhitespace()) append(ch.lowercaseChar())
        }
    }

    fun matchesPinyin(rawTitle: String, normalizedQuery: String): Boolean {
        if (normalizedQuery.length < 2) return false
        // 中文关键词已由「标题包含」判定覆盖，这里只处理拼音 / 首字母输入
        if (normalizedQuery.any { it.code in 0x4E00..0x9FFF }) return false

        val full = StringBuilder(rawTitle.length * 2)
        val initials = StringBuilder(rawTitle.length)
        for (ch in rawTitle) {
            when {
                Pinyin.isChinese(ch) -> {
                    val pinyin = Pinyin.toPinyin(ch).lowercase()
                    full.append(pinyin)
                    pinyin.firstOrNull()?.let { initials.append(it) }
                }

                ch.isLetterOrDigit() -> {
                    val lower = ch.lowercaseChar()
                    full.append(lower)
                    initials.append(lower)
                }
            }
        }
        if (full.isEmpty()) return false
        return full.contains(normalizedQuery) ||
            initials.startsWith(normalizedQuery) ||
            initials.contains(normalizedQuery)
    }
}
