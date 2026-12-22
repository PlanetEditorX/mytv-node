package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.entities.vod.VodSource
import top.yogiczy.mytv.core.data.entities.vod.VodSourceList
import top.yogiczy.mytv.core.data.repositories.vod.VodCatalog
import top.yogiczy.mytv.core.util.utils.humanizeBytes
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsSectionHeader
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

/**
 * 点播源分类页。
 *
 * 点播相关的设置原来散在「内容导航（点播源）」「界面（点播缓存/预取）」「播放器（片头片尾）」，
 * 现在把「源 / 采集站 / 代理 / 缓存」收在同一页，和直播源、节目单并排。
 * 添加/删除 TVBox 配置主要在手机管理台里做，电视端只保留当前选择、长按删除。
 */
@Composable
fun SettingsVodSourceScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toBuiltinSourcesScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val list = settingsViewModel.vodSourceList
    val current = settingsViewModel.vodSourceCurrent
    val proxy = Configs.vodProxyUrl

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 点播源") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            ListItem(
                modifier = Modifier
                    .focusRequester(firstItemFocusRequester)
                    .handleKeyEvents(onSelect = toBuiltinSourcesScreen),
                headlineContent = { Text("内置采集源") },
                supportingContent = {
                    Text(
                        "${BUILTIN_VOD_CMS_SOURCES.size} 个苹果 CMS 采集站，可开关并按需检测可用性",
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                },
                trailingContent = { Text("管理") },
                selected = false,
                onClick = {},
            )
        }

        item {
            SettingsListItem(
                headlineContent = "点播出站代理",
                supportingContent = buildString {
                    append(if (proxy.isBlank()) "未配置 · 直连采集源" else proxy)
                    append("；仅作用于 girigiri 爱动漫，其余内置采集源始终直连")
                    append("；在手机管理台 /configs → 点播出站代理 修改")
                },
                trailingContent = "手机设置",
                link = true,
            )
        }

        item { SettingsSectionHeader("已添加的点播源") }

        if (list.isEmpty()) {
            item {
                Text(
                    "还没有点播源。在手机浏览器打开管理台 →「点播源」，推送一份 TVBox 配置链接即可。",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        items(list, key = { it.key }) { source ->
            VodSourceItem(
                sourceProvider = { source },
                isCurrent = source.url == current.url && source.url.isNotBlank(),
                onSetCurrent = { settingsViewModel.vodSourceCurrent = source },
                onDelete = {
                    settingsViewModel.vodSourceList =
                        VodSourceList(settingsViewModel.vodSourceList - source)
                    if (settingsViewModel.vodSourceCurrent.url == source.url) {
                        settingsViewModel.vodSourceCurrent =
                            settingsViewModel.vodSourceList.firstOrNull() ?: VodSource()
                    }
                },
            )
        }

        item { SettingsSectionHeader("缓存与加载") }

        item {
            val hours = settingsViewModel.vodCacheTtlHours
            SettingsListItem(
                headlineContent = "点播数据缓存",
                supportingContent = "番剧/影视列表与详情缓存，减少来回切换时重复请求",
                trailingContent = { Text(if (hours == 0) "不缓存" else "${hours} 小时") },
                onSelect = {
                    settingsViewModel.vodCacheTtlHours = when (hours) {
                        0 -> 1
                        1 -> 3
                        3 -> 6
                        6 -> 12
                        12 -> 24
                        else -> 0
                    }
                },
            )
        }

        item {
            val prefetch = settingsViewModel.uiStartupPrefetchVod

            SettingsListItem(
                headlineContent = "启动预取影视目录",
                supportingContent = "冷启动后台预取电视剧/电影/番剧首页三行；关闭后滚动到可视区才请求",
                trailingContent = {
                    Switch(prefetch, null)
                },
                onSelect = {
                    settingsViewModel.uiStartupPrefetchVod = !prefetch
                },
            )
        }

        item {
            var sizeTick by remember { mutableIntStateOf(0) }
            var cacheBytes by remember { mutableStateOf(0L) }
            LaunchedEffect(sizeTick) {
                cacheBytes = withContext(Dispatchers.IO) { VodCatalog.cacheSizeBytes() }
            }
            SettingsListItem(
                headlineContent = "点播缓存占用",
                supportingContent = "目录、详情与线路结果；清理后下次打开影视页会重新拉取",
                trailingContent = { Text(cacheBytes.humanizeBytes() + " · 清理") },
                onSelect = {
                    VodCatalog.clearCache()
                    sizeTick += 1
                },
            )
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
                    text = (if (source.isLocal) "本地配置" else "远程配置") + " · 长按删除",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
            }
        },
        selected = false,
        onClick = {},
    )
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsVodSourceScreenPreview() {
    MyTvTheme {
        SettingsVodSourceScreen()
    }
}
