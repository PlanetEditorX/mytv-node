package top.yogiczy.mytv.tv.ui.screen.settings.components

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

/**
 * 设置列表里的小节标题。
 *
 * 一个分类页塞了十几项以后，光靠条目顺序很难看出哪些是一类；
 * 用小标题按功能分段（源 / 频道 / 换台 / 缓存…），比再拆一层页面省一次点击。
 */
@Composable
fun SettingsSectionHeader(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
    )
}
