package top.yogiczy.mytv.mobile.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog

private val VOD_TYPES = listOf("电视剧" to VodType.TV, "电影" to VodType.MOVIE, "番剧" to VodType.ANIME)

/** 影视页：三档目录 + 海报网格；首帧吃缓存快照，后台静默刷新。 */
@Composable
fun VodScreen(
    onOpenItem: (VodItem, VodType) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
) {
    var typeIndex by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val type = VOD_TYPES[typeIndex].second
    val key = VodCatalog.recommendKey(type, count = 24)

    LaunchedEffect(type) {
        items = VodCatalog.peekItems(key).orEmpty()
        loading = items.isEmpty()
        error = null
        runCatching { VodCatalog.recommend(type, count = 24) }
            .onSuccess { if (it.isNotEmpty()) items = it }
            .onFailure { if (items.isEmpty()) error = it.message ?: "加载失败" }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            VOD_TYPES.forEachIndexed { index, pair ->
                FilterChip(
                    selected = index == typeIndex,
                    onClick = { typeIndex = index },
                    label = { Text(pair.first) },
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onOpenSearch) { Text("搜索") }
            TextButton(onClick = onOpenHistory) { Text("历史") }
        }

        when {
            loading && items.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            items.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        error ?: "暂无内容（可在设置里配置点播源）",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = {
                        scope.launch {
                            loading = true
                            runCatching { VodCatalog.recommend(type, count = 24) }
                                .onSuccess { if (it.isNotEmpty()) items = it }
                                .onFailure { error = it.message ?: "加载失败" }
                            loading = false
                        }
                    }) { Text("重试") }
                }
            }

            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(items, key = { "${it.type}:${it.id}" }) { item ->
                    VodPoster(item = item, onClick = { onOpenItem(item, type) })
                }
            }
        }
    }
}

@Composable
private fun VodPoster(item: VodItem, onClick: () -> Unit) {
    Column(modifier = Modifier.clickable(onClick = onClick)) {
        AsyncImage(
            model = item.poster,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = listOf(item.year, item.rating)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(
                meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
