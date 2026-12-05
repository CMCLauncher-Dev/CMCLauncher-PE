package com.cmc.launcher.ui.screens.content.plugins

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cmc.launcher.R
import com.cmc.launcher.game.plugin.host.InstalledPlugin
import com.cmc.launcher.game.plugin.host.PluginHost
import com.cmc.launcher.game.plugin.host.PluginStore
import com.cmc.launcher.game.plugin.host.StorePlugin
import com.cmc.launcher.ui.base.BaseScreen
import com.cmc.launcher.ui.kit.CmcButton
import com.cmc.launcher.ui.kit.CmcListAction
import com.cmc.launcher.ui.kit.CmcPanel
import com.cmc.launcher.ui.kit.CmcSection
import com.cmc.launcher.ui.kit.CmcTextField
import com.cmc.launcher.ui.screens.NormalNavKey
import com.cmc.launcher.ui.screens.TitledNavKey
import com.cmc.launcher.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun copyToCache(context: Context, uri: Uri): File? = runCatching {
    val target = File(context.cacheDir, "plugin-import.zip")
    val stream = context.contentResolver.openInputStream(uri) ?: return null
    stream.use { input ->
        target.outputStream().use { output -> input.copyTo(output) }
    }
    target
}.getOrNull()

@Composable
fun PluginsScreen(
    screenKey: NormalNavKey.Plugins,
    currentKey: TitledNavKey?,
    onOpenPlugin: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<InstalledPlugin?>(null) }
    val plugins = remember(revision) {
        PluginHost.load(context)
        PluginHost.plugins().toList()
    }

    var storeUrl by remember { mutableStateOf(PluginStore.url(context)) }
    var storePlugins by remember { mutableStateOf<List<StorePlugin>?>(null) }
    var storeError by remember { mutableStateOf<String?>(null) }
    var loadingStore by remember { mutableStateOf(false) }
    var busySlug by remember { mutableStateOf<String?>(null) }
    var progressText by remember { mutableStateOf("") }

    val importer = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val archive = withContext(Dispatchers.IO) { copyToCache(context, uri) }
            if (archive == null) {
                Toast.makeText(context, R.string.pe_plugins_import_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val result = withContext(Dispatchers.IO) { PluginHost.install(context, archive) }
            withContext(Dispatchers.IO) { runCatching { archive.delete() } }
            revision++
            val message = if (result.isSuccess) R.string.pe_plugins_import_done
            else R.string.pe_plugins_import_failed
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    BaseScreen(screenKey = screenKey, currentKey = currentKey) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            CmcPanel(
                Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(Space.screenH)
            ) {
                CmcButton(
                    text = stringResource(R.string.pe_plugins_import),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        importer.launch(
                            arrayOf(
                                "application/zip",
                                "application/x-zip-compressed",
                                "application/octet-stream"
                            )
                        )
                    }
                )

                CmcSection(title = stringResource(R.string.pe_plugins_store))
                CmcTextField(
                    value = storeUrl,
                    onValueChange = { storeUrl = it },
                    placeholder = stringResource(R.string.pe_plugins_store_url)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm)
                ) {
                    CmcButton(
                        text = stringResource(R.string.pe_plugins_store_save),
                        filled = false,
                        onClick = {
                            PluginStore.setUrl(context, storeUrl)
                            Toast.makeText(
                                context,
                                R.string.pe_plugins_store_saved,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                    CmcButton(
                        text = stringResource(R.string.pe_plugins_store_refresh),
                        onClick = {
                            PluginStore.setUrl(context, storeUrl)
                            scope.launch {
                                loadingStore = true
                                storeError = null
                                val result = PluginStore.list(context)
                                loadingStore = false
                                result.onSuccess { storePlugins = it }
                                    .onFailure { storeError = it.message }
                            }
                        }
                    )
                }

                if (loadingStore) {
                    Text(
                        text = stringResource(R.string.generic_loading),
                        modifier = Modifier.padding(top = Space.sm),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                storeError?.let { message ->
                    Text(
                        text = message,
                        modifier = Modifier.padding(top = Space.sm),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                val currentBusy = busySlug
                if (currentBusy != null && progressText.isNotEmpty()) {
                    Text(
                        text = progressText,
                        modifier = Modifier.padding(top = Space.sm),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val remote = storePlugins
                if (remote != null) {
                    if (remote.isEmpty()) {
                        Text(
                            text = stringResource(R.string.pe_plugins_store_empty),
                            modifier = Modifier.padding(top = Space.sm),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        for (item in remote) {
                            val installed = PluginHost.find(item.slug) != null
                            CmcListAction(
                                title = item.name,
                                summary = buildString {
                                    append(item.versionName)
                                    if (item.author.isNotBlank()) {
                                        append(" · ")
                                        append(item.author)
                                    }
                                    append(" · ")
                                    append(item.summary)
                                },
                                iconRes = R.drawable.ic_download_2_outlined,
                                endIconRes = if (installed) R.drawable.ic_check else R.drawable.ic_arrow_right_rounded,
                                enabled = busySlug == null,
                                onClick = {
                                    if (installed) return@CmcListAction
                                    scope.launch {
                                        busySlug = item.slug
                                        progressText = item.name
                                        val archive = PluginStore.download(context, item.slug) { done, total ->
                                            progressText = if (total > 0) {
                                                "${item.name}  ${done * 100 / total}%"
                                            } else {
                                                "${item.name}  ${done / 1024} KB"
                                            }
                                        }
                                        val result = archive.mapCatching { file ->
                                            val installedResult = PluginHost.install(context, file)
                                            runCatching { file.delete() }
                                            installedResult.getOrThrow()
                                        }
                                        busySlug = null
                                        progressText = ""
                                        revision++
                                        Toast.makeText(
                                            context,
                                            if (result.isSuccess) R.string.pe_plugins_install_done
                                            else R.string.pe_plugins_install_failed,
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            )
                        }
                    }
                }

                val current = pendingDelete
                if (current != null) {
                    Text(
                        text = stringResource(R.string.pe_plugins_confirm_delete, current.manifest.name),
                        modifier = Modifier.padding(top = Space.sm),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Row(
                        modifier = Modifier.padding(top = Space.xs),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm)
                    ) {
                        CmcButton(
                            text = stringResource(R.string.generic_confirm),
                            filled = false,
                            onClick = {
                                PluginHost.uninstall(context, current.manifest.id)
                                pendingDelete = null
                                revision++
                            }
                        )
                        CmcButton(
                            text = stringResource(R.string.generic_cancel),
                            filled = false,
                            onClick = { pendingDelete = null }
                        )
                    }
                }

                if (plugins.isEmpty()) {
                    Text(
                        text = stringResource(R.string.pe_plugins_empty),
                        modifier = Modifier.padding(top = Space.lg),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    CmcSection(title = stringResource(R.string.pe_plugins_installed))
                    for (plugin in plugins) {
                        CmcListAction(
                            title = plugin.manifest.name,
                            summary = buildString {
                                append(plugin.manifest.version)
                                if (plugin.manifest.author.isNotBlank()) {
                                    append(" · ")
                                    append(plugin.manifest.author)
                                }
                                if (!plugin.usable) {
                                    append(" · ")
                                    append(stringResource(R.string.pe_plugins_unusable))
                                }
                            },
                            iconRes = R.drawable.ic_extension_outlined,
                            endIconRes = R.drawable.ic_arrow_right_rounded,
                            onClick = {
                                if (plugin.usable) {
                                    onOpenPlugin(plugin.manifest.id)
                                } else {
                                    Toast.makeText(
                                        context,
                                        R.string.pe_plugins_load_failed,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = Space.xs),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { pendingDelete = plugin }) {
                                Text(
                                    text = stringResource(R.string.pe_plugins_uninstall),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PluginScreen(
    screenKey: NormalNavKey.PluginScreen,
    currentKey: TitledNavKey?
) {
    val context = LocalContext.current
    val plugin = remember(screenKey.pluginId) {
        PluginHost.load(context)
        PluginHost.find(screenKey.pluginId)
    }
    BaseScreen(screenKey = screenKey, currentKey = currentKey) {
        if (plugin == null || !plugin.usable) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.pe_plugins_load_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    plugin.createView(viewContext) ?: android.view.View(viewContext)
                }
            )
        }
    }
}