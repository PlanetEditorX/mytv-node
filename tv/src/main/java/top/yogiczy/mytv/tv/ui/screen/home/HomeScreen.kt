package top.yogiczy.mytv.tv.ui.screen.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.entities.vod.VodFollow
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistoryList
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val CLOCK_TICK_MS = 1_000L
private const val HERO_WEIGHT = 1.45f
private const val NAV_WEIGHT = 1f
private const val VOD_SHELF_COUNT = 12
private const val RECENT_LIMIT = 8
private const val PROGRESS_MAX = 100f

private enum class HomeNav(
    val label: String,
    val icon: ImageVector,
) {
    LIVE("直播", Icons.Outlined.LiveTv),
    TV("电视剧", Icons.Outlined.Tv),
    MOVIE("电影", Icons.Outlined.Movie),
    ANIME("番剧", Icons.Outlined.Animation),
    CHANNELS("全部频道", Icons.Outlined.Apps),
    FAVORITES("收藏", Icons.Outlined.FavoriteBorder),
    EPG("节目单", Icons.Outlined.DateRange),
    SEARCH("搜索", Icons.Outlined.Search),
    SETTINGS("设置", Icons.Outlined.Settings),
}

/**
 * 主界面（3.0 首页）：顶部源标识/时钟、Hero 卡、六宫格导航、
 * 最近观看（直播+点播）以及电视剧/电影/番剧内容横排。
 */
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    onOpenLive: () -> Unit = {},
    onOpenChannels: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenEpg: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenVod: (VodType) -> Unit = {},
    onMediaSelected: (VodItem) -> Unit = {},
    historyProvider: () -> VodPlayHistoryList = { Configs.vodPlayHistory },
    epgListProvider: () -> EpgList = { EpgList() },
    recentChannelsProvider: () -> List<Channel> = { emptyList() },
    onChannelSelected: (Channel) -> Unit = {},
    onHistorySelected: (VodPlayHistory) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    BackHandler(onBack = onBackPressed)
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(CLOCK_TICK_MS)
            now = System.currentTimeMillis()
        }
    }
    val epg = epgListProvider()
    val recentChannels = recentChannelsProvider().take(RECENT_LIMIT / 2)
    val recentVod = historyProvider().take(RECENT_LIMIT)

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
    ) {
        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val backToTop: () -> Unit = {
            scope.launch {
                if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                    // 等焦点自带的 bringIntoView 先跑完，再强制回到顶部，否则会被它拉回焦点位置。
                    delay(120)
                    listState.scrollToItem(0)
                }
            }
        }
        val hiddenSections = Configs.uiHomeSectionHidden
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
        val sectionOrder = Configs.uiHomeSectionOrder
            .split(",")
            .map { it.trim() }
            .filter {
                it in setOf(
                    "nav", "recent", "carousel", "follow", "site",
                    "animeHot", "animeRank", "tv", "movie",
                ) && it !in hiddenSections
            }
            .ifEmpty { listOf("nav") }
        val currentYear = remember {
            java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).toString()
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 44.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "top") { HomeTopBar(now = now) }
            sectionOrder.forEach { section ->
                item(key = "section:$section") {
                    when (section) {
                        "nav" -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            HomeHero(
                                channel = recentChannels.firstOrNull(),
                                epg = epg,
                                onOpenLive = onOpenLive,
                                onFocused = backToTop,
                                modifier = Modifier.weight(HERO_WEIGHT).height(280.dp),
                            )
                            HomeNavGrid(
                                onSelect = { nav ->
                                    when (nav) {
                                        HomeNav.LIVE -> onOpenLive()
                                        HomeNav.CHANNELS -> onOpenChannels()
                                        HomeNav.FAVORITES -> onOpenFavorites()
                                        HomeNav.EPG -> onOpenEpg()
                                        HomeNav.SEARCH -> onOpenSearch()
                                        HomeNav.SETTINGS -> onOpenSettings()
                                        HomeNav.TV -> onOpenVod(VodType.TV)
                                        HomeNav.MOVIE -> onOpenVod(VodType.MOVIE)
                                        HomeNav.ANIME -> onOpenVod(VodType.ANIME)
                                    }
                                },
                                onTileFocused = backToTop,
                                modifier = Modifier.weight(NAV_WEIGHT).height(280.dp),
                            )
                        }

                        "recent" -> if (recentChannels.isNotEmpty() || recentVod.isNotEmpty()) {
                            RecentRow(
                                channels = recentChannels,
                                vod = recentVod,
                                epg = epg,
                                onChannelSelected = onChannelSelected,
                                onHistorySelected = onHistorySelected,
                            )
                        }

                        "carousel" -> HomeCarousel(
                            onMediaSelected = onMediaSelected,
                            onOpenVod = onOpenVod,
                        )

                        "follow" -> HomeFollowRow(onMediaSelected = onMediaSelected)

                        "site" -> HomeSiteRecommendRow(
                            onMediaSelected = onMediaSelected,
                            onOpenVod = onOpenVod,
                        )

                        "animeHot" -> HomeRecommendRow(
                            title = "番剧 · 本季热播",
                            type = VodType.ANIME,
                            load = { VodCatalog.animeByYear(currentYear, 0, 20, "heat") },
                            onMediaSelected = onMediaSelected,
                            onMore = { onOpenVod(VodType.ANIME) },
                        )

                        "animeRank" -> HomeRecommendRow(
                            title = "番剧 · 高分经典",
                            type = VodType.ANIME,
                            load = { VodCatalog.animeRank(0, 20) },
                            onMediaSelected = onMediaSelected,
                            onMore = { onOpenVod(VodType.ANIME) },
                        )

                        "tv" -> HomeRecommendRow(
                            title = "电视剧",
                            type = VodType.TV,
                            load = { VodCatalog.recommend(VodType.TV, count = VOD_SHELF_COUNT) },
                            initialItems = {
                                VodCatalog.peekItems(
                                    VodCatalog.recommendKey(VodType.TV, count = VOD_SHELF_COUNT)
                                ).orEmpty()
                            },
                            onMediaSelected = onMediaSelected,
                            onMore = { onOpenVod(VodType.TV) },
                        )

                        "movie" -> HomeRecommendRow(
                            title = "电影",
                            type = VodType.MOVIE,
                            load = { VodCatalog.recommend(VodType.MOVIE, count = VOD_SHELF_COUNT) },
                            initialItems = {
                                VodCatalog.peekItems(
                                    VodCatalog.recommendKey(VodType.MOVIE, count = VOD_SHELF_COUNT)
                                ).orEmpty()
                            },
                            onMediaSelected = onMediaSelected,
                            onMore = { onOpenVod(VodType.MOVIE) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeCarousel(
    onMediaSelected: (VodItem) -> Unit,
    onOpenVod: (VodType) -> Unit,
) {
    var items by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    var index by remember { mutableStateOf(0) }
    var carouselFocused by remember { mutableStateOf(false) }
    val carouselFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val watchFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val scheduleFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    LaunchedEffect(Unit) {
        val currentYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).toString()
        items = runCatching {
            VodCatalog.animeByYear(currentYear, start = 0, count = 10, sort = "heat")
        }.getOrDefault(emptyList()).ifEmpty {
            runCatching { VodCatalog.animeRank(0, 10) }.getOrDefault(emptyList())
        }
        index = 0
    }

    LaunchedEffect(items.size, carouselFocused) {
        // 焦点在轮播上时暂停自动轮播，否则用户刚看中的卡片可能在下键/确定前被换掉。
        if (items.size <= 1 || carouselFocused) return@LaunchedEffect
        while (true) {
            delay(7_000L)
            index = (index + 1) % items.size
        }
    }

    val item = items.getOrNull(index)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(390.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        ),
                    ),
                )
                .border(
                    if (carouselFocused) 3.dp else 1.dp,
                    if (carouselFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
                    RoundedCornerShape(28.dp),
                )
                .onFocusChanged { carouselFocused = it.isFocused }
                .focusRequester(carouselFocusRequester)
                .focusable()
                .onKeyEvent { event ->
                    if (!carouselFocused) return@onKeyEvent false
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> {
                            if (items.isNotEmpty()) index = (index - 1 + items.size) % items.size
                            true
                        }
                        Key.DirectionRight -> {
                            if (items.isNotEmpty()) index = (index + 1) % items.size
                            true
                        }
                        Key.DirectionDown -> {
                            watchFocusRequester.requestFocus()
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                            item?.let(onMediaSelected)
                            true
                        }
                        else -> false
                    }
                }
                .clickable { item?.let(onMediaSelected) },
    ) {
        if (item != null) {
            AsyncImage(
                model = item.poster,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.background,
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.35f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
            )
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 40.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                "本季热门",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                item?.title?.ifBlank { "新番轮播" } ?: "新番轮播",
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(0.55f),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                listOf(
                    item?.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" }.orEmpty(),
                    item?.year.orEmpty(),
                    item?.subtitle.orEmpty(),
                ).filter { it.isNotBlank() }.joinToString("   "),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                maxLines = 1,
            )
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Button(
                    onClick = { item?.let(onMediaSelected) },
                    modifier = Modifier
                        .focusRequester(watchFocusRequester)
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (event.key) {
                                Key.DirectionUp -> {
                                    carouselFocusRequester.requestFocus()
                                    true
                                }
                                Key.DirectionRight -> {
                                    scheduleFocusRequester.requestFocus()
                                    true
                                }
                                else -> false
                            }
                        },
                ) {
                    Text("立即观看")
                }
                Button(
                    onClick = { onOpenVod(VodType.ANIME) },
                    modifier = Modifier
                        .focusRequester(scheduleFocusRequester)
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (event.key) {
                                Key.DirectionUp -> {
                                    carouselFocusRequester.requestFocus()
                                    true
                                }
                                Key.DirectionLeft -> {
                                    watchFocusRequester.requestFocus()
                                    true
                                }
                                else -> false
                            }
                        },
                ) {
                    Text("新番时间表")
                }
            }
            Spacer(Modifier.height(30.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEachIndexed { dot, _ ->
                    Box(
                        Modifier
                            .width(if (dot == index) 28.dp else 10.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                if (dot == index) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeSiteRecommendRow(
    onMediaSelected: (VodItem) -> Unit,
    onOpenVod: (VodType) -> Unit,
) {
    val siteSources = remember {
        (
            Configs.vodSourceList.toList() +
                listOfNotNull(Configs.vodSourceCurrent.takeIf {
                    it.directApi.isNotBlank() || it.url.isNotBlank()
                }) +
                BUILTIN_VOD_CMS_SOURCES.filter { it.name !in Configs.vodBuiltinDisabled }.take(4)
            ).distinctBy { it.key }
    }
    if (siteSources.isEmpty()) return
    HomeRecommendRow(
        title = "站点推荐",
        type = VodType.TV,
        load = {
            siteSources.firstNotNullOfOrNull { source ->
                runCatching { VodCatalog.siteRecommend(source, 20) }
                    .getOrDefault(emptyList())
                    .takeIf { it.isNotEmpty() }
            }.orEmpty()
        },
        onMediaSelected = onMediaSelected,
        onMore = { onOpenVod(VodType.TV) },
    )
}

@Composable
private fun HomeFollowRow(onMediaSelected: (VodItem) -> Unit) {
    val follows = Configs.vodFollowList
        .filter {
            !it.isFinished &&
                (it.newEpisodes > 0 || it.lastWatchedEpisodeIndex < it.totalEpisodes - 1)
        }
        .sortedWith(
            compareByDescending<VodFollow> { it.newEpisodes > 0 }
                .thenByDescending { it.updatedAt }
        )
    if (follows.isEmpty()) return
    HomeRecommendRow(
        title = "追番更新",
        type = VodType.ANIME,
        load = {
            follows.map { follow ->
                val progress = if (follow.lastWatchedEpisodeIndex >= 0) {
                    "看到第${follow.lastWatchedEpisodeIndex + 1}集"
                } else {
                    "尚未观看"
                }
                val update = if (follow.newEpisodes > 0) "更新 +${follow.newEpisodes}" else ""
                VodItem(
                    id = follow.vodId,
                    title = follow.title,
                    poster = follow.poster,
                    type = VodType.ANIME,
                    subtitle = listOf(update, progress)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                )
            }
        },
        onMediaSelected = onMediaSelected,
        onMore = {},
        allowMore = false,
    )
}

@Composable
private fun HomeRecommendRows(
    onMediaSelected: (VodItem) -> Unit,
    onOpenVod: (VodType) -> Unit,
) {
    val currentYear = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).toString() }
    val siteSources = remember {
        (
            Configs.vodSourceList.toList() +
                listOfNotNull(Configs.vodSourceCurrent.takeIf {
                    it.directApi.isNotBlank() || it.url.isNotBlank()
                }) +
                BUILTIN_VOD_CMS_SOURCES.filter { it.name !in Configs.vodBuiltinDisabled }.take(4)
            ).distinctBy { it.key }
    }

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (siteSources.isNotEmpty()) {
            HomeRecommendRow(
                title = "站点推荐",
                type = VodType.TV,
                load = {
                    // 自定义配置可能不是标准苹果 CMS；按顺序回退到内置源，避免首页出现空行。
                    siteSources.firstNotNullOfOrNull { source ->
                        runCatching { VodCatalog.siteRecommend(source, 20) }
                            .getOrDefault(emptyList())
                            .takeIf { it.isNotEmpty() }
                    }.orEmpty()
                },
                onMediaSelected = onMediaSelected,
                onMore = { onOpenVod(VodType.TV) },
            )
        }
        HomeRecommendRow(
            title = "番剧 · 本季热播",
            type = VodType.ANIME,
            load = { VodCatalog.animeByYear(currentYear, 0, 20, "heat") },
            onMediaSelected = onMediaSelected,
            onMore = { onOpenVod(VodType.ANIME) },
        )
        HomeRecommendRow(
            title = "番剧 · 高分经典",
            type = VodType.ANIME,
            load = { VodCatalog.animeRank(0, 20) },
            onMediaSelected = onMediaSelected,
            onMore = { onOpenVod(VodType.ANIME) },
        )
        HomeRecommendRow(
            title = "电视剧",
            type = VodType.TV,
            load = { VodCatalog.recommend(VodType.TV, 0, 20) },
            onMediaSelected = onMediaSelected,
            onMore = { onOpenVod(VodType.TV) },
        )
        HomeRecommendRow(
            title = "电影",
            type = VodType.MOVIE,
            load = { VodCatalog.recommend(VodType.MOVIE, 0, 20) },
            onMediaSelected = onMediaSelected,
            onMore = { onOpenVod(VodType.MOVIE) },
        )
    }
}

@Composable
private fun HomeRecommendRow(
    title: String,
    type: VodType,
    load: suspend () -> List<VodItem>,
    initialItems: () -> List<VodItem> = { emptyList() },
    onMediaSelected: (VodItem) -> Unit,
    onMore: () -> Unit,
    allowMore: Boolean = true,
) {
    // 预取/磁盘快照先渲染，后台再刷新；只有完全没有快照时才显示整行加载
    var items by remember(title) { mutableStateOf(initialItems()) }
    var loading by remember(title) { mutableStateOf(items.isEmpty()) }
    LaunchedEffect(title) {
        if (items.isEmpty()) loading = true
        val fresh = runCatching { load() }.getOrDefault(items)
        if (fresh.isNotEmpty()) items = fresh
        loading = false
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = type.label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
        )
        Spacer(Modifier.weight(1f))
        if (allowMore && items.isNotEmpty()) {
            var focused by remember { mutableStateOf(false) }
            Text(
                "查看更多 ›",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else Color.Transparent,
                        )
                        .onFocusChanged { focused = it.isFocused }
                        .focusable()
                        .handleKeyEvents(onSelect = onMore)
                        .clickable(onClick = onMore)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
    if (loading && items.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else if (items.isEmpty()) {
        Text(
            "暂无内容",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            modifier = Modifier.padding(vertical = 8.dp),
        )
    } else {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(items, key = { it.key }) { item ->
                VodPoster(item = item, onClick = { onMediaSelected(item) })
            }
        }
    }
}

@Composable
private fun HomeTopBar(now: Long) {
    val date = SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(now))
    val time = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(now))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("⇄", color = MaterialTheme.colorScheme.onSurface)
            Text(
                "内置聚合源",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.weight(1f))
        Row(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                date,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            )
            Text(
                time,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun HomeHero(
    channel: Channel?,
    epg: EpgList,
    onOpenLive: () -> Unit,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val recent = channel?.let { epg.recentProgramme(it) }
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier =
            modifier
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocused()
                }
                .focusable()
                .handleKeyEvents(onSelect = onOpenLive)
                .clickable(onClick = onOpenLive)
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                    RoundedCornerShape(28.dp),
                )
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                        ),
                    ),
                ),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("▶", style = MaterialTheme.typography.headlineMedium)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (channel != null) "继续观看" else "从直播开始",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = channel?.name ?: "电视直播",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) {
                    // 台标加载失败时下面这行文字就是兜底，不会留下空白方块。
                    Text(
                        text = channel?.name?.take(4) ?: "LIVE",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        maxLines = 1,
                    )
                    if (!channel?.logo.isNullOrBlank()) {
                        AsyncImage(
                            model = channel?.logo,
                            contentDescription = channel?.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text =
                    recent?.now?.title?.let { "正在播出：$it" }
                        ?: if (channel != null) "正在播出：暂无节目信息" else "收藏的频道会出现在这里。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(18.dp))
            Button(onClick = onOpenLive, modifier = Modifier.handleKeyEvents(onSelect = onOpenLive)) {
                Text("进入直播")
            }
        }
    }
}

