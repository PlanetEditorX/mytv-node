package top.yogiczy.mytv.core.data.utils

import com.github.promeg.pinyinhelper.Pinyin
import top.yogiczy.mytv.core.data.entities.vod.VodItem

/**
 * 鎼滅储缁撴灉鐨勬湰鍦扮浉鍏虫€ф墦鍒嗭紙涓嶄緷璧?Compose锛屾柟渚垮崟娴嬶級銆? *
 * 鍙仛灞曠ず灞傛帓搴?杩囨护锛屼笉鏀瑰彉 [top.yogiczy.mytv.core.data.repositories.vod.VodCatalog.search] 鐨勮繑鍥炲绾︼細
 * - 鏈?3 鏉′互涓婂尮閰嶏細鍙睍绀哄尮閰嶉」锛堟寜鐩稿叧搴︽帓搴忥級
 * - 鏈?1~2 鏉″尮閰嶏細鍖归厤椤圭疆椤讹紝鍏朵綑淇濈暀
 * - 涓€鏉￠兘涓嶅尮閰嶏細淇濈暀鍘熷垪琛紝鐢?UI 鏍囨敞銆岀浉鍏虫帹鑽愩€? */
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

    /** 0 瀹屽叏涓€鑷?/ 1 鍓嶇紑 / 2 鍖呭惈 / 3 鎷奸煶 / UNMATCHED 涓嶇浉鍏?*/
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
        // 涓枃鍏抽敭璇嶅凡鐢便€屾爣棰樺寘鍚€嶅垽瀹氳鐩栵紝杩欓噷鍙鐞嗘嫾闊?/ 棣栧瓧姣嶈緭鍏?        if (normalizedQuery.any { it.code in 0x4E00..0x9FFF }) return false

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

