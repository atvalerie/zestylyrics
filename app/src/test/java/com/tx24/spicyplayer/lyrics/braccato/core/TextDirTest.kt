package com.tx24.spicyplayer.lyrics.braccato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextDirTest {
    @Test
    fun directions() {
        assertEquals(Direction.Rtl, TextDir.firstStrongDirection("123 שלום abc"))
        assertEquals(Direction.Ltr, TextDir.firstStrongDirection("(hello)"))
        assertNull(TextDir.firstStrongDirection("123 !"))
        assertTrue(TextDir.isMixedDirection("abc مرحبا"))
        assertFalse(TextDir.isMixedDirection("日本語 text"))
    }

    @Test
    fun `graphemes keep clusters together`() {
        val text = "é👍🏽a"
        val ranges = TextDir.graphemeRanges(text)
        assertEquals(3, ranges.size)
        assertEquals(listOf(0 to 2, 2 to 6, 6 to 7), ranges)
    }

    @Test
    fun `joining scripts and colour glyphs`() {
        assertTrue(TextDir.hasJoiningScript("مرحبا"))
        assertTrue(TextDir.hasJoiningScript("नमस्ते"))
        assertFalse(TextDir.hasJoiningScript("hello"))
        assertTrue(TextDir.hasColorGlyphs("hi 👍"))
        assertTrue(TextDir.hasColorGlyphs("❤️"))
        assertFalse(TextDir.hasColorGlyphs("hello"))
    }
}
