package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.util.utils.humanizeBytes
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.utlis.PushServer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 远程推送：手机浏览器上传文件，电视端手动打开/删除。
 * 传输层见 [PushServer]（5003 端口，不自动安装）。
 */
@Composable
fun RemotePushScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val childPadding = rememberChildPadding()
    var files by remember { mutableStateOf(PushServer.files()) }
    var message by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            files = PushServer.files()
        }
    }

    val url = remember { PushServer.url() }

    AppScreen(
        modifier = modifier,
        header = { Text("设置 / 应用 / 远程推送") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            modifier = Modifier.padding(top = 10.dp),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(
                        if (PushServer.isRunning()) url else "服务未启动（端口 ${PushServer.PORT} 被占用？）",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        "手机与电视连同一局域网，在浏览器打开上面的地址；上传后在这里点「打开」。",
                        modifier = Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
            }

            if (files.isEmpty()) {
                item {
                    Text(
                        "还没有文件。手机上传 APK / 视频 / 字幕后会出现在这里。",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
            }

            items(files, key = { it.absolutePath + it.lastModified() }) { file ->
                val canOpen = file.extension.lowercase() in OPENABLE_EXTENSIONS
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            file.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${file.length().humanizeBytes()} · ${formatTime(file.lastModified())}",
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(onClick = { if (canOpen) openFile(context, file) }) {
                            Text("打开")
                        }
                        Button(
                            onClick = {
                                if (PushServer.delete(file)) {
                                    files = PushServer.files()
                                } else {
                                    message++
                                }
                            },
                        ) {
                            Text("删除")
                        }
                    }
                }
            }

            if (message > 0) {
                item {
                    Text(
                        "删除失败，请稍后重试。",
                        modifier = Modifier.padding(horizontal = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

private val OPENABLE_EXTENSIONS = setOf(
    "apk", "mp4", "mkv", "avi", "mov", "ts", "m3u8", "flv",
    "srt", "ass", "ssa", "vtt", "txt", "json", "xml", "jpg", "jpeg", "png", "webp",
)

private fun openFile(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
    val mime = mimeOf(file)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun mimeOf(file: File): String = when (file.extension.lowercase()) {
    "apk" -> "application/vnd.android.package-archive"
    "mp4" -> "video/mp4"
    "mkv" -> "video/x-matroska"
    "avi" -> "video/x-msvideo"
    "mov" -> "video/quicktime"
    "flv" -> "video/x-flv"
    "ts" -> "video/mp2t"
    "m3u8" -> "application/vnd.apple.mpegurl"
    "srt", "ass", "ssa", "vtt" -> "text/plain"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "webp" -> "image/webp"
    "json" -> "application/json"
    "xml" -> "text/xml"
    else -> "*/*"
}

private fun formatTime(time: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(time))
