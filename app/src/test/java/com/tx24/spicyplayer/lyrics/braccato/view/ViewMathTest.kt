package com.tx24.spicyplayer.lyrics.braccato.view

import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.layout.LineLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewMathTest {
    private fun range(first: Int, last: Int, vararg times: LineTime): Pair<Int, Int> {
        val packed = effectsRange(first, last) { times[it] }
        return rangeFirst(packed) to rangeLast(packed)
    }

    private val o = LineTime.Over
    private val s = LineTime.Sung
    private val b = LineTime.Before

    @Test
    fun `effects range keeps a line still being sung`() {
        assertEquals(3 to 4, range(4, 4, o, o, o, s, b, b))
        assertEquals(4 to 4, range(4, 4, o, o, o, o, s, b))
    }

    @Test
    fun `effects range drops lines that are over`() {
        assertEquals(3 to 4, range(3, 4, o, o, o, s, s, b))
        assertEquals(4 to 4, range(3, 4, o, o, o, o, s, b))
        assertEquals(4 to 4, range(3, 4, o, o, o, o, o, b))
        assertEquals(4 to 4, range(3, 4, o, o, o, o, b, b))
        assertEquals(4 to 5, range(3, 5, o, o, o, o, b, b))
    }

    @Test
    fun `packed ranges round trip`() {
        val packed = packRange(7, 123)
        assertEquals(7, rangeFirst(packed))
        assertEquals(123, rangeLast(packed))
    }

    @Test
    fun `hover reversed midway eases back from where it is`() {
        val t = Tween()
        t.aim(1f, 0.0, 0.2f, Easing.Linear)
        assertEquals(0.5f, t.at(100.0, 0.2f, Easing.Linear), 1e-6f)
        assertTrue(t.moving(100.0, 0.2f))
        t.aim(0f, 100.0, 0.2f, Easing.Linear)
        assertEquals(0.5f, t.at(100.0, 0.2f, Easing.Linear), 1e-6f)
        assertEquals(0.25f, t.at(200.0, 0.2f, Easing.Linear), 1e-6f)
        assertEquals(0f, t.at(400.0, 0.2f, Easing.Linear), 1e-6f)
        assertFalse(t.moving(400.0, 0.2f))
    }

    @Test
    fun `seek lands on the line, never before it`() {
        val lead = 0.15f.toDouble()
        assertEquals(2.0, seekTime(2.0f, lead - 0.15), 1e-9)
        assertEquals(1.85, seekTime(1.85f, lead - 0.15), 1e-6)
        assertEquals(1.85, seekTime(2.0f, lead), 1e-6)
        for ((start, shift) in listOf(2.0f to lead - 0.15, 1.85f to lead - 0.15, 2.0f to lead)) {
            val time = seekTime(start, shift)
            assertTrue((time + shift).toFloat() >= start)
        }
        val start = 312.47f
        val shift = 0.115f.toDouble() - 0.0287
        val time = seekTime(start, shift)
        assertTrue((time + shift).toFloat() >= start)
        assertTrue(time - (start - shift) < 1e-6)
    }

    @Test
    fun `seek in milliseconds is never early`() {
        val start = 312.47f
        val shift = 0.115f.toDouble() - 0.0287
        val ms = seekMs(start, shift)
        assertTrue((ms / 1000.0 + shift).toFloat() >= start)
        assertTrue(ms / 1000.0 - (start - shift) < 0.002)
        assertEquals(0L, seekMs(0.05f, 0.2))
    }

    private fun line(top: Float, height: Float, left: Float = 0f, width: Float = 300f) =
        LineLayout(top = top, height = height, scrollHeight = height, left = left, width = width)

    @Test
    fun `tap hits the line where it is drawn`() {
        val lines = listOf(line(0f, 50f), line(50f, 50f), line(100f, 50f, left = 20f, width = 100f))
        assertEquals(0, hitLine(lines, 10f, 10f) { 0f })
        assertEquals(1, hitLine(lines, 10f, 50f) { 0f })
        assertEquals(2, hitLine(lines, 30f, 120f) { 0f })
        // Beside a narrower line, and below every line, there is nothing.
        assertNull(hitLine(lines, 10f, 120f) { 0f })
        assertNull(hitLine(lines, 10f, 400f) { 0f })
    }

    @Test
    fun `tap follows lines still gliding`() {
        val lines = listOf(line(0f, 50f), line(50f, 50f))
        // Both still drawn 40px below their boxes.
        assertEquals(0, hitLine(lines, 10f, 60f) { 40f })
        assertNull(hitLine(lines, 10f, 20f) { 40f })
        // A line hidden by a NaN offset is never hit.
        assertNull(hitLine(lines, 10f, 10f) { Float.NaN })
    }

    @Test
    fun `blurs are drawn coarser as they widen`() {
        assertEquals(1f, coarseness(1f))
        assertEquals(1f, coarseness(2.9f))
        assertEquals(2f, coarseness(3.1f))
        assertEquals(4f, coarseness(6.5f))
        assertEquals(2f, blurSigma(2f, 1f))
        val sigma = blurSigma(8f, 4f)
        assertEquals(8f * 8f, sigma * sigma + 4f * 4f / 4f, 1e-3f)
    }

    @Test
    fun `focus range eases from where it is`() {
        val f = Focus()
        // The first lines followed are taken at once.
        f.retarget(2f, 3f, 0.0, 100.0, Easing.Linear)
        assertEquals(2f, f.first(0.0))
        assertFalse(f.moving(200.0))
        f.retarget(4f, 5f, 1000.0, 100.0, Easing.Linear)
        assertTrue(f.moving(1050.0))
        assertEquals(3f, f.first(1050.0), 1e-5f)
        assertEquals(4f, f.last(1050.0), 1e-5f)
        assertEquals(4f, f.first(1150.0))
    }
}
