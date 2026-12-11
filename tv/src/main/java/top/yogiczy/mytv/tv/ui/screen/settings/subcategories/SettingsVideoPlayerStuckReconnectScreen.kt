package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

/**
 * 画面卡住时自动重连的判定时长。
 *
 * 和「加载超时」不是一回事：加载超时管的是「一直起不来」，
 * 这里管的是「起来了、连接也没断，但画面定住不动」。
 * 直播流最常出的就是后者——播放器觉得自己在播，用户只能手动换台。
 *
 * 0 = 关闭。设得太短会在画面本来就静的场景（演播室空镜、纯音频台）误判重连。
 */
@Composable
fun SettingsVideoPlayerStuckReconnectScreen(
    modifier: Modifier = Modifier,
    secondsProvider: () -> Int = { Configs.videoPlayerStuckReconnectSecDefault },
    onSecondsChanged: (Int) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val current = secondsProvider()

    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text("设置 / 播放器 / 画面卡住时自动重连") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.videoPlayerStuckReconnectSecOptions) { sec ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { onSecondsChanged(sec) }),
                    headlineContent = {
                        Text(
                            if (sec == 0) "关闭" else "${sec} 秒",
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    },
                    supportingContent = {
                        Text(
                            when (sec) {
                                0 -> "画面定住也不处理，需要手动换台"
                                3 -> "很敏感，画面本来就静的频道容易误判"
                                5 -> "默认，多数直播源够用"
                                else -> "源很不稳、画面常卡十几秒时用"
                            },
                            textAlign = TextAlign.Center,
                        )
                    },
                    trailingContent = {
                        if (current == sec) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null)
                        }
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.onSurface.copy(0.1f),
                    ),
                    selected = false,
                    onClick = {},
                )
            }
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsVideoPlayerStuckReconnectScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerStuckReconnectScreen()
    }
}
