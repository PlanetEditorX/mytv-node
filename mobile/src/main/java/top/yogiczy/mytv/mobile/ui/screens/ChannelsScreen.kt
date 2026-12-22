package top.yogiczy.mytv.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.mobile.data.MobileChannels
import top.yogiczy.mytv.mobile.data.MobileEpg
import top.yogiczy.mytv.mobile.data.MobileConfigs
import kotlinx.coroutines.launch

/** 频道页：分组筛选 + 搜索 + 列表；点台直接进播放页。 */
@Composable
fun ChannelsScreen(
    title: String,
    onPlay: (Channel, Int) -> Unit,
) {
    var groupIdx by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    // 搜索框是页面首个可聚焦控件，Android 会自动把焦点给它并弹出输入法；
    // 进页面主动清一次焦点，避免一打开就是半屏键盘。
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(80L)
        focusManager.clearFocus()
        keyboard?.hide()
    }


    LaunchedEffect(Unit) {
        MobileChannels.load()
        // 内嵌聚合服务首次生成清单要几十秒，这里自动补拉，避免用户手动点重试
        var tries = 0
        while (MobileChannels.allChannels.isEmpty() && tries < 12) {
            kotlinx.coroutines.delay(5_000L)
            MobileChannels.load(force = true)
            tries += 1
        }
        MobileEpg.load()
        // 列表刷新会重排焦点，收尾再收一次键盘
        focusManager.clearFocus()
        keyboard?.hide()
    }

    val allGroups = MobileChannels.groups
    val safeGroupIdx = groupIdx.coerceIn(0, (allGroups.size - 1).coerceAtLeast(0))
    val channels = remember(allGroups, safeGroupIdx, keyword) {
        val base = when {
            allGroups.isEmpty() -> emptyList()
            keyword.isBlank() -> allGroups[safeGroupIdx].channelList
            else -> allGroups.flatMap { it.channelList }
        }
        if (keyword.isBlank()) {
            base
        } else {
            base.filter { it.name.contains(keyword, ignoreCase = true) }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(10.dp))
            Text(
                text = "共 ${MobileChannels.allChannels.size} 个频道",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
        }

        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("搜索频道") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        if (allGroups.isNotEmpty() && keyword.isBlank()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(allGroups.indices.toList()) { index ->
                    FilterChip(
                        selected = index == safeGroupIdx,
                        onClick = { groupIdx = index },
                        label = { Text(allGroups[index].name) },
                    )
                }
            }
        }

        when {
            MobileChannels.loading && MobileChannels.allChannels.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "正在启动聚合服务并加载频道…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            channels.isEmpty() -> {
                val scope = rememberCoroutineScope()
                val noChannelsAtAll = MobileChannels.allChannels.isEmpty()
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = when {
                                noChannelsAtAll -> MobileChannels.error ?: "没有频道"
                                else -> "没有匹配「$keyword」的频道"
                            },
                            color = if (noChannelsAtAll) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (noChannelsAtAll) {
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { scope.launch { MobileChannels.reload() } }) {
                                Text(if (MobileChannels.loading) "加载中…" else "重新加载")
                            }
                        }
                    }
                }
            }

            else -> {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(channels) { channel ->
                        ChannelRow(
                            channel = channel,
                            onClick = {
                                val idx = channel.lineList.indexOfFirst {
                                    !it.url.startsWith("webview://")
                                }
                                onPlay(channel, idx.coerceAtLeast(0))
                            },
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(
    channel: Channel,
    onClick: () -> Unit,
) {
    val key = MobileChannels.channelKey(channel)
    var favorite by remember(key) { mutableStateOf(MobileConfigs.isFavorite(key)) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(44.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(8.dp),
                )
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = channel.index.let { if (it >= 0) it + 1 else 0 }.toString(),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val lines = channel.lineList.size
            Text(
                text = "线路 $lines · ${channel.lineList.firstOrNull()?.sourceName ?: "未知来源"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MobileEpg.nowAndNext(channel)?.let { (now, next) ->
                val text = listOf(
                    now.takeIf { it.isNotBlank() }?.let { "正在播出：$it" }.orEmpty(),
                    next.takeIf { it.isNotBlank() }?.let { "下一档：$it" }.orEmpty(),
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (text.isNotBlank()) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        IconButton(
            onClick = {
                favorite = MobileConfigs.toggleFavorite(key)
            },
        ) {
            Icon(
                imageVector = if (favorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                contentDescription = if (favorite) "取消收藏" else "收藏",
                tint = if (favorite) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}
