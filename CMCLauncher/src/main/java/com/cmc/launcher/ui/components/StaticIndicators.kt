package com.cmc.launcher.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
private const val SMOOTH_PERIOD_MS = 220

@Composable
private fun rememberLoopPhase(periodMs: Int): Float {
    var phase by remember(periodMs) { mutableFloatStateOf(0f) }
    LaunchedEffect(periodMs) {
        val period = periodMs.toLong() * 1_000_000L
        var start = 0L
        while (true) {
            withFrameNanos { now ->
                if (start == 0L) start = now
                phase = ((now - start) % period).toFloat() / period.toFloat()
            }
        }
    }
    return phase
}

@Composable
private fun rememberSmoothValue(target: Float, durationMs: Int): Float {
    var value by remember { mutableFloatStateOf(target) }
    LaunchedEffect(target) {
        val from = value
        if (from == target) return@LaunchedEffect
        val duration = durationMs.toLong() * 1_000_000L
        var start = 0L
        while (true) {
            val finished = withFrameNanos { now ->
                if (start == 0L) start = now
                val fraction = ((now - start).toFloat() / duration).coerceIn(0f, 1f)
                value = from + (target - from) * fraction
                fraction >= 1f
            }
            if (finished) break
        }
    }
    return value
}

@Composable
fun StaticBusyIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 2.dp
) {
    val label = stringResource(R.string.generic_loading)
    val angle = rememberLoopPhase(BUSY_PERIOD_MS) * 360f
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
    val animated = rememberSmoothValue(raw ?: 0f, SMOOTH_PERIOD_MS)
    val sweep = rememberLoopPhase(INDETERMINATE_PERIOD_MS)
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