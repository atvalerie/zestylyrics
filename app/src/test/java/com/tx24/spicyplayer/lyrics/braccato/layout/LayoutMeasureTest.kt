package com.tx24.spicyplayer.lyrics.braccato.layout

import com.tx24.spicyplayer.lyrics.braccato.core.Decorations
import com.tx24.spicyplayer.lyrics.braccato.core.Lyric
import com.tx24.spicyplayer.lyrics.braccato.core.LyricPart
import com.tx24.spicyplayer.lyrics.braccato.core.LyricsOptions
import com.tx24.spicyplayer.lyrics.braccato.core.Song
import com.tx24.spicyplayer.lyrics.braccato.core.buildSong
import com.tx24.spicyplayer.lyrics.braccato.css.CssEnv
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.theme.CommentSettings
import com.tx24.spicyplayer.lyrics.braccato.theme.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every character is half an em wide; ascent 0.8em, descent 0.2em. */
internal class FakeFonts : Fonts {
    override fun metrics(font: FontSpec) = FontMetrics(font.sizePx * 0.8f, font.sizePx * 0.2f)

    override fun advance(text: String, font: FontSpec, letterSpacingPx: Float): Float =
        text.codePointCount(0, text.length) * (font.sizePx * 0.5f + letterSpacingPx)
}

internal class Measurement(val song: Song, val dom: LayoutDom, val measured: Measured, val theme: Theme)

internal fun measureSong(lyrics: List<Lyric>, css: String = "", width: Float = 1000f): Measurement {
    val html = Element("html")
    val container = html.child("body").child("div", "blyrics-container brs-layout")
    val engine = StyleEngine(BuiltInStyles.withTheme(css), CssEnv(width, 2400f))
    val settings = CommentSettings.parse(css)
    val song = buildSong(lyrics, emptyList(), LyricsOptions(), settings, Decorations())
    Layout.markContainer(container, song)
    container.child("div", "blyrics--line")
    val rootPx = Theme.rootFontPx(engine, container)
    val theme = Theme.read(container, engine, settings, rootPx)
    val dom = Layout.buildDom(container, song, theme, false, engine)
    engine.invalidate()
    return Measurement(song, dom, Layout.measure(dom, song, theme, rootPx, engine, FakeFonts(), width), theme)
}

internal fun richLine(vararg words: String, start: Double = 0.0): Lyric {
    var t = start
    val parts = words.map { w -> LyricPart(startTimeMs = t, words = w, durationMs = 200.0).also { t += 200.0 } }
    return Lyric(startTimeMs = start, words = words.joinToString(""), durationMs = 200.0 * words.size, parts = parts)
}

private const val NO_WAVE = "/* blyrics-letter-wave = false; */"

/** The default line height: 1.333 of the 48px font, on a 1/64 px grid. */
private const val LINE_HEIGHT = 4094f / 64f

/** Line padding 2rem, half-leading floored to 7, ascent 38. */
private const val BASELINE = 32f + 7f + 38f

class LayoutMeasureTest {
    private fun LineLayout.wordSlots(): List<Pair<Int, Ink.Text>> = slots.mapNotNull { s ->
        val owner = s.owner as? Owner.Part ?: return@mapNotNull null
        val ink = s.ink as? Ink.Text ?: return@mapNotNull null
        owner.index to ink
    }

    private fun assertRect(expected: Rect, actual: Rect) {
        val near = { a: Float, b: Float -> kotlin.math.abs(a - b) < 0.01f }
        assertTrue("expected $expected, was $actual", near(expected.x, actual.x) && near(expected.y, actual.y) &&
            near(expected.w, actual.w) && near(expected.h, actual.h))
    }

    @Test
    fun `lines stack in the content box with their padding and line height`() {
        val m = measureSong(listOf(richLine("Hello ", "world"), richLine("again", start = 2000.0)), NO_WAVE)
        val (a, b) = m.measured.lines
        assertEquals(0f, a.top)
        assertEquals(64f + LINE_HEIGHT, a.height, 0.001f)
        assertEquals(a.height, b.top, 0.001f)
        assertEquals(0f, a.left)
        assertEquals(1000f, a.width)
        assertEquals(48f, a.fontPx)
        assertEquals(a.height + b.height, m.measured.contentHeight, 0.001f)
        // The sweep cells' 2rem clip margin reaches past the line's bottom padding.
        assertEquals(32f + LINE_HEIGHT + 32f, a.scrollHeight, 0.001f)
    }

