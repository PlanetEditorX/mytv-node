package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourcePriority
import top.yogiczy.mytv.tv.ui.material.Padding
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse

/**
 * 聚合模式设置页。
 *
 * 三块内容：
 *  1. 开关：聚合模式是否启用（启用后所有勾选的源都抓，分组/显示由 App 决定）
 *  2. 参与聚合的直播源：勾选要抓的源；一个都不勾 = 全部源
 *  3. 显示频道：从预设清单（内置别名表）里勾选，默认央视 + 卫视
 */
@Composable
fun SettingsAggregateScreen(
    modifier: Modifier = Modifier,
    enabledProvider: () -> Boolean = { false },
    onEnabledChange: (Boolean) -> Unit = {},
    sourceListProvider: () -> IptvSourceList = { IptvSourceList() },
    selectedSourcesProvider: () -> Set<String> = { emptySet() },
    onSelectedSourcesChange: (Set<String>) -> Unit = {},
    onSourcePriorityChange: () -> Unit = {},
    selectedChannelsProvider: () -> Set<String> = { emptySet() },
    onSelectedChannelsChange: (Set<String>) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()

    // 三个小节用一份索引切换，避免首屏塞几百个频道导致遥控器难走
    var tab by remember { mutableStateOf(0) }
    val tabs = listOf("总开关", "参与直播源", "显示频道")

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text("设置 / 直播源 / 聚合模式") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        when (tab) {
            0 -> AggregateToggleTab(
                childPadding = childPadding,
                enabled = enabledProvider(),
                onEnabledChange = onEnabledChange,
                sourceCount = sourceListProvider().size,
                channelCount = selectedChannelsProvider().size,
                onNext = { tab = 1 },
            )
            1 -> AggregateSourceTab(
                childPadding = childPadding,
                sourceList = sourceListProvider(),
                selected = selectedSourcesProvider(),
                onChange = onSelectedSourcesChange,
                onPriorityChange = onSourcePriorityChange,
                onNext = { tab = 2 },
            )
            else -> AggregateChannelTab(
                childPadding = childPadding,
                selected = selectedChannelsProvider(),
                onChange = onSelectedChannelsChange,
            )
        }
    }
}

@Composable
private fun AggregateToggleTab(
    childPadding: Padding,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    sourceCount: Int,
    channelCount: Int,
    onNext: () -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(1),
        contentPadding = childPadding.copy(top = 10.dp).paddingValues,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SettingsListItem(
                headlineContent = "聚合模式",
                supportingContent = "所有勾选的直播源一起抓，频道分组和显示只看这里的设置，忽略源自带分组",
                trailingContent = { Text(if (enabled) "开" else "关") },
                onSelect = { onEnabledChange(!enabled) },
            )
        }
        item {
            SettingsListItem(
                headlineContent = "参与直播源 / 优先级",
                supportingContent = "勾选要一起抓的直播源；长按 OK 调整源优先级（越靠上越优先）；一个都不勾表示全部 ${sourceCount} 个源",
                onSelect = onNext,
                link = true,
            )
        }
        item {
            SettingsListItem(
                headlineContent = "显示频道",
                supportingContent = "从央视 / 卫视 / 其他里勾选要看的台，当前已选 ${channelCount} 个",
                onSelect = onNext,
                link = true,
            )
        }
    }
}

@Composable
private fun AggregateSourceTab(
    childPadding: Padding,
    sourceList: IptvSourceList,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
    onPriorityChange: () -> Unit,
    onNext: () -> Unit,
) {
    // 源优先级：按当前优先级排列，未列入的按源顺序补在后面；长按 OK 把该源上移一位
    val sourceNames = sourceList.map { it.name }
    var priorityNames by remember(sourceList) {
        val listed = Configs.iptvSourcePriority.names.filter { it in sourceNames }
        mutableStateOf(listed + sourceNames.filter { it !in listed })
    }
    val orderedSources = priorityNames.mapNotNull { name ->
        sourceList.firstOrNull { it.name == name }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        contentPadding = childPadding.copy(top = 10.dp).paddingValues,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(4) }) {
            SettingsListItem(
                headlineContent = "全部源（一个都不勾）",
                supportingContent = "默认全部 ${sourceList.size} 个源都参与",
                trailingContent = {
                    if (selected.isEmpty()) Icon(Icons.Default.CheckCircle, contentDescription = null)
                },
                onSelect = { onChange(emptySet()) },
            )
        }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(4) }) {
            Text(
                "源优先级（越靠上越优先 · 长按 OK 上移一位；聚合时先取高优先级源的线路）",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        items(orderedSources) { source ->
            val checked = source.name in selected
            val idx = priorityNames.indexOf(source.name)
            AggregateCheckItem(
                label = source.name,
                sub = "${if (source.isLocal) "本地" else "远程"} · 优先级 ${idx + 1}",
                checked = checked,
                onToggle = {
                    onChange(
                        if (checked) selected - source.name else selected + source.name
                    )
                },
                onLongSelect = {
                    if (idx > 0) {
                        val moved = priorityNames.toMutableList()
                        moved.removeAt(idx)
                        moved.add(idx - 1, source.name)
                        priorityNames = moved
                        Configs.iptvSourcePriority = IptvSourcePriority(moved)
                        onPriorityChange()
                    }
                },
            )
        }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(4) }) {
            SettingsListItem(
                headlineContent = "下一步：选显示频道",
                onSelect = onNext,
                link = true,
            )
        }
    }
}

@Composable
private fun AggregateChannelTab(
    childPadding: Padding,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
) {
    val presets = remember { Configs.aggregatePresetChannels() }
    // 预设清单只剩央视 + 卫视；按实际内容生成页签，避免出现空组让遥控器白按几格
    val groups = remember(presets) { presets.map { it.second.label }.distinct() }

    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        contentPadding = childPadding.copy(top = 10.dp).paddingValues,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        groups.forEach { groupName ->
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(4) }) {
                Text(
                    groupName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(presets.filter { it.second.label == groupName }) { (name, _) ->
                val checked = name in selected
                AggregateCheckItem(
                    label = name,
                    sub = null,
                    checked = checked,
                    onToggle = {
                        onChange(if (checked) selected - name else selected + name)
                    },
                )
            }
        }
    }
}

@Composable
private fun AggregateCheckItem(
    label: String,
    sub: String?,
    checked: Boolean,
    onToggle: () -> Unit,
    onLongSelect: (() -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(onSelect = onToggle, onLongSelect = { onLongSelect?.invoke() }),
        headlineContent = {
            Text(label, maxLines = 1, modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()))
        },
        supportingContent = sub?.let { { Text(it) } },
        trailingContent = {
            if (checked) Icon(Icons.Default.CheckCircle, contentDescription = null)
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.onSurface.copy(0.1f),
        ),
        selected = false,
        onClick = {},
    )
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsAggregateScreenPreview() {
    MyTvTheme {
        SettingsAggregateScreen()
    }
}
