package com.cmc.launcher.ui.screens.content.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.cmc.launcher.R
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.ui.base.BaseScreen
import com.cmc.launcher.ui.kit.CmcPanel
import com.cmc.launcher.ui.kit.CmcSection
import com.cmc.launcher.ui.kit.CmcSwitchRow
import com.cmc.launcher.ui.screens.NestedNavKey
import com.cmc.launcher.ui.screens.NormalNavKey
import com.cmc.launcher.ui.screens.TitledNavKey
import com.cmc.launcher.ui.theme.Space

@Composable
fun GlobalVersionSettingScreen(
    key: NestedNavKey.Settings,
    settingsScreenKey: TitledNavKey?,
    mainScreenKey: TitledNavKey?
) {
    BaseScreen(
        Triple(key, mainScreenKey, false),
        Triple(NormalNavKey.Settings.GlobalVersion, settingsScreenKey, false)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Space.screenH,
                end = Space.screenH,
                top = Space.sm,
                bottom = Space.xxxl
            ),
            verticalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            item {
                CmcSection(
                    title = stringResource(R.string.pe_global_version_section),
                    caption = stringResource(R.string.pe_global_version_caption)
                )
                CmcPanel {
                    CmcSwitchRow(
                        title = stringResource(R.string.versions_config_isolation_title),
                        summary = stringResource(R.string.versions_config_isolation_summary),
                        checked = AllSettings.versionIsolation.state,
                        onCheckedChange = { AllSettings.versionIsolation.save(it) }
                    )
                    CmcSwitchRow(
                        title = stringResource(R.string.settings_game_skip_game_integrity_check_title),
                        summary = stringResource(R.string.settings_game_skip_game_integrity_check_summary),
                        checked = AllSettings.skipGameIntegrityCheck.state,
                        onCheckedChange = { AllSettings.skipGameIntegrityCheck.save(it) }
                    )
                }
            }
            item {
                CmcSection(
                    title = stringResource(R.string.pe_global_version_renderer),
                    caption = stringResource(R.string.pe_global_version_renderer_caption)
                )
                CmcPanel {
                    CmcSwitchRow(
                        title = stringResource(R.string.settings_renderer_sfpew_plugin_layer_title),
                        summary = stringResource(R.string.settings_renderer_sfpew_plugin_layer_summary),
                        checked = AllSettings.sfpewPluginLayer.state,
                        onCheckedChange = { AllSettings.sfpewPluginLayer.save(it) }
                    )
                    CmcSwitchRow(
                        title = stringResource(R.string.renderer_config_sfpew_relaxed_context_title),
                        summary = stringResource(R.string.renderer_config_sfpew_relaxed_context_desc),
                        checked = AllSettings.sfpewRelaxedContext.state,
                        onCheckedChange = { AllSettings.sfpewRelaxedContext.save(it) }
                    )
                }
            }
            item {
                Text(
                    text = stringResource(R.string.pe_global_version_hint),
                    modifier = Modifier.padding(horizontal = Space.sm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}