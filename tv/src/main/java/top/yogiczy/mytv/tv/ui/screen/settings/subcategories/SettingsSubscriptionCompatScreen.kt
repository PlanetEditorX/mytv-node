package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
 * 内置订阅的兼容模式。
 *
 * 内嵌聚合服务默认给裸标识地址（`/608807420`），本 App 与 IJK 都认，但导给第三方播放器时
 * 它们按 URL 后缀判断流类型，无后缀直接判死。上游为此留了 `?relay=` 两档兼容形式，
 * 这里只是把这个开关摆到遥控器能点到的地方。
 */
@Composable
fun SettingsSubscriptionCompatScreen(
    modifier: Modifier = Modifier,
    modeProvider: () -> Configs.SubscriptionCompatMode = { Configs.SubscriptionCompatMode.STANDARD },
    onModeChanged: (Configs.SubscriptionCompatMode) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text("设置 / 应用 / 订阅兼容模式") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.SubscriptionCompatMode.entries) { mode ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onModeChanged(mode) },
                    ),
                    headlineContent = { Text(mode.label) },
                    supportingContent = {
                        Text(
                            when (mode) {
                                Configs.SubscriptionCompatMode.STANDARD ->
                                    "裸标识地址，本 App 自己播最快；导给第三方播放器可能被判不可播"

                                Configs.SubscriptionCompatMode.RELAY ->
                                    "清单由服务端取回后再下发，地址带 .m3u8 后缀；极影视一类播放器需要"

                                Configs.SubscriptionCompatMode.RELAY_FULL ->
                                    "连分片也经服务端转发，兼容不跟随跳转的老盒子；占带宽、延迟略高"
                            }
                        )
                    },
                    trailingContent = {
                        if (modeProvider() == mode) {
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
private fun SettingsSubscriptionCompatScreenPreview() {
    MyTvTheme {
        SettingsSubscriptionCompatScreen()
    }
}
