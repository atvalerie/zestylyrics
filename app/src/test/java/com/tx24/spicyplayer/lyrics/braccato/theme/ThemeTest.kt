package com.tx24.spicyplayer.lyrics.braccato.theme

import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    @Test
    fun `distance curves interpolate and hold their last value`() {
        assertEquals(listOf(1f, 0.88f, 0.72f, 0.52f), parseList("1 0.88, 0.72 0.52", 16f))
        assertEquals(listOf(0f, 1.125f, 4f), parseList("0 1.125px 0.25rem", 16f))
        assertTrue(parseList("", 16f).isEmpty())
        assertEquals(listOf(1f, 2f), parseList("1 2 3vw 4", 16f))
        val effects = LineEffects(opacityAfter = listOf(1f, 0.5f, 0f), blurAfter = listOf(0f, 2f))
        fun pair(look: LineLook) = look.opacity to look.blur
        assertEquals(1f to 0f, pair(effects.at(0f)))
        assertEquals(0.75f to 1f, pair(effects.at(0.5f)))
        assertEquals(0f to 2f, pair(effects.at(5f)))
        // Nothing set for lines before: untouched.
        assertEquals(LineLook.PLAIN, effects.at(-3f))
        val filters = LineEffects(saturateBefore = listOf(1f, 0.8f), brightnessAfter = listOf(1f, 1.2f))
        assertEquals(0.8f, filters.at(-2f).saturate)
        assertEquals(1f, filters.at(2f).saturate)
        assertEquals(1.1f, filters.at(0.5f).brightness, 1e-6f)
        // A reader scrolling eases every value back to plain.
        assertEquals(LineLook.PLAIN, effects.at(5f).scaled(0f))
        assertTrue(LineEffects().isEmpty())
        assertFalse(effects.isEmpty())
    }

    @Test
    fun `strings and icons`() {
        assertEquals("No lyrics found", cssString("\"No lyrics found\""))
        assertEquals("it's", cssString("'it\\'s'"))
        assertEquals("♫", cssString("\"\\266B\""))
        assertEquals("♫ x", cssString("\"\\266B  x\""))
        assertNull(cssString("none"))
        assertNull(cssString("\""))
        assertEquals(InstrumentalIcon.Text("♫"), InstrumentalIcon.parse("\"♫\""))
        assertEquals(InstrumentalIcon.Dots, InstrumentalIcon.parse("dots"))
        assertEquals(InstrumentalIcon.Note, InstrumentalIcon.parse(""))
        assertEquals(InstrumentalIcon.Note, InstrumentalIcon.parse("note"))
        assertEquals(InstrumentalIcon.Note, InstrumentalIcon.parse("\" \""))
    }

    @Test
    fun urls() {
        assertEquals("a.png", cssUrl("url(a.png)"))
        assertEquals("a b.png", cssUrl(" url( \"a b.png\" ) "))
        assertEquals("x.png", cssUrl("URL('x.png')"))
        assertNull(cssUrl("url(a b.png)"))
        assertNull(cssUrl("url()"))
        assertNull(cssUrl("none"))
        assertNull(cssUrl("linear-gradient(red, blue)"))
    }

    @Test
    fun `text shadows read like css`() {
        assertEquals(
            listOf(
                TextShadow("rgba(0, 0, 0, .15)", 0f, 4.8f, 8f),
                TextShadow("hsl(0, 0%, 0%, .5)", 1f, 2f, 0f),
            ),
            parseTextShadows("0 .3rem .5rem rgba(0, 0, 0, .15), hsl(0, 0%, 0%, .5) 1px 2px", 20f, 16f, "black"),
        )
        // No colour, or currentColor, is the text's own.
        assertEquals(
            listOf(TextShadow("white", 0f, 0f, 10f), TextShadow("white", 1f, 1f, 0f)),
            parseTextShadows("0 0 0.5em, currentColor 1px 1px", 20f, 16f, "white"),
        )
        // What it cannot read is left out, and the rest kept.
        assertEquals(1, parseTextShadows("0 0 2vw red, 0 1px red", 20f, 16f, "black").size)
        assertTrue(parseTextShadows("none", 20f, 16f, "black").isEmpty())
        assertTrue(parseTextShadows("", 20f, 16f, "black").isEmpty())
        assertEquals(9f, TextShadow("red", -3f, 1f, 4f).reach(), 1e-6f)
    }

    @Test
    fun `hover reads what the theme sets and nothing else`() {
        var hover = LineHover.parse("1", "blur(0)", "1.04", 0.2f, Easing.EASE, 16f)
        assertEquals(Triple(1f, 0f, 1.04f), Triple(hover.opacity, hover.blurPx, hover.scale))
        hover = LineHover.parse("80%", "0.25rem", "", 0.2f, Easing.EASE, 16f)
        assertEquals(Triple(0.8f, 4f, null), Triple(hover.opacity, hover.blurPx, hover.scale))
        assertFalse(LineHover.parse("", "", "", 0.2f, Easing.EASE, 16f).isSet())
        assertEquals(0f, LineHover.parse("", "none", "", 0.2f, Easing.EASE, 16f).blurPx)
    }

    @Test
    fun `transforms compose in order`() {
        val m = Motion.parse("translateX(0.05em) scaleX(1.025)")
        assertEquals(0.05f, m.txEm, 1e-6f)
        assertEquals(1.025f, m.sx, 1e-6f)
        val lift = Motion.parse("translateY(-0.0375em)")
        assertEquals(-0.0375f, lift.tyEm, 1e-6f)
        // A scale first scales the translation after it.
        val scaled = Motion.parse("scale(2) translate(1px, 0.5rem)")
        assertEquals(2f, scaled.txPx, 1e-6f)
        assertEquals(16f, scaled.tyPx, 1e-6f)
        assertEquals(2f, scaled.sy, 1e-6f)
        assertEquals(Motion.IDENTITY, Motion.parse("rotate(4deg)"))
        assertEquals(1.5f, Motion.lerp(Motion.IDENTITY, Motion(sx = 2f), 0.5f).sx, 1e-6f)
        assertEquals(20f, lengthPx("1.25rem", 10f, 16f), 1e-6f)
        assertEquals(15f, lengthPx("1.5em", 10f, 16f), 1e-6f)
        assertEquals(3f, lengthPx("3px", 10f, 16f), 1e-6f)
    }

    @Test
    fun seconds() {
        assertEquals(0.75f, parseSeconds("750ms"))
        assertEquals(0.166f, parseSeconds("0.166s"))
        assertNull(parseSeconds("1"))
        assertNull(parseSeconds(""))
    }

    @Test
    fun fractions() {
        assertEquals(0.5f, fraction("50%"))
        assertEquals(1f, fraction("3"))
        assertEquals(0f, fraction("-1"))
        assertNull(fraction(""))
        assertNull(fraction("half"))
    }

    @Test
    fun `top level split keeps functions whole`() {
        assertEquals(listOf("a", "rgb(1, 2, 3)", "b"), splitTopLevel(" a, rgb(1, 2, 3) ,, b", ','))
        assertEquals(listOf("0", "rgb(1 2 3)", "1px"), splitTopLevel("0\trgb(1 2 3)  1px", ' '))
    }
}
