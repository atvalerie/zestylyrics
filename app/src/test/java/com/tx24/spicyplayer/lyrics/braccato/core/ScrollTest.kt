package com.tx24.spicyplayer.lyrics.braccato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ScrollTest {
    private fun line(start: Float, top: Float) = ScrollLine(start, 2f, top, 100f, false)

    @Test
    fun `a glide starts where the line was drawn and ends on whole pixels`() {
        // At 1.25 device pixels per CSS pixel a whole CSS pixel scroll is not a whole device pixel,
        // so the line's rest position moves against the grid.
        val dpr = 1.25f
        val top = 412.3f
        val before = 40f
        val after = 113f
        val drawn = { canvasTop: Float, offset: Float ->
            val rest = top - canvasTop
            rest + pixelShift(rest, dpr) + offset
        }
        val shift = pixelShift(top - before, dpr) - pixelShift(top - after, dpr)
        assertTrue("the case moves against the grid", abs(shift) > 0.1f)
        val plan = Plan(after, 0, false)
        val curves = listOf(mutableListOf<Curve>())
        startGlides(curves, listOf(top to 50f), listOf(shift), plan, before, 600f, 0.0,
            LineScrollTimings.defaults(Easing.EASE, true))
        val curve = curves[0][0]
        assertTrue("no step as it starts", abs(drawn(after, curve.value(0.0)) - drawn(before, 0f)) < 1e-3f)
        val end = drawn(after, curve.value(curve.durationMs - 1e-3))
        assertTrue("lands on a whole device pixel", abs(end * dpr - Math.round(end * dpr)) < 1e-2f)
        assertTrue("no step once the glide is dropped", abs(end - drawn(after, 0f)) < 1e-2f)
    }

    @Test
    fun `durations match the dom renderer`() {
        val timings = LineScrollTimings.defaults(Easing.EASE, true)
        val ms = { index: Int, lead: Int -> timings.at(Side.of(index, lead, 100f), abs(index - lead)).first }
        assertTrue(abs(ms(5, 5) - 825.45) < 0.01)
        assertTrue(abs(ms(6, 5) - 877.89) < 0.01)
        assertEquals(770.0, ms(4, 5), 0.0)
        assertEquals(870.0, ms(0, 8), 0.0)
        // Scrolling back up, the lines below the lead are ahead of the motion.
        assertEquals(770.0, timings.at(Side.of(6, 5, -100f), 1).first, 0.0)
    }

    @Test
    fun `timings from resolved values share the lead`() {
        val timings = LineScrollTimings.fromFn { side, distance ->
            (if (side == Side.Active) 500.0 else distance * 10.0 + if (side == Side.Above) 0.0 else 1000.0) to Easing.Linear
        }
        assertEquals(500.0, timings.at(Side.Above, 0).first, 0.0)
        assertEquals(30.0, timings.at(Side.Above, 3).first, 0.0)
        assertEquals(1030.0, timings.at(Side.Below, 3).first, 0.0)
        assertEquals(1320.0, timings.at(Side.Below, 99).first, 0.0)
        assertEquals(500.0, timings.at(Side.Active, 5).first, 0.0)
    }

    @Test
    fun `one line lands on the target ratio`() {
        val lines = listOf(line(0f, 0f), line(2f, 100f), line(4f, 200f), line(6f, 300f))
        val scroll = AutoScroll()
        val params = ScrollParams(0.5f, 0.54f, 0.5f)
        val view = Viewport(200f, 0f, 0f, 1000f)
        val plan = scroll.tick(lines, null, 4f, params, view, 0f, false)
        assertNotNull(plan)
        // Line 2's centre (250) lands at half the view (100).
        assertEquals(150f, plan!!.to)
        assertEquals(2, plan.lead)
        assertNull(scroll.tick(lines, null, 4.1f, params, view, 150f, false))
        assertEquals(2, scroll.followed())
        assertEquals(2 to 2, scroll.followedRange())
    }

    @Test
    fun `a line still being sung stays in view until it ends`() {
        // Line 1 runs to 3.5 s; line 2 starts at 3 s. The view keeps its lines 20 px from the top.
        val lines = listOf(line(0f, 0f), ScrollLine(1.5f, 2f, 100f, 100f, false), line(3f, 200f), line(6f, 300f))
        val scroll = AutoScroll()
        val params = ScrollParams(0.1f, 0.54f, 0.5f)
        val view = Viewport(400f, 20f, 0f, 1000f)
        val early = scroll.tick(lines, null, 3.2f, params, view, 0f, false, lyric = 3f)
        assertEquals("line 1 at the focus, line 2 under it", 80f, early!!.to)
        assertNull(scroll.tick(lines, null, 3.4f, params, view, 80f, false, lyric = 3.2f))
        val released = scroll.tick(lines, null, 3.7f, params, view, 80f, false, lyric = 3.5f)
        assertEquals("line 2 at the focus", 180f, released!!.to)
    }

    @Test
    fun `the scroll ahead of the audio waits for the line before to end`() {
        val lines = listOf(line(0f, 0f), line(2f, 100f), line(4f, 200f))
        val scroll = AutoScroll()
        val params = ScrollParams(0.1f, 0.54f, 0.5f)
        val view = Viewport(400f, 20f, 0f, 1000f)
        assertNull("line 1 holds at the focus", scroll.tick(lines, null, 4f, params, view, 80f, false, lyric = 3.8f))
        assertEquals(180f, scroll.tick(lines, null, 4.2f, params, view, 80f, false, lyric = 4f)!!.to)
    }

    @Test
    fun `credits take the focus during a closing instrumental`() {
        val lines = listOf(
            ScrollLine(0f, 2f, 500f, 100f, false),
            ScrollLine(2f, 6f, 600f, 100f, true),
        )
        val credits = ScrollLine(Float.POSITIVE_INFINITY, 0f, 900f, 100f, false)
        val params = ScrollParams(0.5f, 0.54f, 0.5f)
        val view = Viewport(200f, 0f, 0f, 1000f)
        val plan = AutoScroll().tick(lines, credits, 3f, params, view, 0f, false)
        assertNotNull(plan)
        assertEquals("credits centred would be 850, held at the last sung line's top", 500f, plan!!.to)
    }

    @Test
    fun `curves add and expire`() {
        val curves = mutableListOf(
            Curve(100f, 0.0, 100.0, Easing.Linear),
            Curve(50f, 50.0, 100.0, Easing.Linear),
        )
        assertEquals(100f, offset(curves, 50.0))
        assertEquals(0f, offset(curves, 200.0))
        assertTrue(curves.isEmpty())
    }

    @Test
    fun `pixel shift rounds half away from zero`() {
        assertEquals(0.5f, pixelShift(0.5f, 1f))
        assertEquals(-0.5f, pixelShift(-0.5f, 1f))
    }
}
