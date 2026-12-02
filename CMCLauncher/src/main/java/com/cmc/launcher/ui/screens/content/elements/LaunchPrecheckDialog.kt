package com.cmc.launcher.ui.screens.content.elements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            Text(
                text = stringResource(R.string.pe_precheck_summary, items.size),
                style = MaterialTheme.typography.bodyMedium
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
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