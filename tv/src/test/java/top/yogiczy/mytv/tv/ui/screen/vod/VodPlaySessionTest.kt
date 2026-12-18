package top.yogiczy.mytv.tv.ui.screen.vod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.vod.VodEpisode
import top.yogiczy.mytv.core.data.entities.vod.VodPlayLine
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult

class VodPlaySessionTest {

    private fun line(name: String, prefix: String, episodes: Int = 3) = VodPlayLine(
        name = name,
        episodes = (0 until episodes).map { index ->
            VodEpisode(
                name = "第${index + 1}集",
                url = "$prefix-ep$index.m3u8",
                index = index,
            )
        },
    )

    private fun result(sourceName: String, siteName: String, vararg lines: VodPlayLine) = VodPlayResult(
        sourceName = sourceName,
        siteName = siteName,
        vodId = "$siteName-1",
        name = "测试剧",
        lines = lines.toList(),
    )

    @Test
    fun alternatesFor_keepsOnlyCurrentEpisode() {
        val results = listOf(
            result(
                "光速资源", "光速资源",
                line("gsm3u8", "gsm"),
                line("gsyun", "gsy"),
            ),
            result("U酷资源", "U酷资源", line("uku", "uku")),
        )

        val alternates = VodPlaySession.alternatesFor(
            results = results,
            selectedIndex = 0,
            currentUrl = "gsm-ep1.m3u8",
            episodeIndex = 1,
            episodeName = "第2集",
        )

        assertEquals(2, alternates.size)
        assertTrue(alternates.all { it.episodeIndex == 1 })
        assertTrue(alternates.all { it.episodeName == "第2集" })
        assertEquals(listOf("gsy-ep1.m3u8", "uku-ep1.m3u8"), alternates.map { it.url })
        assertFalse(alternates.any { it.url.endsWith("-ep0.m3u8") })
    }

    @Test
    fun upNextFor_onlyFutureEpisodes_andAlternatesStayOnEachEpisode() {
        val results = listOf(
            result(
                "光速资源", "光速资源",
                line("gsm3u8", "gsm"),
                line("gsyun", "gsy"),
            ),
            result("U酷资源", "U酷资源", line("uku", "uku")),
        )

        val upNext = VodPlaySession.upNextFor(
            result = results[0],
            lineName = "gsm3u8",
            episodeIndex = 0,
            results = results,
            selectedIndex = 0,
        )

        assertEquals(listOf(1, 2), upNext.map { it.episodeIndex })
        upNext.forEach { next ->
            assertTrue(next.alternates.isNotEmpty())
            assertTrue(next.alternates.all { it.episodeIndex == next.episodeIndex })
            assertFalse(next.alternates.any { it.url == next.url })
        }
    }

    @Test
    fun alternatesFor_includesAllLinesOfOtherSites_forSiteGrouping() {
        val results = listOf(
            result("360资源", "360资源", line("360zy", "360")),
            result(
                "光速资源", "光速资源",
                line("gsm3u8", "gsm"),
                line("gsyun", "gsy"),
            ),
        )

        val alternates = VodPlaySession.alternatesFor(
            results = results,
            selectedIndex = 0,
            currentUrl = "360-ep1.m3u8",
            episodeIndex = 1,
            episodeName = "第2集",
        )

        assertEquals(2, alternates.size)
        assertTrue(alternates.all { it.sourceName == "光速资源" && it.episodeIndex == 1 })
        val requests = listOf(
            VodPlayRequest(
                historyKey = "k", vodId = "1", typeKey = "ANIME", title = "测试剧", poster = "",
                sourceName = "360资源", siteName = "360资源", lineName = "360zy",
                episodeName = "第2集", episodeIndex = 1, url = "360-ep1.m3u8",
            ),
        ) + alternates.map { alt ->
            VodPlayRequest(
                historyKey = "k", vodId = "1", typeKey = "ANIME", title = "测试剧", poster = "",
                sourceName = alt.sourceName, siteName = alt.siteName, lineName = alt.lineName,
                episodeName = alt.episodeName, episodeIndex = alt.episodeIndex, url = alt.url,
            )
        }
        val options = VodPlaySession.sourceOptions(requests)
        assertEquals(2, options.size)
        assertEquals("光速资源 · gsm3u8 / gsyun", options[1].label)
    }

