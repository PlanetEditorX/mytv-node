package top.yogiczy.mytv.tv.ui.screensold.channelline

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.material.Drawer
import top.yogiczy.mytv.tv.ui.material.DrawerPosition
import top.yogiczy.mytv.tv.ui.screensold.channelline.components.ChannelLineItemList
import top.yogiczy.mytv.tv.ui.screensold.components.rememberScreenAutoCloseState
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.backHandler

@Composable
fun ChannelLineScreen(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    currentLineProvider: () -> ChannelLine = { ChannelLine() },
    onLineSelected: (ChannelLine) -> Unit = {},
    onApplyOrder: (List<String>) -> Unit = {},
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)
    val coroutineScope = rememberCoroutineScope()
    var isSorting by remember { mutableStateOf(false) }

    // 把「优先的 url 列表」补成完整顺序：未列出的按原顺序接在后面
    fun applyOrder(lineList: List<ChannelLine>, priorityUrls: List<String>) {
        val urls = lineList.map { it.url }
        val leading = priorityUrls.filter { it in urls }.distinct()
        val rest = urls.filter { it !in leading }
        onApplyOrder(leading + rest)
    }

    Drawer(
        modifier = modifier.backHandler { onClose() },
        onDismissRequest = onClose,
        position = DrawerPosition.End,
        header = { Text("多线路") },
    ) {
        Column(modifier = Modifier.width(268.dp)) {
            ChannelLineItemList(
                modifier = Modifier.weight(1f, fill = false),
                lineListProvider = { channelProvider().lineList },
                currentLineProvider = currentLineProvider,
                onSelected = onLineSelected,
                onLongSelected = { line ->
                    // 长按 OK：把这条件路置顶（其余线路保持相对顺序），可反复操作拼出完整手序
                    screenAutoCloseState.active()
                    applyOrder(channelProvider().lineList.toList(), listOf(line.url))
                },
                onUserAction = { screenAutoCloseState.active() },
            )

            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                onClick = {
                    screenAutoCloseState.active()
                    if (!isSorting) {
                        isSorting = true
                        coroutineScope.launch {
                            val lines = channelProvider().lineList.toList()
                            val qualities = lines.map { line ->
                                async(Dispatchers.IO) { LineQualityProbe.probe(line) }
                            }.awaitAll()
                            lines.forEachIndexed { index, line ->
                                LineQualityCache.record(line, qualities[index])
                            }
                            val ordered = qualities
                                .sortedWith(
                                    compareByDescending<LineQuality> { it.height }
                                        .thenBy { if (it.latencyMs < 0) Long.MAX_VALUE else it.latencyMs }
                                )
                                .map { it.url }
                            applyOrder(lines, ordered)
                            isSorting = false
                        }
                    }
                },
            ) {
                Text(if (isSorting) "排序中…" else "自动排序")
            }
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun ChannelLineScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ChannelLineScreen(
                channelProvider = { Channel.EXAMPLE },
            )
        }
    }
}
