package top.yogiczy.mytv.core.data.repositories.vod

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索回退豆瓣的判定：采集站忽略关键词时会原样返回最新列表，
 * 这种结果一条都对不上关键词，必须回退豆瓣搜索。
 */
class VodCatalogSearchRelevanceTest {

    @Test
    fun `采集站原样返回无关列表时判定为不相关`() {
        val junk = listOf("梅菲尔女巫第三季", "广州风云", "听，谁在唱歌2")
        assertFalse(VodCatalog.hasRelevantHits(junk, "Avatar"))
    }

    @Test
    fun `标题包含关键词时判定为相关`() {
        val hits = listOf("狂飙", "狂飙人生", "无关剧集")
        assertTrue(VodCatalog.hasRelevantHits(hits, "狂飙"))
    }

    @Test
    fun `忽略空格与全角标点后仍能匹配`() {
        assertTrue(VodCatalog.hasRelevantHits(listOf("狂 飙"), "狂飙"))
        assertTrue(VodCatalog.hasRelevantHits(listOf("Avatar（阿凡达）"), "avatar"))
    }

    @Test
    fun `空关键词不触发回退判定为不相关`() {
        assertFalse(VodCatalog.hasRelevantHits(listOf("狂飙"), "  "))
    }
}
