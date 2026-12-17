package com.cmc.launcher.ui.control.gamepad

import androidx.compose.ui.geometry.Offset
import com.cmc.launcher.ui.control.joystick.JoystickDirection
import com.cmc.launcher.viewmodel.GamepadViewModel.Event
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

private const val MOUSE_MAX_ACCELERATION = 2.0

private const val BASE_TICK_MS = 16.0

private const val MAX_TIME_SCALE = 4.0

class Joystick(
    val type: JoystickType,
    horizontalValue: Float = 0f,
    verticalValue: Float = 0f
) {

    var direction: JoystickDirection = JoystickDirection.None
        private set

    private class Projection(
        val axes: Offset,
        val horizontal: Double,
        val vertical: Double,
        val direction: JoystickDirection
    )

    @Volatile
    private var axes = Offset(horizontalValue, verticalValue)
    private var projection: Projection? = null

    var horizontalValue: Float
        get() = axes.x
        set(value) = updateState(horizontal = value)

    var verticalValue: Float
        get() = axes.y
        set(value) = updateState(vertical = value)

    fun isUsing(): Boolean {
        val current = axes
        return current.x != 0f || current.y != 0f
    }

    fun onTick(deltaMs: Double, sendEvent: (Event) -> Unit) {
        val current = axes
        val projected = projection?.takeIf { it.axes == current }
            ?: project(current).also { projection = it }

        val timeScale = (deltaMs / BASE_TICK_MS).coerceIn(0.0, MAX_TIME_SCALE)
        val deltaX = (projected.horizontal * timeScale).toFloat()
        val deltaY = (projected.vertical * timeScale).toFloat()

        val offset = Offset(deltaX, -deltaY)

        if (offset != Offset.Zero) {
            sendEvent(
                Event.StickOffset(type, offset)
            )
        }

        projected.direction.takeIf { it != direction }?.let { d ->
            direction = d
            sendEvent(
                Event.StickDirection(type, d)
            )
        }
    }

    fun updateState(
        horizontal: Float = horizontalValue,
        vertical: Float = verticalValue
    ) {
        val updated = Offset(horizontal, vertical)
        if (axes != updated) axes = updated
    }

    private fun project(current: Offset): Projection {
        val angle = angle(current)
        val magnitude = magnitude(current)
        val acceleration = magnitude.pow(MOUSE_MAX_ACCELERATION).coerceAtMost(1.0)
        return Projection(
            current,
            cos(angle) * acceleration,
            sin(angle) * acceleration,
            direction(angle, magnitude)
        )
    }

    fun getAngleRadian(): Double = angle(axes)

    private fun angle(current: Offset): Double =
        -atan2(current.y.toDouble(), current.x.toDouble())

    fun calculateAcceleration(): Double =
        getMagnitude().pow(MOUSE_MAX_ACCELERATION).coerceAtMost(1.0)

    fun calculateDirection(angleRadian: Double = getAngleRadian()): JoystickDirection =
        direction(angleRadian, getMagnitude())

    private fun direction(angleRadian: Double, magnitude: Double): JoystickDirection {
        if (magnitude == 0.0) return JoystickDirection.None

        val angleDeg = Math.toDegrees(angleRadian).let { if (it < 0) it + 360.0 else it }
        val index = (((angleDeg + 22.5) / 45).toInt() % 8 + 8) % 8

        return JoystickDirection.entries.getOrNull(index) ?: JoystickDirection.None
    }

    fun getMagnitude(): Double = magnitude(axes)

    private fun magnitude(current: Offset): Double =
        hypot(abs(current.x).toDouble(), abs(current.y).toDouble())
}
