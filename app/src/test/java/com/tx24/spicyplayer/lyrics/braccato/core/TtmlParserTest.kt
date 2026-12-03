package com.tx24.spicyplayer.lyrics.braccato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlParserTest {
    private val apple = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xml:lang="ja">
          <head><metadata>
            <ttm:agent type="person" xml:id="v1"/>
            <ttm:agent type="person" xml:id="v2"/>
            <ttm:agent type="character" xml:id="v3"/>
            <ttm:agent type="group" xml:id="v4"/>
            <ttm:agent type="person" xml:id="v1000"/>
            <ttm:agent type="other" xml:id="v2000"/>
            <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
              <translations><translation type="replacement" xml:lang="en">
                <text for="L1">The night</text>
              </translation></translations>
              <transliterations><transliteration xml:lang="ja-Latn">
                <text for="L1"><span begin="1.0" end="1.5">yoru</span><span begin="1.5" end="2.0">ga</span></text>
              </transliteration></transliterations>
            </iTunesMetadata>
          </metadata></head>
          <body dur="20.0"><div>
            <p begin="1.0" end="2.0" itunes:key="L1" ttm:agent="v1"><span begin="1.0" end="1.5">夜</span><span begin="1.5" end="2.0">が</span></p>
            <p begin="2.0" end="4.0" itunes:key="L2" ttm:agent="v2"><span begin="2.0" end="2.5">Hold</span> <span begin="2.5" end="3.0">on</span><span ttm:role="x-bg"><span begin="3.0" end="3.5">(oh</span> <span begin="3.5" end="4.0">yeah)</span></span></p>
            <p begin="4.0" end="5.0" ttm:agent="v3"><span begin="4.0" end="5.0">three</span></p>
            <p begin="5.0" end="6.0" ttm:agent="v4"><span begin="5.0" end="6.0">group</span></p>
            <p begin="6.0" end="7.0" ttm:agent="v1000"><span begin="6.0" end="7.0">all</span></p>
            <p begin="7.0" end="8.0" ttm:agent="v2000"><span begin="7.0" end="8.0">others</span></p>
          </div></body>
        </tt>
    """.trimIndent()

    @Test
    fun `agents take their side from type and number`() {
        val sung = TtmlParser.parse(apple).lyrics.filter { !it.isInstrumental }
        assertEquals(listOf("v1", "v2", "v1", "v1000", "v1000", "v1000"), sung.map { it.agent })
    }

    @Test
    fun `backgrounds keep their brackets and spacing`() {
        val line = TtmlParser.parse(apple).lyrics[1]
        assertEquals("Hold on(oh yeah)", line.words)
        val parts = line.parts!!
        assertEquals(listOf("Hold", " ", "on", "(oh", " ", "yeah)"), parts.map { it.words })
        assertEquals(listOf(false, false, false, true, true, true), parts.map { it.isBackground })
        assertEquals(listOf(null, null, null, 0, 0, 0), parts.map { it.backgroundGroup })
        assertEquals(2500.0, parts[1].startTimeMs, 0.0)
        assertEquals(0.0, parts[1].durationMs, 0.0)
    }

    @Test
    fun `translations and transliterations match by key`() {
        val parsed = TtmlParser.parse(apple)
        val first = parsed.lyrics[0]
        assertEquals(OldTranslation("The night", "en"), first.translation)
        assertEquals("yoruga", first.romanization)
        assertEquals(listOf(1000.0, 1500.0), first.timedRomanization!!.map { it.startTimeMs })
        assertEquals("ja", parsed.language)
        assertTrue(parsed.isWordSynced)
    }

    @Test
    fun `long silences become instrumentals`() {
        val lyrics = TtmlParser.parse(apple).lyrics
        val outro = lyrics.last()
        assertTrue(outro.isInstrumental)
        assertEquals(8000.0, outro.startTimeMs, 0.0)
        assertEquals(12000.0, outro.durationMs, 0.0)
        assertFalse(lyrics.first().isInstrumental)

        val late = TtmlParser.insertInstrumentalBreaks(listOf(Lyric(9000.0, "a", 1000.0)), 0.0)
        assertTrue(late[0].isInstrumental)
        assertEquals(9000.0, late[0].durationMs, 0.0)
    }

    @Test
    fun `line timed documents have no parts`() {
        val ttml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div>
            <p begin="00:01.000" end="00:03.500">Hello world</p>
            <p begin="1:00:03.5" end="3725s">Later</p>
        </div></body></tt>"""
        val parsed = TtmlParser.parse(ttml)
        assertFalse(parsed.isWordSynced)
        assertNull(parsed.lyrics[0].parts)
        assertEquals("Hello world", parsed.lyrics[0].words)
        assertEquals(2500.0, parsed.lyrics[0].durationMs, 0.0)
        val later = parsed.lyrics.last()
        assertEquals(3_603_500.0, later.startTimeMs, 0.0)
        assertEquals(121_500.0, later.durationMs, 0.0)
    }

    @Test
    fun `inline translations and romanizations are not sung`() {
        val ttml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
            <p begin="1.0" end="3.0"><span begin="1.0" end="2.0">Hold</span> <span begin="2.0" end="3.0">on</span><span ttm:role="x-translation" xml:lang="zh">坚持</span><span ttm:role="x-bg"><span begin="2.5" end="3.0">(oh)</span><span ttm:role="x-translation">哦</span></span></p>
        </div></body></tt>"""
        val line = TtmlParser.parse(ttml).lyrics.single()
        assertEquals("Hold on(oh)", line.words)
        assertEquals(listOf("Hold", " ", "on", "(oh)"), line.parts!!.map { it.words })
    }

    @Test
    fun `broken documents read as nothing`() {
        assertTrue(TtmlParser.parse("not xml").lyrics.isEmpty())
        assertTrue(TtmlParser.parse("<tt><body/></tt>").lyrics.isEmpty())
    }

    @Test
    fun `undeclared agents go by their number`() {
        assertEquals("v2", TtmlParser.undeclaredSide("v4"))
        assertEquals("v1000", TtmlParser.undeclaredSide("v2000"))
        assertEquals("singer", TtmlParser.undeclaredSide("singer"))
        assertEquals("v1000", TtmlParser.sideOf("v3", "group"))
    }

    @Test
    fun `background vocals without brackets get them`() {
        val ttml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
            <p begin="1.0" end="4.0"><span begin="1.0" end="2.0">Hold</span><span ttm:role="x-bg"><span begin="2.0" end="3.0"> oh</span><span begin="3.0" end="4.0"> yeah</span></span></p>
            <p begin="4.0" end="5.0">Line<span ttm:role="x-bg"> ooh </span></p>
        </div></body></tt>"""
        val (word, line) = TtmlParser.parse(ttml).lyrics
        assertEquals("Hold (oh yeah)", word.words)
        assertEquals(listOf("Hold", " (oh", " yeah)"), word.parts!!.map { it.words })
        assertEquals("Line (ooh) ", line.words)
    }

    @Test
    fun `lines without an agent take the opposite side when marked`() {
        val ttml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:spicy="https://spicylyrics.org/ns/ttml"><body><div>
            <p begin="1.0" end="2.0" spicy:oppositeAligned="false">one</p>
            <p begin="2.0" end="3.0" spicy:oppositeAligned="true">two</p>
        </div></body></tt>"""
        assertEquals(listOf(null, "v2"), TtmlParser.parse(ttml).lyrics.map { it.agent })
    }
}
