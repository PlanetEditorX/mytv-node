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

    @Test
    fun pickCandidateAllowsUnknownExternalLineWhenCurrentIsLowPreview() {
        val preview = line("http://127.0.0.1:1905/608807420", "咪咕")
        val unknownExternal = line("http://cdn/tsfile/live/0013_1.m3u8")
        val low = line("http://cdn/720.m3u8", "720")
        val lines = listOf(preview, low, unknownExternal)

        // 未知清晰度的外部线路可能是 1080（由探针实测高度把关），应能被选中；明确 720 的不算高清候选
        assertEquals(2, PreviewPromotePolicy.pickCandidate(lines, currentIdx = 0))
    }

    @Test
    fun pickCandidatePrefersPreviouslyPlayableLine() {
        val preview = line("http://127.0.0.1:1905/608807420", "咪咕")
        val hd = line("http://a/1080.m3u8", "1080")
        val unknownPlayable = line("http://b/tsfile/live/0013_1.m3u8")
        val lines = listOf(preview, hd, unknownPlayable)

        // 虽然后面有明确 1080 线路，但该频道曾经播通过未知清晰度线路，优先试它避免先踩坏线
        assertEquals(
            2,
            PreviewPromotePolicy.pickCandidate(
                lines = lines,
                currentIdx = 0,
                preferredUrls = setOf(unknownPlayable.url),
            ),
        )
        assertEquals(1, PreviewPromotePolicy.pickCandidate(lines, currentIdx = 0))
    }

    @Test
    fun lowResFallbackClassifiesOnly720And480DirectLines() {
        val preview = line("http://127.0.0.1:1905/608807420", "咪咕")
        val hd = line("http://a/1080.m3u8", "1080")
        val hd720 = line("http://b/720.m3u8", "720")
        val hd480 = line("http://c/480.m3u8", "480")
        val webview = line("webview://https://tv.cctv.com/live/cctv1/", "480")

        assertFalse(PreviewPromotePolicy.isLowResFallback(preview))
        assertFalse(PreviewPromotePolicy.isLowResFallback(hd))
        assertTrue(PreviewPromotePolicy.isLowResFallback(hd720))
        assertTrue(PreviewPromotePolicy.isLowResFallback(hd480))
        assertFalse(PreviewPromotePolicy.isLowResFallback(webview))
    }

    @Test
    fun autoSwitchPoolHoldsLowResUntilPreferredTried() {
        val preview = line("http://127.0.0.1:1905/608807420", "咪咕")
        val hd = line("http://a/1080.m3u8", "1080")
        val low480 = line("http://c/480.m3u8", "480")
        val low720 = line("http://b/720.m3u8", "720")
        val webview = line("webview://https://tv.cctv.com/live/cctv1/", "1080")
        val lines = listOf(preview, hd, low480, low720, webview)

        // 预览源与 1080 源都还没试过：只看它们，低清兜底先不放出来
        assertEquals(
            listOf(0, 1),
            PreviewPromotePolicy.autoSwitchCandidatePool(
                lines = lines,
                tried = setOf(0),
                holdLowRes = true,
            ),
        )

        // 预览源与 1080 源都试过仍失败：才放出低清兜底，720（3）优先于 480（2）
        assertEquals(
            listOf(0, 1, 3, 2),
            PreviewPromotePolicy.autoSwitchCandidatePool(
                lines = lines,
                tried = setOf(0, 1),
                holdLowRes = true,
            ),
        )

        // 关闭兜底分档：保持原有顺序（含所有直连线路）
        assertEquals(
            listOf(0, 1, 2, 3),
            PreviewPromotePolicy.autoSwitchCandidatePool(
                lines = lines,
                tried = setOf(0),
                holdLowRes = false,
            ),
        )
    }

    @Test
    fun autoSwitchPoolReturnsAllWhenOnlyLowResLinesExist() {
        val low720 = line("http://b/720.m3u8", "720")
        val low480 = line("http://c/480.m3u8", "480")
        val lines = listOf(low720, low480)

        assertEquals(
            listOf(0, 1),
            PreviewPromotePolicy.autoSwitchCandidatePool(
                lines = lines,
                tried = setOf(0),
                holdLowRes = true,
            ),
        )
    }
}
