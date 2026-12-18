package top.yogiczy.mytv.tv.ui.screen.vod

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

private const val PAGE_SIZE = 30
private const val GRID_COLUMNS = 6

private val CATEGORY_TAGS =
    listOf("全部", "剧情", "喜剧", "动作", "爱情", "科幻", "悬疑", "犯罪", "动画", "纪录", "家庭")
private val YEAR_FILTERS =
    listOf("全部", "2026", "2025", "2024", "2023", "2022", "2021", "2020", "2019", "2018", "更早")
private val SORT_OPTIONS = listOf("推荐" to "recommend", "评分" to "rank", "最新" to "time")

/** 影视分类页：电视剧/电影/番剧，支持类别、年份、排序筛选与加载更多。 */
@Composable
fun VodListScreen(
    typeKey: String,
    onMediaSelected: (VodItem) -> Unit,
    onBackPressed: () -> Unit,
) {
    val type = VodType.fromKey(typeKey)
    val isAnime = type == VodType.ANIME
    val categoryOptions = if (isAnime) VodCatalog.ANIME_WEEK_FILTERS else CATEGORY_TAGS
    var category by remember(type) { mutableStateOf("全部") }
    var year by remember(type) { mutableStateOf("全部") }
    var sort by remember(type) { mutableStateOf("recommend") }
    var items by remember(type) { mutableStateOf<List<VodItem>>(emptyList()) }
    var page by remember(type) { mutableIntStateOf(0) }
    var loading by remember(type) { mutableStateOf(true) }
    var end by remember(type) { mutableStateOf(false) }
    var loadError by remember(type) { mutableStateOf<String?>(null) }
    var reload by remember(type) { mutableIntStateOf(0) }

    BackHandler(onBack = onBackPressed)

    LaunchedEffect(type, category, sort, reload) {
        loading = true
        page = 0
        end = false
        loadError = null
        val result = runCatching {
            VodCatalog.recommend(
                type = type,
                start = 0,
                count = PAGE_SIZE,
                tag = if (category == "全部") "" else category,
                sort = sort,
            )
        }
        result
            .onSuccess {
                items = it
                // 番剧时间表一次性给全周，没有「加载更多」；影视仍按 30 条一页
                end = isAnime || it.size < PAGE_SIZE
            }
            .onFailure {
                items = emptyList()
                end = true
                loadError = it.message ?: "加载失败"
            }
        loading = false
    }
    LaunchedEffect(page) {
        if (isAnime || page == 0) return@LaunchedEffect
        loading = true
        val next =
            runCatching {
                VodCatalog.recommend(
                    type = type,
                    start = page * PAGE_SIZE,
                    count = PAGE_SIZE,
                    tag = if (category == "全部") "" else category,
                    sort = sort,
                )
            }.getOrDefault(emptyList())
        items = items + next
        end = next.size < PAGE_SIZE
        loading = false
    }

    val visible =
        items.filter { item ->
            when (year) {
                "全部" -> true
                "更早" -> item.year.toIntOrNull()?.let { it < 2018 } ?: false
                else -> item.year == year
            }
        }

    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(label = "返回", selected = false, onSelect = onBackPressed)
            Spacer(Modifier.width(16.dp))
            Text(type.label, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(12.dp))
            Text(
                "来源：" + if (isAnime) {
                    if (sort == "rank") "Bangumi 排行榜" else "Bangumi 新番时间表"
                } else {
                    "点播源（豆瓣推荐）"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }
        FilterRow(
            title = if (isAnime) "放送" else "类别",
            options = categoryOptions,
            selected = category,
            labelOf = { it },
            onSelect = { category = it },
        )
        FilterRow(
            title = "年份",
            options = YEAR_FILTERS,
            selected = year,
            labelOf = { it },
            onSelect = { year = it },
        )
        FilterRow(
            title = "排序",
            options = SORT_OPTIONS.map { it.first },
            selected = SORT_OPTIONS.first { it.second == sort }.first,
            labelOf = { it },
            onSelect = { chosen -> sort = SORT_OPTIONS.first { it.first == chosen }.second },
        )
        if (loading && items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (loadError != null && items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "加载失败：$loadError",
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(10.dp))
                    FilterChip(label = "重试", selected = false, onSelect = { reload += 1 })
                }
            }
        } else if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("没有符合条件的影视", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(GRID_COLUMNS),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 40.dp),
            ) {
                items(visible, key = { it.key }) { item ->
                    VodListPoster(item = item, onClick = { onMediaSelected(item) })
                }
                if (!end) {
                    item(key = "loadMore") {
                        Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                            FilterChip(
                                label = if (loading) "加载中…" else "加载更多",
                                selected = false,
                                onSelect = { if (!loading) page += 1 },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(
    title: String,
    options: List<String>,
    selected: String,
    labelOf: (String) -> String,
    onSelect: (String) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.width(48.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options, key = { it }) { option ->
                FilterChip(
                    label = labelOf(option),
                    selected = option == selected,
                    onSelect = { onSelect(option) },
                )
            }
        }
    }
}

@Composable
private fun FilterChip(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color =
            when {
                selected -> MaterialTheme.colorScheme.primary
                focused -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            },
        modifier =
            Modifier
                .clip(shape)
                .background(
                    when {
                        focused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.23f)
                        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else -> MaterialTheme.colorScheme.surface
                    },
                )
                .border(
                    if (focused) 2.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape,
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .handleKeyEvents(onSelect = onSelect)
                .clickable(onClick = onSelect)
                .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun VodListPoster(
    item: VodItem,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier =
            Modifier
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .handleKeyEvents(onSelect = onClick)
                .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = item.poster,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                    .border(
                        if (focused) 3.dp else 1.dp,
                        if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                        RoundedCornerShape(12.dp),
                    ),
        )
        Spacer(Modifier.height(6.dp))
        Text(item.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val meta = listOf(item.subtitle, item.year, item.rating)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        Text(
            meta,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
