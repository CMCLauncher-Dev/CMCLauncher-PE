package com.cmc.launcher.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cmc.launcher.R

private const val BUSY_PERIOD_MS = 900
private const val INDETERMINATE_PERIOD_MS = 1400

@Composable
fun StaticBusyIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 2.dp
) {
    val label = stringResource(R.string.generic_loading)
    val transition = rememberInfiniteTransition(label = "busy")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = BUSY_PERIOD_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "busyAngle"
    )
    Canvas(modifier.size(24.dp).semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }) {
        val radius = size.minDimension / 2f - strokeWidth.toPx()
        drawArc(
            color = color.copy(alpha = 0.18f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(size.width / 2f - radius, size.height / 2f - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(size.width / 2f - radius, size.height / 2f - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun StaticProgressIndicator(
    modifier: Modifier = Modifier,
    progress: (() -> Float)? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    wavelength: Dp = 0.dp
) {
    val raw = progress?.invoke()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
    val label = stringResource(R.string.generic_loading)
    val animated by animateFloatAsState(
        targetValue = raw ?: 0f,
        animationSpec = tween(durationMillis = 220),
        label = "progress"
    )
    val transition = rememberInfiniteTransition(label = "indeterminate")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = INDETERMINATE_PERIOD_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "indeterminateSweep"
    )
    Canvas(modifier.fillMaxWidth().height(4.dp).semantics {
        progressBarRangeInfo = raw?.let { ProgressBarRangeInfo(it, 0f..1f) } ?: ProgressBarRangeInfo.Indeterminate
        if (raw == null) contentDescription = label
    }) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(trackColor, cornerRadius = radius)
        if (raw != null) {
            val width = size.width * animated
            if (width > 0f) {
                drawRoundRect(
                    color = color,
                    size = Size(width.coerceAtLeast(size.height), size.height),
                    cornerRadius = radius
                )
            }
        } else {
            val segment = size.width * 0.34f
            val travel = size.width + segment
            val start = travel * sweep - segment
            val left = start.coerceIn(-segment, size.width)
            val right = (start + segment).coerceIn(0f, size.width + segment)
            if (right > left) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, 0f),
                    size = Size((right - left).coerceAtMost(size.width), size.height),
                    cornerRadius = radius
                )
            }
        }
    }
}