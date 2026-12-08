package com.cmc.launcher.ui.screens.content.elements

import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import com.cmc.launcher.ui.components.StaticDropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.cmc.launcher.ui.components.StaticProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.cmc.launcher.ui.components.StaticDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cmc.launcher.R
import com.cmc.launcher.context.copyLocalFile
import com.cmc.launcher.context.getFileName
import com.cmc.launcher.contract.extensionToMimeType
import com.cmc.launcher.coroutine.Task
import com.cmc.launcher.coroutine.TaskLogOutput
import com.cmc.launcher.coroutine.TaskStage
import com.cmc.launcher.coroutine.TitledTask
import com.cmc.launcher.ui.AndroidStringText
import com.cmc.launcher.ui.androidText
import com.cmc.launcher.ui.components.IconTextButton
import com.cmc.launcher.ui.components.MarqueeText
import com.cmc.launcher.ui.components.TaskLogCard
import com.cmc.launcher.ui.components.fadeEdge
import com.cmc.launcher.ui.components.rememberDialogMaxHeight
import com.cmc.launcher.ui.screens.TitledNavKey
import com.cmc.launcher.ui.theme.cardColor
import com.cmc.launcher.ui.theme.onCardColor
import com.cmc.launcher.utils.file.checkExtensionOrThrow
import com.cmc.launcher.utils.file.formatFileSize
import com.cmc.launcher.utils.platform.bytesToMB
import com.cmc.launcher.utils.platform.getTotalMemory
import com.cmc.launcher.utils.platform.getUsedMemory
import com.cmc.launcher.utils.string.getMessageOrToString
import com.cmc.launcher.viewmodel.ErrorViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

const val DisabledAlpha = 0.38f

@Composable
fun CategoryIcon(
    @DrawableRes
    icon: Int,
    @StringRes
    textRes: Int
) {
    Icon(
        painter = painterResource(icon),
        contentDescription = stringResource(textRes),
        modifier = Modifier.size(24.dp)
    )
}

data class CategoryItem(
    val key: TitledNavKey,
    val icon: @Composable () -> Unit,
    val textRes: Int,
    val division: Boolean = false
)

enum class SortByEnum(val textRes: Int) {

    Name(R.string.sort_by_name),

    FileName(R.string.sort_by_file_name),

    FileModifiedTime(R.string.sort_by_last_modified),

    LastPlayed(R.string.sort_by_last_played)
}

@Composable
fun SortByDropdownMenu(
    expanded: Boolean,
    onClose: () -> Unit,
    enums: List<SortByEnum>,
    currentEnum: SortByEnum,
    onEnumChanged: (SortByEnum) -> Unit,
    isAscending: Boolean,
    onToggleSortOrder: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onClose,
        shape = MaterialTheme.shapes.large
    ) {
        enums.forEach { item ->
            DropdownMenuItem(
                text = { Text(stringResource(item.textRes)) },
                onClick = {
                    onEnumChanged(item)
                },
                trailingIcon = if (item == currentEnum) {
                    {
                        IconButton(
                            onClick = onToggleSortOrder
                        ) {
                            Icon(
                                modifier = Modifier.rotate(if (isAscending) 0f else 180f),
                                painter = painterResource(R.drawable.ic_keyboard_double_arrow_up),
                                contentDescription = null
                            )
                        }
                    }
                } else null
            )
        }
    }
}

