package top.yogiczy.mytv.tv.ui.screen.search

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.github.promeg.pinyinhelper.Pinyin
import top.yogiczy.mytv.core.data.entities.vod.VodItem
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import kotlinx.coroutines.delay

private const val GRID_COLUMNS = 6
private const val DEBOUNCE_MS = 600L

private val SEARCH_TYPES = listOf("电视剧", "电影", "番剧")

private fun typeOfLabel(label: String): VodType = when (label) {
    "电影" -> VodType.MOVIE
    "番剧" -> VodType.ANIME
    else -> VodType.TV
}

/**
 * 搜索页：只搜点播影视（电视剧/电影/番剧），走系统输入法输入，不再自绘键盘。
 *
 * 键盘交给系统：TV 上的自绘键盘容易超出屏幕，且中英文/拼音输入体验都更差。
 * 输入停顿 600ms 或按遥控器确认/输入法搜索键即触发检索，结果按分类网格展示，
 * 选中直接进详情页播放。
 */
@Composable
fun SearchScreen(
    modifier: Modifier = Modifier,
    onMediaSelected: (VodItem) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    var keyword by remember { mutableStateOf("") }
    var typeLabel by remember { mutableStateOf(SEARCH_TYPES.first()) }
    var results by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var searchToken by remember { mutableIntStateOf(0) }
    var matchedCount by remember { mutableIntStateOf(0) }
    var relevanceFallback by remember { mutableStateOf(false) }

    BackHandler(onBack = onBackPressed)

    LaunchedEffect(keyword, typeLabel, searchToken) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            results = emptyList()
            loading = false
            loadError = null
            searched = false
            matchedCount = 0
            relevanceFallback = false
            return@LaunchedEffect
        }
        if (searchToken == 0) delay(DEBOUNCE_MS)
        loading = true
        loadError = null
        val type = typeOfLabel(typeLabel)
        runCatching { VodCatalog.search(trimmed, type) }
            .onSuccess { raw ->
                val ranked = rankSearchResults(trimmed, raw)
                results = ranked.items
                matchedCount = ranked.matchedCount
                relevanceFallback = ranked.fallback
            }
            .onFailure {
                results = emptyList()
                matchedCount = 0
                relevanceFallback = false
                loadError = it.message ?: "搜索失败"
            }
        loading = false
        searched = true
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchChip(label = "返回", selected = false, onSelect = onBackPressed)
            Spacer(Modifier.width(16.dp))
            Text("搜索影视", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(12.dp))
            Text(
                "来源：点播源（失败回退豆瓣/Bangumi）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SEARCH_TYPES.forEach { label ->
                SearchChip(
                    label = label,
                    selected = typeLabel == label,
                    onSelect = { typeLabel = label },
                )
            }
        }

        SearchInput(
            value = keyword,
            onValueChange = { keyword = it },
            onSearch = { searchToken += 1 },
        )

        val hint = when {
            loading -> "搜索中…"
            loadError != null -> "搜索失败：$loadError"
            !searched -> "输入片名，回车搜索"
            results.isEmpty() -> "没有找到「${keyword.trim()}」"
            relevanceFallback -> "未找到标题匹配，以下为相关推荐"
            matchedCount > 0 -> "${matchedCount} 个匹配"
            else -> "共 ${results.size} 个结果"
        }
        Text(
            text = hint,
            style = MaterialTheme.typography.labelMedium,
            color = if (loadError != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            },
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
                    text = "点播影视搜索：剧集、电影、番剧",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                )
            }

            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(GRID_COLUMNS),
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 40.dp),
            ) {
                items(results, key = { "${it.type}:${it.id}" }) { item ->
                    SearchPoster(item = item, onClick = { onMediaSelected(item) })
                }
            }
        }
    }
}

private const val SEARCH_UNMATCHED = Int.MAX_VALUE

private data class RankedSearchResult(
    val items: List<VodItem>,
    val matchedCount: Int,
    val fallback: Boolean,
)

/**
 * 本地相关性排序 / 过滤：采集站忽略关键词时会原样返回最新列表，
 * 这里只调整展示顺序与可见项，不改 [VodCatalog.search] 的返回契约。
 */
private fun rankSearchResults(keyword: String, items: List<VodItem>): RankedSearchResult {
    if (items.isEmpty()) return RankedSearchResult(emptyList(), 0, false)
    val query = normalizeSearchText(keyword)
    if (query.isEmpty()) return RankedSearchResult(items, 0, false)
    val scored = items.map { item ->
        val title = normalizeSearchText(item.title)
        val score = when {
            title.isEmpty() -> SEARCH_UNMATCHED
            title == query -> 0
            title.startsWith(query) -> 1
            title.contains(query) -> 2
            matchesPinyin(item.title, query) -> 3
            else -> SEARCH_UNMATCHED
        }
        item to score
    }
    val matched = scored.count { it.second != SEARCH_UNMATCHED }
    val sorted = scored.sortedBy { it.second }
    val visible = when {
        matched == 0 -> items
        matched >= 3 -> sorted.filter { it.second != SEARCH_UNMATCHED }.map { it.first }
        else -> sorted.map { it.first }
    }
    return RankedSearchResult(visible, matched, matched == 0)
}

private fun normalizeSearchText(text: String): String = buildString(text.length) {
    for (raw in text) {
        val ch = when {
            raw == '\u3000' -> ' '
            raw in '\uFF01'..'\uFF5E' -> (raw.code - 0xFEE0).toChar()
            else -> raw
        }
        if (!ch.isWhitespace()) append(ch.lowercaseChar())
    }
}

private fun matchesPinyin(rawTitle: String, normalizedQuery: String): Boolean {
    if (normalizedQuery.length < 2) return false
    // 中文关键词已由标题包含判断覆盖，这里只处理拼音/首字母输入
    if (normalizedQuery.any { it.code in 0x4E00..0x9FFF }) return false
    val full = StringBuilder(rawTitle.length * 2)
    val initials = StringBuilder(rawTitle.length)
    for (ch in rawTitle) {
        when {
            Pinyin.isChinese(ch) -> {
                val pinyin = Pinyin.toPinyin(ch).lowercase()
                full.append(pinyin)
                pinyin.firstOrNull()?.let { initials.append(it) }
            }
            ch.isLetterOrDigit() -> {
                val lower = ch.lowercaseChar()
                full.append(lower)
                initials.append(lower)
            }
        }
    }
    if (full.isEmpty()) return false
    return full.contains(normalizedQuery) ||
        initials.startsWith(normalizedQuery) ||
        (normalizedQuery.length >= 2 && initials.contains(normalizedQuery))
}

@Composable
private fun SearchInput(
    value: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineSmall.copy(
            color = MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            onSearch()
        }),
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .onFocusChanged { if (it.isFocused) keyboard?.show() },
        decorationBox = { innerTextField ->
            Box {
                if (value.isEmpty()) {
                    Text(
                        "输入片名…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                    )
                }
                innerTextField()
            }
        },
    )
}

@Composable
private fun SearchChip(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = when {
            selected -> MaterialTheme.colorScheme.primary
            focused -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
        },
        modifier = Modifier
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
private fun SearchPoster(
    item: VodItem,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .handleKeyEvents(onSelect = onClick)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = item.poster,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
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
        Text(
            item.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
