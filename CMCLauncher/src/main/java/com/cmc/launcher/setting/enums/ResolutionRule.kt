package com.cmc.launcher.setting.enums

import com.cmc.launcher.R

enum class ResolutionRule(val nameRes: Int) {

    PERCENTAGE(R.string.settings_renderer_resolution_rule_percentage),

    CUSTOM(R.string.generic_custom),
    BALANCED(R.string.pe_resolution_balanced),
    PERFORMANCE(R.string.pe_resolution_performance),
    HIGH_FPS(R.string.pe_resolution_high_fps)
}
