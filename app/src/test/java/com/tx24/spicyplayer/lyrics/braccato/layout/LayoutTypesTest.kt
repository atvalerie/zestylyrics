package com.tx24.spicyplayer.lyrics.braccato.layout

import com.tx24.spicyplayer.lyrics.braccato.css.CssEnv
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.theme.TextShadow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTypesTest {
    @Test
    fun rects() {
        val a = Rect(0f, 0f, 10f, 5f)
        assertEquals(Rect(0f, -2f, 14f, 7f), a.union(Rect(4f, -2f, 10f, 3f)))
        assertEquals(Rect(-1f, -2f, 12f, 9f), a.expand(1f, 2f))
        assertEquals(10f, a.right)
        assertEquals(5f, a.bottom)
    }

    @Test
    fun `shadow states share equal lists`() {
        val glow = listOf(TextShadow("red", 0f, 0f, 4f))
        val rest = shadowStates(glow, null, null)
        assertEquals(listOf(glow to ShadowStates.ALL), rest)
        val active = shadowStates(emptyList(), glow, null)
        assertEquals(1, active.size)
        assertEquals(ShadowStates(ShadowStates.ACTIVE or ShadowStates.ACTIVE_HOVER), active[0].second)
        val states = active[0].second
        assertEquals(1f, states.share(1f, 0f), 1e-6f)
        assertEquals(0f, states.share(0f, 1f), 1e-6f)
        assertEquals(0.5f, states.share(0.5f, 0.3f), 1e-6f)
        assertEquals(1f, ShadowStates.ALL.share(0.3f, 0.6f), 1e-6f)
    }

    @Test
    fun `sweep maps read from the right for rtl`() {
        assertEquals(0.75f, SweepMap(10f, 20f, 0.5f, 0.5f).at(15f), 1e-6f)
        assertEquals(1f, SweepMap(10f, 20f, 0.5f, 0.5f, rtl = true).at(10f), 1e-6f)
    }

    @Test
    fun `same ink ignores placement and adopts it`() {
        fun line() = LineLayout().apply {
            slots += Slot(Ink.Pill(4f, false), Owner.Pill, Rect(0f, 0f, 10f, 10f), 2f, false)
        }
        val old = line().apply { slots[0].placement = Placement(3f, 4f, 5f, 6f) }
        val new = line()
        assertTrue(new.sameInk(old))
        new.adoptPlacements(old)
        assertEquals(Placement(3f, 4f, 5f, 6f), new.slots[0].placement)
        new.pillColor = floatArrayOf(1f, 0f, 0f, 1f)
        assertFalse(new.sameInk(old))
    }

    @Test
    fun `built-in sheets cascade`() {
        assertSame(BuiltInStyles.sheets(), BuiltInStyles.sheets())
        val html = Element("html")
        val container = html.child("body").child("div", "blyrics-container brs-layout")
        val line = container.child("div", "blyrics--line")
        val icon = line.child("span", "blyrics--instrumental-icon").setAttr("data-image-ready", "")
        val image = icon.child("span", "blyrics-instrumental-image")
        val engine = StyleEngine(BuiltInStyles.sheets(), CssEnv(1080f, 2400f))
        assertEquals("48px", engine.computed(container).get("font-size"))
        assertEquals("2rem", engine.computed(line).get("--blyrics-padding"))
        assertEquals("inline", engine.computed(image).get("display"))
    }
}
