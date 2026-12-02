package com.cmc.launcher.ui.activities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.cmc.launcher.R
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.setting.enums.LauncherOrientation
import com.cmc.launcher.ui.components.DialogFrame
import com.cmc.launcher.ui.kit.CmcButton
import com.cmc.launcher.ui.theme.Space

@Composable
internal fun LauncherOrientationChooser() {
    if (AllSettings.launcherOrientationChosen.state) return
    val choose: (LauncherOrientation) -> Unit = { orientation ->
        AllSettings.launcherOrientation.save(orientation)
        AllSettings.launcherOrientationChosen.save(true)
    }
    DialogFrame(
        title = stringResource(R.string.pe_orientation_title),
        onDismiss = { },
        actions = {}
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            Text(
                text = stringResource(R.string.pe_orientation_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CmcButton(
                text = stringResource(R.string.pe_orientation_portrait),
                onClick = { choose(LauncherOrientation.PORTRAIT) },
                modifier = Modifier.fillMaxWidth()
            )
            CmcButton(
                text = stringResource(R.string.pe_orientation_landscape),
                filled = false,
                onClick = { choose(LauncherOrientation.LANDSCAPE) },
                modifier = Modifier.fillMaxWidth()
            )
            CmcButton(
                text = stringResource(R.string.pe_orientation_auto),
                filled = false,
                onClick = { choose(LauncherOrientation.AUTO) },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = stringResource(R.string.pe_orientation_change_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}