    @Test
    fun `words sit side by side with a space between groups`() {
        val m = measureSong(listOf(richLine("Hello ", "wor", "ld")), NO_WAVE)
        val line = m.measured.lines[0]
        val words = line.wordSlots()
        assertEquals(listOf(0, 1, 2), words.map { it.first })
        val runs = words.map { it.second.runs.single() }
        assertEquals(listOf("Hello", "wor", "ld"), runs.map { it.text })
        assertEquals(listOf(12f, 156f, 228f), runs.map { it.x })
        assertTrue(runs.all { it.baseline == BASELINE })
        val rects = line.slots.filter { it.ink is Ink.Text }.map { it.rect }
        assertRect(Rect(12f, BASELINE - 38f, 120f, 48f), rects[0])
        assertRect(Rect(156f, BASELINE - 38f, 72f, 48f), rects[1])
        // "wor" and "ld" share a group, whose box spans both.
        assertRect(Rect(156f, 32f, 120f, LINE_HEIGHT), line.groups[1])
        assertTrue(line.parts.all { it.atomic })
    }

    @Test
    fun `lettered words have one glyph per letter`() {
        val m = measureSong(listOf(richLine("Hey ", "you")))
        val line = m.measured.lines[0]
        val hey = line.slots.first { it.owner == Owner.Part(0) && it.ink is Ink.Text }
        assertEquals(listOf(0, 1, 2), hey.glyphs.map { it.letter })
        val runs = (hey.ink as Ink.Text).runs
        assertEquals(listOf("H", "e", "y"), runs.map { it.text })
        assertEquals(listOf(12f, 36f, 60f), runs.map { it.x })
        assertEquals(3, line.parts[0].letters)
        // A word that is its own box is swept across as a whole, whichever letter the quad holds.
        assertTrue(hey.glyphs.all { it.sweep == SweepMap(12f, 84f, 0f, 1f, false) })
    }

    @Test
    fun `groups wrap to a new row when the line is too narrow`() {
        val m = measureSong(listOf(richLine("aaaa ", "bbbb ", "cccc")), NO_WAVE, width = 300f)
        val line = m.measured.lines[0]
        val runs = line.wordSlots().map { it.second.runs.single() }
        assertEquals(listOf(12f, 132f, 12f), runs.map { it.x })
        assertEquals(BASELINE, runs[0].baseline)
        assertEquals(BASELINE, runs[1].baseline)
        assertEquals(BASELINE + LINE_HEIGHT, runs[2].baseline, 0.001f)
        assertEquals(64f + 2f * LINE_HEIGHT, line.height, 0.001f)
    }

    @Test
    fun `text-align centres each row`() {
        val css = "$NO_WAVE .blyrics-container .blyrics--line { text-align: center !important; }"
        val m = measureSong(listOf(richLine("Hi")), css)
        val line = m.measured.lines[0]
        val run = line.wordSlots().single().second.runs.single()
        assertEquals(12f + (976f - 48f) / 2f, run.x)
        assertEquals(500f, line.originX)
    }

    @Test
    fun `right-to-left lines start at the right edge`() {
        val m = measureSong(listOf(richLine("שלום ", "עולם")), NO_WAVE)
        val line = m.measured.lines[0]
        assertTrue(m.song.lines[0].rtl)
        val runs = line.wordSlots().map { it.second.runs.single() }
        assertEquals(listOf("שלום", "עולם"), runs.map { it.text })
        assertTrue(runs.all { it.rtl })
        assertEquals(988f - 96f, runs[0].x)
        assertEquals(988f - 96f - 24f - 96f, runs[1].x)
        assertEquals(1000f, line.originX)
    }

    @Test
    fun `an instrumental line draws its note in a square`() {
        val m = measureSong(listOf(Lyric(startTimeMs = 0.0, words = "", durationMs = 5000.0, isInstrumental = true)))
        val line = m.measured.lines[0]
        val note = line.slots.single()
        assertEquals(Owner.Note, note.owner)
        assertEquals(Ink.Note, note.ink)
        assertEquals(note.rect.w, note.rect.h)
        assertEquals(48f, note.rect.h, 0.001f)
    }

    @Test
    fun `runs of white space collapse to one space`() {
        assertEquals("a b c", Layout.collapseSpaces("  a \n\t b   c "))
        assertEquals("", Layout.collapseSpaces(" \n "))
    }

    @Test
    fun `colours parse to straight rgba`() {
        assertEquals(listOf(1f, 0f, 0f, 0.5f), Layout.parseColor("rgb(255 0 0 / 0.5)").toList())
        assertEquals(listOf(0f, 0f, 0f, 0f), Layout.parseColor("nonsense").toList())
    }
}
