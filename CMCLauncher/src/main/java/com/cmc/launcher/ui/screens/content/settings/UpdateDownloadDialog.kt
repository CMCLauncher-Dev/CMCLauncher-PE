package com.cmc.launcher.ui.screens.content.settings

import android.content.ContentValues
import android.content.Context
import android.widget.Toast
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.cmc.launcher.R
import com.cmc.launcher.game.download.engine.DownloadEngine
import com.cmc.launcher.game.download.engine.DownloadRequest
import com.cmc.launcher.game.update.UpdateRelease
import com.cmc.launcher.path.PathManager
import com.cmc.launcher.ui.components.DialogFrame
import com.cmc.launcher.ui.components.StaticProgressIndicator
import com.cmc.launcher.ui.theme.Space
import com.cmc.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val TAG = "UpdateDownload"

private sealed interface UpdateState {
    data object Downloading : UpdateState
    data class Done(val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

private fun formatMegabytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / 1048576.0)

@Composable
internal fun UpdateDownloadDialog(
    release: UpdateRelease,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember(release.version) { mutableStateOf<UpdateState>(UpdateState.Downloading) }
    var downloaded by remember(release.version) { mutableLongStateOf(0L) }
    var savedPath by remember(release.version) { mutableStateOf<String?>(null) }

    LaunchedEffect(release.version) {
        val url = release.apkUrl
        if (url == null) {
            state = UpdateState.Failed(context.getString(R.string.pe_update_no_apk))
            return@LaunchedEffect
        }
        val fileName = url.substringAfterLast('/').substringBefore('?')
            .ifBlank { "CMCLauncher-${release.version}.apk" }
        val directory = File(PathManager.DIR_FILES_EXTERNAL, "update")
        val target = File(directory, fileName)
        try {
            withContext(Dispatchers.IO) {
                directory.mkdirs()
                DownloadEngine.download(
                    request = DownloadRequest(listOf(url), target),
                    sizeCallback = { delta -> downloaded += delta }
                )
            }
            if (target.length() <= 0L) {
                state = UpdateState.Failed(context.getString(R.string.pe_update_file_empty))
            } else {
                Logger.info(TAG, "Update downloaded to ${target.absolutePath} (${target.length()} bytes)")
                state = UpdateState.Done(target)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Logger.warning(TAG, "Update download failed", error)
            state = UpdateState.Failed(error.message ?: error.javaClass.simpleName)
        }
    }

    DialogFrame(
        title = stringResource(R.string.pe_update_dialog_title, release.version),
        onDismiss = onDismiss,
        dismissible = state !is UpdateState.Downloading,
        actions = {
            when (val current = state) {
                is UpdateState.Downloading -> {
                    TextButton(
                        onClick = {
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
                is UpdateState.Done -> {
                    TextButton(
                        onClick = {
                            scope.launch {
                                val copied = withContext(Dispatchers.IO) {
                                    copyToDownloads(context, current.file)
                                }
                                savedPath = copied ?: context.getString(R.string.pe_update_save_failed)
                            }
                        }
                    ) {
                        Text(stringResource(R.string.pe_update_save_to_download))
                    }
                    TextButton(onClick = { installApk(context, current.file) }) {
                        Text(stringResource(R.string.pe_update_install))
                    }
                }
                is UpdateState.Failed -> {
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
                is UpdateState.Downloading -> {
                    StaticProgressIndicator()
                    Text(
                        text = if (release.apkSize > 0L) {
                            stringResource(
                                R.string.pe_update_progress,
                                formatMegabytes(downloaded),
                                formatMegabytes(release.apkSize)
                            )
                        } else {
                            stringResource(
                                R.string.pe_update_progress_unknown,
                                formatMegabytes(downloaded)
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                is UpdateState.Done -> {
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
                is UpdateState.Failed -> {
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