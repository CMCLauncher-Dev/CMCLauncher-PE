package com.cmc.launcher.ui.screens.content.elements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.cmc.launcher.R
import com.cmc.launcher.game.launch.PrecheckItem
import com.cmc.launcher.game.launch.PrecheckLevel
import com.cmc.launcher.ui.components.DialogFrame
import com.cmc.launcher.ui.theme.Space

@Composable
internal fun LaunchPrecheckDialog(
    items: List<PrecheckItem>,
    onCancel: () -> Unit,
    onContinue: () -> Unit
) {
    DialogFrame(
        title = stringResource(R.string.pe_precheck_title),
        onDismiss = onCancel,
        actions = {
            androidx.compose.material3.TextButton(onClick = onCancel) {
                Text(stringResource(R.string.generic_cancel))
            }
            androidx.compose.material3.TextButton(onClick = onContinue) {
                Text(stringResource(R.string.pe_precheck_continue))
            }
        }
    ) {
        // 内容区域使用弹性权重且不强制填充：高度不足时优先压缩内容而不是挤压底部按钮栏，
        // 避免横屏/竖屏下「继续」按钮被挤出可视区域导致无法启动游戏（issue #12）。
        // Use an elastic non-fill weight for the content area: when the window height
        // is limited (e.g. landscape), the content shrinks first instead of squeezing the
        // bottom action buttons out of view, which previously blocked launching (issue #12).
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).padding(horizontal = Space.xl, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            Text(
                text = stringResource(R.string.pe_precheck_summary, items.size),
                style = MaterialTheme.typography.bodyMedium
            )
            // 列表改为弹性权重代替固定高度，空间不足时在内部滚动而非撑爆弹窗。
            // Replaced the fixed max height with an elastic weight so the list scrolls
            // within the available space instead of expanding the dialog beyond the window.
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(Space.sm)
            ) {
                items(items, key = { "${it.kind.name}-${it.title}" }) { item ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = when (item.level) {
                                PrecheckLevel.Error -> MaterialTheme.colorScheme.error
                                PrecheckLevel.Warning -> MaterialTheme.colorScheme.tertiary
                                PrecheckLevel.Info -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Text(
                            text = item.detail,
                            modifier = Modifier.padding(top = Space.xxs),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = stringResource(R.string.pe_precheck_suggestion, item.suggestion),
                            modifier = Modifier.padding(top = Space.xxs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}