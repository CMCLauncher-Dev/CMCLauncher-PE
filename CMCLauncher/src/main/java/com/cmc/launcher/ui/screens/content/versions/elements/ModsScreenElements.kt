package com.cmc.launcher.ui.screens.content.versions.elements

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.nonInteractiveScrollbar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonSyntaxException
import com.cmc.launcher.R
import com.cmc.launcher.game.download.addon.utils.getMcmodTitle
import com.cmc.launcher.game.download.jvm_server.JvmCrashException
import com.cmc.launcher.game.download.jvm_server.isProcessStartRefused
import com.cmc.launcher.game.version.download.DownloadFailedException
import com.cmc.launcher.game.version.mod.LocalMod
import com.cmc.launcher.game.version.mod.RemoteMod
import com.cmc.launcher.game.version.mod.isEnabled
import com.cmc.launcher.game.version.mod.update.ModUpdater
import com.cmc.launcher.game.version.mod.update.ModManifest
import com.cmc.launcher.ui.components.MarqueeText
import com.cmc.launcher.ui.components.ProgressDialog
import com.cmc.launcher.ui.components.SimpleAlertDialog
import com.cmc.launcher.ui.components.fadeEdge
import com.cmc.launcher.ui.components.verticalScrollWithBar
import com.cmc.launcher.ui.screens.content.elements.TitleTaskFlowDialog
import com.cmc.launcher.ui.screens.content.versions.elements.ModStateFilter.All
import com.cmc.launcher.ui.screens.content.versions.elements.ModStateFilter.Disabled
import com.cmc.launcher.ui.screens.content.versions.elements.ModStateFilter.Enabled
import com.cmc.launcher.utils.logging.Logger
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.serialization.SerializationException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.TimeoutException

sealed interface ModsOperation {
    data object None : ModsOperation

    data object Progress : ModsOperation

    data class Delete(val mod: LocalMod) : ModsOperation
}

sealed interface ModsUpdateOperation {
    data object None : ModsUpdateOperation

    data class Confirm(val manifests: List<ModManifest>) : ModsUpdateOperation

    data object Update : ModsUpdateOperation

    data class Error(val th: Throwable) : ModsUpdateOperation

    data class Success(val count: Int) : ModsUpdateOperation
}

@Composable
fun ModsOperation(
    modsOperation: ModsOperation,
    updateOperation: (ModsOperation) -> Unit,
    onDelete: (LocalMod) -> Unit
) {
    when (modsOperation) {
        is ModsOperation.None -> {}
        is ModsOperation.Progress -> {
            ProgressDialog()
        }
        is ModsOperation.Delete -> {
            val mod = modsOperation.mod
            SimpleAlertDialog(
                title = stringResource(R.string.generic_warning),
                text = stringResource(R.string.mods_manage_delete_warning, mod.name),
                onDismiss = {
                    updateOperation(ModsOperation.None)
                },
                onConfirm = {
                    onDelete(mod)
                    updateOperation(ModsOperation.None)
                }
            )
        }
    }
}

@Composable
fun ModsUpdateOperation(
    operation: ModsUpdateOperation,
    changeOperation: (ModsUpdateOperation) -> Unit,
    modsUpdater: ModUpdater?,
    onUpdate: (List<ModManifest>) -> Unit,
    onCancel: () -> Unit
) {
    when (operation) {
        is ModsUpdateOperation.None -> {}
        is ModsUpdateOperation.Confirm -> {
            val changes = operation.manifests.map { manifest ->
                stringResource(
                    R.string.mods_update_version_change,
                    manifest.data.project.title,
                    manifest.data.currentVersion,
                    manifest.new.platformVersion(),
                )
            }
            SimpleAlertDialog(
                title = stringResource(R.string.mods_update),
                text = changes.joinToString("\n") + "\n\n" + stringResource(R.string.mods_update_dependency_warning),
                confirmText = stringResource(R.string.mods_update),
                onDismiss = { changeOperation(ModsUpdateOperation.None) },
                onConfirm = { onUpdate(operation.manifests) },
            )
        }
        is ModsUpdateOperation.Update -> {
            if (modsUpdater != null) {
                val tasks = modsUpdater.tasksFlow.collectAsStateWithLifecycle()
                if (tasks.value.isNotEmpty()) {

                    TitleTaskFlowDialog(
                        title = stringResource(R.string.mods_update),
                        tasks = tasks.value,
                        onCancel = {
                            onCancel()
                        }
                    )
                }
            }
        }
        is ModsUpdateOperation.Error -> {
            val th = operation.th
            Logger.error("UpdateMods", "Failed to update the mods", th)
            val message = when (th) {
                is HttpRequestTimeoutException, is SocketTimeoutException, is TimeoutException -> stringResource(R.string.error_timeout)
                is UnknownHostException, is UnresolvedAddressException -> stringResource(R.string.error_network_unreachable)
                is ConnectException -> stringResource(R.string.error_connection_failed)
                is SerializationException, is JsonSyntaxException -> stringResource(R.string.error_parse_failed)
                is JvmCrashException -> stringResource(R.string.download_install_error_jvm_crash, th.code)
                is DownloadFailedException -> stringResource(R.string.download_install_error_download_failed)
                else -> when {
                    th.isProcessStartRefused() -> stringResource(R.string.download_install_error_process_start)
                    else -> th.localizedMessage ?: th.message ?: th::class.qualifiedName ?: "Unknown error"
                }
            }
            val dismiss = {
                changeOperation(ModsUpdateOperation.None)
            }
            AlertDialog(
                onDismissRequest = dismiss,
                title = {
                    Text(text = stringResource(R.string.mods_update_failed))
                },
                text = {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fadeEdge(state = scrollState)
                            .verticalScrollWithBar(state = scrollState),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(text = stringResource(R.string.mods_update_failed_text))
                        Text(text = message)
                    }
                },
                confirmButton = {
                    Button(onClick = dismiss) {
                        MarqueeText(text = stringResource(R.string.generic_confirm))
                    }
                }
            )
        }
        is ModsUpdateOperation.Success -> {
            SimpleAlertDialog(
                title = stringResource(R.string.mods_update_success),
                text = stringResource(R.string.mods_update_success_count, operation.count)
            ) {
                changeOperation(ModsUpdateOperation.None)
            }
        }
    }
}

enum class ModStateFilter(val textRes: Int) {
    All(R.string.generic_all),
    Enabled(R.string.generic_enabled),
    Disabled(R.string.generic_disabled)
}

fun List<RemoteMod>.filterMods(
    nameFilter: String,
    stateFilter: ModStateFilter = All,
    context: Context? = null
) = this.filter { mod ->
    val matchesName = nameFilter.isEmpty() || (
            mod.localMod.file.name.contains(nameFilter, true) ||
            mod.localMod.name.contains(nameFilter, true) ||
            mod.projectInfo?.title?.contains(nameFilter, true) == true ||
            mod.mcMod?.getMcmodTitle(mod.localMod.name, context)?.contains(nameFilter, true) == true
    )

    val matchesState = when (stateFilter) {
        All -> true
        Enabled -> mod.localMod.file.isEnabled()
        Disabled -> !mod.localMod.file.isEnabled()
    }

    matchesName && matchesState
}
