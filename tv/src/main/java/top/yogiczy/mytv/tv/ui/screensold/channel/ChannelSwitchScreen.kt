package top.yogiczy.mytv.tv.ui.screensold.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeRecent
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelItemLogo
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 换台加载页。
 *
 * 参考「我的电视」的做法：切台时不再整屏黑，而是显示当前要切的频道信息
 * （台标 / 台名 / 台号 / 线路 / 当前节目 + 切换指示），首帧到达后由
 * VideoPlayerState.isSwitching 收起。深色渐变而非纯黑，既能遮住上一个台的
 * 残影，又像一张有内容的加载页。
 */
@Composable
fun ChannelSwitchScreen(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    showChannelLogo: Boolean = settingsVM.uiShowChannelLogo,
) {
    val channel = channelProvider()
    val lineCount = channel.lineList.size
    val lineIdx = channelLineIdxProvider().coerceIn(0, (lineCount - 1).coerceAtLeast(0))
    val programme = currentPlaybackEpgProgrammeProvider() ?: recentEpgProgrammeProvider()?.now
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    val video = playerMetadataProvider().video

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xF20B1017),
                        Color(0xF01A2230),
                        Color(0xF20B1017),
                    ),
                )
            ),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.62f)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (showChannelLogo) {
                ChannelsChannelItemLogo(
                    modifier = Modifier
                        .height(150.dp)
                        .aspectRatio(16 / 9f),
                    channelProvider = channelProvider,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                MaterialTheme.colorScheme.inverseOnSurface.copy(0.5f),
                                MaterialTheme.shapes.medium,
                            ),
                    ) {
                        Text(
                            channel.no,
                            style = MaterialTheme.typography.headlineLarge,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }

                Spacer(Modifier.height(28.dp))
            }

            Text(
                channel.name,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (channel.no.isNotBlank()) {
                    Text(
                        "频道 ${channel.no}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            LocalContentColor.current.copy(0.8f)
                        ),
                    )
                }

                if (lineCount > 1) {
                    Text(
                        "线路 ${lineIdx + 1}/$lineCount",
                        style = MaterialTheme.typography.titleMedium.copy(
                            LocalContentColor.current.copy(0.8f)
                        ),
                    )
                }

                if (video != null && (video.height ?: 0) > 0) {
                    Text(
                        "${video.width}x${video.height}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            LocalContentColor.current.copy(0.8f)
                        ),
                    )
                }
            }

            if (programme != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "${timeFormat.format(programme.startAt)} — ${timeFormat.format(programme.endAt)}  ${programme.title}",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        LocalContentColor.current.copy(0.85f)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(30.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator()
                Text(
                    "正在切换…",
                    style = MaterialTheme.typography.titleMedium.copy(
                        LocalContentColor.current.copy(0.7f)
                    ),
                )
            }
        }
    }
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun ChannelSwitchScreenPreview() {
    MyTvTheme {
        ChannelSwitchScreen(
            channelProvider = { Channel.EXAMPLE.copy(name = "CCTV-1 综合") },
            channelLineIdxProvider = { 1 },
            recentEpgProgrammeProvider = { EpgProgrammeRecent.EXAMPLE },
        )
    }
}
