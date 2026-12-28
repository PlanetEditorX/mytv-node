package top.yogiczy.mytv.core.data.utils

import org.junit.Assert.assertEquals
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourcePriority

class ChannelLineOrderingTest {

    private fun line(url: String, source: String) = ChannelLine(url = url, sourceName = source)

    @Test
    fun sourcePriorityPutsHigherPrioritySourceFirstAndKeepsWithinSourceOrder() {
        val lines = listOf(
            line("a1", "源A"),
            line("b1", "内置源"),
            line("a2", "源A"),
            line("b2", "内置源"),
        )
        val priority = IptvSourcePriority(listOf("源A", "内置源"))

        assertEquals(
            listOf("a1", "a2", "b1", "b2"),
            ChannelLineOrdering.reorder(lines, null, priority).map { it.url },
        )
    }

    @Test
    fun manualLineOrderStillOverridesSourcePriority() {
        val lines = listOf(
            line("a1", "源A"),
            line("b1", "内置源"),
            line("a2", "源A"),
        )
        val priority = IptvSourcePriority(listOf("源A", "内置源"))

        assertEquals(
            listOf("a2", "b1", "a1"),
            ChannelLineOrdering.reorder(lines, listOf("a2", "b1"), priority).map { it.url },
        )
    }

    @Test
    fun unlistedSourceRanksAfterListedSources() {
        val priority = IptvSourcePriority(listOf("源A"))

        assertEquals(0, priority.rankOf("源A"))
        assertEquals(Int.MAX_VALUE, priority.rankOf("内置源"))
        assertEquals(Int.MAX_VALUE, priority.rankOf(null))
    }
}
