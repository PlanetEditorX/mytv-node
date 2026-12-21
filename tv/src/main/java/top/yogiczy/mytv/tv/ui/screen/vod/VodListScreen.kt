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
import top.yogiczy.mytv.core.data.entities.vod.VodFollow
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val ANIME_PAGE_SIZE = 30
private const val CMS_PAGE_SIZE = 20
private const val GRID_COLUMNS = 6

private val CATEGORY_TAGS =
    listOf("全部", "剧情", "喜剧", "动作", "爱情", "科幻", "悬疑", "犯罪", "动画", "纪录", "家庭")
private val YEAR_FILTERS =
    listOf("全部", "2026", "2025", "2024", "2023", "2022", "2021", "2020", "2019", "2018", "更早")
private val SORT_OPTIONS = listOf("推荐" to "recommend", "评分" to "rank", "最新" to "time")
private val ANIME_SORT_OPTIONS = listOf("热度" to "heat", "评分" to "score")
private val ANIME_YEARS = listOf("2026", "2025", "2024", "2023", "2022", "2021", "2020", "2019", "2018", "更早")
private val ANIME_TABS = listOf("时间表", "排行榜", "追番") + ANIME_YEARS
private val WEEKDAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 影视分类页：电视剧/电影/番剧；番剧支持日期时间表、排行榜与按年份浏览。 */
@Composable
fun VodListScreen(
    typeKey: String,
    onMediaSelected: (VodItem) -> Unit,
    onBackPressed: () -> Unit,
) {
    val type = VodType.fromKey(typeKey)
    val isAnime = type == VodType.ANIME
    val pageSize = if (isAnime) ANIME_PAGE_SIZE else CMS_PAGE_SIZE

    var category by remember(type) { mutableStateOf("全部") }
    var cmsCategories by remember(type) {
        mutableStateOf<List<VodCatalog.CatalogCategory>>(emptyList())
    }
    var year by remember(type) { mutableStateOf("全部") }
    var sort by remember(type) { mutableStateOf(if (isAnime) "heat" else "recommend") }
    var animeTab by remember(type) { mutableStateOf("时间表") }
    var followFilter by remember(type) { mutableStateOf("追更中") }
    var followFinishedKeys by remember(type) { mutableStateOf<Set<String>>(emptySet()) }
    var followNewCount by remember(type) { mutableIntStateOf(0) }
    var animeYear by remember(type) {
        mutableStateOf(Calendar.getInstance().get(Calendar.YEAR).toString())
    }
    var dayOffset by remember(type) { mutableIntStateOf(0) }

    // 首帧吃价格目录缓存：切页/回退时不至于空白转圈
    var items by remember(type) {
        val initSort = if (type == VodType.ANIME) "heat" else "recommend"
        mutableStateOf(
            VodCatalog.peekItems(VodCatalog.recommendKey(type, 0, pageSize, "", initSort))
                .orEmpty()
        )
    }
    var scheduleItems by remember(type) { mutableStateOf<List<VodItem>>(emptyList()) }
    var page by remember(type) { mutableIntStateOf(0) }
    var loading by remember(type) { mutableStateOf(true) }
    var end by remember(type) { mutableStateOf(false) }
    var loadError by remember(type) { mutableStateOf<String?>(null) }
    var reload by remember(type) { mutableIntStateOf(0) }

    BackHandler(onBack = onBackPressed)

    LaunchedEffect(type, isAnime) {
        if (!isAnime) {
            cmsCategories = runCatching { VodCatalog.cmsCategories(type) }
                .getOrDefault(emptyList())
            if (category != "全部" && cmsCategories.none { it.name == category }) {
                category = "全部"
            }
        }
    }

    LaunchedEffect(type, category, year, sort, animeTab, animeYear, reload) {
        loading = true
        page = 0
        end = false
        loadError = null
        if (isAnime && animeTab == "追番") {
            val refreshed = refreshFollows()
            items = refreshed.items
            followFinishedKeys = refreshed.finishedKeys
            followNewCount = refreshed.newCount
            end = true
            loading = false
            return@LaunchedEffect
        }
        val result = runCatching {
            when {
                isAnime && animeTab == "时间表" -> {
                    scheduleItems = VodCatalog.animeSchedule()
                    scheduleItems
                }
                isAnime && animeTab == "排行榜" -> VodCatalog.animeRank(start = 0, count = pageSize)
                isAnime && animeTab == "year" -> VodCatalog.animeByYear(animeYear, 0, pageSize, sort)
                isAnime -> VodCatalog.animeByYear(animeYear, 0, pageSize, sort)
                else -> VodCatalog.recommend(
                    type = type,
                    start = 0,
                    count = pageSize,
                    tag = composeTag(category, year),
                    sort = sort,
                )
            }
        }
        result
            .onSuccess {
                if (!(isAnime && animeTab == "时间表")) items = it
                end = (isAnime && animeTab == "时间表") || it.size < pageSize
            }
            .onFailure {
                if (!(isAnime && animeTab == "时间表")) items = emptyList()
                end = true
                loadError = it.message ?: "加载失败"
            }
        loading = false
    }

    LaunchedEffect(page, type, category, year, sort, animeTab, animeYear) {
        if (page == 0) return@LaunchedEffect
        loading = true
        val next = runCatching {
            when {
                isAnime && animeTab == "排行榜" -> VodCatalog.animeRank(page * pageSize, pageSize)
                isAnime -> VodCatalog.animeByYear(animeYear, page * pageSize, pageSize, sort)
                else -> VodCatalog.recommend(
                    type = type,
                    start = page * pageSize,
                    count = pageSize,
                    tag = composeTag(category, year),
                    sort = sort,
                )
            }
        }.getOrDefault(emptyList())
        items = items + next
        end = next.size < pageSize
        loading = false
    }

    val visible =
        when {
            isAnime && animeTab == "时间表" -> {
                val weekday = weekdayOfOffset(dayOffset)
                scheduleItems.filter { it.weekday == weekday }
            }
            isAnime && animeTab == "追番" -> items.filter {
                (it.key in followFinishedKeys) == (followFilter == "已看完")
            }
            else -> items
        }
    val currentList = if (isAnime && animeTab == "时间表") scheduleItems else items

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
                "来源：" + when {
                    !isAnime -> "点播源分类"
                    animeTab == "时间表" -> "Bangumi 新番时间表"
                    animeTab == "排行榜" -> "Bangumi 排行榜"
                    animeTab == "追番" -> "我的追番 · 待看 ${followNewCount} 集"
                    else -> "Bangumi $animeYear 年番剧"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }

        if (isAnime) {
            FilterRow(
                title = "分类",
                options = ANIME_TABS,
                selected = if (animeTab == "year") animeYear else animeTab,
                labelOf = { it },
                onSelect = { chosen ->
                    when (chosen) {
                        "时间表", "排行榜", "追番" -> animeTab = chosen
                        else -> {
                            animeTab = "year"
                            animeYear = chosen
                        }
                    }
                },
            )
            if (animeTab == "追番") {
                FilterRow(
                    title = "列表",
                    options = listOf("追更中", "已看完"),
                    selected = followFilter,
                    labelOf = { it },
                    onSelect = { followFilter = it },
                )
                if (followNewCount > 0) {
                    Text(
                        text = "有 $followNewCount 集新内容，打开对应详情即可确认",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (animeTab == "时间表") {
                DateAxisRow(selectedOffset = dayOffset, onSelect = { dayOffset = it })
            } else if (animeTab == "year") {
                FilterRow(
                    title = "排序",
                    options = ANIME_SORT_OPTIONS.map { it.first },
                    selected = ANIME_SORT_OPTIONS.first { it.second == sort }.first,
                    labelOf = { it },
                    onSelect = { chosen -> sort = ANIME_SORT_OPTIONS.first { it.first == chosen }.second },
                )
            }
        } else {
            val categoryOptions = if (cmsCategories.isNotEmpty()) {
                listOf("全部") + cmsCategories.map { it.name }
            } else {
                CATEGORY_TAGS
            }
            FilterRow(
                title = "类别",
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
        }

        if (loading && currentList.isNotEmpty()) {
            // 电视端没有 material3 的进度条，用一条 2dp 色条表示「正在刷新，旧数据仍可用」
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
            )
        }

        if (loading && currentList.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (loadError != null && currentList.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败：$loadError", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(10.dp))
                    FilterChip(label = "重试", selected = false, onSelect = { reload += 1 })
                }
            }
        } else if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        isAnime && animeTab == "时间表" -> "当天暂无放送"
                        isAnime && animeTab == "追番" -> "这里还没有番剧，去详情页点「追番」"
                        else -> "没有符合条件的影视"
                    },
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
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
                    VodListPoster(
                        item = item,
                        isSchedule = isAnime && animeTab == "时间表",
                        onClick = { onMediaSelected(item) },
                    )
                }
                if (!end && !(isAnime && animeTab == "时间表")) {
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

private data class FollowRefresh(
    val items: List<VodItem>,
    val finishedKeys: Set<String>,
    val newCount: Int,
)

/** 打开追番页时逐个刷新目录总集数；失败就沿用上次记录，不把列表打空。 */
private suspend fun refreshFollows(): FollowRefresh {
    val entries = Configs.vodFollowList.map { follow ->
        val detail = runCatching { VodCatalog.detail(follow.vodId, VodType.ANIME) }.getOrNull()
        val total = detail?.episodesCount?.takeIf { it > 0 } ?: follow.totalEpisodes
        val updated = when {
            !follow.baselineSet && total > 0 -> follow.copy(
                knownEpisodes = total,
                totalEpisodes = total,
                baselineSet = true,
            )
            total > follow.totalEpisodes -> follow.copy(totalEpisodes = total)
            else -> follow
        }
        if (updated != follow) Configs.recordVodFollow(updated)
        updated
    }
    val sorted = entries.sortedWith(
        compareByDescending<VodFollow> { it.newEpisodes > 0 }
            .thenByDescending { it.updatedAt }
    )
    val finishedKeys = sorted.filter { it.isFinished }.map { it.key }.toSet()
    val items = sorted.map { follow ->
        val newText = if (follow.newEpisodes > 0) "更新 +${follow.newEpisodes}" else ""
        val watched = if (follow.lastWatchedEpisodeIndex >= 0) {
            "看到第${follow.lastWatchedEpisodeIndex + 1}集"
        } else {
            "尚未观看"
        }
        val total = if (follow.totalEpisodes > 0) "共${follow.totalEpisodes}集" else ""
        VodItem(
            id = follow.vodId,
            title = follow.title,
            poster = follow.poster,
            type = VodType.ANIME,
            subtitle = listOf(newText, watched, total)
                .filter { it.isNotBlank() }
                .joinToString(" · "),
        )
    }
    return FollowRefresh(items, finishedKeys, sorted.sumOf { it.newEpisodes })
}

private fun composeTag(category: String, year: String): String =
    listOf(category, year)
        .filter { it.isNotBlank() && it != "全部" }
        .joinToString(",")

private fun weekdayOfOffset(offset: Int): Int {
    val day = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, offset) }.get(Calendar.DAY_OF_WEEK)
    return if (day == Calendar.SUNDAY) 7 else day - 1
}

private fun dateLabelOfOffset(offset: Int): String {
    val date = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, offset) }.time
    val md = SimpleDateFormat("MM/dd", Locale.CHINA).format(date)
    return if (offset == 0) "今天 $md" else "$md ${WEEKDAY_LABELS[weekdayOfOffset(offset) - 1]}"
}

@Composable
private fun DateAxisRow(
    selectedOffset: Int,
    onSelect: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "日期",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.width(48.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items((-3..3).toList(), key = { it }) { offset ->
                FilterChip(
                    label = dateLabelOfOffset(offset),
                    selected = offset == selectedOffset,
                    onSelect = { onSelect(offset) },
                )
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
    isSchedule: Boolean,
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
        val meta =
            if (isSchedule) {
                listOf(
                    item.airTime,
                    if (item.airEpisode > 0) "第${item.airEpisode}话" else "",
                ).filter { it.isNotBlank() }.joinToString(" · ")
            } else {
                listOf(item.subtitle, item.year, item.rating)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            }
        Text(
            meta,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
