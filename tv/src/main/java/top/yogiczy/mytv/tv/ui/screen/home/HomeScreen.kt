package top.yogiczy.mytv.tv.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory
import top.yogiczy.mytv.core.data.entities.vod.VodPlayHistoryList
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.DoubanRepository
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

private enum class HomeTab(val label: String) {
    LIVE("直播"),
    TV("电视剧"),
    MOVIE("电影"),
    ANIME("番剧"),
    SETTINGS("设置"),
}

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    onOpenLive: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onMediaSelected: (VodItem) -> Unit = {},
    historyProvider: () -> VodPlayHistoryList = { Configs.vodPlayHistory },
    onHistorySelected: (VodPlayHistory) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    // 进详情再返回时要回到原来的 Tab；普通 remember 在 NavHost 重建后会被重置成直播
    var tabName by rememberSaveable { mutableStateOf(HomeTab.LIVE.name) }
    val tab = HomeTab.entries.firstOrNull { it.name == tabName } ?: HomeTab.LIVE
    val selectTab: (HomeTab) -> Unit = { tabName = it.name }

    AppScreen(
        modifier = modifier,
        header = { Text("影视") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(190.dp)
                    .fillMaxHeight()
                    .padding(start = 32.dp, top = 8.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HomeTab.entries.forEach { item ->
                    HomeTabButton(
                        label = item.label,
                        selected = tab == item,
                        onClick = { selectTab(item) },
                        onFocused = { selectTab(item) },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(end = 32.dp),
            ) {
                when (tab) {
                    HomeTab.LIVE -> HomeEntryPanel(
                        title = "直播",
                        description = "频道、节目单与换台，回到电视直播。",
                        buttonText = "进入直播",
                        onSelect = onOpenLive,
                    )

                    HomeTab.SETTINGS -> HomeEntryPanel(
                        title = "设置",
                        description = "直播源、播放、应用与关于。",
                        buttonText = "进入设置",
                        onSelect = onOpenSettings,
                    )

                    HomeTab.TV -> VodGrid(
                        type = VodType.TV,
                        onMediaSelected = onMediaSelected,
                        historyProvider = historyProvider,
                        onHistorySelected = onHistorySelected,
                    )

                    HomeTab.MOVIE -> VodGrid(
                        type = VodType.MOVIE,
                        onMediaSelected = onMediaSelected,
                        historyProvider = historyProvider,
                        onHistorySelected = onHistorySelected,
                    )

                    HomeTab.ANIME -> VodGrid(
                        type = VodType.ANIME,
                        onMediaSelected = onMediaSelected,
                        historyProvider = historyProvider,
                        onHistorySelected = onHistorySelected,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }

    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .handleKeyEvents(onSelect = onClick),
        colors = ButtonDefaults.colors(
            containerColor = when {
                selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                focused -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
            },
            focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) {
                Text("●", color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
            }
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun HomeEntryPanel(
    title: String,
    description: String,
    buttonText: String,
    onSelect: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(12.dp))
        Text(
            description,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
        Spacer(Modifier.height(28.dp))
        Button(onClick = onSelect, modifier = Modifier.handleKeyEvents(onSelect = onSelect)) {
            Text(buttonText)
        }
    }
}

@Composable
private fun VodGrid(
    type: VodType,
    onMediaSelected: (VodItem) -> Unit,
    historyProvider: () -> VodPlayHistoryList,
    onHistorySelected: (VodPlayHistory) -> Unit,
) {
    var items by remember(type) { mutableStateOf<List<VodItem>>(emptyList()) }
    var loading by remember(type) { mutableStateOf(true) }
    var error by remember(type) { mutableStateOf<String?>(null) }
    var reloadTick by remember(type) { mutableStateOf(0) }

    LaunchedEffect(type, reloadTick) {
        loading = true
        error = null
        runCatching { DoubanRepository.recommend(type, count = 40) }
            .onSuccess { items = it }
            .onFailure { error = it.message ?: "加载失败" }
        loading = false
    }

    val history = historyProvider()
        .filter { it.type == type.name && it.url.isNotBlank() }
        .take(8)

    Column(modifier = Modifier.fillMaxSize().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = type.label,
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "豆瓣热度",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }
        Spacer(Modifier.height(12.dp))

        if (!loading && error == null && history.isNotEmpty()) {
            Text(
                text = "继续观看",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.height(150.dp),
            ) {
                items(history, key = { it.key }) { entry ->
                    VodHistoryCard(entry = entry, onClick = { onHistorySelected(entry) })
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("豆瓣加载失败：$error", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { reloadTick++ }) { Text("重试") }
                }
            }

            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.key }) { item ->
                    VodPosterCard(item = item, onClick = { onMediaSelected(item) })
                }
            }
        }
    }
}

@Composable
private fun VodPosterCard(
    item: VodItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .handleKeyEvents(onSelect = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = RoundedCornerShape(10.dp),
                ),
        ) {
            AsyncImage(
                model = item.poster,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            if (item.rating.isNotBlank()) {
                Text(
                    text = item.rating,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .background(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.year.isNotBlank()) {
            Text(
                text = item.year,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
    }
}

@Composable
private fun VodHistoryCard(
    entry: VodPlayHistory,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val progress = if (entry.durationMs > 0L) {
        (entry.positionMs * 100 / entry.durationMs).coerceIn(0L, 100L)
    } else {
        0L
    }

    Column(
        modifier = Modifier
            .width(100.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .handleKeyEvents(onSelect = onClick),
    ) {
        AsyncImage(
            model = entry.poster,
            contentDescription = entry.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = RoundedCornerShape(8.dp),
                ),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = entry.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${entry.episodeName.ifBlank { "第${entry.episodeIndex + 1}集" }} · ${progress}%",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
