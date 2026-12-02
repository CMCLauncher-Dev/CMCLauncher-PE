package com.cmc.launcher.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cmc.launcher.R
import com.cmc.launcher.coroutine.TaskSystem
import com.cmc.launcher.ui.theme.Space
import kotlinx.coroutines.delay

@Composable
fun DownloadStatusBanner(modifier: Modifier = Modifier) {
    val tasks by TaskSystem.tasksFlow.collectAsStateWithLifecycle()
    val running = tasks.size
    var finishedHint by remember { mutableStateOf(false) }
    val wasRunning = remember { mutableStateOf(false) }

    LaunchedEffect(running) {
        if (running > 0) {
            wasRunning.value = true
        } else if (wasRunning.value) {
            wasRunning.value = false
            finishedHint = true
            delay(2000)
            finishedHint = false
        }
    }

    if (running <= 0 && !finishedHint) return

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shadowElevation = 4.dp
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (running > 0) {
                    stringResource(R.string.pe_download_banner_running, running)
                } else {
                    stringResource(R.string.pe_download_banner_done)
                },
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}