@Composable
fun rememberMultipleUriImportTaskBuilder(
    id: String,
    targetDir: File,
    errorTitle: String = stringResource(R.string.generic_error),
    errorMessage: String? = stringResource(R.string.error_import_file),
    checkExtension: List<String>? = null,
    submitError: (ErrorViewModel.ThrowableMessage) -> Unit = {},
    onFileCopied: suspend (Task, File) -> Unit = { _, _ -> },
    onImported: () -> Unit = {}
): (List<Uri>) -> Task {
    val context = LocalContext.current
    val cErrorTitle by rememberUpdatedState(errorTitle)
    val cErrorMessage by rememberUpdatedState(errorMessage)
    val cSubmitError by rememberUpdatedState(submitError)
    val cOnFileCopied by rememberUpdatedState(onFileCopied)
    val cOnImported by rememberUpdatedState(onImported)

    return remember(id) {
        object : (List<Uri>) -> Task {
            override fun invoke(uris: List<Uri>): Task {
                return Task.runTask(
                    id = id,
                    dispatcher = Dispatchers.IO,
                    task = { task ->
                        task.updateProgress(-1f)
                        task.updateMessage(null)
                        uris.forEach { uri ->
                            try {
                                val fileName = context.getFileName(uri) ?: throw IOException("Failed to get file name")
                                task.updateProgress(-1f)
                                task.updateMessage(androidText(fileName))
                                val outputFile = File(targetDir, fileName)
                                if (checkExtension != null) {
                                    outputFile.checkExtensionOrThrow(checkExtension)
                                }
                                context.copyLocalFile(uri, outputFile)

                                cOnFileCopied(task, outputFile)
                            } catch (e: Exception) {
                                val eString = e.getMessageOrToString()
                                val messageString = if (cErrorMessage != null) {
                                    cErrorMessage + "\n" + eString
                                } else {
                                    eString
                                }

                                cSubmitError(
                                    ErrorViewModel.ThrowableMessage(
                                        title = androidText(cErrorTitle),
                                        message = androidText(messageString)
                                    )
                                )
                            }
                        }
                        cOnImported()
                    }
                )
            }
        }
    }
}

@Composable
fun ImportMultipleFileButton(
    extension: String,
    progressUris: (uris: List<Uri>) -> Unit,
    modifier: Modifier = Modifier,
    painter: Painter = painterResource(R.drawable.ic_add),
    text: String = stringResource(R.string.generic_import)
) {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        uris.takeIf { it.isNotEmpty() }?.let { uris1 ->
            progressUris(uris1)
        }
    }

    IconTextButton(
        modifier = modifier,
        onClick = {
            launcher.launch(extension.extensionToMimeType())
        },
        painter = painter,
        text = text
    )
}

@Composable
fun ImportSingleFileButton(
    extension: String,
    progressUris: (uris: List<Uri>) -> Unit,
    modifier: Modifier = Modifier,
    painter: Painter = painterResource(R.drawable.ic_add),
    text: String = stringResource(R.string.generic_import),
    onClick: () -> Unit = {},
    onLongClick: ((launch: () -> Unit) -> Unit)? = null
) {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { uri1 ->
            progressUris(listOf(uri1))
        }
    }

    IconTextButton(
        modifier = modifier,
        onClick = {
            onClick()
            launcher.launch(extension.extensionToMimeType())
        },
        painter = painter,
        text = text,
        onLongClick = {
            if (onLongClick != null) {
                onLongClick { launcher.launch(extension.extensionToMimeType()) }
            } else {
                launcher.launch(extension.extensionToMimeType())
            }
        }
    )
}

@Composable
fun <I, O> ImportFileButton(
    contract: ActivityResultContract<I, O>,
    onLaunch: (launcher: ManagedActivityResultLauncher<I, O>) -> Unit,
    progressOutput: (output: O) -> Unit,
    modifier: Modifier = Modifier,
    painter: Painter = painterResource(R.drawable.ic_add),
    text: String = stringResource(R.string.generic_import)
) {
    val launcher = rememberLauncherForActivityResult(
        contract = contract,
        onResult = progressOutput
    )

    IconTextButton(
        modifier = modifier,
        onClick = {
            onLaunch(launcher)
        },
        painter = painter,
        text = text
    )
}

