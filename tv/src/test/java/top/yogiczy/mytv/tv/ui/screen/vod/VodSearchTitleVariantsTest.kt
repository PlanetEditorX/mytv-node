package top.yogiczy.mytv.tv.ui.screen.vod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.vod.vodSearchTitleVariants

/**
 * 采集站搜索标题变体（葬送的芙莉莲 第二季只剩 1 个源的问题回归）。
 *
 * 实测（190 curl）：`葬送的芙莉莲 第二季` 在 360/非凡/百度/光速 都是 0 条，
 * `葬送的芙莉莲第二季` 每家各命中 1 条（2026）；U酷则相反只认带空格的写法。
 */
class VodSearchTitleVariantsTest {

    @Test
    fun chineseTitleWithSpace_getsCompactAndBaseVariants() {
        val out = vodSearchTitleVariants("葬送的芙莉莲 第二季")
        assertEquals(listOf("葬送的芙莉莲 第二季", "葬送的芙莉莲第二季", "葬送的芙莉莲"), out)
    }

    @Test
    fun japaneseTitleWithSeasonSuffix_getsCompactAndBaseVariants() {
        val out = vodSearchTitleVariants("葬送のフリーレン 第2期")
        assertEquals(listOf("葬送のフリーレン 第2期", "葬送のフリーレン第2期", "葬送のフリーレン"), out)
    }

    @Test
    fun englishTitle_seasonSuffixStripped_butNotCompacted() {
        val out = vodSearchTitleVariants("Frieren: Beyond Journey's End Season 2")
        assertEquals(
            listOf("Frieren: Beyond Journey's End Season 2", "Frieren: Beyond Journey's End"),
            out,
        )
    }

    @Test
    fun titleWithoutSeason_onlyOriginal() {
        assertEquals(listOf("葬送的芙莉莲"), vodSearchTitleVariants("葬送的芙莉莲"))
        assertEquals(listOf("Frieren"), vodSearchTitleVariants("Frieren"))
    }

    @Test
    fun fullWidthSpace_removedInCompactVariant() {
        val out = vodSearchTitleVariants("葬送的芙莉莲\u3000第二季")
        assertTrue(out.contains("葬送的芙莉莲第二季"))
    }

    @Test
    fun shortTitle_getsPrefixTrimmedVariants() {
        val out = vodSearchTitleVariants("超辉夜姬!")
        assertTrue(out.contains("辉夜姬"))
        assertTrue(out.contains("夜姬"))
    }

    @Test
    fun trailingPunctuation_getsTrimmedVariant() {
        assertTrue(vodSearchTitleVariants("超时空辉夜姬!").contains("超时空辉夜姬"))
        assertTrue(vodSearchTitleVariants("超时空辉夜姬！").contains("超时空辉夜姬"))
    }

    @Test
    fun blankTitle_returnsEmpty() {
        assertTrue(vodSearchTitleVariants("   ").isEmpty())
    }
}
