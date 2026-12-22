package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsSectionHeader
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme

/**
 * 主页布局：内容导航下各内容区的排序与显隐。
 *
 * 原先 8 个区块各占「位置 + 显示」两行（16 行）塞在「界面」页中间，
 * 把常用显示开关全顶到后面；单独拆一页，界面页只留入口。
 */
@Composable
fun SettingsHomeLayoutScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { Text("设置 / 界面 / 主页布局") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        HOME_LAYOUT_SECTIONS.forEach { section ->
            item {
                HomeSectionOrderItem(
                    modifier = if (section == HOME_LAYOUT_SECTIONS.first()) {
                        Modifier.focusRequester(firstItemFocusRequester)
                    } else {
                        Modifier
                    },
                    title = "${section.second}位置",
                    order = settingsViewModel.uiHomeSectionOrder,
                    section = section.first,
                    onMove = { settingsViewModel.moveHomeSection(section.first, it) },
                )
            }
            item {
                HomeSectionVisibilityItem(
                    title = "显示${section.second}",
                    visible = section.first !in settingsViewModel.uiHomeSectionHidden.split(","),
                    canHide = section.first != "nav",
                    onToggle = { settingsViewModel.toggleHomeSectionHidden(section.first) },
                )
            }
        }
    }
}

private val HOME_LAYOUT_SECTIONS = listOf(
    "nav" to "内容导航",
    "recent" to "最近观看",
    "carousel" to "本季热门轮播",
    "follow" to "追番更新",
    "site" to "站点推荐",
    "animeHot" to "番剧 · 本季热播",
    "animeRank" to "番剧 · 高分经典",
    "tv" to "电视剧",
    "movie" to "电影",
)

@Composable
private fun HomeSectionVisibilityItem(
    title: String,
    visible: Boolean,
    canHide: Boolean,
    onToggle: () -> Unit,
) {
    SettingsListItem(
        headlineContent = title,
        supportingContent = if (canHide) {
            "关闭后该模块不显示在主界面"
        } else {
            "内容导航固定显示，避免隐藏后无法进入其他页面"
        },
        trailingContent = {
            Switch(visible, null)
        },
        onSelect = { if (canHide) onToggle() },
    )
}

@Composable
private fun HomeSectionOrderItem(
    modifier: Modifier = Modifier,
    title: String,
    order: String,
    section: String,
    onMove: (Int) -> Unit,
) {
    val labels = HOME_LAYOUT_SECTIONS.toMap()
    val parts = order.split(",").filter { it.isNotBlank() }
    val position = parts.indexOf(section).takeIf { it >= 0 }?.plus(1) ?: 1
    val summary = parts.mapNotNull { labels[it] }.joinToString(" → ")

    SettingsListItem(
        modifier = modifier,
        headlineContent = title,
        supportingContent = "当前：$summary；按确定上移一位（循环）",
        trailingContent = { Text("第 $position 位") },
        onSelect = { onMove(-1) },
    )
}

@Preview(device = "id:Android TV (720p)")
@Composable
private fun SettingsHomeLayoutScreenPreview() {
    MyTvTheme {
        SettingsHomeLayoutScreen()
    }
}
