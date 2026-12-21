package top.yogiczy.mytv.tv.ui.screen.vod

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodEpisode
import top.yogiczy.mytv.core.data.entities.vod.VodFollow
import top.yogiczy.mytv.core.data.entities.vod.VodPlayResult
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.VodSourceList
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.core.data.repositories.vod.VodPlaybackResolver
import top.yogiczy.mytv.core.data.repositories.vod.VodSourceMemory
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.material.ProgressBar
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

private sealed interface VodSourceState {
    data object NoSource : VodSourceState
    data class Loading(val stage: String, val progress: Float? = null) : VodSourceState
    data class Ready(
        val results: List<VodPlayResult>,
        val availability: List<Boolean> = emptyList(),
        /** 流式探测时的提示，如「已就绪 2 源 · 后台检测中 3/10」 */
        val hint: String? = null,
    ) : VodSourceState
    data class NotFound(val message: String) : VodSourceState
}

@Composable
fun VodDetailScreen(
    id: String,
    typeKey: String,
    modifier: Modifier = Modifier,
    onPlay: (VodPlayRequest) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val type = VodType.fromKey(typeKey)
    val context = LocalContext.current
    // 首帧吃缓存：进详情页先渲染上次的内容与线路，网络刷新在后台做
    val cachedDetail = remember(id, type) { VodCatalog.peekDetail(id, type) }
    var detail by remember(id, type) { mutableStateOf<VodDetail?>(cachedDetail) }
    var loading by remember(id, type) { mutableStateOf(cachedDetail == null) }
    var error by remember(id, type) { mutableStateOf<String?>(null) }
    var reloadTick by remember(id, type) { mutableIntStateOf(0) }
    var sourceState by remember(id, type) {
        mutableStateOf<VodSourceState>(
            cachedDetail?.playResults?.takeIf { it.isNotEmpty() }
                ?.let { VodSourceState.Ready(it) }
                ?: VodSourceState.Loading("准备中…")
        )
    }

    LaunchedEffect(id, type, reloadTick) {
        loading = true
        error = null
        runCatching { VodCatalog.detail(id, type) }
            .onSuccess { detail = it }
            .onFailure { error = it.message ?: "加载失败" }
        loading = false
    }

    LaunchedEffect(detail) {
        val item = detail?.item ?: return@LaunchedEffect
        sourceState = VodSourceState.Loading("准备中…")
        val preset = detail?.playResults.orEmpty()
        if (preset.isNotEmpty()) {
            // 详情接口已经带线路与选集：直接上屏，不再阻塞做可用性探测
            sourceState = VodSourceState.Ready(
                results = VodSourceMemory.sort(item.title, type, preset),
                hint = "已就绪 " + preset.size + " 源",
            )
            return@LaunchedEffect
        }
        val searchStartedAt = System.currentTimeMillis()

        val userSources: List<VodSource> = if (Configs.vodSourceList.isNotEmpty()) {
            Configs.vodSourceList
        } else {
            listOfNotNull(Configs.vodSourceCurrent.takeIf { it.url.isNotBlank() })
        }
        val builtinSources = BUILTIN_VOD_CMS_SOURCES.filter {
            it.name !in Configs.vodBuiltinDisabled
        }
        val sources = (builtinSources + userSources).distinctBy { it.key }

        if (sources.isEmpty()) {
            sourceState = VodSourceState.NoSource
            return@LaunchedEffect
        }

        val aliases = BangumiTitleIndex.aliases(context, item.title)

        // 流式：任一源命中就先出集数，其余源后台继续探测；离开页面协程取消，
        // 已探测到的结果由 resolver 缓存保留，再进来直接复用。
        val ready = mutableListOf<VodPlayResult>()
        val extraTitles = detail?.searchTitles.orEmpty() + aliases
        runCatching {
            VodPlaybackResolver.resolveStreaming(
                sources = sources,
                title = item.title,
                year = item.year,
                type = type,
                extraTitles = extraTitles,
                onStage = { stage ->
                    if (ready.isEmpty()) sourceState = VodSourceState.Loading(stage)
                },
                onProgress = { done, total, _ ->
                    if (ready.isEmpty()) {
                        val elapsedSec = (System.currentTimeMillis() - searchStartedAt) / 1000
                        sourceState = VodSourceState.Loading(
                            stage = "正在搜索 $total 个数据源… 已完成 $done · 已用 ${elapsedSec}s",
                            progress = if (total > 0) done.toFloat() / total else null,
                        )
                    } else {
                        sourceState = VodSourceState.Ready(
                            results = ready.toList(),
                            hint = "已就绪 ${ready.size} 源 · 后台检测中 $done/$total",
                        )
                    }
                },
                onResult = { result ->
                    ready += result
                    sourceState = VodSourceState.Ready(
                        results = ready.toList(),
                        hint = "已就绪 ${ready.size} 源 · 后台继续检测…",
                    )
                },
            )
        }.onFailure {
            if (ready.isEmpty()) error = it.message ?: "搜索片源失败"
        }

        if (ready.isEmpty()) {
            sourceState = VodSourceState.NotFound("当前点播源里没有找到《${item.title}》")
        } else {
            sourceState = VodSourceState.Ready(
                results = VodSourceMemory.sort(item.title, type, ready),
                hint = "已就绪 ${ready.size} 源",
            )
        }
    }

    AppScreen(
        modifier = modifier,
        header = { Text(detail?.item?.title ?: "影视详情") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("详情加载失败：$error", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { reloadTick++ }) { Text("重试") }
                }
            }

            detail != null -> VodDetailContent(
                detail = detail!!,
                historyKey = "${type.name}:$id",
                typeKey = type.name,
                sourceState = sourceState,
                onPlay = onPlay,
            )
        }
    }
}

