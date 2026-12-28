package top.yogiczy.mytv.tv.ui.screensold.channelline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine

/**
 * 后台预播转正策略单测。
 *
 * - 候选筛选：只挑比当前更清晰的 1080 档直连线路，跳过冷却与网页线路；
 * - 稳定计时：连续健康达到 30s 才算稳定，中途任何异常清零重计。
 */
class PreviewPromotePolicyTest {

    private fun line(url: String, name: String? = null) = ChannelLine(url = url, name = name)

    @Before
    fun setUp() {
        LineQualityCache.clear()
    }

    @Test
    fun pickCandidatePrefers1080AndSkipsWebviewAndCooling() {
        val preview = line("http://127.0.0.1:1905/608807420", "咪咕")
        val hd1 = line("http://a/1080-1.m3u8", "1080")
        val hd2 = line("http://b/1080-2.m3u8", "1080")
        val low = line("http://c/720.m3u8", "720")
        val webview = line("webview://https://tv.cctv.com/live/", "1080")
        val lines = listOf(preview, hd1, hd2, low, webview)

        // hd1 失败冷却中，应被跳过；hd2 可用
        LineQualityCache.markFailure(hd1.url)

        assertEquals(2, PreviewPromotePolicy.pickCandidate(lines, currentIdx = 0))
    }

    @Test
    fun pickCandidateReturnsNullWhenCurrentAlready1080() {
        val hd = line("http://a/1080.m3u8", "1080")
        val hd2 = line("http://b/1080-2.m3u8", "1080")
        val lines = listOf(hd, hd2)

        assertNull(PreviewPromotePolicy.pickCandidate(lines, currentIdx = 0))
    }

    @Test
    fun pickCandidateReturnsNullWhenNo1080Candidate() {
        val preview = line("http://127.0.0.1:1905/608807420", "咪咕")
        val low = line("http://c/720.m3u8", "720")
        val lines = listOf(preview, low)

        assertNull(PreviewPromotePolicy.pickCandidate(lines, currentIdx = 0))
    }

    @Test
    fun stabilityRequiresContinuousHealthyWindow() {
        val tracker = StabilityTracker(requiredMs = 30_000L)

        assertFalse(tracker.update(nowMs = 0L, healthy = true))
        assertFalse(tracker.update(nowMs = 29_999L, healthy = true))
        assertTrue(tracker.update(nowMs = 30_000L, healthy = true))

        // 中途一次不健康：清零，重新计时
        assertFalse(tracker.update(nowMs = 31_000L, healthy = false))
        assertFalse(tracker.update(nowMs = 32_000L, healthy = true))
        assertFalse(tracker.update(nowMs = 61_999L, healthy = true))
        assertTrue(tracker.update(nowMs = 62_000L, healthy = true))
    }
}
