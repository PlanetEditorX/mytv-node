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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import top.yogiczy.mytv.core.data.entities.vod.VodDetail
import top.yogiczy.mytv.core.data.entities.vod.VodType
import top.yogiczy.mytv.core.data.repositories.vod.DoubanRepository
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

@Composable
fun VodDetailScreen(
    id: String,
    typeKey: String,
    modifier: Modifier = Modifier,
    onPlay: (VodDetail) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val type = VodType.fromKey(typeKey)
    var detail by remember(id, type) { mutableStateOf<VodDetail?>(null) }
    var loading by remember(id, type) { mutableStateOf(true) }
    var error by remember(id, type) { mutableStateOf<String?>(null) }
    var reloadTick by remember(id, type) { mutableStateOf(0) }

    LaunchedEffect(id, type, reloadTick) {
        loading = true
        error = null
        runCatching { DoubanRepository.detail(id, type) }
            .onSuccess { detail = it }
            .onFailure { error = it.message ?: "加载失败" }
        loading = false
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
                    Text("豆瓣详情加载失败：$error", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { reloadTick++ }) { Text("重试") }
                }
            }

            detail != null -> VodDetailContent(
                detail = detail!!,
                onPlay = onPlay,
            )
        }
    }
}

@Composable
private fun VodDetailContent(
    detail: VodDetail,
    onPlay: (VodDetail) -> Unit,
) {
    val item = detail.item

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 8.dp, end = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        AsyncImage(
            model = item.poster,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(240.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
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

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (item.year.isNotBlank()) {
                    Text(item.year, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
                if (item.rating.isNotBlank()) {
                    Text(
                        text = "豆瓣 ${item.rating}",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (detail.episodesCount > 0) {
                    Text(
                        text = "共 ${detail.episodesCount} 集",
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
                Text(item.type.label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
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

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = { onPlay(detail) },
                modifier = Modifier.handleKeyEvents(onSelect = { onPlay(detail) }),
            ) {
                Text("播放")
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
