package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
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
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse

/** 一条待管理的频道：分组名只在副标题里用来定位 */
private data class HiddenEntry(
    val groupName: String,
    val channelName: String,
)

/**
 * 按名称隐藏频道。
 *
 * 电视上用遥控器敲正则不现实，所以这里做成「频道清单直接勾选」：
 * 勾选写入精确规则 `=频道名`，取消勾选把命中这个频道的规则一并删掉。
 * 想按关键词或正则批量筛，仍然可以在云同步的配置 JSON 里手写
 *（`re:正则`、`关键词` 两种写法，见 README）。
 */
@Composable
fun SettingsChannelHiddenScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    hiddenRulesProvider: () -> List<String> = { listOf() },
    onHiddenRulesChange: (List<String>) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()

    val groups = channelGroupListProvider()
    val entries = remember(groups) {
        groups.flatMap { group ->
            group.channelList.map { channel -> HiddenEntry(group.name, channel.name) }
        }
    }
    val rules = hiddenRulesProvider()

    fun isHidden(name: String): Boolean = rules.any { rule -> ruleMatches(rule, name) }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text("设置 / 直播源 / 隐藏频道") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(entries) { entry ->
                HiddenChannelItem(
                    entryProvider = { entry },
                    visibilityProvider = { !isHidden(entry.channelName) },
                    onVisibilityToggle = {
                        if (isHidden(entry.channelName)) {
                            // 让这个台重新出现：把命中它的规则清掉（含精确规则之外的粗筛规则）
                            onHiddenRulesChange(
                                rules.filterNot { ruleMatches(it, entry.channelName) }
                            )
                        } else {
                            onHiddenRulesChange(rules + "=${entry.channelName}")
                        }
                    },
                )
            }
        }
    }
}

/** 与 MainViewModel.hideChannels 保持同一套语义 */
private fun ruleMatches(rule: String, name: String): Boolean {
    val trimmed = rule.trim()
    if (trimmed.isEmpty()) return false
    return when {
        trimmed.startsWith("re:", ignoreCase = true) -> {
            val pattern = trimmed.substring(3)
            runCatching { Regex(pattern).containsMatchIn(name) }
                .getOrElse { name.contains(pattern, ignoreCase = true) }
        }

        trimmed.startsWith("=") -> name.equals(trimmed.substring(1), ignoreCase = true)
        else -> name.contains(trimmed, ignoreCase = true)
    }
}

@Composable
private fun HiddenChannelItem(
    modifier: Modifier = Modifier,
    entryProvider: () -> HiddenEntry = { HiddenEntry("", "") },
    visibilityProvider: () -> Boolean = { true },
    onVisibilityToggle: () -> Unit = {},
) {
    val entry = entryProvider()
    val visibility = visibilityProvider()

    var isFocused by remember { mutableStateOf(false) }

    ListItem(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(onSelect = onVisibilityToggle),
        headlineContent = {
            Text(
                entry.channelName,
                maxLines = 1,
                modifier = Modifier.ifElse(isFocused, Modifier.basicMarquee()),
            )
        },
        supportingContent = { Text(entry.groupName) },
        trailingContent = {
            if (!visibility) {
                Icon(
                    Icons.Default.VisibilityOff,
                    contentDescription = null,
                )
            }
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
private fun SettingsChannelHiddenScreenPreview() {
    MyTvTheme {
        SettingsChannelHiddenScreen(
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            hiddenRulesProvider = { listOf("=${ChannelGroupList.EXAMPLE.first().channelList.first().name}") },
        )
    }
}
