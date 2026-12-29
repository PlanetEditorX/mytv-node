package top.yogiczy.mytv.core.data.repositories.vod

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.yogiczy.mytv.core.data.entities.vod.VodSource

class TvBoxVodRepositoryLivesTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun parsesUrlLivesAndInlineChannels() = runBlocking {
        val file = temp.newFile("tvbox.json")
        file.writeText(
            """
            {
              "sites": [],
              "lives": [
                {"name": "远程直播", "url": "http://example.com/live.m3u"},
                {
                  "group": "内联直播",
                  "channels": [
                    {"name": "CCTV-1", "urls": ["http://a/1.m3u8", "http://a/2.m3u8"]},
                    {"name": "CCTV-2", "url": "http://b/2.m3u8"}
                  ]
                }
              ]
            }
            """.trimIndent()
        )
        val lives = TvBoxVodRepository.loadLives(
            VodSource(name = "测试点播", url = file.path, isLocal = true),
            cacheTime = 0,
        )

        assertEquals(2, lives.size)
        assertEquals("远程直播", lives[0].name)
        assertEquals("http://example.com/live.m3u", lives[0].url)
        assertEquals("内联直播", lives[1].name)
        assertTrue(lives[1].isLocal)
        val m3u = lives[1].content.orEmpty()
        assertTrue(m3u.startsWith("#EXTM3U"))
        assertTrue(m3u.contains("CCTV-1\nhttp://a/1.m3u8"))
        assertTrue(m3u.contains("CCTV-2\nhttp://b/2.m3u8"))
    }

    @Test
    fun ignoresInvalidLivesEntriesWithoutCrashing() = runBlocking {
        val file = temp.newFile("tvbox-empty.json")
        file.writeText("""{"sites":[],"lives":[{"name":"坏源","url":"ftp://bad"},{"name":"空条目"}]}""")
        val lives = TvBoxVodRepository.loadLives(
            VodSource(name = "测试点播", url = file.path, isLocal = true),
            cacheTime = 0,
        )
        assertTrue(lives.isEmpty())
    }
}
