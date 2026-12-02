package com.cmc.launcher.ui.screens.content.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.cmc.launcher.R
import com.cmc.launcher.game.launch.CrashInsightAnalyzer
import com.cmc.launcher.setting.AllSettings
import com.cmc.launcher.ui.components.SimpleAlertDialog
import com.cmc.launcher.ui.kit.CmcButton
import com.cmc.launcher.ui.kit.CmcPanel
import com.cmc.launcher.ui.theme.Space
import com.cmc.launcher.utils.CrashReporter
import com.cmc.launcher.utils.file.shareFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun CrashNoticeCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dismissed by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }
    var insight by remember { mutableStateOf<com.cmc.launcher.game.launch.CrashInsight?>(null) }
    val acknowledged = remember { AllSettings.lastCrashAcknowledged.state }
    val report = remember(acknowledged) {
        CrashReporter.directory(context)
            .listFiles()
            ?.filter { it.isFile && it.name.startsWith("crash-") }
            ?.maxByOrNull { it.lastModified() }
            ?.takeIf { it.lastModified() > acknowledged }
    }
    if (dismissed || report == null) return
    CmcPanel(modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.pe_crash_notice_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    text = stringResource(R.string.pe_crash_notice_detail),
                    modifier = Modifier.padding(top = Space.xxs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = Space.sm),
            horizontalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            CmcButton(
                text = stringResource(R.string.pe_crash_notice_view),
                filled = false,
                onClick = {
                    detail = runCatching { report.readText() }.getOrElse { "" }
                }
            )
            CmcButton(
                text = stringResource(R.string.pe_crash_notice_insight),
                filled = false,
                onClick = {
                    scope.launch {
                        insight = CrashInsightAnalyzer.analyze(null)
                    }
                }
            )
            CmcButton(
                text = stringResource(R.string.pe_crash_notice_export),
                filled = false,
                onClick = {
                    scope.launch {
                        val bundle = withContext(Dispatchers.IO) { CrashReporter.createBundle(context) }
                        if (bundle != null) {
                            shareFile(context, bundle) {}
                        }
                        bundle?.let { markAcknowledged(report) }
                    }
                }
            )
            CmcButton(
                text = stringResource(R.string.pe_crash_notice_dismiss),
                filled = false,
                onClick = {
                    markAcknowledged(report)
                    dismissed = true
                }
            )
        }
    }
    insight?.let { result ->
        SimpleAlertDialog(
            title = stringResource(R.string.pe_insight_title),
            text = {
                Text(
                    text = result.summary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    text = result.suggestion,
                    modifier = Modifier.padding(top = Space.sm),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.pe_insight_disclaimer),
                    modifier = Modifier.padding(top = Space.md),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            onDismiss = { insight = null }
        )
    }
    if (insight == null) {
        detail?.let { text ->
            SimpleAlertDialog(
                title = stringResource(R.string.pe_crash_notice_title),
                text = {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                onDismiss = { detail = null }
            )
        }
    }
}

private fun markAcknowledged(report: File) {
    AllSettings.lastCrashAcknowledged.save(report.lastModified())
}