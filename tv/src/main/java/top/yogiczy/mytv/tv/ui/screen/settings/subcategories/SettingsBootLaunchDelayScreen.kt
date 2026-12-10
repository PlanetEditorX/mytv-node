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
 * 开机自启的延迟时长。
 *
 * 为什么需要延迟：部分定制 ROM 的桌面（实测当贝上的 `app.orchard.tv`）会在 boot 完成后
 * 数秒内自己再发一次 `startActivity(MAIN)` 抢回前台，第三方 App 收到开机广播后立刻
 * 拉起界面会在几十毫秒内被覆盖。延迟到桌面稳定之后再上，才能真正停在 App 上。
 *
 * 0 表示不延迟（收广播即拉起），只适合桌面不抢前台的设备；
 * 桌面越慢的设备可以往大了调。
 */
@Composable
fun SettingsBootLaunchDelayScreen(
    modifier: Modifier = Modifier,
    delayProvider: () -> Int = { Configs.DEFAULT_BOOT_LAUNCH_DELAY_SEC },
    onDelayChanged: (Int) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text("设置 / 应用 / 开机自启延迟") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.appBootLaunchDelaySecOptions) { sec ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onDelayChanged(sec) },
                    ),
                    headlineContent = { Text(delayLabel(sec)) },
                    supportingContent = {
                        Text(
                            when (sec) {
                                0 -> "收到开机广播就拉起，可能被桌面抢占"
                                20 -> "默认值，多数定制 ROM 够用"
                                else -> if (sec >= 45) "桌面很慢时用，开机到出现画面会有明显等待"
                                else "桌面抢占较快时用"
                            }
                        )
                    },
                    trailingContent = {
                        if (delayProvider() == sec) {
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

private fun delayLabel(sec: Int): String = if (sec == 0) "不延迟" else "${sec} 秒"

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsBootLaunchDelayScreenPreview() {
    MyTvTheme {
        SettingsBootLaunchDelayScreen()
    }
}
