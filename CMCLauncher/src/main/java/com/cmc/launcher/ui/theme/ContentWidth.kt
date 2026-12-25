package com.cmc.launcher.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun contentMaxWidth(portrait: Dp = 680.dp, landscape: Dp = 920.dp): Dp {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    return if (configuration.screenWidthDp > configuration.screenHeightDp) landscape else portrait
}