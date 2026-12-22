package top.yogiczy.mytv.mobile.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class Screens(
    val isTabItem: Boolean = false,
    val tabIcon: ImageVector? = null,
    val label: String? = null,
) {
    Channels(isTabItem = true, tabIcon = Icons.Default.LiveTv, label = "直播"),
    Vod(isTabItem = true, tabIcon = Icons.Default.Movie, label = "影视"),
    Favorites(isTabItem = true, tabIcon = Icons.Default.Favorite, label = "收藏"),
    Settings(isTabItem = true, tabIcon = Icons.Default.Settings, label = "设置"),
    VodDetail,
    VodSearch,
    VodHistory,
    VodPlayer,
    Player,

    ;

    operator fun invoke(): String = name
}
