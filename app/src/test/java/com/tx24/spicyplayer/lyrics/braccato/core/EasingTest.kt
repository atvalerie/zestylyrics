package com.tx24.spicyplayer.lyrics.braccato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EasingTest {
    private fun close(a: Float, b: Float) = abs(a - b) < 1e-5f

    @Test
    fun `ease matches reference points`() {
        assertTrue(abs(Easing.EASE.at(0.5f) - 0.8024f) < 1e-3f)
        assertEquals(0f, Easing.EASE.at(0f))
        assertEquals(1f, Easing.EASE.at(1f))
        assertEquals(0.3f, Easing.Linear.at(0.3f))
    }

    @Test
    fun `parses cubic bezier`() {
        assertEquals(Easing.Bezier(0.86f, 0f, 0.2f, 1f), Easing.parse("cubic-bezier(0.86, 0, 0.2, 1)"))
        assertEquals(Easing.EASE, Easing.parse("nonsense"))
        assertEquals(Easing.EASE, Easing.parse(""))
        assertEquals(Easing.Linear, Easing.parse(" linear "))
        assertEquals(Easing.EASE_IN_OUT, Easing.parse("ease-in-out"))
        // The x values are clamped to 0..1.
        assertEquals(Easing.Bezier(1f, 2f, 0f, -1f), Easing.parse("cubic-bezier(1.5, 2, -0.5, -1)"))
    }

    @Test
    fun `linear fills in its stops like css`() {
        val spring = Easing.parse("linear(0, 1.2, 1)")
        assertTrue(close(spring.at(0.25f), 0.6f) && close(spring.at(0.5f), 1.2f) && close(spring.at(0.75f), 1.1f))
        val hold = Easing.parse("linear(0, 0.5 25% 75%, 1)")
        assertTrue(close(hold.at(0.5f), 0.5f) && close(hold.at(0.125f), 0.25f) && close(hold.at(0.875f), 0.75f))
        val jump = Easing.parse("linear(0, 0 50%, 1 20%, 1)")
        assertTrue(close(jump.at(0.49f), 0f) && close(jump.at(0.5f), 1f))
        val gap = Easing.parse("linear(0, 0.5, 1 80%, 1)")
        assertTrue(close(gap.at(0.4f), 0.5f) && close(gap.at(0.9f), 1f))
        val inset = Easing.parse("linear(0 20%, 1 80%)")
        assertTrue(close(inset.at(0.1f), -1f / 6f) && close(inset.at(0.9f), 7f / 6f) && close(inset.at(0.5f), 0.5f))
        assertTrue(close(inset.at(0f), -1f / 3f) && close(inset.at(1f), 4f / 3f))
        assertEquals(spring, Easing.parse("linear(0, 1.2, 1)"))
        assertEquals(spring.hashCode(), Easing.parse("linear(0, 1.2, 1)").hashCode())
        assertNotEquals(spring, Easing.parse("linear(0, 1.1, 1)"))
        assertEquals(Easing.EASE, Easing.parse("linear(1)"))
        assertEquals(Easing.EASE, Easing.parse("linear(0, x, 1)"))
        assertEquals(Easing.EASE, Easing.parse("linear()"))
    }
}
