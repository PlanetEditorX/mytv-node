package top.yogiczy.mytv.tv.ui.screen.settings

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.ControlCamera
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.DisplaySettings
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.utils.saveFocusRestorer

/** 主页 / 设置网格里的一格：内容导航（直播、频道…）与设置入口统一成瓦片。 */
private data class HubTile(
    val title: String,
    val icon: ImageVector,
    val onSelect: () -> Unit,
)

/** 按功能分组的一段：组标题 + 若干瓦片。 */
private data class HubGroup(
    val title: String,
    val tiles: List<HubTile>,
)

/**
 * 主页 = 设置。原来独立的「仪表盘 / 主界面」已并入这里：
 * 顶部是内容导航（直播 / 全部频道 / 收藏 / 搜索 / 推送），下面按功能分组排布所有设置入口，
 * 沿用设置页的自动换行网格（6 列，每瓦片占 2 列，一行 3 个）。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsCategoriesScreen(
    modifier: Modifier = Modifier,
    toSettingsCategoryScreen: (category: SettingsCategories) -> Unit = {},
    toLiveScreen: () -> Unit = {},
    toChannelsScreen: () -> Unit = {},
    toFavoritesScreen: () -> Unit = {},
    toSearchScreen: () -> Unit = {},
    toPushScreen: () -> Unit = {},
    toVodSourceScreen: () -> Unit = {},
    toVodHistoryScreen: () -> Unit = {},
    toAboutScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()

    fun catTile(category: SettingsCategories): HubTile =
        HubTile(category.title, category.icon) { toSettingsCategoryScreen(category) }

    val groups = listOf(
        HubGroup(
            title = "内容与导航",
            tiles = listOf(
                HubTile("直播", Icons.Outlined.Tv, toLiveScreen),
                HubTile("全部频道", Icons.Outlined.GridView, toChannelsScreen),
                HubTile("收藏", Icons.Outlined.FavoriteBorder, toFavoritesScreen),
                HubTile("搜索", Icons.Outlined.Search, toSearchScreen),
                HubTile("推送", Icons.Outlined.CloudUpload, toPushScreen),
                HubTile("观看历史", Icons.Outlined.History, toVodHistoryScreen),
                HubTile("点播源", Icons.Outlined.VideoLibrary, toVodSourceScreen),
            ),
        ),
        HubGroup(
            title = "直播源与节目单",
            tiles = listOf(catTile(SettingsCategories.IPTV), catTile(SettingsCategories.EPG)),
        ),
        HubGroup(
            title = "播放与显示",
            tiles = listOf(
                catTile(SettingsCategories.VIDEO_PLAYER),
                catTile(SettingsCategories.UI),
                catTile(SettingsCategories.THEME),
                catTile(SettingsCategories.CONTROL),
            ),
        ),
        HubGroup(
            title = "应用与系统",
            tiles = listOf(
                catTile(SettingsCategories.APP),
                catTile(SettingsCategories.UPDATE),
                catTile(SettingsCategories.NETWORK),
                catTile(SettingsCategories.CLOUD_SYNC),
            ),
        ),
        HubGroup(
            title = "高级与关于",
            tiles = listOf(
                catTile(SettingsCategories.PERMISSIONS),
                catTile(SettingsCategories.DEBUG),
                catTile(SettingsCategories.LOG),
                HubTile("关于", Icons.Outlined.Info, toAboutScreen),
            ),
        ),
    )

    AppScreen(
        modifier = modifier
            .padding(top = 10.dp)
            .focusOnLaunched(),
        header = { Text("主页") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        val firstItemFocusRequester = remember { FocusRequester() }

        LazyVerticalGrid(
            modifier = Modifier.ifElse(
                settingsVM.uiFocusOptimize,
                Modifier.saveFocusRestorer { firstItemFocusRequester },
            ),
            columns = GridCells.Fixed(6),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            var firstTileAssigned = false

            groups.forEach { group ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    HubGroupHeader(group.title)
                }
                group.tiles.forEach { tile ->
                    item {
                        val itemModifier = if (!firstTileAssigned) {
                            firstTileAssigned = true
                            Modifier.focusRequester(firstItemFocusRequester)
                        } else {
                            Modifier
                        }
                        SettingsCategoryItem(
                            modifier = itemModifier,
                            title = tile.title,
                            imageVector = tile.icon,
                            onSelected = tile.onSelect,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HubGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
    )
}

@Composable
private fun SettingsCategoryItem(
    modifier: Modifier = Modifier,
    title: String,
    imageVector: ImageVector,
    onSelected: () -> Unit = {},
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .size(2.gridColumns())
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(onSelect = onSelected),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.onSurface.copy(0.1f),
        ),
        onClick = {},
    ) {
        if (title == SettingsCategories.THEME.title && isFocused) {
            SettingsCategoryItemThemeBackground()
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(imageVector, contentDescription = null, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun SettingsCategoryItemThemeBackground() {
    val colors = listOf(
        Color(0xFFE8FBFC),
        Color(0xFFB3EAFD),
        Color(0xFFBED6FF),
        Color(0xFFD7CFFE),
        Color(0xFFE8CEF2),
        Color(0xFFFBCFDB),
        Color(0xFFFFECC0),
    )

    val infiniteTransition = rememberInfiniteTransition(label = "")
    val animatedOffset = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "",
    )

    var size by remember { mutableStateOf(IntSize(0, 0)) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .background(
                Brush.linearGradient(
                    colors = colors,
                    start = Offset(
                        -animatedOffset.value * size.width / 2,
                        -animatedOffset.value * size.height / 2
                    ),
                    end = Offset(
                        -animatedOffset.value * size.width + size.width * 2,
                        -animatedOffset.value * size.height + size.height * 2
                    ),
                )
            )
    )
}

enum class SettingsCategories(
    val icon: ImageVector,
    val title: String,
) {
    APP(Icons.Outlined.Devices, "应用"),
    IPTV(Icons.Outlined.LiveTv, "直播源"),
    EPG(Icons.AutoMirrored.Outlined.LibraryBooks, "节目单"),
    UI(Icons.Outlined.DisplaySettings, "界面"),
    CONTROL(Icons.Outlined.ControlCamera, "控制"),
    VIDEO_PLAYER(Icons.Outlined.SmartDisplay, "播放器"),
    UPDATE(Icons.Outlined.Update, "更新"),

    // FAVORITE(Icons.Outlined.FavoriteBorder, "收藏"),
    // EPG_RESERVE(Icons.Default.BookmarkBorder, "预约"),
    NETWORK(Icons.Outlined.Wifi, "网络"),
    THEME(Icons.Outlined.ColorLens, "主题"),
    CLOUD_SYNC(Icons.Outlined.CloudSync, "云同步"),
    DEBUG(Icons.Outlined.BugReport, "调试"),
    LOG(Icons.AutoMirrored.Outlined.FormatListBulleted, "日志"),
    PERMISSIONS(Icons.Outlined.Shield, "权限"),
}

enum class SettingsSubCategories {
    IPTV_SOURCE,
    IPTV_SOURCE_CACHE_TIME,
    CHANNEL_GROUP_VISIBILITY,
    CHANNEL_HIDDEN_LIST,
    NODE_SERVICE,
    AI_BRIDGE,
    REMOTE_PUSH,
    VOD_BUILTIN,
    BOOT_LAUNCH_DELAY,
    SUBSCRIPTION_COMPAT_MODE,
    IPTV_HYBRID_MODE,
    AGGREGATE,
    EPG_SOURCE,
    EPG_REFRESH_TIME_THRESHOLD,
    UI_TIME_SHOW_MODE,
    UI_SCREEN_AUTO_CLOSE_DELAY,
    UI_DENSITY_SCALE_RATIO,
    UI_FONT_SCALE_RATIO,
    VIDEO_PLAYER_CORE,
    VIDEO_PLAYER_RENDER_MODE,
    VIDEO_PLAYER_DISPLAY_MODE,
    VIDEO_PLAYER_LOAD_TIMEOUT,
    VIDEO_PLAYER_STUCK_RECONNECT,
    WEBVIEW_CORE,
    CLOUD_SYNC_PROVIDER,
    VOD_SOURCE,
    VOD_HISTORY,
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsCategoriesScreenPreview() {
    MyTvTheme {
        SettingsCategoriesScreen()
        PreviewWithLayoutGrids { }
    }
}

@Preview
@Composable
private fun SettingsCategoryItemThemePreview() {
    MyTvTheme {
        SettingsCategoryItem(
            modifier = Modifier
                .focusOnLaunched()
                .padding(20.dp),
            title = SettingsCategories.THEME.title,
            imageVector = SettingsCategories.THEME.icon,
        )
    }
}
