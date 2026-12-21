package top.yogiczy.mytv.mobile.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class Screens(
    val isTabItem: Boolean = false,
    val tabIcon: ImageVector? = null,
    val label: String? = null,
) {
    Channels(isTabItem = true, tabIcon = Icons.Default.LiveTv, label = "频道"),
    Favorites(isTabItem = true, tabIcon = Icons.Default.Favorite, label = "收藏"),
    Settings(isTabItem = true, tabIcon = Icons.Default.Settings, label = "设置"),
    Player,

    ;

    operator fun invoke(): String = name
}
