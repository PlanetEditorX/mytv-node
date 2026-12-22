package top.yogiczy.mytv.tv.ui.screensold.channelline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.utils.Configs.LineSortPolicy

/**
 * 线路排序策略单测。
 *
 * 需求（用户口径）：
 * - 画质优先（默认）：1080p低延迟 → 网页 → 1080p高延迟 → 720p低延迟 → 720p高延迟
 * - 延迟优先：完全按延迟升序，网页线路最后
 */
class ChannelLineSorterTest {

    private fun line(url: String, name: String? = null) = ChannelLine(url = url, name = name)

    private fun record(url: String, height: Int, latencyMs: Long) {
        LineQualityCache.record(
            line(url),
            LineQuality(url = url, latencyMs = latencyMs, height = height),
        )
    }

    @Before
    fun setUp() {
        LineQualityCache.clear()
    }

    @Test
    fun qualityFirstOrderPutsWebviewAfterFast1080() {
        val l1080Fast = line("http://a/1080fast.m3u8")
        val l1080Slow = line("http://b/1080slow.m3u8")
        val l720Fast = line("http://c/720fast.m3u8")
        val webview = line("webview://https://tv.cctv.com/live/cctv2/")
        val lines = listOf(l1080Slow, l720Fast, webview, l1080Fast)

        // 两条 1080 稳定记录过延迟：fast 300ms、slow 2000ms
        record(l1080Fast.url, 1080, 300)
        record(l1080Slow.url, 1080, 2000)
        record(l720Fast.url, 720, 150)

        val ordered = ChannelLineSorter.sort(lines, LineSortPolicy.QUALITY).map { it.url }

        assertEquals(
            listOf(l1080Fast.url, webview.url, l1080Slow.url, l720Fast.url),
            ordered,
        )
    }

    @Test
    fun latencyFirstIgnoresQualityAndPutsWebviewLast() {
        val l1080Fast = line("http://a/1080fast.m3u8")
        val l1080Slow = line("http://b/1080slow.m3u8")
        val l720Fast = line("http://c/720fast.m3u8")
        val webview = line("webview://https://tv.cctv.com/live/cctv2/")
        val lines = listOf(l1080Slow, webview, l720Fast, l1080Fast)

        record(l1080Fast.url, 1080, 300)
        record(l1080Slow.url, 1080, 2000)
        record(l720Fast.url, 720, 150)

        val ordered = ChannelLineSorter.sort(lines, LineSortPolicy.LATENCY).map { it.url }

        assertEquals(
            listOf(l720Fast.url, l1080Fast.url, l1080Slow.url, webview.url),
            ordered,
        )
    }

    @Test
    fun webviewIsNotFirstWhenNothingMeasured() {
        val straight1 = line("http://a/1.m3u8")
        val straight2 = line("http://b/2.m3u8")
        val webview = line("webview://https://tv.cctv.com/live/cctv2/")
        val lines = listOf(webview, straight1, straight2)

        val ordered = ChannelLineSorter.sort(lines, LineSortPolicy.QUALITY).map { it.url }

        assertNotEquals(webview.url, ordered.first())
        assertEquals(webview.url, ordered.last())
    }

    @Test
    fun stableOrderKeepsSourceOrderOnTies() {
        val a = line("http://a/1.m3u8")
        val b = line("http://b/2.m3u8")
        val c = line("http://c/3.m3u8")
        val lines = listOf(a, b, c)

        assertEquals(
            listOf(a.url, b.url, c.url),
            ChannelLineSorter.sort(lines, LineSortPolicy.QUALITY).map { it.url },
        )
        assertEquals(
            listOf(a.url, b.url, c.url),
            ChannelLineSorter.sort(lines, LineSortPolicy.LATENCY).map { it.url },
        )
    }

    @Test
    fun bestIndexFollowsPolicyAndSkipsUnmeasuredNoise() {
        val l1080Fast = line("http://a/1080fast.m3u8")
        val l1080Slow = line("http://b/1080slow.m3u8")
        val l720Fast = line("http://c/720fast.m3u8")
        val lines = listOf(l1080Slow, l720Fast, l1080Fast)
        record(l1080Fast.url, 1080, 300)
        record(l1080Slow.url, 1080, 2000)
        record(l720Fast.url, 720, 150)

        assertEquals(
            2,
            ChannelLineSorter.bestIndex(lines, listOf(0, 1, 2), LineSortPolicy.QUALITY),
        )
        assertEquals(
            1,
            ChannelLineSorter.bestIndex(lines, listOf(0, 1, 2), LineSortPolicy.LATENCY),
        )
    }
}
