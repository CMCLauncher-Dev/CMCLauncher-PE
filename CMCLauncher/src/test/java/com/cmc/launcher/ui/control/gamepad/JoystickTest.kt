package com.cmc.launcher.ui.control.gamepad

import com.cmc.launcher.ui.control.joystick.JoystickDirection
import com.cmc.launcher.viewmodel.GamepadViewModel.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JoystickTest {
    @Test fun heldDirectionEmitsOffsetsAtEachTick() {
        val joystick = Joystick(JoystickType.Left)
        val events = mutableListOf<Event>()
        joystick.updateState(horizontal = 0.5f)
        joystick.onTick(16.0, events::add)
        joystick.onTick(8.0, events::add)
        assertEquals(3, events.size)
        assertEquals(0.25f, (events[0] as Event.StickOffset).offset.x, 0f)
        assertEquals(Event.StickDirection(JoystickType.Left, JoystickDirection.East), events[1])
        assertEquals(0.125f, (events[2] as Event.StickOffset).offset.x, 0f)
    }

    @Test fun movedAndReleasedAxesInvalidateProjection() {
        val joystick = Joystick(JoystickType.Right, horizontalValue = -1f)
        val events = mutableListOf<Event>()
        joystick.onTick(16.0, events::add)
        assertEquals(Event.StickDirection(JoystickType.Right, JoystickDirection.West), events.last())
        events.clear()

        joystick.updateState(horizontal = 0f)
        joystick.updateState(vertical = 1f)
        assertTrue(joystick.isUsing())
        joystick.onTick(16.0, events::add)
        assertEquals(1f, (events[0] as Event.StickOffset).offset.y, 0f)
        assertEquals(Event.StickDirection(JoystickType.Right, JoystickDirection.South), events[1])

        events.clear()
        joystick.updateState(vertical = -0f)
        assertFalse(joystick.isUsing())
        joystick.onTick(16.0, events::add)
        assertEquals(JoystickDirection.None, joystick.direction)
        assertEquals(1, events.filterIsInstance<Event.StickDirection>().size)
    }

    @Test fun reusePreservesTimeScalingAndOppositeDirections() {
        val joystick = Joystick(JoystickType.Left, horizontalValue = 1f)
        val events = mutableListOf<Event>()
        joystick.onTick(1_000.0, events::add)
        assertEquals(4f, events.filterIsInstance<Event.StickOffset>().first().offset.x, 0f)

        events.clear()
        joystick.updateState(horizontal = -1f)
        joystick.onTick(4.0, events::add)
        assertEquals(-0.25f, events.filterIsInstance<Event.StickOffset>().first().offset.x, 0f)
        assertEquals(JoystickDirection.West, joystick.direction)
    }
}
