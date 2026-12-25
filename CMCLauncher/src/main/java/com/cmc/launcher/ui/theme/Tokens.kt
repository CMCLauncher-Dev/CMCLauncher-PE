package com.cmc.launcher.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object Space {
    val xxs: Dp = 1.dp
    val xs: Dp = 3.dp
    val sm: Dp = 6.dp
    val md: Dp = 9.dp
    val lg: Dp = 12.dp
    val xl: Dp = 18.dp
    val xxl: Dp = 24.dp
    val xxxl: Dp = 36.dp

    val screenH: Dp = 12.dp
    val screenV: Dp = 9.dp
    val sectionGap: Dp = 14.dp
    val cardInner: Dp = 10.dp
    val rowGap: Dp = 7.dp
}

object Radius {
    val tiny: Dp = 4.dp
    val small: Dp = 8.dp
    val medium: Dp = 10.dp
    val large: Dp = 14.dp
    val xlarge: Dp = 18.dp
    val pill: Dp = 999.dp
}

object Alpha {
    const val hairline = 0.08f
    const val faint = 0.14f
    const val soft = 0.24f
    const val medium = 0.42f
    const val strong = 0.62f
    const val heavy = 0.80f
}

object Size {
    val iconXs: Dp = 14.dp
    val iconSm: Dp = 17.dp
    val iconMd: Dp = 20.dp
    val iconLg: Dp = 25.dp
    val iconXl: Dp = 34.dp

    val touch: Dp = 42.dp
    val row: Dp = 46.dp
    val swatch: Dp = 34.dp
    val stroke: Dp = 1.dp
    val strokeBold: Dp = 2.dp
}

val CardShape = RoundedCornerShape(Radius.large)
val PanelShape = RoundedCornerShape(Radius.xlarge)
val FieldShape = RoundedCornerShape(Radius.medium)
val PillShape = RoundedCornerShape(Radius.pill)
val TagShape = RoundedCornerShape(Radius.tiny)