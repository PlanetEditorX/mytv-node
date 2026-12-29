package top.yogiczy.mytv.tv.ui.screensold.channelline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.yogiczy.mytv.core.data.entities.channel.Channel

class AllLinesFailPolicyTest {

    private fun channel(name: String, standardName: String = "") =
        Channel(name = name, standardName = standardName)

    @Test
    fun nextChannelSkipsCurrentAndFailedChannels() {
        val channels = listOf(channel("CCTV1"), channel("CCTV2"), channel("CCTV3"), channel("CCTV4"))

        assertEquals(
            "CCTV3",
            AllLinesFailPolicy.nextChannel(
                channels = channels,
                currentKey = "CCTV2",
                failedKeys = setOf("CCTV1", "CCTV2"),
            )?.name,
        )
    }

    @Test
    fun nextChannelWrapsAround() {
        val channels = listOf(channel("CCTV1"), channel("CCTV2"), channel("CCTV3"))

        assertEquals(
            "CCTV1",
            AllLinesFailPolicy.nextChannel(
                channels = channels,
                currentKey = "CCTV3",
                failedKeys = setOf("CCTV3"),
            )?.name,
        )
    }

    @Test
    fun nextChannelReturnsNullWhenAllFailed() {
        val channels = listOf(channel("CCTV1"), channel("CCTV2"))

        assertNull(
            AllLinesFailPolicy.nextChannel(
                channels = channels,
                currentKey = "CCTV2",
                failedKeys = setOf("CCTV1", "CCTV2"),
            ),
        )
    }

    @Test
    fun nextChannelPrefersStandardNameAsKey() {
        val channels = listOf(
            channel("CCTV-1 综合", "CCTV1"),
            channel("CCTV-2 财经", "CCTV2"),
        )

        assertEquals(
            "CCTV2",
            AllLinesFailPolicy.nextChannel(
                channels = channels,
                currentKey = "CCTV1",
                failedKeys = setOf("CCTV1"),
            )?.standardName,
        )
    }
}
