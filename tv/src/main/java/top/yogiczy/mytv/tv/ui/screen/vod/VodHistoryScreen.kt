package top.yogiczy.mytv.tv.ui.screen.vod

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistoryList
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScaffoldHeaderBtn
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep

/**
 * 观看历史 / 续播：选中继续播放，长按删除单条。
 */
@Composable
fun VodHistoryScreen(
    modifier: Modifier = Modifier,
    historyProvider: () -> VodPlayHistoryList = { Configs.vodPlayHistory },
    onPlay: (VodPlayHistory) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    var refreshTick by remember { mutableIntStateOf(0) }
    val history = remember(refreshTick) { historyProvider() }
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier,
        header = { Text("观看历史") },
        headerExtra = {
            AppScaffoldHeaderBtn(
                title = "清空",
                imageVector = Icons.Outlined.DeleteSweep,
                onSelect = {
                    Configs.vodPlayHistory = VodPlayHistoryList()
                    refreshTick++
                },
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        if (history.isEmpty()) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "还没有观看记录。进入影视详情页选择剧集播放后，这里会出现续播入口。",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(top = 10.dp),
                contentPadding = childPadding.copy(top = 10.dp).paddingValues,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(history, key = { it.key }) { entry ->
                    VodHistoryItem(
                        entryProvider = { entry },
                        onSelect = { onPlay(entry) },
                        onDelete = {
                            Configs.removeVodHistory(entry.key)
                            refreshTick++
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun VodHistoryItem(
    modifier: Modifier = Modifier,
    entryProvider: () -> VodPlayHistory,
    onSelect: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val entry = entryProvider()
    val progress = if (entry.durationMs > 0L) {
        (entry.positionMs * 100 / entry.durationMs).coerceIn(0L, 100L)
    } else {
        0L
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .handleKeyEvents(onSelect = onSelect, onLongSelect = onDelete)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = entry.poster,
            contentDescription = entry.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(72.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title.ifBlank { "未知影片" },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOf(entry.episodeName, entry.sourceName)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "看到 ${formatPlaybackPosition(entry.positionMs)}${
                    if (entry.durationMs > 0L) " / ${formatPlaybackPosition(entry.durationMs)}" else ""
                }（${progress}%）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
        }

        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("▶", color = MaterialTheme.colorScheme.primary)
        }
    }
}
