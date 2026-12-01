package com.tx24.spicyplayer.lyrics.braccato.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollHostTest {
    private fun host(view: Float = 800f, content: Float = 3000f) = ScrollHost().apply {
        setSize(view, content)
        pausable = true
    }

    @Test
    fun `writes round to whole pixels and clamp to the content`() {
        val s = host()
        assertEquals(2200f, s.maxScroll)
        assertEquals(101f, s.write(100.6f))
        assertEquals(0f, s.write(-40f))
        assertEquals(2200f, s.write(5000f))
        assertEquals(2200f, s.scrollTop)
    }

    @Test
    fun `shrinking the content clamps the position`() {
        val s = host()
        s.write(2000f)
        s.setSize(800f, 1000f)
        assertEquals(200f, s.scrollTop)
        s.setSize(800f, 500f)
        assertEquals(0f, s.maxScroll)
        assertEquals(0f, s.scrollTop)
    }

    @Test
    fun `drag moves the content with the finger and clamps`() {
        val s = host()
        s.write(500f)
        s.drag(100f, 0.0)
        assertEquals(400f, s.scrollTop)
        s.drag(-300f, 10.0)
        assertEquals(700f, s.scrollTop)
        s.drag(10_000f, 20.0)
        assertEquals(0f, s.scrollTop)
    }

    @Test
    fun `drag pauses autoscroll and the pause lifts once due`() {
        val s = host()
        val changes = ArrayList<Boolean>()
        s.onPauseChanged = { changes.add(it) }
        assertTrue(s.following(0.0))
        s.drag(-20f, 1000.0)
        assertFalse(s.following(1000.0))
        assertEquals(1000.0 + USER_SCROLL_PAUSE_MS, s.pausedUntil, 0.0)
        // Further touches extend it without another notice.
        s.drag(-20f, 2000.0)
        s.release(3000.0)
        assertEquals(3000.0 + USER_SCROLL_PAUSE_MS, s.pausedUntil, 0.0)
        assertEquals(listOf(true), changes)
        assertFalse(s.resumeIfDue(3000.0 + USER_SCROLL_PAUSE_MS - 1))
        assertTrue(s.resumeIfDue(3000.0 + USER_SCROLL_PAUSE_MS))
        assertTrue(s.following(3000.0 + USER_SCROLL_PAUSE_MS))
        assertEquals(listOf(true, false), changes)
        assertFalse(s.resume())
    }

    @Test
    fun `resume lifts the pause at once`() {
        val s = host()
        s.release(0.0)
        assertFalse(s.following(1.0))
        assertTrue(s.resume())
        assertTrue(s.following(1.0))
    }

    @Test
    fun `nothing pauses when not pausable`() {
        val s = host().apply { pausable = false }
        s.drag(-50f, 0.0)
        s.fling(-2000f, 0.0)
        s.release(0.0)
        assertTrue(s.following(0.0))
        assertEquals(50f, s.scrollTop)
    }

    @Test
    fun `fling decays to a stop`() {
        val s = host(content = 100_000f)
        s.write(1000f)
        s.fling(-3000f, 0.0)
        assertTrue(s.flinging)
        var t = 0.0
        var last = s.scrollTop
        var frames = 0
        while (s.tick(t)) {
            assertTrue(s.scrollTop >= last)
            last = s.scrollTop
            t += 16.0
            frames++
            assertTrue("fling never stopped", frames < 1000)
        }
        assertFalse(s.flinging)
        // Velocity over friction is how far it travels in all.
        assertEquals(1000f + 3000f / 4.2f, s.scrollTop, 1f)
        assertTrue(t < 3000.0)
        // A stopped fling does not move on.
        assertFalse(s.tick(t + 1000.0))
        assertEquals(last.coerceAtLeast(s.scrollTop), s.scrollTop)
    }

    @Test
    fun `fling stops at the edge`() {
        val s = host()
        s.write(100f)
        s.fling(3000f, 0.0)
        var t = 0.0
        while (s.tick(t)) t += 16.0
        assertEquals(0f, s.scrollTop)
        assertTrue(t < 500.0)
    }

    @Test
    fun `slow release is no fling but still pauses`() {
        val s = host()
        s.write(100f)
        s.fling(20f, 0.0)
        assertFalse(s.flinging)
        assertFalse(s.following(0.0))
        assertEquals(100f, s.scrollTop)
    }

    @Test
    fun `drag stops a fling`() {
        val s = host()
        s.write(1000f)
        s.fling(-3000f, 0.0)
        s.tick(16.0)
        s.drag(0f, 20.0)
        assertFalse(s.flinging)
        assertFalse(s.tick(40.0))
    }

    @Test
    fun `fling keeps the pause going while it moves`() {
        val s = host(content = 100_000f)
        s.write(1000f)
        s.fling(-3000f, 0.0)
        s.tick(500.0)
        assertEquals(500.0 + USER_SCROLL_PAUSE_MS, s.pausedUntil, 0.0)
    }
}
