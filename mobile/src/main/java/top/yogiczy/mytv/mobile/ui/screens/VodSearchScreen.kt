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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.core.data.utils.SearchRelevance

private val SEARCH_TYPES = listOf("电视剧" to VodType.TV, "电影" to VodType.MOVIE, "番剧" to VodType.ANIME)

/** 影视搜索：走系统输入法；结果做本地相关性排序，采集站整站忽略关键词时由 VodCatalog 回退豆瓣。 */
@Composable
fun VodSearchScreen(
    onOpenItem: (VodItem, VodType) -> Unit,
    onBack: () -> Unit,
) {
    var keyword by remember { mutableStateOf("") }
    var typeIndex by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    var matched by remember { mutableIntStateOf(0) }
    var fallback by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }

    val type = SEARCH_TYPES[typeIndex].second

    LaunchedEffect(keyword, typeIndex) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            results = emptyList()
            matched = 0
            fallback = false
            searched = false
            loading = false
            return@LaunchedEffect
        }
        delay(500L)
        loading = true
        error = null
        runCatching { VodCatalog.search(trimmed, type) }
            .onSuccess { raw ->
                val ranked = SearchRelevance.rank(trimmed, raw)
                results = ranked.items
                matched = ranked.matchedCount
                fallback = ranked.fallback
                searched = true
            }
            .onFailure {
                results = emptyList()
                matched = 0
                error = it.message ?: "搜索失败"
            }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("搜索影视", style = MaterialTheme.typography.titleMedium)
        }

        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            singleLine = true,
            placeholder = { Text("输入片名（支持拼音/首字母）") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SEARCH_TYPES.forEachIndexed { index, pair ->
                FilterChip(
                    selected = index == typeIndex,
                    onClick = { typeIndex = index },
                    label = { Text(pair.first) },
                )
            }
        }

        Text(
            text = when {
                loading -> "搜索中…"
                error != null -> "搜索失败：$error"
                !searched -> "输入片名开始搜索"
                fallback -> "未找到标题匹配，以下为相关推荐"
                matched > 0 -> "$matched 个匹配"
                else -> "没有找到「${keyword.trim()}」"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        when {
            loading && results.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            results.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "搜索电视剧、电影、番剧",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(results, key = { "${it.type}:${it.id}" }) { item ->
                    Column(modifier = Modifier.clickable { onOpenItem(item, type) }) {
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
                    }
                }
            }
        }
    }
}
