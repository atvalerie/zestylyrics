package com.tx24.spicyplayer.lyrics.braccato.core

import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.braccato.theme.CommentSettings
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsConversionTest {
    private fun word(text: String, start: Long, end: Long, attached: Boolean = false, romanized: String? = null) =
        TimedWord(text, start, end, attached, romanized)

    @Test
    fun `word synced lines get a part per word`() {
        val lines = listOf(TimedLine(1000, 2000, listOf(
            word("The", 1000, 1200),
            word("ket", 1200, 1400),
            word("tle", 1400, 1600, attached = true),
            word("starts", 1600, 2000),
        )))
        val lyric = toBraccatoLyrics(lines, LyricsType.Syllable, romanize = false, translationLanguage = null).single()
        assertEquals(listOf("The ", "ket", "tle ", "starts"), lyric.parts!!.map { it.words })
        assertEquals(listOf(1000.0, 1200.0, 1400.0, 1600.0), lyric.parts.map { it.startTimeMs })
        assertEquals(listOf(200.0, 200.0, 200.0, 400.0), lyric.parts.map { it.durationMs })
        assertEquals("The kettle starts", lyric.words)
        assertEquals(1000.0, lyric.startTimeMs, 0.0)
        assertEquals(1000.0, lyric.durationMs, 0.0)
        assertNull(lyric.romanization)
        assertNull(lyric.timedRomanization)

        val song = buildSong(listOf(lyric), emptyList(), LyricsOptions(), CommentSettings(), Decorations())
        assertEquals(SyncType.Richsync, song.sync)
        assertEquals(3, song.lines[0].groups.size)
    }

    @Test
    fun `line synced and untimed lines keep only their text`() {
        val lines = listOf(
            TimedLine(1000, 3000, listOf(word("hello", 1000, 3000), word("world", 1000, 3000))),
            TimedLine(3000, 4000, listOf(word("timed", 3000, 4000)), lineTimed = true),
        )
        val asLine = toBraccatoLyrics(lines, LyricsType.Line, false, null)
        assertTrue(asLine.all { it.parts == null })
        assertEquals("hello world", asLine[0].words)
        assertEquals(SyncType.Synced, detectSyncType(asLine, false))
        val mixed = toBraccatoLyrics(lines, LyricsType.Syllable, false, null)
        assertEquals(2, mixed[0].parts!!.size)
        assertNull(mixed[1].parts)
    }

    @Test
    fun `static lyrics start at zero`() {
        val lines = listOf(TimedLine(0, 0, listOf(word("one", 0, 0))), TimedLine(500, 900, listOf(word("two", 0, 0))))
        val lyrics = toBraccatoLyrics(lines, LyricsType.Static, false, null)
        assertTrue(lyrics.all { it.startTimeMs == 0.0 && it.parts == null })
        assertEquals(SyncType.None, detectSyncType(lyrics, false))
    }

    @Test
    fun `interludes become instrumentals`() {
        val lines = listOf(TimedLine(0, 5000, emptyList(), role = LineRole.INTERLUDE))
        val lyric = toBraccatoLyrics(lines, LyricsType.Syllable, false, null).single()
        assertTrue(lyric.isInstrumental)
        assertEquals(5000.0, lyric.durationMs, 0.0)
    }

    @Test
    fun `long synced silences become instrumentals`() {
        val lines = listOf(
            TimedLine(8000, 9000, listOf(word("late", 8000, 9000))),
            TimedLine(9000, 10000, listOf(word("then", 9000, 10000))),
        )
        val lyrics = toBraccatoLyrics(lines, LyricsType.Line, false, null, durationMs = 20000.0)
        assertEquals(listOf(true, false, false, true), lyrics.map { it.isInstrumental })
        assertEquals(8000.0, lyrics.first().durationMs, 0.0)
        assertEquals(10000.0, lyrics.last().startTimeMs, 0.0)
        assertTrue(toBraccatoLyrics(lines, LyricsType.Static, false, null, durationMs = 20000.0).none { it.isInstrumental })
    }

    @Test
    fun `background lines fold into their lead`() {
        val lines = listOf(
            TimedLine(0, 1000, listOf(word("I", 0, 300), word("want", 300, 1000)), groupId = 1),
            TimedLine(800, 1500, listOf(word("ooh", 800, 1500)), role = LineRole.BACKGROUND, groupId = 1),
            TimedLine(900, 1600, listOf(word("yeah", 900, 1600)), role = LineRole.BACKGROUND, groupId = 1),
            TimedLine(2000, 3000, listOf(word("alone", 2000, 3000)), role = LineRole.BACKGROUND, groupId = 9),
        )
        val lyrics = toBraccatoLyrics(lines, LyricsType.Syllable, false, null)
        assertEquals(2, lyrics.size)
        val lead = lyrics[0]
        assertEquals(listOf("I ", "want ", "(ooh) ", "(yeah)"), lead.parts!!.map { it.words })
        assertEquals(listOf(false, false, true, true), lead.parts.map { it.isBackground })
        assertEquals(listOf(null, null, 0, 1), lead.parts.map { it.backgroundGroup })
        assertEquals(1600.0, lead.durationMs, 0.0)
        val alone = lyrics[1]
        assertTrue(alone.parts!!.all { it.isBackground })

        val line = buildSong(lyrics, emptyList(), LyricsOptions(), CommentSettings(), Decorations()).lines[0]
        assertEquals(
            listOf(RowKind.Main, RowKind.Background(0), RowKind.Background(1)),
            line.rows.map { it.kind },
        )
        assertEquals(listOf("I want", "(ooh)", "(yeah)"), line.rows.map { it.text })
    }

    @Test
    fun `line synced backgrounds follow the lead in brackets`() {
        val lines = listOf(
            TimedLine(0, 1000, listOf(word("I want you", 0, 1000)), groupId = 1),
            TimedLine(0, 1000, listOf(word("Oh", 0, 1000)), role = LineRole.BACKGROUND, groupId = 1),
        )
        val lyric = toBraccatoLyrics(lines, LyricsType.Line, false, null).single()
        assertEquals("I want you (Oh)", lyric.words)
        assertNull(lyric.parts)
    }

    @Test
    fun `agents sing from the side their number gives`() {
        val agents = listOf("v1", "v2", "v3", "v4", "v1000", "v2000", null)
        val lines = agents.mapIndexed { i, agent ->
            TimedLine(i * 1000L, i * 1000L + 1000, listOf(word("a", i * 1000L, i * 1000L + 1000)), agent = agent, oppositeAligned = true)
        }
        assertEquals(
            listOf("v1", "v2", "v1", "v2", "v1000", "v1000", null),
            toBraccatoLyrics(lines, LyricsType.Syllable, false, null).map { it.agent },
        )
    }

    @Test
    fun `app romanization and translation decorate parsed lines`() {
        val parsed = listOf(
            Lyric(0.0, "夜が (oh)", 1000.0, parts = listOf(
                LyricPart(0.0, "夜", 300.0), LyricPart(300.0, "が", 200.0), LyricPart(500.0, " ", 0.0),
                LyricPart(600.0, "(oh)", 400.0, isBackground = true, backgroundGroup = 0),
            ), agent = "v2"),
            Lyric(1000.0, durationMs = 6000.0, isInstrumental = true),
        )
        val lines = listOf(
            TimedLine(0, 1000, listOf(word("夜", 0, 300, romanized = "yoru"), word("が", 300, 500, attached = true, romanized = "ga")),
                groupId = 1, translation = "the night"),
            TimedLine(600, 1000, listOf(word("oh", 600, 1000, romanized = "oh")), role = LineRole.BACKGROUND, groupId = 1),
        )
        val decorated = withAppDecorations(parsed, lines, LyricsType.Syllable, romanize = true, translationLanguage = "en")
        assertEquals(parsed[0].parts, decorated[0].parts)
        assertEquals("v2", decorated[0].agent)
        assertEquals(listOf("yoru", "ga ", "(oh)"), decorated[0].timedRomanization!!.map { it.words })
        assertEquals(OldTranslation("the night", "en"), decorated[0].translation)
        assertTrue(decorated[1].isInstrumental)
        assertNull(withAppDecorations(parsed, lines, LyricsType.Syllable, false, null)[0].romanization)
    }

    @Test
    fun `romanization follows the words`() {
        val lines = listOf(TimedLine(0, 1000, listOf(
            word("夜", 0, 300, romanized = "yoru"),
            word("が", 300, 500, attached = true, romanized = "ga"),
            word("OK", 500, 1000),
        )))
        val lyric = toBraccatoLyrics(lines, LyricsType.Syllable, true, null).single()
        assertEquals("yoruga OK", lyric.romanization)
        assertEquals(listOf("yoru", "ga ", "OK"), lyric.timedRomanization!!.map { it.words })
        assertEquals(lyric.parts!!.map { it.startTimeMs }, lyric.timedRomanization.map { it.startTimeMs })
        assertNull(toBraccatoLyrics(lines, LyricsType.Syllable, false, null).single().romanization)

        val plain = listOf(TimedLine(0, 1000, listOf(word("OK", 0, 1000))))
        assertNull(toBraccatoLyrics(plain, LyricsType.Syllable, true, null).single().timedRomanization)

        val lineSynced = toBraccatoLyrics(lines, LyricsType.Line, true, null).single()
        assertEquals("yoruga OK", lineSynced.romanization)
        assertNull(lineSynced.timedRomanization)
    }

    @Test
    fun `translations carry the language`() {
        val lines = listOf(
            TimedLine(0, 1000, listOf(word("hola", 0, 1000)), translation = "hello"),
            TimedLine(1000, 2000, listOf(word("adios", 1000, 2000))),
        )
        val lyrics = toBraccatoLyrics(lines, LyricsType.Syllable, false, "en")
        assertEquals(OldTranslation("hello", "en"), lyrics[0].translation)
        assertNull(lyrics[1].translation)
        assertEquals(OldTranslation("hello", ""), toBraccatoLyrics(lines, LyricsType.Syllable, false, null)[0].translation)
    }

    @Test
    fun `options carry the songwriters`() {
        assertEquals(listOf("A", "B"), lyricsOptions(listOf("A", "B")).songwriters)
        assertNull(lyricsOptions(emptyList()).songwriters)
    }
}
