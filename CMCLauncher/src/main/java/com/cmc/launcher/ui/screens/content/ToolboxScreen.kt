package com.cmc.launcher.ui.screens.content

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cmc.launcher.R
import com.cmc.launcher.game.version.installed.VersionsManager
import com.cmc.launcher.ui.base.BaseScreen
import com.cmc.launcher.ui.components.DialogFrame
import com.cmc.launcher.ui.kit.CmcListAction
import com.cmc.launcher.ui.kit.CmcPanel
import com.cmc.launcher.ui.screens.NormalNavKey
import com.cmc.launcher.ui.screens.content.backup.BackupPage
import com.cmc.launcher.ui.screens.content.backup.InstanceBackupDialog
import com.cmc.launcher.ui.screens.content.transfer.ReceiveInstanceDialog
import com.cmc.launcher.ui.screens.content.transfer.SendInstanceDialog
import com.cmc.launcher.ui.screens.navigateTo
import com.cmc.launcher.ui.theme.contentMaxWidth
import com.cmc.launcher.ui.theme.Space
import com.cmc.launcher.viewmodel.EventViewModel
import com.cmc.launcher.viewmodel.ScreenBackStackViewModel

private enum class TransferPage { Role, Send, Receive }

@Composable
fun ToolboxScreen(backStackViewModel: ScreenBackStackViewModel, eventViewModel: EventViewModel) {
    val main = backStackViewModel.mainScreen
    var transfer by rememberSaveable { mutableStateOf<TransferPage?>(null) }
    var doNotPress by rememberSaveable { mutableStateOf<DoNotPressStage?>(null) }
    var backup by rememberSaveable { mutableStateOf<BackupPage?>(null) }
    val importModpack = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            eventViewModel.sendEvent(EventViewModel.Event.ImportModpack(uri))
        }
    }
    BaseScreen(screenKey = NormalNavKey.Toolbox, currentKey = main.currentKey) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            CmcPanel(
                Modifier
                    .widthIn(max = contentMaxWidth())
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(Space.screenH)
            ) {
                CmcListAction(
                    title = stringResource(R.string.pe_import_modpack_title),
                    iconRes = R.drawable.ic_upload,
                    summary = stringResource(R.string.pe_import_modpack_detail),
                    endIconRes = R.drawable.ic_arrow_right_rounded,
                    onClick = {
                        importModpack.launch(
                            arrayOf(
                                "application/zip",
                                "application/x-zip-compressed",
                                "application/octet-stream",
                                "application/java-archive"
                            )
                        )
                    }
                )
                CmcListAction(
                    title = stringResource(R.string.terracotta_terracotta),
                    iconRes = R.drawable.ic_group_filled,
                    summary = stringResource(R.string.pe_multiplayer_subtitle),
                    endIconRes = R.drawable.ic_arrow_right_rounded,
                    onClick = { main.navigateTo(NormalNavKey.Multiplayer) }
                )
                CmcListAction(
                    title = stringResource(R.string.pe_seedmap_title),
                    iconRes = R.drawable.ic_document_search_filled,
                    summary = stringResource(R.string.pe_seedmap_subtitle),
                    endIconRes = R.drawable.ic_arrow_right_rounded,
                    onClick = { main.navigateTo(NormalNavKey.SeedMap) }
                )
                CmcListAction(
                    title = stringResource(R.string.pe_settings_global_version),
                    iconRes = R.drawable.ic_extension_outlined,
                    summary = stringResource(R.string.pe_settings_global_version_detail),
                    endIconRes = R.drawable.ic_arrow_right_rounded,
                    onClick = { main.navigateTo(NormalNavKey.GlobalVersion) }
                )
                CmcListAction(
                    title = stringResource(R.string.pe_transfer_tool),
                    iconRes = R.drawable.ic_package_2_outlined,
                    summary = stringResource(R.string.pe_transfer_tool_detail),
                    endIconRes = R.drawable.ic_arrow_right_rounded,
                    onClick = { transfer = TransferPage.Role }
                )
                CmcListAction(
                    title = stringResource(R.string.pe_backup_title),
                    iconRes = R.drawable.ic_archive_filled,
                    summary = stringResource(R.string.pe_backup_subtitle),
                    endIconRes = R.drawable.ic_arrow_right_rounded,
                    onClick = { backup = BackupPage.Role }
                )
                CmcListAction(
                    title = stringResource(R.string.pe_do_not_press_title),
                    iconRes = R.drawable.ic_warning_outlined,
                    endIconRes = R.drawable.ic_arrow_right_rounded,
                    onClick = { doNotPress = DoNotPressStage.Disclaimer }
                )
            }
        }
        doNotPress?.let { stage ->
            DoNotPressDialog(
                stage = stage,
                onDismiss = { doNotPress = null },
                onConfirm = { doNotPress = DoNotPressStage.Confirm }
            )
        }
        backup?.let { page ->
            val versions by VersionsManager.versions.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            InstanceBackupDialog(
                page = page,
                versions = versions,
                scope = scope,
                onPage = { backup = it },
                onDismiss = { backup = null }
            )
        }
        when (transfer) {
            TransferPage.Role -> DialogFrame(
                title = stringResource(R.string.pe_transfer_tool),
                onDismiss = { transfer = null },
                actions = {}
            ) {
                Column(
                    Modifier.padding(horizontal = Space.xl, vertical = Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)
                ) {
                    CmcListAction(
                        title = stringResource(R.string.pe_transfer_send_title),
                        iconRes = R.drawable.ic_upload,
                        onClick = { transfer = TransferPage.Send }
                    )
                    CmcListAction(
                        title = stringResource(R.string.pe_transfer_receive_title),
                        iconRes = R.drawable.ic_download,
                        onClick = { transfer = TransferPage.Receive }
                    )
                }
            }
            TransferPage.Send, TransferPage.Receive -> {
                val versions by VersionsManager.versions.collectAsStateWithLifecycle()
                if (transfer == TransferPage.Send) {
                    val current by VersionsManager.currentVersion.collectAsStateWithLifecycle()
                    SendInstanceDialog(versions, current) { transfer = TransferPage.Role }
                } else {
                    ReceiveInstanceDialog(versions, initial = null) { transfer = TransferPage.Role }
                }
            }
            null -> Unit
        }
    }
}
