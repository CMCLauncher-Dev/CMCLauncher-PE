package com.cmc.launcher.setting.enums

import android.content.pm.ActivityInfo
import com.cmc.launcher.R

enum class LauncherOrientation(val textRes: Int, val summaryRes: Int, val requestedOrientation: Int) {
    AUTO(
        R.string.pe_orientation_auto,
        R.string.pe_orientation_auto_summary,
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    ),
    PORTRAIT(
        R.string.pe_orientation_portrait,
        R.string.pe_orientation_portrait_summary,
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    ),
    LANDSCAPE(
        R.string.pe_orientation_landscape,
        R.string.pe_orientation_landscape_summary,
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    )
}