    @Test
    fun sourceOptions_mergesSameSiteLinesIntoOneItem() {
        val requests = listOf(
            VodPlayRequest(
                historyKey = "k", vodId = "1", typeKey = "ANIME", title = "测试剧", poster = "",
                sourceName = "光速资源", siteName = "光速资源", lineName = "gsm3u8",
                episodeName = "第2集", episodeIndex = 1, url = "gsm-ep1.m3u8",
            ),
            VodPlayRequest(
                historyKey = "k", vodId = "1", typeKey = "ANIME", title = "测试剧", poster = "",
                sourceName = "光速资源", siteName = "光速资源", lineName = "gsyun",
                episodeName = "第2集", episodeIndex = 1, url = "gsy-ep1.m3u8",
            ),
            VodPlayRequest(
                historyKey = "k", vodId = "1", typeKey = "ANIME", title = "测试剧", poster = "",
                sourceName = "U酷资源", siteName = "U酷资源", lineName = "uku",
                episodeName = "第2集", episodeIndex = 1, url = "uku-ep1.m3u8",
            ),
        )

        val options = VodPlaySession.sourceOptions(requests)

        assertEquals(2, options.size)
        assertEquals("光速资源 · gsm3u8 / gsyun", options[0].label)
        assertEquals(listOf(0, 1), options[0].indices)
        assertEquals("U酷资源 · uku", options[1].label)
        assertEquals(1, VodPlaySession.primaryIndexFor(options[0], currentIndex = 1))
        assertEquals(0, VodPlaySession.primaryIndexFor(options[0], currentIndex = 2))
    }

    @Test
    fun playNextEpisode_panelNeverContainsPreviousEpisode() {
        val results = listOf(
            result(
                "光速资源", "光速资源",
                line("gsm3u8", "gsm"),
                line("gsyun", "gsy"),
            ),
            result("U酷资源", "U酷资源", line("uku", "uku")),
        )
        val current = VodPlaySession.from(
            result = results[0],
            historyKey = "k", vodId = "1", typeKey = "ANIME", title = "测试剧", poster = "",
            lineName = "gsm3u8",
            episode = results[0].lines[0].episodes[0],
            startPositionMs = 0L,
            alternates = VodPlaySession.alternatesFor(results, 0, "gsm-ep0.m3u8", 0, "第1集"),
            upNext = VodPlaySession.upNextFor(results[0], "gsm3u8", 0, results, 0),
        )
        val next = current.upNext.first() // 第2集
        val nextRequest = current.copy(
            url = next.url,
            sourceName = next.sourceName,
            siteName = next.siteName,
            lineName = next.lineName,
            episodeName = next.episodeName,
            episodeIndex = next.episodeIndex,
            startPositionMs = 0L,
            alternates = emptyList(),
            upNext = current.upNext.drop(1),
        )
        // 模拟 playUpNext：只保留这一集与它的替代线路
        val panelRequests = listOf(nextRequest) + next.alternates.map { alt ->
            nextRequest.copy(
                url = alt.url,
                sourceName = alt.sourceName,
                siteName = alt.siteName,
                lineName = alt.lineName,
                episodeName = alt.episodeName,
                episodeIndex = alt.episodeIndex,
                alternates = emptyList(),
            )
        }

        assertTrue(panelRequests.all { it.episodeIndex == 1 })
        assertTrue(panelRequests.none { it.url.endsWith("-ep0.m3u8") })
        val options = VodPlaySession.sourceOptions(panelRequests)
        assertEquals(2, options.size)
        assertEquals("光速资源 · gsm3u8 / gsyun", options[0].label)
    }

    @Test
    fun resumeTargetFor_autoSwitchKeepsProgress() {
        assertEquals(42_000L, VodPlaySession.resumeTargetFor(0L, 0L, 42_000L))
        assertEquals(42_000L, VodPlaySession.resumeTargetFor(3_000L, 0L, 42_000L))
        assertEquals(50_000L, VodPlaySession.resumeTargetFor(50_000L, 0L, 42_000L))
        assertEquals(12_000L, VodPlaySession.resumeTargetFor(0L, 12_000L, 0L))
        assertEquals(0L, VodPlaySession.resumeTargetFor(-5L, 0L, 0L))
    }
}
