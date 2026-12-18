package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.VodSourceList
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

/**
 * 点播源（TVBox 配置）列表。
 *
 * 添加/删除/切换主要在手机管理台「点播源」里做；电视端只提供当前选择与删除，
 * 避免在遥控器上输入长 URL。
 */
@Composable
fun SettingsVodSourceScreen(
    modifier: Modifier = Modifier,
    currentProvider: () -> VodSource = { VodSource() },
    listProvider: () -> VodSourceList = { VodSourceList() },
    onSetCurrent: (VodSource) -> Unit = {},
    onDelete: (VodSource) -> Unit = {},
    toBuiltinSourcesScreen: () -> Unit = {},
    vodProxyProvider: () -> String = { "" },
    onBackPressed: () -> Unit = {},
) {
    var refreshTick by mutableIntStateOf(0)
    val list = remember(refreshTick) { listProvider() }
    val current = remember(refreshTick) { currentProvider() }
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier,
        header = { Text("设置 / 点播源") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            modifier = Modifier.padding(top = 10.dp),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "在手机浏览器打开管理台 →「点播源」，推送一份 TVBox 配置链接即可。\n" +
                        "电视端选中某一项为当前源，长按可删除。详情页会用这些采集站匹配片源。",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }

            item {
                ListItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .handleKeyEvents(onSelect = toBuiltinSourcesScreen),
                    headlineContent = { Text("内置采集源") },
                    supportingContent = {
                        Text(
                            "${BUILTIN_VOD_CMS_SOURCES.size} 个苹果 CMS 采集站，可开关并按需检测可用性",
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        )
                    },
                    selected = false,
                    onClick = toBuiltinSourcesScreen,
                )
            }

            item {
                val proxy = vodProxyProvider()
                ListItem(
                    modifier = Modifier.fillMaxWidth(),
                    headlineContent = { Text("点播出站代理") },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                proxy.ifBlank { "未配置（管理页 /configs → 点播出站代理）" } +
                                    if (proxy.isNotBlank()) "" else " · 直连采集源",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            )
                            Text(
                                "仅作用于 girigiri 爱动漫，其余 22 个内置采集源始终直连不受影响；推荐 http://host:port，girigiri 异常时清空本项即可恢复",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                            )
                        }
                    },
                    selected = false,
                    onClick = {},
                )
            }

            if (list.isEmpty()) {
                item {
                    Text(
                        "还没有点播源。",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            items(list, key = { it.key }) { source ->
                VodSourceItem(
                    sourceProvider = { source },
                    isCurrent = source.url == current.url && source.url.isNotBlank(),
                    onSetCurrent = {
                        onSetCurrent(source)
                        refreshTick++
                    },
                    onDelete = {
                        onDelete(source)
                        refreshTick++
                    },
                )
            }
        }
    }
}

@Composable
private fun VodSourceItem(
    modifier: Modifier = Modifier,
    sourceProvider: () -> VodSource,
    isCurrent: Boolean,
    onSetCurrent: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val source = sourceProvider()

    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .handleKeyEvents(onSelect = onSetCurrent, onLongSelect = onDelete),
        headlineContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(source.name.ifBlank { "未命名点播源" })
                if (isCurrent) {
                    Icon(Icons.Default.CheckCircle, contentDescription = "当前点播源")
                }
            }
        },
        supportingContent = {
            Column {
                Text(
                    text = source.url,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
                Text(
                    text = if (source.isLocal) "本地配置" else "远程配置",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
            }
        },
        selected = false,
        onClick = {},
    )
}
