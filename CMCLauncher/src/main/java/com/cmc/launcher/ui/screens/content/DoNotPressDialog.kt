package com.cmc.launcher.ui.screens.content

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cmc.launcher.R
import com.cmc.launcher.ui.components.DialogFrame

private const val RICKROLL_URL = "https://www.bilibili.com/video/BV1GJ411x7h7/?buvid=XOA9A28A70A1FFD30963F055FD1AEDA042C5C&from_spmid=search.search-result.0.0&is_story_h5=false&mid=PLwSNyr6KKzUWoyl35Xkvw%3D%3D&p=1&plat_id=116&share_from=ugc&share_medium=android&share_plat=android&share_session_id=109b7885-24cd-48db-9a3d-cb6606746676&share_source=COPY&share_tag=s_i&spmid=united.player-video-detail.0.0&timestamp=1795944107&unique_k=qq2ID8H&up_id=486906719"

internal enum class DoNotPressStage { Disclaimer, Confirm }

@Composable
internal fun DoNotPressDialog(
    stage: DoNotPressStage,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val context = LocalContext.current
    val openVideo = {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(RICKROLL_URL))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
    DialogFrame(
        title = stringResource(
            if (stage == DoNotPressStage.Disclaimer) R.string.pe_do_not_press_title
            else R.string.pe_do_not_press_confirm_title
        ),
        onDismiss = onDismiss,
        actions = {
            androidx.compose.material3.TextButton(
                onClick = {
                    if (stage == DoNotPressStage.Disclaimer) onDismiss() else openVideo()
                }
            ) {
                Text(stringResource(R.string.generic_cancel))
            }
            androidx.compose.material3.TextButton(
                onClick = {
                    if (stage == DoNotPressStage.Disclaimer) onConfirm() else openVideo()
                }
            ) {
                Text(stringResource(R.string.generic_confirm))
            }
        }
    ) {
        Text(
            text = stringResource(
                if (stage == DoNotPressStage.Disclaimer) R.string.pe_do_not_press_disclaimer
                else R.string.pe_do_not_press_confirm_body
            ),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}