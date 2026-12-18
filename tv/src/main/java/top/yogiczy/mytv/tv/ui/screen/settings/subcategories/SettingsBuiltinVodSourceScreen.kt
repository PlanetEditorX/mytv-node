package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.vod.BUILTIN_VOD_CMS_SOURCES
import top.yogiczy.mytv.core.data.repositories.vod.VodPlaybackResolver
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs

/**
 * 内置采集源管理：开关 + 可用性检测。
 *
 * 内置源不写进用户 TVBox 列表，避免用户导入配置后把它们覆盖掉；
 * 关闭状态只记名称，升级后新增的源默认仍然是开启的。
 */
@Composable
fun SettingsBuiltinVodSourceScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    var refreshTick by remember { mutableIntStateOf(0) }
    var probing by remember { mutableStateOf(false) }
    var statuses by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var disabled by remember(refreshTick) { mutableStateOf(Configs.vodBuiltinDisabled) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshTick) {
        probing = true
        statuses = emptyMap()
        val results = withContext(Dispatchers.IO) {
            runCatching {
                VodPlaybackResolver.probeCmsSources(
                    BUILTIN_VOD_CMS_SOURCES.map { it.directApi to it.apiKind },
                )
            }.getOrDefault(emptyList())
        }
        statuses = BUILTIN_VOD_CMS_SOURCES.mapIndexed { index, source ->
            source.name to (results.getOrNull(index) ?: false)
        }.toMap()
        probing = false
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 点播源 / 内置采集源") },
        onBackPressed = onBackPressed,
    ) { _ ->
        item {
            val available = statuses.count { it.value }
            SettingsListItem(
                headlineContent = "检测可用性",
                supportingContent = if (probing) {
                    "正在并发检测 ${BUILTIN_VOD_CMS_SOURCES.size} 个采集站…"
                } else {
                    "可用 $available/${BUILTIN_VOD_CMS_SOURCES.size}；结果缓存 5 分钟"
                },
                trailingContent = { Text(if (probing) "检测中" else "重新检测") },
                onSelect = {
                    if (!probing) {
                        scope.launch { refreshTick++ }
                        Snackbar.show("开始检测内置采集源")
                    }
                },
                link = true,
            )
        }

        BUILTIN_VOD_CMS_SOURCES.forEach { source ->
            item {
                val enabled = source.name !in disabled
                val status = statuses[source.name]
                SettingsListItem(
                    headlineContent = source.name,
                    supportingContent = buildString {
                        append(source.directApi)
                        when {
                            probing && status == null -> append("\n检测中…")
                            status == true -> append("\n可用")
                            status == false -> append("\n无法连接（仍可手动开启备用）")
                        }
                    },
                    trailingContent = {
                        Switch(
                            checked = enabled,
                            onCheckedChange = null,
                        )
                    },
                    onSelect = {
                        disabled = if (enabled) {
                            disabled + source.name
                        } else {
                            disabled - source.name
                        }
                        Configs.vodBuiltinDisabled = disabled
                        Snackbar.show(
                            if (enabled) "已关闭 ${source.name}" else "已启用 ${source.name}",
                        )
                    },
                )
            }
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsBuiltinVodSourceScreenPreview() {
    MyTvTheme {
        SettingsBuiltinVodSourceScreen()
    }
}
