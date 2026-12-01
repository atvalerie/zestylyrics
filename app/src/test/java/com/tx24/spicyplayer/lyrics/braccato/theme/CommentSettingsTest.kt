package com.tx24.spicyplayer.lyrics.braccato.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CommentSettingsTest {
    @Test
    fun `comment settings`() {
        var s = CommentSettings.parse("/* blyrics-target-scroll-pos-ratio = 0.42; */ .x{} /* blyrics-letter-wave = false; */")
        assertTrue(abs(s.targetScrollRatio - 0.42f) < 1e-6f)
        assertEquals(LetterWave.Off, s.letterWave)
        s = CommentSettings.parse("/* blyrics-letter-wave = long; blyrics-long-word-max-letters = 8; */")
        assertEquals(LetterWave.Long, s.letterWave)
        assertEquals(8, s.longWordMaxLetters)
        s = CommentSettings.parse(
            """/* blyrics-line-scroll-duration = 600ms; blyrics-line-scroll-duration = 700ms;
                blyrics-line-scroll-above-start-easing = linear; blyrics-line-scroll-translate-y-end = 4px; */""",
        )
        assertEquals("the last one wins", "700ms", s.lineScrollValue("blyrics-line-scroll-duration"))
        assertEquals("linear", s.lineScrollValue("blyrics-line-scroll-above-start-easing"))
        assertEquals("translates are not read", 2, s.lineScroll.size)
    }

    @Test
    fun `defaults and unreadable values`() {
        val d = CommentSettings()
        assertEquals(0.37f, d.targetScrollRatio)
        assertEquals(LetterWave.All, d.letterWave)
        assertEquals(1500f, d.longWordThresholdMs)
        assertEquals(10, d.longWordWrapThreshold)
        val s = CommentSettings.parse(
            "/* blyrics-target-scroll-pos-ratio = 3; blyrics-long-word-threshold = soon; " +
                "blyrics-long-word-wrap-threshold = 0; blyrics-hide-credits = TRUE; blyrics-passive-scroll-enabled = 1 */",
        )
        assertEquals(1f, s.targetScrollRatio)
        assertEquals(1500f, s.longWordThresholdMs)
        assertEquals(1, s.longWordWrapThreshold)
        assertTrue(s.hideCredits)
        assertEquals(false, s.passiveScrollEnabled)
    }

    @Test
    fun `impatient theme`() {
        val css = javaClass.getResource("/braccato/impatient.css")!!.readText()
        val s = CommentSettings.parse(css)
        assertEquals(999999f, s.longWordThresholdMs)
        assertEquals(LetterWave.Off, s.letterWave)
        assertEquals("0.4s", s.lineScrollValue("blyrics-line-scroll-duration"))
        assertEquals("0.4s", s.lineScrollValue("blyrics-line-scroll-above-duration"))
        assertEquals("0.4s", s.lineScrollValue("blyrics-line-scroll-below-duration"))
        assertEquals(3, s.lineScroll.size)
        // Everything else keeps its default.
        assertEquals(
            CommentSettings(longWordThresholdMs = 999999f, letterWave = LetterWave.Off, lineScroll = s.lineScroll),
            s,
        )
    }
}
