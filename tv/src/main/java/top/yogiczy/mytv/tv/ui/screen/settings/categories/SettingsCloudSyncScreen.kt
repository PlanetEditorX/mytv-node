package top.yogiczy.mytv.tv.ui.screen.settings.categories

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import top.yogiczy.mytv.tv.sync.CloudSync
import top.yogiczy.mytv.tv.sync.CloudSyncData
import top.yogiczy.mytv.tv.sync.CloudSyncProvider
import top.yogiczy.mytv.tv.sync.repositories.LocalFileSyncRepository
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.components.AppScaffoldHeaderBtn
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.rememberReadExternalStoragePermission
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun SettingsCloudSyncScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toCloudSyncProviderScreen: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
    debugInitialSyncData: CloudSyncData? = null,
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val (hasStoragePermission, requestStoragePermission) = rememberReadExternalStoragePermission()
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            settingsViewModel.cloudSyncLocalFilePath = uri.toString()
            Snackbar.show("已选择本地文件：$uri")
        }
    }
    LaunchedEffect(settingsViewModel.cloudSyncProvider) {
        if (settingsViewModel.cloudSyncProvider == CloudSyncProvider.LOCAL_FILE &&
            !hasStoragePermission
        ) {
            requestStoragePermission()
        }
    }
    var syncData by remember { mutableStateOf(debugInitialSyncData) }

    suspend fun pullSyncData() {
        syncData = null
        runCatching { syncData = CloudSync.pull() }
            .onFailure {
                Snackbar.show("拉取云端失败")
                syncData = CloudSyncData.EMPTY
            }
    }

    LaunchedEffect(Unit) { pullSyncData() }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 云同步") },
        headerExtra = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (settingsViewModel.cloudSyncProvider.supportPull) {
                    AppScaffoldHeaderBtn(
                        title = "拉取云端",
                        imageVector = Icons.Outlined.CloudDownload,
                        loading = syncData == null,
                        onSelect = { coroutineScope.launch { pullSyncData() } },
                    )
                }

                if (settingsViewModel.cloudSyncProvider.supportPush) {
                    var pushLoading by remember { mutableStateOf(false) }
                    AppScaffoldHeaderBtn(
                        title = "推送云端",
                        imageVector = Icons.Outlined.CloudUpload,
                        loading = pushLoading,
                        onSelect = {
                            coroutineScope.launch {
                                pushLoading = true
                                runCatching { CloudSync.push() }
                                    .onSuccess {
                                        Snackbar.show("推送云端成功")
                                        pullSyncData()
                                    }
                                    .onFailure { Snackbar.show("推送云端失败") }
                                pushLoading = false
                            }
                        },
                    )
                }
            }
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = "云端数据",
                supportingContent = "长按应用当前云端数据",
                trailingContent = {
                    if (syncData == null) {
                        return@SettingsListItem CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = LocalContentColor.current,
                            trackColor = MaterialTheme.colorScheme.surface.copy(0.1f),
                            strokeWidth = 3.dp,
                        )
                    }

                    syncData?.let { nnSyncData ->
                        if (nnSyncData == CloudSyncData.EMPTY) {
                            Text("无云端数据")
                        } else {
                            Column {
                                Text("云端版本：${nnSyncData.version}")

                                val timeFormat =
                                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                                Text("推送时间：${timeFormat.format(nnSyncData.syncAt)}")

                                Text("推送设备：${nnSyncData.syncFrom}")

                                nnSyncData.description?.let { Text("备注：$it") }
                            }
                        }
                    }
                },
                onLongSelect = {
                    syncData?.let { nnSyncData ->
                        if (syncData != CloudSyncData.EMPTY) {
                            coroutineScope.launch {
                                nnSyncData.apply()
                                settingsViewModel.refresh()
                                Snackbar.show("应用云端数据成功")
                                onReload()
                            }
                        }
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "自动拉取",
                supportingContent = "应用启动时自动拉取云端数据并应用",
                trailingContent = {
                    Switch(settingsViewModel.cloudSyncAutoPull, null)
                },
                onSelect = {
                    settingsViewModel.cloudSyncAutoPull = !settingsViewModel.cloudSyncAutoPull
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = "云同步服务商",
                trailingContent = settingsViewModel.cloudSyncProvider.label,
                onSelect = toCloudSyncProviderScreen,
                link = true,
            )
        }

        when (settingsViewModel.cloudSyncProvider) {
            CloudSyncProvider.GITHUB_GIST -> {
                item {
                    SettingsListItem(
                        headlineContent = "Github Gist Id",
                        trailingContent = settingsViewModel.cloudSyncGithubGistId,
                        remoteConfig = true,
                    )
                }

                item {
                    SettingsListItem(
                        headlineContent = "Github Gist Token",
                        trailingContent = settingsViewModel.cloudSyncGithubGistToken,
                        remoteConfig = true,
                    )
                }
            }

            CloudSyncProvider.GITEE_GIST -> {
                item {
                    SettingsListItem(
                        headlineContent = "Gitee 代码片段 Id",
                        trailingContent = settingsViewModel.cloudSyncGiteeGistId,
                        remoteConfig = true,
                    )
                }

                item {
                    SettingsListItem(
                        headlineContent = "Gitee 代码片段 Token",
                        trailingContent = settingsViewModel.cloudSyncGiteeGistToken,
                        remoteConfig = true,
                    )
                }
            }

            CloudSyncProvider.NETWORK_URL -> {
                item {
                    SettingsListItem(
                        headlineContent = "网络链接",
                        trailingContent = settingsViewModel.cloudSyncNetworkUrl,
                        remoteConfig = true,
                    )
                }
            }

            CloudSyncProvider.LOCAL_FILE -> {
                item {
                    SettingsListItem(
                        headlineContent = "本地文件路径",
                        supportingContent = "点击用文件选择器选择保存位置；长按恢复默认路径",
                        trailingContent = {
                            Text(
                                settingsViewModel.cloudSyncLocalFilePath.ifBlank {
                                    "默认：${LocalFileSyncRepository.DEFAULT_PATH}"
                                },
                            )
                        },
                        onSelect = {
                            val ok = runCatching {
                                createDocumentLauncher.launch("mytv-cloud-configs.json")
                            }.isSuccess
                            if (!ok) {
                                Snackbar.show("本设备没有文件选择器，可在管理台填写路径或留空用默认路径")
                            }
                        },
                        onLongSelect = {
                            settingsViewModel.cloudSyncLocalFilePath = ""
                            Snackbar.show("已恢复默认路径：${LocalFileSyncRepository.DEFAULT_PATH}")
                        },
                        link = true,
                    )
                }
            }

            CloudSyncProvider.WEBDAV -> {
                item {
                    SettingsListItem(
                        headlineContent = "WebDAV 地址",
                        trailingContent = settingsViewModel.cloudSyncWebDavUrl,
                        remoteConfig = true,
                    )
                }

                item {
                    SettingsListItem(
                        headlineContent = "WebDAV 用户名",
                        trailingContent = settingsViewModel.cloudSyncWebDavUsername,
                        remoteConfig = true,
                    )
                }

                item {
                    SettingsListItem(
                        headlineContent = "WebDAV 密码",
                        trailingContent = settingsViewModel.cloudSyncWebDavPassword,
                        remoteConfig = true,
                    )
                }
            }
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsCloudSyncScreenPreview() {
    MyTvTheme {
        SettingsCloudSyncScreen(
            settingsViewModel = SettingsViewModel().apply {
                cloudSyncGithubGistId = "GistId".repeat(3)
                cloudSyncGithubGistToken = "sjdoiasjidosjd".repeat(10)
            },
            debugInitialSyncData = CloudSyncData(
                version = "9.9.9",
                syncFrom = "客厅的电视",
                syncAt = System.currentTimeMillis(),
                description = "mytv-android云同步测试",
            ),
        )
    }
}