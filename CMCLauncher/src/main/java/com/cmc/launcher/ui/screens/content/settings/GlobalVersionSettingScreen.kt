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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.activity.compose.rememberLauncherForActivityResult
import java.io.File
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import com.cmc.launcher.path.PathManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.TextButton
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import android.provider.OpenableColumns
import android.net.Uri
import android.content.Context
import androidx.compose.ui.res.stringResource
import com.cmc.launcher.R
import com.cmc.launcher.game.version.installed.GraphicsApi
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.setting.enums.ResolutionRule
import com.cmc.launcher.ui.components.MenuListLayout
import com.cmc.launcher.ui.base.BaseScreen
import com.cmc.launcher.ui.kit.CmcPanel
import com.cmc.launcher.ui.kit.CmcSection
import com.cmc.launcher.ui.kit.CmcSegmented
import com.cmc.launcher.ui.kit.CmcSwitchRow
import com.cmc.launcher.ui.kit.CmcTextField
import com.cmc.launcher.ui.screens.NormalNavKey
import com.cmc.launcher.ui.screens.TitledNavKey
import com.cmc.launcher.ui.theme.Space
import com.cmc.launcher.utils.ensureCustomResolutionInitialized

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
                val displayContext = LocalContext.current
                CmcPanel {
                    MenuListLayout(
                        modifier = Modifier.fillMaxWidth(),
                        title = stringResource(R.string.settings_renderer_resolution_rule_title),
                        items = ResolutionRule.entries,
                        currentItem = AllSettings.resolutionRule.state,
                        onItemChange = { rule ->
                            if (rule == ResolutionRule.CUSTOM) {
                                ensureCustomResolutionInitialized(displayContext)
                            }
                            AllSettings.resolutionRule.save(rule)
                        },
                        getItemText = { stringResource(it.nameRes) }
                    )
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
                    val savedRam = remember { AllSettings.ramAllocation.getValue() }
                    var ramText by remember { mutableStateOf(savedRam?.takeIf { it > 0 }?.toString().orEmpty()) }
                    CmcTextField(
                        value = ramText,
                        onValueChange = { text ->
                            val digits = text.filter { it.isDigit() }.take(6)
                            ramText = digits
                            if (digits.isEmpty()) {
                                AllSettings.ramAllocation.save(null)
                            } else {
                                digits.toIntOrNull()?.takeIf { it >= 256 }?.let {
                                    AllSettings.ramAllocation.save(it)
                                }
                            }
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
                    val context = LocalContext.current
                    val scope = rememberCoroutineScope()
                    val glPicker = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocument()
                    ) { uri: Uri? ->
                        if (uri == null) return@rememberLauncherForActivityResult
                        scope.launch {
                            val path = withContext(Dispatchers.IO) { copyRendererLibrary(context, uri) }
                            if (path != null) {
                                AllSettings.customRendererGl.save(path)
                            } else {
                                Toast.makeText(
                                    context,
                                    R.string.pe_gv_pick_failed,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                    val eglPicker = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocument()
                    ) { uri: Uri? ->
                        if (uri == null) return@rememberLauncherForActivityResult
                        scope.launch {
                            val path = withContext(Dispatchers.IO) { copyRendererLibrary(context, uri) }
                            if (path != null) {
                                AllSettings.customRendererEgl.save(path)
                            } else {
                                Toast.makeText(
                                    context,
                                    R.string.pe_gv_pick_failed,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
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
                    TextButton(onClick = { glPicker.launch(arrayOf("*/*")) }) {
                        Text(stringResource(R.string.pe_gv_pick_gl))
                    }
                    FieldLabel(stringResource(R.string.pe_gv_cr_egl))
                    CmcTextField(
                        value = AllSettings.customRendererEgl.state,
                        onValueChange = { AllSettings.customRendererEgl.save(it) },
                        placeholder = "/data/local/tmp/libEGL.so"
                    )
                    TextButton(onClick = { eglPicker.launch(arrayOf("*/*")) }) {
                        Text(stringResource(R.string.pe_gv_pick_egl))
                    }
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
private fun copyRendererLibrary(context: Context, uri: Uri): String? {
    return runCatching {
        val dir = File(PathManager.DIR_FILES_EXTERNAL, "custom_renderer")
        if (!dir.isDirectory && !dir.mkdirs()) error("Unable to create the renderer directory")
        val name = queryDisplayName(context, uri) ?: "lib-${System.currentTimeMillis()}.so"
        val target = File(dir, name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Unable to read the selected file")
        target.absolutePath
    }.getOrNull()
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()
}
