package com.cmc.launcher.ui.screens.content.backup

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cmc.launcher.R
import com.cmc.launcher.game.version.backup.BackupManifest
import com.cmc.launcher.game.version.backup.BackupProgress
import com.cmc.launcher.game.version.backup.InstanceBackup
import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionsManager
import com.cmc.launcher.ui.components.DialogFrame
import com.cmc.launcher.ui.components.StaticProgressIndicator
import com.cmc.launcher.ui.kit.CmcButton
import com.cmc.launcher.ui.kit.CmcRow
import com.cmc.launcher.ui.kit.CmcTextField
import com.cmc.launcher.ui.theme.Alpha
import com.cmc.launcher.ui.theme.Radius
import com.cmc.launcher.ui.theme.Space
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

internal enum class BackupPage { Role, Export, Import }

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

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
private fun ProgressDialog(
    title: String,
    progress: BackupProgress?,
    onCancel: () -> Unit
) {
    DialogFrame(
        title = title,
        onDismiss = onCancel,
        actions = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.generic_cancel))
            }
        }
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            StaticProgressIndicator()
            Text(
                text = if (progress == null) {
                    stringResource(R.string.pe_backup_progress_preparing)
                } else {
                    stringResource(
                        R.string.pe_backup_progress_detail,
                        progress.files,
                        formatBytes(progress.bytes)
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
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
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<BackupProgress?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val version = selected
        if (uri == null || version == null) return@rememberLauncherForActivityResult
        progress = null
        job = scope.launch {
            val ok = InstanceBackup.export(context, version, uri) { value ->
                progress = value
            }
            job = null
            progress = null
            Toast.makeText(
                context,
                if (ok) R.string.pe_backup_export_done else R.string.pe_backup_failed,
                Toast.LENGTH_SHORT
            ).show()
            if (ok) onDismiss()
        }
    }

    job?.let { running ->
        ProgressDialog(
            title = stringResource(R.string.pe_backup_export),
            progress = progress,
            onCancel = {
                running.cancel()
                job = null
                progress = null
            }
        )
        return
    }

    DialogFrame(
        title = stringResource(R.string.pe_backup_export),
        onDismiss = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.generic_cancel))
            }
            TextButton(
                enabled = selected != null,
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
                    val active = version == selected
                    val shape = RoundedCornerShape(Radius.small)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.xs)
                            .clip(shape)
                            .background(
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = Alpha.soft)
                                else androidx.compose.ui.graphics.Color.Transparent
                            )
                            .clickable { selected = version }
                    ) {
                        CmcRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.sm),
                            title = version.getVersionName(),
                            summary = version.getVersionInfo()?.minecraftVersion,
                            titleColor = if (active) MaterialTheme.colorScheme.primary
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
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<BackupProgress?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = InstanceBackup.inspect(context, uri)
            if (result == null) {
                error = R.string.pe_backup_invalid
            } else {
                error = null
                source = uri
                manifest = result
                name = result.versionName
            }
        }
    }

    job?.let { running ->
        ProgressDialog(
            title = stringResource(R.string.pe_backup_import),
            progress = progress,
            onCancel = {
                running.cancel()
                job = null
                progress = null
            }
        )
        return
    }

    DialogFrame(
        title = stringResource(R.string.pe_backup_import),
        onDismiss = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.generic_cancel))
            }
            TextButton(
                enabled = source != null && name.isNotBlank(),
                onClick = {
                    val uri = source ?: return@TextButton
                    val target = name.trim()
                    progress = null
                    job = scope.launch {
                        val result = InstanceBackup.restore(context, uri, target) { value ->
                            progress = value
                        }
                        if (result.success) {
                            withContext(Dispatchers.Main) {
                                VersionsManager.refresh(
                                    "InstanceBackup.restore",
                                    trySetVersion = target
                                )
                            }
                        }
                        job = null
                        progress = null
                        Toast.makeText(
                            context,
                            if (result.success) R.string.pe_backup_import_done else R.string.pe_backup_failed,
                            Toast.LENGTH_SHORT
                        ).show()
                        if (result.success && result.missingClientJar) {
                            Toast.makeText(
                                context,
                                R.string.pe_backup_missing_jar,
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        if (result.success) onDismiss()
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
                val current = manifest
                Text(
                    text = stringResource(
                        R.string.pe_backup_manifest,
                        current?.versionName.orEmpty(),
                        current?.minecraftVersion.orEmpty()
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (current?.hasClientJar == false) {
                    Text(
                        text = stringResource(R.string.pe_backup_manifest_no_jar),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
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