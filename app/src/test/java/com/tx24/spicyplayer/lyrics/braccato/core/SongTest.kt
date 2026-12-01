package com.tx24.spicyplayer.lyrics.braccato.core

import com.tx24.spicyplayer.lyrics.braccato.theme.CommentSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SongTest {
    private fun part(start: Double, words: String, duration: Double) =
        LyricPart(startTimeMs = start, words = words, durationMs = duration)

    private fun lyric(parts: List<LyricPart>) = Lyric(
        startTimeMs = parts[0].startTimeMs,
        words = parts.joinToString("") { it.words },
        durationMs = 2000.0,
        parts = parts,
    )

    private fun build(lyrics: List<Lyric>, hung: List<Hung> = emptyList(), settings: CommentSettings = CommentSettings()) =
        buildSong(lyrics, hung, LyricsOptions(), settings, Decorations())

    @Test
    fun `syllables join into one group and spaces split groups`() {
        val song = build(listOf(lyric(listOf(
            part(0.0, "The ", 300.0),
            part(300.0, "ket", 200.0),
            part(500.0, "tle ", 300.0),
            part(800.0, "starts", 400.0),
        ))))
        val line = song.lines[0]
        assertEquals(SyncType.Richsync, song.sync)
        assertEquals(listOf("The", "ket", "tle", "starts"), line.parts.map { it.text })
        assertEquals(3, line.groups.size)
        assertEquals(listOf(1, 2), line.groups[1].parts)
        assertEquals(listOf(false, true, true), line.rows[0].spacedBefore)
        assertEquals("The kettle starts", line.rows[0].text)
    }

    @Test
    fun `background parts get their own row`() {
        val bg = part(1000.0, "(let it land)", 900.0).copy(isBackground = true)
        val song = build(listOf(lyric(listOf(part(0.0, "land ", 500.0), bg))))
        val line = song.lines[0]
        assertEquals(2, line.rows.size)
        assertEquals(RowKind.Background(0), line.rows[1].kind)
        val bgParts = line.parts.filter { it.background }.map { it.text to it.row }
        assertEquals(listOf("(let" to 1, "it" to 1, "land)" to 1), bgParts)
        // Pro-rated by characters: "(let" is 4 of 11 non-space characters.
        val first = line.parts.first { it.text == "(let" }
        assertTrue(abs(first.durationS - 0.327f) < 0.002f)
    }

    @Test
    fun `background groups sort after the main row`() {
        val song = build(listOf(lyric(listOf(
            part(0.0, "two ", 100.0).copy(isBackground = true, backgroundGroup = 1),
            part(100.0, "one ", 100.0).copy(isBackground = true, backgroundGroup = 0),
            part(200.0, "main", 100.0),
        ))))
        val line = song.lines[0]
        assertEquals(listOf(RowKind.Main, RowKind.Background(0), RowKind.Background(1)), line.rows.map { it.kind })
        assertEquals(listOf("main", "one", "two"), line.rows.map { it.text })
        assertEquals(listOf(2, 1, 0), line.parts.map { it.row })
    }

    @Test
    fun `line synced words are staggered`() {
        val song = build(listOf(Lyric(startTimeMs = 1000.0, words = "a b  c", durationMs = 2000.0)))
        assertEquals(listOf(1.0f, 1.05f, 1.1f), song.lines[0].parts.map { it.startS })
        assertTrue(song.lines[0].parts.all { it.lineSynced })
        assertEquals(SyncType.Synced, song.sync)
    }

    @Test
    fun `credits join names`() {
        assertEquals("A, B & C", joinNames(listOf("A", "B", "C")))
        assertEquals("A & B", joinNames(listOf("A", "B")))
        val song = buildSong(
            listOf(Lyric(startTimeMs = 0.0, words = "x")), emptyList(),
            LyricsOptions(songwriters = listOf("A", "B")), CommentSettings(), Decorations(),
        )
        assertEquals("A & B", song.credits)
        assertEquals(SyncType.None, song.sync)
    }

    @Test
    fun `held words can be the only ones lettered and capped by length`() {
        val lyrics = listOf(lyric(listOf(part(0.0, "ooh ", 2000.0), part(2000.0, "everybody ", 2000.0), part(4000.0, "hi", 500.0))))
        val settings = CommentSettings.parse("/* blyrics-letter-wave = long; blyrics-long-word-max-letters = 8; */")
        val song = build(lyrics, settings = settings)
        assertEquals(listOf(true to true, false to false, false to false), song.lines[0].parts.map { it.longWord to it.lettered })
    }

    @Test
    fun `rtl rows are bidi sensitive and arabic is not lettered`() {
        val song = build(listOf(lyric(listOf(part(0.0, "مرحبا ", 500.0), part(500.0, "world", 500.0)))))
        val line = song.lines[0]
        assertTrue(line.rtl)
        assertTrue(line.rows[0].bidiSensitive)
        assertFalse(line.parts[0].lettered)
        assertTrue(line.parts[1].lettered)
    }

    @Test
    fun `a swap keeps shared lines and pairs edited ones in place`() {
        val old = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf(0, 1, 2, 3, 4), matchLines(old, listOf("a", "B", "c", "x", "e")))
        assertEquals(listOf(0, null, 1, 2, 4), matchLines(old, listOf("a", "x", "b", "c", "e")))
        assertEquals(listOf(2, 3, 4), matchLines(old, listOf("c", "d", "e")))
        assertTrue(matchLines(old, emptyList()).isEmpty())
        assertEquals(listOf(null), matchLines(emptyList(), listOf("a")))
    }

    @Test
    fun `a swap carries hung decorations only onto the same lyric`() {
        val at = { start: Double, words: String -> Lyric(startTimeMs = start, words = words) }
        val hung = listOf(Hung(
            translation = "It's because the moon rises quickly" to "en",
            romanization = "dal-i ppalli tteoseo geulae" to null,
        ))
        val old = listOf(at(1000.0, "달이 빨리 떠서 그래"))
        assertEquals(hung, carryHung(old, hung, listOf(at(1200.0, "달이 빨리 떠서 그래")), listOf(0)))
        val new = listOf(at(900.0, "Lately, I've been thinking a lot that"), at(1200.0, "달이 빨리 떠서 그래"))
        assertEquals(listOf(Hung(), Hung()), carryHung(old, hung, new, listOf(0, null)))
    }

    @Test
    fun `hung decorations show whatever the fields say`() {
        val lyrics = listOf(Lyric(startTimeMs = 1000.0, words = "hola", durationMs = 1000.0))
        var song = build(lyrics, listOf(Hung(translation = "hello" to "en")))
        assertEquals("hello" to "en", song.lines[0].translation)
        // A translation that only repeats the line is not shown.
        song = build(lyrics, listOf(Hung(translation = "Hola!" to "en")))
        assertNull(song.lines[0].translation)
    }

    @Test
    fun `own decorations show only when asked`() {
        val lyrics = listOf(Lyric(
            startTimeMs = 1000.0, words = "夜", durationMs = 1000.0,
            translation = OldTranslation("night", "en"), romanization = "yoru",
        ))
        val hidden = build(lyrics)
        assertNull(hidden.lines[0].translation)
        assertNull(hidden.lines[0].romanization)
        val shown = buildSong(lyrics, emptyList(), LyricsOptions(), CommentSettings(), Decorations(true, true))
        assertEquals("night" to "en", shown.lines[0].translation)
        assertEquals("yoru", shown.lines[0].romanization)
    }

    @Test
    fun `timed romanization gets its own row`() {
        val parts = listOf(part(0.0, "夜が ", 500.0), part(500.0, "来る", 500.0))
        val roman = listOf(part(0.0, "yoru ga ", 500.0), part(500.0, "kuru", 500.0))
        val lyrics = listOf(lyric(parts).copy(timedRomanization = roman, romanization = "yoru ga kuru"))
        val song = buildSong(lyrics, emptyList(), LyricsOptions(), CommentSettings(), Decorations(romanizations = true))
        val line = song.lines[0]
        assertEquals(listOf(RowKind.Main, RowKind.Romanization), line.rows.map { it.kind })
        assertEquals("yoru ga kuru", line.rows[1].text)
        assertNull(line.romanization)
        assertEquals(listOf("yoru", "ga", "kuru"), line.parts.filter { it.row == 1 }.map { it.text })
    }

    @Test
    fun `instrumentals take their neighbours agent and direction and languages resolve`() {
        val lyrics = listOf(
            Lyric(startTimeMs = 0.0, words = "", durationMs = 1000.0, isInstrumental = true),
            Lyric(startTimeMs = 1000.0, words = "こんにちは", durationMs = 1000.0, agent = "v2"),
            Lyric(startTimeMs = 2000.0, words = "漢字", durationMs = 1000.0),
        )
        val song = buildSong(lyrics, emptyList(), LyricsOptions(language = "en"), CommentSettings(), Decorations())
        assertEquals("v2", song.lines[0].agent)
        assertFalse(song.lines[0].rtl)
        assertEquals(listOf("", "ja", "ja"), song.lines.map { it.lang })
    }

    @Test
    fun `whitespace tokens alternate`() {
        // A no-break space is whitespace too.
        assertEquals(listOf(" ", "a", "  ", "b", " "), splitWhitespaceTokens(" a  b "))
        assertEquals(listOf("a", " ", "b"), splitWhitespaceTokens("a b"))
        assertTrue(splitWhitespaceTokens("").isEmpty())
    }
}
