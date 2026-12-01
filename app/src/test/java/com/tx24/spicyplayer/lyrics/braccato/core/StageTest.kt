package com.tx24.spicyplayer.lyrics.braccato.core

import com.tx24.spicyplayer.lyrics.braccato.core.Stage.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StageTest {
    private fun line(start: Float, end: Float) = Stage.Item(Stage.Kind.Line, start, end)

    @Test
    fun `the next line takes over half a second early`() {
        val items = listOf(line(0f, 2f), line(2f, 4f))
        assertEquals(listOf(Role.Current, Role.Queued), Stage.roles(items, 1f))
        assertEquals(listOf(Role.Gone, Role.Current), Stage.roles(items, 1.9f))
    }

    @Test
    fun `an overlapped line stays above until it ends`() {
        val items = listOf(line(0f, 3f), line(2f, 4f))
        assertEquals(listOf(Role.Previous, Role.Current), Stage.roles(items, 2.5f))
        assertEquals(listOf(Role.Gone, Role.Current), Stage.roles(items, 3.1f))
        val rests = Stage.targets(Stage.roles(items, 2.5f), listOf(50f, 40f), 200f, 10f, emptyList())
        assertEquals(listOf(100f to true, 160f to true), rests)
    }

    @Test
    fun `motion eases between rests`() {
        val motion = Stage.Motion.atRest(100f, false)
        assertFalse(motion.moving(0.0))
        motion.retarget(50f, true, 0.0, false)
        assertTrue(motion.moving(10.0))
        assertEquals(100f, motion.y(0.0))
        assertEquals(50f, motion.y(Stage.MOVE_MS))
        assertEquals(1f, motion.opacity(Stage.SHOW_DELAY_MS + Stage.SHOW_MS))
        motion.retarget(0f, false, 1000.0, true)
        assertEquals(0f, motion.y(1000.0))
        assertEquals(0f, motion.opacity(1000.0))
    }
}
