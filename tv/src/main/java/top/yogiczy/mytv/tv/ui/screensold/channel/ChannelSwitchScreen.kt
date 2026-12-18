package top.yogiczy.mytv.tv.ui.screensold.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.tv.ui.material.CircularProgressIndicator
import top.yogiczy.mytv.tv.ui.screen.channels.components.ChannelsChannelItemLogo
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme

/**
 * 换台加载遮挡（参考 WebView 电视的居中换台风格）。
 *
 * 整屏黑底，屏幕中央显示「台号 + 台名」，下方为线路与加载指示；
 * 底部频道信息条由 ChannelTempScreen 照常叠加显示。
 */
@Composable
fun ChannelSwitchScreen(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    progressProvider: () -> Int = { -1 },
) {
    val channel = channelProvider()
    val lineCount = channel.lineList.size
    val lineIdx = channelLineIdxProvider().coerceIn(0, (lineCount - 1).coerceAtLeast(0))
    val progress = progressProvider()
    val secondaryColor = LocalContentColor.current.copy(0.65f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelsChannelItemLogo(
                    modifier = Modifier
                        .height(76.dp)
                        .aspectRatio(16 / 9f),
                    channelProvider = { channel },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tv,
                        contentDescription = channel.name,
                        modifier = Modifier.fillMaxSize().padding(10.dp),
                    )
                }
                Spacer(Modifier.width(24.dp))

                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.headlineLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(28.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator()
                Text(
                    text = if (progress in 0..100) "加载中… $progress%" else "加载中…",
                    style = MaterialTheme.typography.titleMedium.copy(color = secondaryColor),
                )
            }

            if (lineCount > 1) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "线路 ${lineIdx + 1}/$lineCount",
                    style = MaterialTheme.typography.bodyMedium.copy(color = secondaryColor),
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
            channelProvider = { Channel.EXAMPLE.copy(index = 0, name = "CCTV-1 综合") },
            channelLineIdxProvider = { 1 },
        )
    }
}
