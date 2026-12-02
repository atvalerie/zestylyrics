package com.tx24.spicyplayer.lyrics.braccato.theme

import com.tx24.spicyplayer.lyrics.braccato.BraccatoOptions
import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.core.LineScrollTimings
import com.tx24.spicyplayer.lyrics.braccato.core.Side
import com.tx24.spicyplayer.lyrics.braccato.core.TIMED_DISTANCE
import com.tx24.spicyplayer.lyrics.braccato.css.CssEnv
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.layout.BuiltInStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ThemeReadTest {
    private fun impatient(): String {
        val res = javaClass.classLoader?.getResource("braccato/impatient.css")
        if (res != null) return res.readText()
        return File("src/test/resources/braccato/impatient.css").readText()
    }

    private fun read(themeCss: String, sync: String = "richsync", env: CssEnv = CssEnv(1080f, 2400f)): Pair<Theme, Element> {
        val html = Element("html")
        val body = html.child("body")
        val container = body.child("div", "blyrics-container brs-layout").setAttr("data-sync", sync)
        container.child("div", "blyrics--line")
        val engine = StyleEngine(BuiltInStyles.withTheme(themeCss), env)
        val theme = Theme.read(container, engine, CommentSettings.parse(themeCss), Theme.rootFontPx(engine, container))
        return theme to container
    }

    private fun assertAllScroll(timings: LineScrollTimings, ms: Double, easing: Easing) {
        for (side in Side.ALL) {
            val distances = if (side == Side.Active) 0..0 else 0..TIMED_DISTANCE + 2
            for (d in distances) {
                val (duration, ease) = timings.at(side, d)
                assertEquals("$side $d", ms, duration, 1e-3)
                assertEquals("$side $d", easing, ease)
            }
        }
    }

    @Test
    fun `impatient theme on a richsync container`() {
        val (theme, container) = read(BraccatoOptions(themeCss = impatient()).stylesheet())
        assertTrue(theme.animateWobble)
        assertEquals(0.3f, theme.wobbleS, 1e-6f)
        assertEquals(2.5f, theme.wobbleDurationRatio, 1e-6f)
        assertTrue(theme.wobblePerSyllable)
        assertEquals(Motion.parse("translateY(0.05em) scaleY(1.1) scaleX(0.95)"), theme.wobblePeak)
        assertEquals(0.05f, theme.wobblePeak.tyEm, 1e-6f)
        assertEquals(1.1f, theme.wobblePeak.sy, 1e-6f)
        assertEquals(0.95f, theme.wobblePeak.sx, 1e-6f)
        assertEquals(0.14f, theme.wobbleSettle.tyEm, 1e-6f)
        assertEquals(0.04f, theme.wobblePeakOffset, 1e-6f)
        assertEquals(0.1f, theme.wobbleSettleOffset, 1e-6f)
        assertEquals(0.15f, theme.richsyncOffsetS, 1e-6f)
        assertEquals(0.2f, theme.scrollOffsetS, 1e-6f)
        val easing = Easing.Bezier(0.594f, 0.251f, 0.23f, 1.004f)
        assertEquals(easing, theme.scrollEasing)
        assertAllScroll(theme.lineScroll, 400.0, easing)
        assertEquals(LetterWave.Off, theme.settings.letterWave)
        assertEquals(RomanizationBackground.Default, theme.romanizationBackground)
        // The probes are gone again.
        assertEquals(1, container.elementChildren.size)
    }

    @Test
    fun `compiled impatient keeps its scroll timings`() {
        val css = com.tx24.spicyplayer.lyrics.braccato.rics.compileTheme(impatient())
        val (theme, _) = read(BraccatoOptions(themeCss = css).stylesheet())
        assertEquals(0.2f, theme.scrollOffsetS, 1e-6f)
        val easing = Easing.Bezier(0.594f, 0.251f, 0.23f, 1.004f)
        assertEquals(easing, theme.scrollEasing)
        assertAllScroll(theme.lineScroll, 400.0, easing)
    }

    @Test
    fun `impatient theme on a synced container keeps only its root values`() {
        val (theme, _) = read(impatient(), sync = "synced")
        assertTrue(theme.animateWobble)
        assertEquals(0.3f, theme.wobbleS, 1e-6f)
        assertEquals(2.5f, theme.wobbleDurationRatio, 1e-6f)
        assertFalse(theme.wobblePerSyllable)
        assertEquals(Motion.parse("translateX(0.05em) scaleX(1.025)"), theme.wobblePeak)
        assertEquals(0.125f, theme.wobblePeakOffset, 1e-6f)
        assertEquals(0.75f, theme.wobbleSettleOffset, 1e-6f)
        assertEquals(0.15f, theme.richsyncOffsetS, 1e-6f)
        assertEquals(0.5f, theme.scrollOffsetS, 1e-6f)
        val easing = Easing.Bezier(0.86f, 0f, 0.2f, 1f)
        assertEquals(easing, theme.scrollEasing)
        // The comment settings are not scoped to the container.
        assertAllScroll(theme.lineScroll, 400.0, easing)
        assertEquals(LetterWave.Off, theme.settings.letterWave)
    }

    @Test
    fun `built-in defaults`() {
        val (theme, _) = read("")
        assertTrue(theme.animateGlow && theme.animateWobble && theme.animateLineScale && theme.animateSwipe)
        assertTrue(theme.animateFade && theme.animateScroll && theme.animateInstrumental && theme.animateDecorationEntry)
        assertFalse(theme.reducedMotion)
        assertEquals(0.95f, theme.restScale, 1e-6f)
        assertEquals(0.166f, theme.scaleDurationS, 1e-6f)
        assertEquals(12.8f, theme.glowRadiusPx, 1e-4f)
        assertTrue(theme.glowRestsInvisible)
        assertEquals(0.15f, theme.instrumentalFillFadeS, 1e-6f)
        assertEquals(0.115f, theme.lineOffsetS, 1e-6f)
        assertEquals(0.2f, theme.creditsOpacity, 1e-6f)
        assertNull(theme.highlightImage)
        assertEquals(LineScrollTimings.defaults(Easing.Bezier(0.86f, 0f, 0.2f, 1f), true), theme.lineScroll)
        assertTrue(theme.lineEffects.isEmpty())
        assertFalse(theme.tracksHover())
        assertEquals(InstrumentalIcon.Note, theme.instrumentalIcon)
        assertNull(theme.noLyricsText)
        assertEquals(RomanizationBackground.Default, theme.romanizationBackground)
        assertEquals(0.1f, theme.swipeFade(), 1e-5f)
    }

    @Test
    fun `probed line scroll matches the default formulas`() {
        val (theme, _) = read(".blyrics-container { --blyrics-line-scroll-active-duration: 900ms; }")
        val defaults = LineScrollTimings.defaults(theme.scrollEasing, true)
        for (side in listOf(Side.Above, Side.Below)) {
            for (d in 1..TIMED_DISTANCE) {
                assertEquals("$side $d", defaults.at(side, d).first, theme.lineScroll.at(side, d).first, 0.01)
            }
        }
        assertEquals(900.0, theme.lineScroll.at(Side.Active, 0).first, 1e-3)
    }

    @Test
    fun `reduced motion`() {
        val (theme, _) = read("", env = CssEnv(1080f, 2400f, reducedMotion = true))
        assertTrue(theme.reducedMotion)
        assertFalse(theme.animateWobble)
        assertFalse(theme.animateLineScale)
        assertTrue(theme.animateGlow)
        assertEquals(1f, theme.restScale, 1e-6f)
        assertEquals(LineScrollTimings.defaults(theme.scrollEasing, false), theme.lineScroll)
    }

    @Test
    fun `theme values and flags`() {
        val css = """
            /* blyrics-image-highlights = true; */
            .blyrics-container {
              --blyrics-animate-highlight-glow: off;
              --blyrics-animate-highlight-swipe: 0.5;
              --blyrics-animate-highlight-fade: none;
              --blyrics-animate-scroll: -1;
              --blyrics-highlight-image: url("glow.png");
              --blyrics-line-opacity: 1 0.5;
              --blyrics-line-opacity-before: 0.3;
              --blyrics-line-blur: 0 1px 2px;
              --blyrics-line-hover-color: red;
              --blyrics-line-opacity-browsing: 40%;
              --blyrics-instrumental-icon: dots;
              --blyrics-no-lyrics-text: "Nothing here";
              --blyrics-no-lyrics-icon: " ";
              --blyrics-target-scroll-pos-ratio: 2;
              --blyrics-highlight-glow-radius-to: 2px;
            }
            .blyrics--romanized { background: none; }
        """
        val (theme, _) = read(css)
        assertFalse(theme.animateGlow)
        assertTrue(theme.animateSwipe)
        assertFalse(theme.animateFade)
        assertFalse(theme.animateScroll)
        assertEquals("glow.png", theme.highlightImage)
        assertEquals(listOf(1f, 0.5f), theme.lineEffects.opacityAfter)
        assertEquals(listOf(0.3f), theme.lineEffects.opacityBefore)
        assertEquals(listOf(0f, 1f, 2f), theme.lineEffects.blurBefore)
        assertEquals(1f, theme.lineHover.color!![0], 1e-6f)
        assertTrue(theme.tracksHover())
        assertEquals(0.4f, theme.lineOpacityBrowsing!!, 1e-6f)
        assertEquals(InstrumentalIcon.Dots, theme.instrumentalIcon)
        assertEquals("Nothing here", theme.noLyricsText)
        assertNull(theme.noLyricsIcon)
        assertEquals(1f, theme.targetScrollRatio, 1e-6f)
        assertFalse(theme.glowRestsInvisible)
        assertEquals(RomanizationBackground.None, theme.romanizationBackground)

        val (filled, _) = read(".blyrics--romanized { background: red; }")
        assertEquals(RomanizationBackground.Color("rgb(255, 0, 0)"), filled.romanizationBackground)
    }

    @Test
    fun `user options switch effects off`() {
        val (theme, _) = read(".blyrics-container { --blyrics-line-blur: 0 2px; --blyrics-line-opacity: 1 0.5; }")
        val off = theme.withOptions(
            BraccatoOptions(glow = false, wobble = false, lineScale = false, swipe = false, fade = false, lineBlur = false),
        )
        assertFalse(off.animateGlow || off.animateWobble || off.animateLineScale || off.animateSwipe || off.animateFade)
        assertEquals(0f, off.lineEffects.at(3f).blur)
        assertEquals(0.5f, off.lineEffects.at(3f).opacity)
        assertEquals(theme, theme.withOptions(BraccatoOptions()))
    }
}
