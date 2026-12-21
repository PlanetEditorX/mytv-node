package top.yogiczy.mytv.tv.ui.screen.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType

class SearchRelevanceTest {

    private fun item(title: String) = VodItem(
        id = title,
        title = title,
        type = VodType.TV,
    )

    @Test
    fun `中文关键词命中置顶并过滤无关项`() {
        val items = listOf(
            item("无关剧集"),
            item("狂飙之风云再起"),
            item("狂飙"),
        )
        val result = SearchRelevance.rank("狂飙", items)
        assertEquals(2, result.matchedCount)
        assertEquals("狂飙", result.items.first().title)
        // 仅 2 条匹配：只置顶，不删其它项
        assertEquals(3, result.items.size)
    }

    @Test
    fun `拼音全拼命中中文标题`() {
        assertTrue(SearchRelevance.matchesPinyin("狂飙", "kuangbiao"))
        assertTrue(SearchRelevance.matchesPinyin("狂飙", "kuang"))
    }

    @Test
    fun `拼音首字母命中中文标题`() {
        assertTrue(SearchRelevance.matchesPinyin("狂飙", "kb"))
        assertTrue(SearchRelevance.matchesPinyin("狂飙之风云再起", "kb"))
    }

    @Test
    fun `英文关键词走包含匹配`() {
        assertEquals(1, SearchRelevance.score("Avatar 阿凡达", "avatar"))
        assertEquals(2, SearchRelevance.score("影视 Avatar 阿凡达", "avatar"))
        assertEquals(0, SearchRelevance.score("avatar", "avatar"))
    }

    @Test
    fun `完全不相关时回退原列表`() {
        val items = listOf(item("梅菲尔女巫"), item("广州风云"))
        val result = SearchRelevance.rank("zzzz", items)
        assertTrue(result.fallback)
        assertEquals(0, result.matchedCount)
        assertEquals(items, result.items)
    }

    @Test
    fun `匹配三条以上只保留匹配项`() {
        val items = listOf(
            item("狂飙"),
            item("狂飙人生"),
            item("狂飙之风云再起"),
            item("无关剧集"),
        )
        val result = SearchRelevance.rank("狂飙", items)
        assertEquals(3, result.matchedCount)
        assertEquals(3, result.items.size)
        assertTrue(result.items.none { it.title == "无关剧集" })
    }
}