@Composable
private fun VodDetailContent(
    detail: VodDetail,
    historyKey: String,
    typeKey: String,
    sourceState: VodSourceState,
    onPlay: (VodPlayRequest) -> Unit,
) {
    val item = detail.item
    val history = remember(historyKey, sourceState) { Configs.vodHistoryFor(historyKey) }
    val isAnime = item.type == VodType.ANIME || typeKey == VodType.ANIME.name
    var followed by remember(historyKey) {
        mutableStateOf(Configs.vodFollowFor(historyKey) != null)
    }

    LaunchedEffect(historyKey, detail.episodesCount) {
        val follow = Configs.vodFollowFor(historyKey) ?: return@LaunchedEffect
        if (detail.episodesCount > follow.knownEpisodes) {
            // 打开详情即视为确认看过这一批更新，清掉“新集”标记。
            Configs.recordVodFollow(
                follow.copy(
                    knownEpisodes = detail.episodesCount,
                    baselineSet = true,
                    totalEpisodes = maxOf(follow.totalEpisodes, detail.episodesCount),
                )
            )
        }
    }

    val onToggleFollow: () -> Unit = {
        if (followed) {
            Configs.removeVodFollow(historyKey)
            followed = false
        } else {
            Configs.recordVodFollow(
                VodFollow(
                    key = historyKey,
                    vodId = item.id,
                    type = item.type.name,
                    title = item.title,
                    poster = item.poster,
                    knownEpisodes = detail.episodesCount,
                    baselineSet = detail.episodesCount > 0,
                    totalEpisodes = detail.episodesCount,
                    lastWatchedEpisodeIndex = history?.episodeIndex ?: -1,
                    lastWatchedEpisodeName = history?.episodeName.orEmpty(),
                    positionMs = history?.positionMs ?: 0L,
                    durationMs = history?.durationMs ?: 0L,
                    updatedAt = System.currentTimeMillis(),
                )
            )
            followed = true
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 40.dp, top = 20.dp, end = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        SubcomposeAsyncImage(
            model = item.poster,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(220.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
            loading = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            },
            error = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                        modifier = Modifier.size(64.dp),
                    )
                }
            },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (item.year.isNotBlank()) {
                    Text(
                        text = item.year,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                if (item.rating.isNotBlank()) {
                    Text(
                        text = "${detail.ratingSource} ${item.rating}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                if (detail.episodesCount > 0) {
                    Text(
                        text = "共 ${detail.episodesCount} 集",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                Text(
                    text = item.type.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    modifier = Modifier.alignByBaseline(),
                )
            }

            if (isAnime) {
                Spacer(Modifier.height(12.dp))
                Button(onClick = onToggleFollow) {
                    Text(if (followed) "已追番 · 点击取消" else "追番")
                }
            }

            if (detail.directors.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "导演：${detail.directors.joinToString(" / ")}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
            }

            if (detail.actors.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "主演：${detail.actors.take(8).joinToString(" / ")}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
            }

            Spacer(Modifier.height(18.dp))

            if (history != null && history.url.isNotBlank()) {
                val continueRequest = {
                    val results = (sourceState as? VodSourceState.Ready)?.results.orEmpty()
                    val index = results.indexOfFirst {
                        it.siteName == history.siteName && it.sourceName == history.sourceName
                    }.let { if (it >= 0) it else 0 }
                    val alternates = if (results.isEmpty()) {
                        emptyList()
                    } else {
                        VodPlaySession.alternatesFor(
                            results = results,
                            selectedIndex = index,
                            currentUrl = history.url,
                            episodeIndex = history.episodeIndex,
                            episodeName = history.episodeName,
                        )
                    }
                    val upNext = results.getOrNull(index)
                        ?.let {
                            VodPlaySession.upNextFor(
                                result = it,
                                lineName = history.lineName,
                                episodeIndex = history.episodeIndex,
                                results = results,
                                selectedIndex = index,
                            )
                        }
                        .orEmpty()
                    VodPlaySession.fromHistory(history).copy(
                        alternates = alternates,
                        upNext = upNext,
                    )
                }

                Button(
                    onClick = { onPlay(continueRequest()) },
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onPlay(continueRequest()) },
                    ),
                ) {
                    Text(
                        "继续观看  ${history.episodeName.ifBlank { "第${history.episodeIndex + 1}集" }}  " +
                            formatPlaybackPosition(history.positionMs)
                    )
                }
                Spacer(Modifier.height(14.dp))
            }

            when (sourceState) {
                is VodSourceState.NoSource -> VodSourceHint(
                    "未配置点播源",
                    "在手机浏览器打开管理台 →「点播源」，推送一份 TVBox 配置链接。",
                )

                is VodSourceState.Loading -> Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.width(24.dp).height(24.dp))
                        Text(
                            text = sourceState.stage,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        )
                        val progress = sourceState.progress
                        if (progress != null) {
                            Text(
                                text = "${(progress * 100).toInt()}%",
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    ProgressBar(
                        process = sourceState.progress ?: 0f,
                        modifier = Modifier.fillMaxWidth(0.5f).height(4.dp),
                    )
                }

                is VodSourceState.NotFound -> VodSourceHint("没有匹配到片源", sourceState.message)

                is VodSourceState.Ready -> VodEpisodes(
                    results = sourceState.results,
                    availability = sourceState.availability,
                    hint = sourceState.hint,
                    historyKey = historyKey,
                    typeKey = typeKey,
                    title = item.title,
                    poster = item.poster,
                    history = history,
                    onPlay = onPlay,
                )
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = detail.intro.ifBlank { "暂无简介" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun VodSourceHint(title: String, message: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun VodEpisodes(
    results: List<VodPlayResult>,
    availability: List<Boolean> = emptyList(),
    hint: String? = null,
    historyKey: String,
    typeKey: String,
    title: String,
    poster: String,
    history: top.yogiczy.mytv.core.data.entities.vod.VodPlayHistory?,
    onPlay: (VodPlayRequest) -> Unit,
) {
    var sourceIndex by remember(results) { mutableIntStateOf(0) }
    val result = results.getOrNull(sourceIndex) ?: results.firstOrNull() ?: return

    var lineIndex by remember(result) {
        mutableIntStateOf(result.lines.indexOfFirst { it.name == history?.lineName }.coerceAtLeast(0))
    }
    val line = result.lines.getOrNull(lineIndex) ?: result.lines.firstOrNull() ?: return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = buildString {
                    append("片源 ${sourceIndex + 1}/${results.size}：")
                    append(result.siteName)
                    append(" · ")
                    append(result.sourceName)
                    availability.getOrNull(sourceIndex)?.let { ok ->
                        append(if (ok) " · 可用" else " · 未探测到画面")
                    }
                    hint?.takeIf { it.isNotBlank() }?.let { tag ->
                        append(" · $tag")
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (results.size > 1) {
                Button(
                    onClick = { sourceIndex = (sourceIndex + 1) % results.size },
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { sourceIndex = (sourceIndex + 1) % results.size },
                    ),
                ) {
                    Text("换源")
                }
            }
        }

        if (result.lines.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(result.lines, key = { it.name }) { each ->
                    val selected = each.name == line.name
                    Button(
                        onClick = { lineIndex = result.lines.indexOf(each) },
                        colors = ButtonDefaults.colors(
                            containerColor = if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                            },
                        ),
                        modifier = Modifier.handleKeyEvents(
                            onSelect = { lineIndex = result.lines.indexOf(each) },
                        ),
                    ) {
                        Text(each.name.ifBlank { "线路" })
                    }
                }
            }
        }

        Text(
            text = "选集（${line.episodes.size}）",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
        )

        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(line.episodes, key = { "${line.name}:${it.index}" }) { episode ->
                VodEpisodeButton(
                    episode = episode,
                    onSelect = {
                        val start = history
                            ?.takeIf { it.lineName == line.name && it.episodeIndex == episode.index }
                            ?.positionMs ?: 0L
                        onPlay(
                            VodPlaySession.from(
                                result = result,
                                historyKey = historyKey,
                                vodId = result.vodId,
                                typeKey = typeKey,
                                title = title,
                                poster = poster,
                                lineName = line.name,
                                episode = episode,
                                startPositionMs = start,
                                alternates = VodPlaySession.alternatesFor(
                                    results = results,
                                    selectedIndex = sourceIndex,
                                    currentUrl = episode.url,
                                    episodeIndex = episode.index,
                                    episodeName = episode.name,
                                ),
                                upNext = VodPlaySession.upNextFor(
                                    result = result,
                                    lineName = line.name,
                                    episodeIndex = episode.index,
                                    results = results,
                                    selectedIndex = sourceIndex,
                                ),
                            )
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun VodEpisodeButton(
    episode: VodEpisode,
    onSelect: () -> Unit,
) {
    Button(
        onClick = onSelect,
        colors = ButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .handleKeyEvents(onSelect = onSelect),
    ) {
        Text(
            text = episode.name.ifBlank { "第${episode.index + 1}集" },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
