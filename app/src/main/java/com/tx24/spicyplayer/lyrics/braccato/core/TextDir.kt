package com.tx24.spicyplayer.lyrics.braccato.core

import com.tx24.spicyplayer.lyrics.spicy.parser.GraphemeSegmenter

enum class Direction { Ltr, Rtl }

/** Which way a string runs, whether its letters join, and where its grapheme clusters are. */
object TextDir {
    /** Strong direction of one code point, or null for neutrals (digits, punctuation, spaces, marks). */
    fun charDirection(code: Int): Direction? {
        val rtl = code in 0x0590..0x08FF || // Hebrew, Arabic, Syriac, Thaana, NKo, Samaritan, Mandaic
            code in 0xFB1D..0xFDFF || // Hebrew and Arabic presentation forms A
            code in 0xFE70..0xFEFF || // Arabic presentation forms B
            code in 0x10800..0x10FFF || // historic right-to-left scripts
            code in 0x1E800..0x1EFFF // Mende Kikakui, Adlam, Arabic mathematical
        if (rtl) return Direction.Rtl
        return if (Character.isAlphabetic(code)) Direction.Ltr else null
    }

    /** The direction of the first strong character, what `dir="auto"` resolves a paragraph to. */
    fun firstStrongDirection(text: String): Direction? {
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            charDirection(code)?.let { return it }
            i += Character.charCount(code)
        }
        return null
    }

    /** Whether any code point of [text] is right-to-left. */
    fun hasRtl(text: String): Boolean = anyCodePoint(text) { charDirection(it) == Direction.Rtl }

    /** Whether the text holds characters of both directions. */
    fun isMixedDirection(text: String): Boolean {
        var seenLtr = false
        var seenRtl = false
        return anyCodePoint(text) { code ->
            when (charDirection(code)) {
                Direction.Ltr -> seenLtr = true
                Direction.Rtl -> seenRtl = true
                null -> {}
            }
            seenLtr && seenRtl
        }
    }

    /**
     * Scripts whose letters change shape with their neighbours. Splitting one of these words into
     * separately drawn letters would break the joins, so such words are never split.
     */
    fun hasJoiningScript(text: String): Boolean = anyCodePoint(text) { c ->
        c in 0x0600..0x06FF || c in 0x0700..0x074F || c in 0x0750..0x077F || c in 0x0780..0x07BF ||
            c in 0x07C0..0x07FF || c in 0x0840..0x085F || c in 0x0860..0x08FF || c in 0xFB50..0xFDFF ||
            c in 0xFE70..0xFEFF ||
            // Brahmic scripts form conjuncts across letters, Mongolian joins, and so do these.
            c in 0x0900..0x0DFF || c in 0x0F00..0x0FFF || c in 0x1000..0x109F || c in 0x1800..0x18AF ||
            c in 0xA8E0..0xA8FF || c == 0x200D
    }

    /** Whether the text holds an emoji, which is drawn in its own colours rather than tinted. */
    fun hasColorGlyphs(text: String): Boolean = anyCodePoint(text) { c ->
        c in 0x1F000..0x1FAFF || // mahjong to pictographs extended-A, flags included
            c in 0x2600..0x27BF || // miscellaneous symbols, dingbats
            c == 0xFE0F // emoji presentation selector
    }

    /** UTF-16 (start, end) ranges of the grapheme clusters in [text]. */
    fun graphemeRanges(text: String): List<Pair<Int, Int>> {
        val ranges = ArrayList<Pair<Int, Int>>()
        var start = 0
        for (grapheme in GraphemeSegmenter.segment(text)) {
            ranges += start to start + grapheme.length
            start += grapheme.length
        }
        return ranges
    }

    fun graphemeCount(text: String): Int = GraphemeSegmenter.segment(text).size

    private inline fun anyCodePoint(text: String, predicate: (Int) -> Boolean): Boolean {
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            if (predicate(code)) return true
            i += Character.charCount(code)
        }
        return false
    }
}