@Composable
private fun HomeNavGrid(
    onSelect: (HomeNav) -> Unit,
    onTileFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = "导航",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
        val rows = HomeNav.entries.chunked(3)
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                rowItems.forEach { item ->
                    NavTile(
                        nav = item,
                        onSelect = { onSelect(item) },
                        onFocused = onTileFocused,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
                repeat(3 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun NavTile(
    nav: HomeNav,
    onSelect: () -> Unit,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(
                    if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                    else MaterialTheme.colorScheme.surface,
                )
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape,
                )
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocused()
                }
                .focusable()
                .handleKeyEvents(onSelect = onSelect)
                .clickable(onClick = onSelect)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = nav.icon,
            contentDescription = nav.label,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            nav.label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            modifier = Modifier.padding(bottom = 1.dp),
        )
    }
}

@Composable
private fun RecentRow(
    channels: List<Channel>,
    vod: List<VodPlayHistory>,
    epg: EpgList,
    onChannelSelected: (Channel) -> Unit,
    onHistorySelected: (VodPlayHistory) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "最近观看",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(channels, key = { "ch.${it.standardName}${it.name}" }) { channel ->
                RecentChannelCard(channel = channel, epg = epg, onClick = { onChannelSelected(channel) })
            }
            items(vod, key = { "vod.${it.key}" }) { entry ->
                RecentVodCard(entry = entry, onClick = { onHistorySelected(entry) })
            }
        }
    }
}

