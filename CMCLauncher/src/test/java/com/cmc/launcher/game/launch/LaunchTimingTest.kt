package com.cmc.launcher.game.launch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LaunchTimingTest {
    @Test
    fun gameProcessKeepsLauncherOrigin() {
        var time = 10_000L
        val launcher = LaunchClock { time }
        val game = LaunchClock { time }
        launcher.begin()
        time += 800
        game.begin(launcher.startedAtMs)
        time += 150
        assertEquals(LaunchClock.Sample(10_000L, 950L), game.sample())
        assertEquals(launcher.sample(), game.sample())
    }

    @Test
    fun missingAndFutureOriginsStartLocally() {
        var time = 55L
        val clock = LaunchClock { time }
        assertNull(clock.sample())
        clock.begin(0L)
        assertEquals(LaunchClock.Sample(55L, 0L), clock.sample())
        time += 10
        clock.begin(123L)
        assertEquals(LaunchClock.Sample(65L, 0L), clock.sample())
    }

    @Test
    fun queuedSampleKeepsItsSessionAndTimestamp() {
        var time = 1_000L
        val clock = LaunchClock { time }
        clock.begin()
        time += 90
        val pending = clock.sample()
        time += 10
        clock.begin()
        assertEquals(LaunchClock.Sample(1_000L, 90L), pending)
        assertEquals(LaunchClock.Sample(1_100L, 0L), clock.sample())
    }
}
