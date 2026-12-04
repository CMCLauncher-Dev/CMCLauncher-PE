package com.cmc.launcher.ui.screens.content.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.cmc.launcher.R
import com.cmc.launcher.game.version.installed.GraphicsApi
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.ui.base.BaseScreen
import com.cmc.launcher.ui.kit.CmcPanel
import com.cmc.launcher.ui.kit.CmcSection
import com.cmc.launcher.ui.kit.CmcSegmented
import com.cmc.launcher.ui.kit.CmcSwitchRow
import com.cmc.launcher.ui.kit.CmcTextField
import com.cmc.launcher.ui.screens.NormalNavKey
import com.cmc.launcher.ui.screens.TitledNavKey
import com.cmc.launcher.ui.theme.Space

@Composable
fun GlobalVersionSettingScreen(
    screenKey: NormalNavKey.GlobalVersion,
    currentKey: TitledNavKey?
) {
    BaseScreen(screenKey, currentKey) {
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
                CmcSection(
                    title = stringResource(R.string.pe_gv_launch_section),
                    caption = stringResource(R.string.pe_gv_launch_caption)
                )
                CmcPanel {
                    FieldLabel(stringResource(R.string.pe_gv_renderer))
                    CmcTextField(
                        value = AllSettings.renderer.state,
                        onValueChange = { AllSettings.renderer.save(it) },
                        placeholder = stringResource(R.string.pe_gv_auto)
                    )
                    FieldLabel(stringResource(R.string.pe_gv_java))
                    CmcTextField(
                        value = AllSettings.javaRuntime.state,
                        onValueChange = { AllSettings.javaRuntime.save(it) },
                        placeholder = stringResource(R.string.pe_gv_auto)
                    )
                    FieldLabel(stringResource(R.string.pe_gv_jvm))
                    CmcTextField(
                        value = AllSettings.jvmArgs.state,
                        onValueChange = { AllSettings.jvmArgs.save(it) },
                        placeholder = stringResource(R.string.pe_gv_auto),
                        singleLine = false
                    )
                    FieldLabel(stringResource(R.string.pe_gv_ram))
                    val ram = AllSettings.ramAllocation.state
                    CmcTextField(
                        value = ram?.takeIf { it > 0 }?.toString().orEmpty(),
                        onValueChange = { text ->
                            val parsed = text.filter { it.isDigit() }.toIntOrNull()
                            AllSettings.ramAllocation.save(parsed?.takeIf { it >= 256 })
                        },
                        placeholder = stringResource(R.string.pe_gv_auto)
                    )
                }
            }
            item {
                CmcSection(
                    title = stringResource(R.string.pe_gv_api),
                    caption = stringResource(R.string.pe_gv_api_caption)
                )
                CmcPanel {
                    val options = listOf(
                        stringResource(R.string.pe_gv_api_default),
                        stringResource(R.string.pe_gv_api_opengl),
                        stringResource(R.string.pe_gv_api_vulkan)
                    )
                    val current = AllSettings.graphicsApi.state
                    val selected = when (current) {
                        GraphicsApi.VULKAN -> 2
                        GraphicsApi.OPENGL, GraphicsApi.DEFAULT_OPENGL -> 1
                        else -> 0
                    }
                    CmcSegmented(
                        options = options,
                        selectedIndex = selected,
                        onSelect = { index ->
                            val target = when (index) {
                                2 -> GraphicsApi.VULKAN
                                1 -> GraphicsApi.OPENGL
                                else -> GraphicsApi.DEFAULT
                            }
                            AllSettings.graphicsApi.save(target)
                        }
                    )
                }
            }
            item {
                CmcSection(
                    title = stringResource(R.string.pe_gv_custom_renderer),
                    caption = stringResource(R.string.pe_gv_custom_renderer_caption)
                )
                CmcPanel {
                    FieldLabel(stringResource(R.string.pe_gv_cr_name))
                    CmcTextField(
                        value = AllSettings.customRendererName.state,
                        onValueChange = { AllSettings.customRendererName.save(it) },
                        placeholder = stringResource(R.string.pe_gv_cr_name_hint)
                    )
                    FieldLabel(stringResource(R.string.pe_gv_cr_gl))
                    CmcTextField(
                        value = AllSettings.customRendererGl.state,
                        onValueChange = { AllSettings.customRendererGl.save(it) },
                        placeholder = "/data/local/tmp/libGL.so"
                    )
                    FieldLabel(stringResource(R.string.pe_gv_cr_egl))
                    CmcTextField(
                        value = AllSettings.customRendererEgl.state,
                        onValueChange = { AllSettings.customRendererEgl.save(it) },
                        placeholder = "/data/local/tmp/libEGL.so"
                    )
                    FieldLabel(stringResource(R.string.pe_gv_cr_driver))
                    CmcTextField(
                        value = AllSettings.customRendererDriver.state,
                        onValueChange = { AllSettings.customRendererDriver.save(it) },
                        placeholder = stringResource(R.string.pe_gv_cr_driver_hint)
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

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth().padding(top = Space.sm, bottom = Space.xs),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}