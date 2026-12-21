package top.yogiczy.mytv.core.data.repositories.vod

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.entities.vod.VodType
import java.io.File

class VodSourceMemoryTest {

    private lateinit var dir: File
    private var now = 1_000_000L

    private fun source(name: String) = VodPlayResult(
        sourceName = name,
        siteName = name,
        vodId = "1",
        name = "尼古喵喵",
    )

    @Before
    fun setUp() {
        dir = File(System.getProperty("java.io.tmpdir"), "vod-memory-test-${System.nanoTime()}")
        dir.mkdirs()
        VodSourceMemory.clock = { now }
        VodSourceMemory.resetForTest(dir)
    }

    @After
    fun tearDown() {
        VodSourceMemory.resetForTest(null)
        VodSourceMemory.clock = { System.currentTimeMillis() }
        dir.deleteRecursively()
    }

    @Test
    fun `近期成功的源排第一`() {
        val ok = source("非凡资源")
        val unknown = source("百度资源")
        VodSourceMemory.recordSuccess("尼古喵喵", VodType.ANIME, ok, 0L)

        assertEquals(0, VodSourceMemory.rank("尼古喵喵", VodType.ANIME, ok))
        assertEquals(2, VodSourceMemory.rank("尼古喵喵", VodType.ANIME, unknown))

        val ordered = VodSourceMemory.sort("尼古喵喵", VodType.ANIME, listOf(unknown, ok))
        assertEquals("非凡资源", ordered.first().sourceName)
    }

    @Test
    fun `失败源进入冷却且到点恢复`() {
        val bad = source("红牛资源")
        VodSourceMemory.recordFailure("尼古喵喵", VodType.ANIME, bad)
        VodSourceMemory.recordFailure("尼古喵喵", VodType.ANIME, bad)
        assertEquals(3, VodSourceMemory.rank("尼古喵喵", VodType.ANIME, bad))

        // 两次失败 = 20 分钟冷却；推到 21 分钟后应恢复为「未知」
        now += 21 * 60 * 1000L
        assertEquals(2, VodSourceMemory.rank("尼古喵喵", VodType.ANIME, bad))
    }

    @Test
    fun `成功过的源即使失败过一次仍优先于纯冷却源`() {
        val good = source("非凡资源")
        val bad = source("红牛资源")
        VodSourceMemory.recordSuccess("尼古喵喵", VodType.ANIME, good, 0L)
        VodSourceMemory.recordFailure("尼古喵喵", VodType.ANIME, bad)

        val ordered = VodSourceMemory.sort("尼古喵喵", VodType.ANIME, listOf(bad, good))
        assertEquals("非凡资源", ordered.first().sourceName)
    }

    @Test
    fun `写入后落盘并可重新读取`() {
        VodSourceMemory.recordSuccess("尼古喵喵", VodType.ANIME, source("非凡资源"), 120L)
        val file = File(dir, "vod_source_memory.json")
        assertTrue(file.isFile)
        assertNotNull(VodSourceMemory.debugSnapshot().firstOrNull())
    }
}
