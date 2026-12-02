package com.cmc.launcher.ui.activities

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.cmc.launcher.setting.enums.LauncherOrientation

@Composable
internal fun ApplyLauncherOrientation(orientation: LauncherOrientation) {
    val activity = LocalActivity.current ?: return
    LaunchedEffect(orientation) {
        if (activity.requestedOrientation != orientation.requestedOrientation) {
            activity.requestedOrientation = orientation.requestedOrientation
        }
    }
}