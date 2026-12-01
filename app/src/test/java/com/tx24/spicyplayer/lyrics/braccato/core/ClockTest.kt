package com.tx24.spicyplayer.lyrics.braccato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor

class ClockTest {
    @Test
    fun `runs smoothly between coarse reports`() {
        val clock = Clock()
        clock.sample(10.0, true, 1.0, 0.0)
        clock.sample(10.0, true, 1.0, 0.0)
        // Reports every 20ms, frames every ~4ms.
        var last = 10.0
        for (frame in 1 until 100) {
            val now = frame * 4.166
            val report = 10.0 + (floor(now / 20.0) * 20.0) / 1000.0
            val reading = clock.sample(report, true, 1.0, now)
            assertTrue("never runs backwards", reading.timeS >= last)
            assertFalse(reading.jumped)
            last = reading.timeS
        }
        assertTrue(abs(last - (10.0 + 99.0 * 4.166 / 1000.0)) < 0.03)
    }

    @Test
    fun `a seek snaps`() {
        val clock = Clock()
        clock.sample(10.0, true, 1.0, 0.0)
        clock.sample(10.0, true, 1.0, 16.0)
        val reading = clock.sample(40.0, true, 1.0, 32.0)
        assertTrue(reading.jumped)
        assertEquals(40.0, reading.timeS, 0.0)
    }

    @Test
    fun `reset forgets the last frame`() {
        val clock = Clock()
        clock.sample(10.0, true, 1.0, 0.0)
        clock.reset()
        // Unprimed, a far report is not a jump.
        assertFalse(clock.sample(90.0, true, 1.0, 16.0).jumped)
    }
}
