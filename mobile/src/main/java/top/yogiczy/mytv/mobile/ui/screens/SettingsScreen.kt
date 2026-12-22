package top.yogiczy.mytv.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mytvnode.node.NodeRuntime
import com.mytvnode.node.NodeServerService
import com.mytvnode.node.NodeStatus
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.utils.LineSortPolicy
import top.yogiczy.mytv.mobile.data.MobileChannels
import top.yogiczy.mytv.mobile.data.MobileConfigs
import androidx.compose.ui.platform.LocalContext

/** 设置页：直播源、内嵌聚合服务状态、收藏与缓存管理（MVP 只保留最必要的项）。 */
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceUrl by remember { mutableStateOf(MobileConfigs.sourceUrl) }
    var editingSource by remember { mutableStateOf(false) }
    var draftUrl by remember { mutableStateOf(sourceUrl) }
    var refresh by remember { mutableIntStateOf(0) }

    val nodePort = NodeStatus.port
    val nodeState = NodeStatus.state
    val nodeChannels = remember(refresh) {
        runCatching { NodeRuntime.countChannels(context) }.getOrDefault(-1)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("直播源", style = MaterialTheme.typography.titleMedium)
        Text(
            text = if (sourceUrl.isBlank()) "内嵌聚合服务（默认）" else sourceUrl,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                draftUrl = sourceUrl
                editingSource = true
            }) { Text("填写 M3U 地址") }
            TextButton(onClick = {
                sourceUrl = ""
                MobileConfigs.sourceUrl = ""
                scope.launch { MobileChannels.reload() }
            }) { Text("恢复默认源") }
        }
        Text(
            "支持 http(s) 或本地文件路径；留空用内嵌聚合服务。改完会清缓存重载。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()

        Text("内嵌聚合服务", style = MaterialTheme.typography.titleMedium)
        val nodeRunning = NodeStatus.isReady() || NodeStatus.lastReady(context)
        InfoRow("状态", if (nodeRunning) "运行中（:node 进程）" else nodeState.name)
        InfoRow("端口", nodePort.toString())
        InfoRow("已生成频道", if (nodeChannels >= 0) nodeChannels.toString() else "未知")
        InfoRow("订阅地址", "http://127.0.0.1:$nodePort/interface.m3u?relay=1")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                runCatching { NodeServerService.stop(context) }
                runCatching { NodeServerService.start(context) }
                refresh += 1
            }) { Text("重启服务") }
            TextButton(onClick = { refresh += 1 }) { Text("刷新状态") }
        }

        HorizontalDivider()

        Text("播放", style = MaterialTheme.typography.titleMedium)
        var policy by remember { mutableStateOf(MobileConfigs.lineSortPolicy) }
        InfoRow("线路排序", policy.label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                policy = LineSortPolicy.QUALITY
                MobileConfigs.lineSortPolicy = policy
            }) { Text("画质优先") }
            TextButton(onClick = {
                policy = LineSortPolicy.LATENCY
                MobileConfigs.lineSortPolicy = policy
            }) { Text("延迟优先") }
        }
        Text(
            if (policy == LineSortPolicy.QUALITY) {
                "画质优先：清晰度高在前，同档低延迟在前；下次点台按这个顺序选线"
            } else {
                "延迟优先：不看画质，按实测延迟从低到高；网络差、追赛事时用"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()

        Text("收藏与缓存", style = MaterialTheme.typography.titleMedium)

        InfoRow("收藏频道", "${MobileConfigs.favorites.size} 个")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { MobileConfigs.clearFavorites(); refresh += 1 }) {
                Text("清空收藏")
            }
            TextButton(onClick = {
                scope.launch { MobileChannels.reload() }
            }) { Text("清缓存并重载频道") }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "手机版为 MVP：直播频道 + 播放 + 设置；点播/EPG/投屏后续补齐。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (editingSource) {
        AlertDialog(
            onDismissRequest = { editingSource = false },
            title = { Text("直播源 M3U 地址") },
            text = {
                OutlinedTextField(
                    value = draftUrl,
                    onValueChange = { draftUrl = it },
                    singleLine = true,
                    placeholder = { Text("http://example.com/playlist.m3u") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    sourceUrl = draftUrl.trim()
                    MobileConfigs.sourceUrl = draftUrl
                    editingSource = false
                    scope.launch { MobileChannels.reload() }
                }) { Text("保存并重载") }
            },
            dismissButton = {
                TextButton(onClick = { editingSource = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

