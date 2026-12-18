package com.cmc.launcher.ui.screens.content.settings

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.cmc.launcher.R
import com.cmc.launcher.game.update.UpdateDownloadState
import com.cmc.launcher.game.update.UpdateDownloader
import com.cmc.launcher.game.update.UpdateRelease
import com.cmc.launcher.ui.components.DialogFrame
import com.cmc.launcher.ui.components.SimpleAlertDialog
import com.cmc.launcher.ui.components.StaticProgressIndicator
import com.cmc.launcher.ui.theme.Space
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val TAG = "UpdateDownload"

private fun formatMegabytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / 1048576.0)

@Composable
internal fun UpdateDownloadDialog(
    release: UpdateRelease,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var savedPath by remember(release.version) { mutableStateOf<String?>(null) }
    val state by UpdateDownloader.state.collectAsState()
    val running = state is UpdateDownloadState.Running

    LaunchedEffect(release.version) {
        UpdateDownloader.start(release)
    }

    DialogFrame(
        title = stringResource(R.string.pe_update_dialog_title, release.version),
        onDismiss = onDismiss,
        dismissible = !running,
        actions = {
            when (state) {
                is UpdateDownloadState.Running -> {
                    TextButton(
                        onClick = {
                            UpdateDownloader.cancel()
                            Toast.makeText(
                                context,
                                R.string.pe_update_cancelled,
                                Toast.LENGTH_SHORT
                            ).show()
                            onDismiss()
                        }
                    ) {
                        Text(stringResource(R.string.generic_cancel))
                    }
                }
                is UpdateDownloadState.Done -> {
                    val file = (state as UpdateDownloadState.Done).file
                    TextButton(
                        onClick = {
                            scope.launch {
                                val copied = withContext(Dispatchers.IO) {
                                    copyToDownloads(context, file)
                                }
                                savedPath = copied ?: context.getString(R.string.pe_update_save_failed)
                            }
                        }
                    ) {
                        Text(stringResource(R.string.pe_update_save_to_download))
                    }
                    TextButton(onClick = { installApk(context, file) }) {
                        Text(stringResource(R.string.pe_update_install))
                    }
                }
                else -> {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.generic_close))
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            when (val current = state) {
                is UpdateDownloadState.Running -> {
                    StaticProgressIndicator()
                    if (current.selectingSource) {
                        Text(
                            text = stringResource(R.string.pe_update_selecting_source),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = if (current.release.apkSize > 0L) {
                                stringResource(
                                    R.string.pe_update_progress,
                                    formatMegabytes(current.downloaded),
                                    formatMegabytes(current.release.apkSize)
                                )
                            } else {
                                stringResource(
                                    R.string.pe_update_progress_unknown,
                                    formatMegabytes(current.downloaded)
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        current.sourceKey?.let { source ->
                            Text(
                                text = stringResource(R.string.pe_update_source, source),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                is UpdateDownloadState.Done -> {
                    Text(
                        text = stringResource(R.string.pe_update_done_title),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = current.file.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(
                            R.string.pe_update_done_detail,
                            formatMegabytes(current.file.length())
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    savedPath?.let { path ->
                        Text(
                            text = path,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                is UpdateDownloadState.Failed -> {
                    Text(
                        text = stringResource(R.string.pe_update_failed_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = current.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                is UpdateDownloadState.Cancelled -> {
                    Text(
                        text = stringResource(R.string.pe_update_cancelled),
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                UpdateDownloadState.Idle -> {
                    Text(
                        text = stringResource(R.string.pe_update_downloading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun installApk(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { error ->
        Logger.warning(TAG, "Unable to launch the installer", error)
    }
}

private fun copyToDownloads(context: Context, source: File): String? {
    return runCatching {
        val name = source.name
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver
                .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Unable to create a file in Downloads")
            val output = context.contentResolver.openOutputStream(uri)
                ?: error("Unable to open the target file")
            output.use { stream ->
                source.inputStream().use { input -> input.copyTo(stream) }
            }
            "${Environment.DIRECTORY_DOWNLOADS}/$name"
        } else {
            val target = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                name
            )
            source.copyTo(target, overwrite = true)
            target.absolutePath
        }
    }.onFailure {
        Logger.warning(TAG, "Unable to copy the update to Downloads", it)
    }.getOrNull()
}

/**
 * 统一的更新提示宿主：在 [updateRelease] 非空时弹出更新提示，
 * 确认后接管下载中的更新（与手动检查共用同一个下载器状态）。
 * 供设置页手动检查和启动时自动检查复用。
 */
@Composable
internal fun UpdatePromptHost(
    updateRelease: UpdateRelease?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var updateDownload by remember { mutableStateOf<UpdateRelease?>(null) }
    val downloadState by UpdateDownloader.state.collectAsState()
    val shownRelease = updateDownload ?: (downloadState as? UpdateDownloadState.Running)?.release
    shownRelease?.let { release ->
        UpdateDownloadDialog(
            release = release,
            onDismiss = {
                updateDownload = null
                if (UpdateDownloader.state.value !is UpdateDownloadState.Running) {
                    UpdateDownloader.clear()
                }
            }
        )
    }
    updateRelease?.let { release ->
        SimpleAlertDialog(
            title = stringResource(R.string.pe_update_title),
            text = stringResource(R.string.pe_update_found, release.version) +
                    if (release.prerelease) "\n" + stringResource(R.string.pe_update_channel_beta) else "",
            confirmText = stringResource(R.string.pe_update_open),
            onConfirm = {
                if (release.apkUrl == null) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                } else {
                    updateDownload = release
                }
                onDismiss()
            },
            onDismiss = onDismiss
        )
    }
}