@Composable
private fun RecentChannelCard(
    channel: Channel,
    epg: EpgList,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val recent = epg.recentProgramme(channel)
    val progress =
        recent?.now?.let {
            val span = (it.endAt - it.startAt).coerceAtLeast(1L)
            ((System.currentTimeMillis() - it.startAt).toFloat() / span).coerceIn(0f, 1f)
        } ?: 0f
    Row(
        modifier =
            Modifier
                .width(330.dp)
                .height(96.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                    RoundedCornerShape(16.dp),
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .handleKeyEvents(onSelect = onClick)
                .clickable(onClick = onClick)
                .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = channel.logo,
            contentDescription = channel.name,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .width(112.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(channel.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(
                recent?.now?.title ?: "暂无节目信息",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun RecentVodCard(
    entry: VodPlayHistory,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val progress =
        if (entry.durationMs > 0L) (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f) else 0f
    Row(
        modifier =
            Modifier
                .width(330.dp)
                .height(96.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                    RoundedCornerShape(16.dp),
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .handleKeyEvents(onSelect = onClick)
                .clickable(onClick = onClick)
                .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = entry.poster,
            contentDescription = entry.title,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .width(68.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(
                "${entry.episodeName.ifBlank { "第${entry.episodeIndex + 1}集" }} · ${(progress * PROGRESS_MAX).toInt()}%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun VodShelves(
    onMediaSelected: (VodItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        VodShelf(type = VodType.TV, onMediaSelected = onMediaSelected)
        VodShelf(type = VodType.MOVIE, onMediaSelected = onMediaSelected)
        VodShelf(type = VodType.ANIME, onMediaSelected = onMediaSelected)
    }
}

@Composable
private fun VodShelf(
    type: VodType,
    onMediaSelected: (VodItem) -> Unit,
) {
    // 首帧直接用内存快照：有缓存就不要再转圈，后台静默刷新
    var items by remember(type) {
        mutableStateOf(
            VodCatalog.peekItems(VodCatalog.recommendKey(type, count = VOD_SHELF_COUNT)).orEmpty()
        )
    }
    var loading by remember(type) { mutableStateOf(items.isEmpty()) }
    LaunchedEffect(type) {
        if (items.isEmpty()) loading = true
        val fresh = runCatching {
            VodCatalog.recommend(type, count = VOD_SHELF_COUNT)
        }.getOrDefault(items)
        if (fresh.isNotEmpty()) items = fresh
        loading = false
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = type.label,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = "来自点播源",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
        )
    }
    if (loading && items.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else if (items.isEmpty()) {
        Text(
            "暂无内容（可在设置 → 内容与导航 配置点播源）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            modifier = Modifier.padding(vertical = 8.dp),
        )
    } else {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(items, key = { it.key }) { item ->
                VodPoster(item = item, onClick = { onMediaSelected(item) })
            }
        }
    }
}

@Composable
private fun VodPoster(
    item: VodItem,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier =
            Modifier
                .width(118.dp)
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
    }
}
