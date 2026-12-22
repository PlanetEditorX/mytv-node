package top.yogiczy.mytv.mobile.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.core.data.repositories.vod.VodPlaybackResolver
import top.yogiczy.mytv.core.data.repositories.vod.VodSourceMemory
import top.yogiczy.mytv.mobile.data.MobileVodHistoryStore
import top.yogiczy.mytv.mobile.data.VodSession

/** 影视详情：缓存优先渲染，片源流式探测（任一源出集数就先显示）。 */
@Composable
fun VodDetailScreen(
    onPlay: () -> Unit,
    onBack: () -> Unit,
) {
    val item = VodSession.item
    val type = runCatching { VodType.valueOf(VodSession.typeKey) }.getOrDefault(VodType.TV)

    var detail by remember { mutableStateOf(VodCatalog.peekDetail(item?.id.orEmpty(), type)) }
    var results by remember { mutableStateOf<List<VodPlayResult>>(emptyList()) }
    var autoResumed by remember(item?.id) { mutableStateOf(false) }
    var hint by remember { mutableStateOf("准备中…") }
    var error by remember { mutableStateOf<String?>(null) }
    var carton by remember { mutableIntStateOf(0) }
    var sourceIndex by remember { mutableIntStateOf(0) }

    if (item == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("没有选中的影视") }
        return
    }

    LaunchedEffect(item.id, type, carton) {
        error = null
        if (detail == null) {
            runCatching { VodCatalog.detail(item.id, type) }
                .onSuccess { detail = it }
                .onFailure { error = it.message ?: "详情加载失败" }
        }

        val preset = detail?.playResults.orEmpty()
        if (preset.isNotEmpty()) {
            results = VodSourceMemory.sort(item.title, type, preset)
            hint = "已就绪 ${results.size} 源"
            return@LaunchedEffect
        }

        val sources = BUILTIN_VOD_CMS_SOURCES.distinctBy { it.key }
        val ready = mutableListOf<VodPlayResult>()
        runCatching {
            VodPlaybackResolver.resolveStreaming(
                sources = sources,
                title = item.title,
                year = item.year,
                type = type,
                onStage = { stage -> if (ready.isEmpty()) hint = stage },
                onProgress = { done, total, _ ->
                    hint = "已就绪 ${ready.size} 源 · 后台检测中 $done/$total"
                },
                onResult = { result ->
                    ready += result
                    results = ready.toList()
                    hint = "已就绪 ${ready.size} 源 · 后台继续检测…"
                },
            )
        }.onFailure { if (ready.isEmpty()) error = it.message ?: "搜索片源失败" }

        if (ready.isEmpty()) {
            error = "当前点播源里没有找到《${item.title}》"
        } else {
            results = VodSourceMemory.sort(item.title, type, ready)
            hint = "已就绪 ${results.size} 源"
        }
    }

    // 从历史进来：片源就绪后自动定位到上次的源/集并起播
    LaunchedEffect(results, item?.id) {
        if (autoResumed) return@LaunchedEffect
        if (VodSession.startPositionMs <= 0L || results.isEmpty()) return@LaunchedEffect
        autoResumed = true
        val idx = results.indexOfFirst {
            it.sourceName == VodSession.historySourceName && it.siteName == VodSession.historySiteName
        }.coerceAtLeast(0)
        VodSession.results = results
        VodSession.sourceIndex = idx
        VodSession.lineIndex = 0
        onPlay()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(
                    model = item.poster,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(110.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                    val meta = listOf(
                        item.year,
                        detail?.episodesCount?.takeIf { it > 0 }?.let { "共 $it 集" }.orEmpty(),
                        item.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }.orEmpty(),
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    detail?.actors?.takeIf { it.isNotEmpty() }?.let { actors ->
                        Text(
                            "主演：" + actors.take(4).joinToString(" / "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            detail?.intro?.takeIf { it.isNotBlank() }?.let { intro ->
                Text(
                    intro,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 有续播记录：直达上次那一集与进度
            val history = remember(item.id) { MobileVodHistoryStore.find(type, item.id) }
            if (history != null && history.episodeIndex >= 0 && results.isNotEmpty()) {
                val label = history.episodeName.ifBlank { "第${history.episodeIndex + 1}集" }
                Button(onClick = {
                    val idx = results.indexOfFirst {
                        it.sourceName == history.sourceName && it.siteName == history.siteName
                    }.coerceAtLeast(0)
                    VodSession.results = results
                    VodSession.sourceIndex = idx
                    VodSession.lineIndex = history.lineIndex
                    VodSession.episodeIndex = history.episodeIndex
                    VodSession.startPositionMs = history.positionMs
                    onPlay()
                }) {
                    Text("继续观看 · $label · ${formatPosition(history.positionMs)}")
                }
            }

            if (error != null && results.isEmpty()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { carton += 1 }) { Text("重试") }
                }
            } else if (results.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.width(20.dp).height(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(hint, style = MaterialTheme.typography.bodySmall)
                }
            } else {
                val current = results[sourceIndex.coerceIn(0, results.size - 1)]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "片源 ${sourceIndex + 1}/${results.size}：${current.sourceName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(hint, style = MaterialTheme.typography.labelSmall)
                    if (results.size > 1) {
                        Button(onClick = { sourceIndex = (sourceIndex + 1) % results.size }) {
                            Text("换源")
                        }
                    }
                }

                val line = current.lines.firstOrNull()
                val episodes = line?.episodes.orEmpty()
                Text("选集（${episodes.size}）", style = MaterialTheme.typography.titleSmall)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.height(240.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(episodes) { index, episode ->
                        Text(
                            text = episode.name.ifBlank { "第${index + 1}集" },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    VodSession.results = results
                                    VodSession.sourceIndex = sourceIndex
                                    VodSession.lineIndex = 0
                                    VodSession.episodeIndex = index
                                    VodSession.startPositionMs = 0L
                                    onPlay()
                                }
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

private fun formatPosition(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = totalSec % 3600 / 60
    val s = totalSec % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
    else String.format("%d:%02d", m, s)
}