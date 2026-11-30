package com.cmc.launcher.ui.screens.content.backup

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cmc.launcher.R
import com.cmc.launcher.game.version.backup.BackupManifest
import com.cmc.launcher.game.version.backup.InstanceBackup
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionsManager
import com.cmc.launcher.ui.components.DialogFrame
import com.cmc.launcher.ui.kit.CmcButton
import com.cmc.launcher.ui.kit.CmcRow
import com.cmc.launcher.ui.kit.CmcTextField
import com.cmc.launcher.ui.theme.Space
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class BackupPage { Role, Export, Import }

@Composable
internal fun InstanceBackupDialog(
    page: BackupPage,
    versions: List<Version>,
    scope: CoroutineScope,
    onPage: (BackupPage) -> Unit,
    onDismiss: () -> Unit
) {
    when (page) {
        BackupPage.Role -> DialogFrame(
            title = stringResource(R.string.pe_backup_title),
            onDismiss = onDismiss,
            actions = {}
        ) {
            Column(
                Modifier.padding(horizontal = Space.xl, vertical = Space.md),
                verticalArrangement = Arrangement.spacedBy(Space.sm)
            ) {
                CmcButton(
                    text = stringResource(R.string.pe_backup_export),
                    onClick = { onPage(BackupPage.Export) },
                    modifier = Modifier.fillMaxWidth()
                )
                CmcButton(
                    text = stringResource(R.string.pe_backup_import),
                    filled = false,
                    onClick = { onPage(BackupPage.Import) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        BackupPage.Export -> ExportDialog(versions, scope, onDismiss)
        BackupPage.Import -> ImportDialog(scope, onDismiss)
    }
}

@Composable
private fun ExportDialog(
    versions: List<Version>,
    scope: CoroutineScope,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(versions.firstOrNull()) }
    var busy by remember { mutableStateOf(false) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val version = selected
        if (uri == null || version == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val ok = InstanceBackup.export(context, version, uri)
            busy = false
            Toast.makeText(
                context,
                if (ok) R.string.pe_backup_export_done else R.string.pe_backup_failed,
                Toast.LENGTH_SHORT
            ).show()
            if (ok) onDismiss()
        }
    }
    DialogFrame(
        title = stringResource(R.string.pe_backup_export),
        onDismiss = onDismiss,
        actions = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.generic_cancel))
            }
            androidx.compose.material3.TextButton(
                enabled = selected != null && !busy,
                onClick = {
                    val version = selected ?: return@TextButton
                    create.launch("${version.getVersionName()}.zip")
                }
            ) {
                Text(stringResource(R.string.pe_backup_start))
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
            Text(
                text = stringResource(R.string.pe_backup_export_hint),
                modifier = Modifier.padding(horizontal = Space.xl, vertical = Space.sm),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyColumn(Modifier.fillMaxWidth()) {
                items(versions, key = { it.getVersionName() }) { version ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !busy) { selected = version }
                            .padding(horizontal = Space.md)
                    ) {
                        CmcRow(
                            modifier = Modifier.fillMaxWidth(),
                            title = version.getVersionName(),
                            summary = version.getVersionInfo()?.minecraftVersion,
                            titleColor = if (version == selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportDialog(
    scope: CoroutineScope,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var manifest by remember { mutableStateOf<BackupManifest?>(null) }
    var source by remember { mutableStateOf<Uri?>(null) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = InstanceBackup.inspect(context, uri)
            if (result == null) {
                error = R.string.pe_backup_invalid
            } else {
                source = uri
                manifest = result
                name = result.versionName
            }
        }
    }
    DialogFrame(
        title = stringResource(R.string.pe_backup_import),
        onDismiss = onDismiss,
        actions = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.generic_cancel))
            }
            androidx.compose.material3.TextButton(
                enabled = source != null && name.isNotBlank() && !busy,
                onClick = {
                    val uri = source ?: return@TextButton
                    val target = name.trim()
                    scope.launch {
                        busy = true
                        val ok = InstanceBackup.restore(context, uri, target)
                        if (ok) {
                            withContext(Dispatchers.Main) {
                                VersionsManager.refresh(
                                    "InstanceBackup.restore",
                                    trySetVersion = target
                                )
                            }
                        }
                        busy = false
                        Toast.makeText(
                            context,
                            if (ok) R.string.pe_backup_import_done else R.string.pe_backup_failed,
                            Toast.LENGTH_SHORT
                        ).show()
                        if (ok) onDismiss()
                    }
                }
            ) {
                Text(stringResource(R.string.pe_backup_start))
            }
        }
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            if (manifest == null) {
                Text(
                    text = stringResource(R.string.pe_backup_import_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CmcButton(
                    text = stringResource(R.string.pe_backup_pick_file),
                    onClick = { open.launch(arrayOf("application/zip", "application/octet-stream")) },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Text(
                    text = stringResource(
                        R.string.pe_backup_manifest,
                        manifest?.versionName.orEmpty(),
                        manifest?.minecraftVersion.orEmpty()
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CmcTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = stringResource(R.string.pe_backup_name_hint)
                )
            }
            error?.let {
                Text(
                    text = stringResource(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}