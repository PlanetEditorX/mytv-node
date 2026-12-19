package top.yogiczy.mytv.core.data.entities.vod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodSkipRulesTest {

    private fun markers(
        introStart: Long = 0L,
        introEnd: Long = 0L,
        outroStart: Long = 0L,
    ) = VodSkipMarkers(
        key = "k",
        introStartMs = introStart,
        introEndMs = introEnd,
        outroStartMs = outroStart,
    )

    @Test
    fun `no markers never skips`() {
        assertNull(VodSkipRules.introTarget(10_000L, null))
        assertNull(VodSkipRules.introTarget(10_000L, markers()))
        assertFalse(VodSkipRules.shouldSkipOutro(10_000L, null))
        assertFalse(VodSkipRules.shouldSkipOutro(10_000L, markers()))
    }

    @Test
    fun `intro skips only inside marked range`() {
        val m = markers(introStart = 60_000L, introEnd = 90_000L)
        assertNull(VodSkipRules.introTarget(59_999L, m))
        assertEquals(90_000L, VodSkipRules.introTarget(60_000L, m))
        assertEquals(90_000L, VodSkipRules.introTarget(89_999L, m))
        assertNull(VodSkipRules.introTarget(90_000L, m))
    }

    @Test
    fun `intro start zero means skip from beginning`() {
        val m = markers(introEnd = 90_000L)
        assertEquals(90_000L, VodSkipRules.introTarget(0L, m))
        assertEquals(90_000L, VodSkipRules.introTarget(1_000L, m))
    }

    @Test
    fun `incomplete intro marker does not skip`() {
        val onlyStart = markers(introStart = 30_000L)
        assertNull(VodSkipRules.introTarget(31_000L, onlyStart))
    }

    @Test
    fun `outro skips at or after marker`() {
        val m = markers(outroStart = 1_200_000L)
        assertFalse(VodSkipRules.shouldSkipOutro(1_199_999L, m))
        assertTrue(VodSkipRules.shouldSkipOutro(1_200_000L, m))
        assertTrue(VodSkipRules.shouldSkipOutro(1_400_000L, m))
    }

    @Test
    fun `blank markers are treated as empty`() {
        val m = VodSkipMarkers(key = "k")
        assertTrue(m.isEmpty)
        assertFalse(m.hasIntro)
        assertFalse(m.hasOutro)
    }

    @Test
    fun `partial marker is not empty so it is persisted`() {
        assertFalse(markers(introStart = 5_000L).isEmpty)
        assertFalse(markers(introEnd = 5_000L).isEmpty)
        assertFalse(markers(outroStart = 5_000L).isEmpty)
    }
}