@Composable
fun TitleTaskFlowDialog(
    title: String,
    tasks: List<TitledTask>,
    onCancel: () -> Unit = {},
    logOutput: TaskLogOutput? = null
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = logOutput == null
        )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .heightIn(max = rememberDialogMaxHeight())
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            val dialogMaxHeight = maxHeight
            Surface(
                modifier = Modifier
                    .padding(all = 6.dp)
                    .heightIn(max = (dialogMaxHeight - 12.dp).coerceAtMost(rememberDialogMaxHeight()))
                    .wrapContentHeight()
                    .then(
                        if (logOutput != null) {
                            Modifier.padding(horizontal = 12.dp).widthIn(max = 720.dp).fillMaxWidth()
                        } else Modifier
                    ),
                shape = MaterialTheme.shapes.extraLarge,
                color = cardColor(false),
                contentColor = onCardColor(),
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (logOutput == null) {
                        TaskFlowListColumn(
                            title = title,
                            tasks = tasks,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    } else {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            TaskFlowListColumn(
                                title = title,
                                tasks = tasks,
                                modifier = Modifier.weight(1f)
                            )
                            TaskLogCard(
                                logOutput = logOutput,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }

                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onCancel
                    ) {
                        MarqueeText(text = stringResource(R.string.generic_cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskFlowListColumn(
    title: String,
    tasks: List<TitledTask>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium
        )
        var elapsedSeconds by remember { mutableLongStateOf(0L) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(1000)
                elapsedSeconds += 1
            }
        }
        Text(
            text = stringResource(
                R.string.pe_launch_elapsed,
                (elapsedSeconds / 60).toInt(),
                (elapsedSeconds % 60).toInt()
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val scrollState = rememberLazyListState()
        LazyColumn(
            modifier = Modifier
                .fadeEdge(state = scrollState)
                .weight(1f, fill = false),
            state = scrollState
        ) {
            items(tasks, key = { it.task.id }) { task ->
                InstallingTaskItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    title = task.title,
                    runningIcon = task.runningIcon,
                    task = task.task
                )
            }
        }
    }
}

@Composable
private fun InstallingTaskItem(
    modifier: Modifier = Modifier,
    title: AndroidStringText,
    @DrawableRes
    runningIcon: Int? = null,
    task: Task
) {
    val taskStage by task.stage.collectAsStateWithLifecycle()
    val taskProgress by task.progress.collectAsStateWithLifecycle()
    val taskMessage by task.message.collectAsStateWithLifecycle()
    val rateBytesPerSec by task.rateBytesPerSec.collectAsStateWithLifecycle()

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val icon = when (taskStage) {
            TaskStage.PREPARING -> R.drawable.ic_schedule_outlined
            TaskStage.RUNNING -> runningIcon ?: R.drawable.ic_download
            TaskStage.COMPLETED -> R.drawable.ic_check
        }
        Icon(
            modifier = Modifier.size(24.dp),
            painter = painterResource(icon),
            contentDescription = null
        )

        Column(modifier = modifier.weight(1f)) {
            AndroidStringText(
                text = title,
                style = MaterialTheme.typography.labelLarge
            )
            if (taskStage == TaskStage.RUNNING) {
                taskMessage?.let { message ->
                    AndroidStringText(
                        modifier = Modifier.padding(top = 4.dp),
                        text = message,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                @Composable
                fun RateBytesPerSecText() {
                    rateBytesPerSec?.let { bytes ->
                        val text = remember(bytes) { "${formatFileSize(bytes)}/s" }
                        Text(
                            text = text,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                if (taskProgress <= 0f) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StaticProgressIndicator(
                            modifier = Modifier.weight(1f)
                        )
                        RateBytesPerSecText()
                    }
                } else {
                    val progressText = "${(taskProgress * 100).toInt()}%"

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StaticProgressIndicator(
                            progress = { taskProgress },
                            modifier = Modifier
                                .weight(1f)
                                .align(Alignment.CenterVertically)
                        )
                        RateBytesPerSecText()
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MemoryPreview(
    modifier: Modifier = Modifier,
    delay: Long = 1000,
    preview: Double? = null,
    mainColor: Color = MaterialTheme.colorScheme.primary,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    textStyle: TextStyle = MaterialTheme.typography.labelMedium,
    textColorOnMemory: Color = MaterialTheme.colorScheme.onPrimary,
    textColorOnBackground: Color = MaterialTheme.colorScheme.onSurface,
    usedText: @Composable (usedMemory: Double, totalMemory: Double) -> String,
    previewText: (@Composable (preview: Double) -> String)? = null
) {
    val context = LocalContext.current

    var totalMemory by remember { mutableDoubleStateOf(0.0) }
    var usedMemory by remember { mutableDoubleStateOf(0.0) }

    LaunchedEffect(Unit) {
        infinityCancellableBlock(delay = delay) {

            totalMemory = getTotalMemory(context).bytesToMB()

            usedMemory = getUsedMemory(context).bytesToMB()
        }
    }

    val usedRatio = if (totalMemory > 0) usedMemory.toFloat() / totalMemory.toFloat() else 0f

    val previewRatio = remember(preview, totalMemory, usedMemory) {
        if (preview != null && totalMemory > 0) {

            val availableMemory = totalMemory.toFloat() - usedMemory.toFloat()
            if (availableMemory > 0) preview.toFloat() / availableMemory else 0f
        } else 0f
    }

    Box(
        modifier = modifier
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(12.dp))
            .background(backgroundColor)
    ) {
        val usedText = usedText(usedMemory, totalMemory)

        @Composable
        fun UsedMemoryText(
            modifier: Modifier = Modifier,
            textColor: Color = textColorOnMemory,
            marquee: Boolean = true
        ) {
            if (marquee) {
                MarqueeText(
                    modifier = modifier,
                    text = usedText,
                    style = textStyle,
                    color = textColor
                )
            } else {
                Text(
                    modifier = modifier,
                    text = usedText,
                    style = textStyle,
                    color = textColor,
                    softWrap = false,
                    maxLines = 1
                )
            }
        }

        if (preview == null) {
            UsedMemoryText(
                modifier = Modifier.padding(horizontal = 8.dp),
                textColor = textColorOnBackground,
                marquee = false,
            )
        }

        Row(modifier = Modifier.fillMaxWidth()) {

            if (usedRatio > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(usedRatio)
                        .clip(
                            RoundedCornerShape(
                                topStart = 12.dp,
                                bottomStart = 12.dp,
                                topEnd = if (usedRatio == 1f) 12.dp else 0.dp,
                                bottomEnd = if (usedRatio == 1f) 12.dp else 0.dp
                            )
                        )
                        .background(mainColor),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (preview != null) {
                        UsedMemoryText(
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    } else {
                        UsedMemoryText(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .padding(start = 8.dp),
                            textColor = textColorOnMemory,
                            marquee = false,
                        )
                    }
                }
            }

            Row(modifier = Modifier.weight(1f)) {

                if (preview != null && previewRatio > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(previewRatio)
                            .clip(
                                RoundedCornerShape(
                                    topStart = if (usedRatio == 0f) 12.dp else 0.dp,
                                    bottomStart = if (usedRatio == 0f) 12.dp else 0.dp,
                                    topEnd = if (previewRatio == 1f) 12.dp else 0.dp,
                                    bottomEnd = if (previewRatio == 1f) 12.dp else 0.dp
                                )
                            )
                            .background(mainColor.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        previewText?.invoke(preview)?.let { text ->
                            MarqueeText(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                text = text,
                                style = textStyle,
                                color = textColorOnMemory
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun infinityCancellableBlock(
    delay: Long = 1000,
    block: suspend () -> Unit
) = withContext(Dispatchers.Default) {
    while (true) {
        try {
            block()
            ensureActive()
            delay(delay.milliseconds)
        } catch (_: CancellationException) {
            break
        }
    }
}
