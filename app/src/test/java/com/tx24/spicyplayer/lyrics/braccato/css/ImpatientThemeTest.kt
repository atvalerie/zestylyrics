package com.tx24.spicyplayer.lyrics.braccato.css

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class ImpatientThemeTest {
    private fun theme(): String {
        val res = javaClass.classLoader?.getResource("braccato/impatient.css")
        if (res != null) return res.readText()
        return File("src/test/resources/braccato/impatient.css").readText()
    }

    private class Doc(val container: Element, val group: Element, val word: Element)

    private fun doc(sync: String, long: Boolean = false): Doc {
        val html = Element("html")
        val body = html.child("body")
        val container = body.child("div", "blyrics-container").setAttr("data-sync", sync)
        val line = container.child("div", "blyrics--line")
        val main = line.child("div", "blyrics-line-main")
        val group = main.child("span", if (long) "blyrics-word-group blyrics-word-group-long" else "blyrics-word-group")
        val word = group.child("span", "blyrics--word")
        word.appendText("Impatient")
        return Doc(container, group, word)
    }

    private fun engine() = StyleEngine(listOf(Stylesheet.parse(theme())), CssEnv(1080f, 2400f))

    @Test
    fun richsyncWordSeesThemeProperties() {
        val d = doc("richsync")
        val s = engine().computed(d.word)
        assertEquals("300ms", s.get("--blyrics-wobble-duration"))
        assertEquals("0.04", s.get("--blyrics-word-wobble-peak-offset"))
        assertEquals("1", s.get("--blyrics-animate-word-wobble"))
        assertEquals("2.5", s.get("--blyrics-word-wobble-duration-ratio"))
        assertEquals("", s.get("--blyrics-letter-wave"))
        assertFalse(s.has("--blyrics-letter-wave"))
        assertFalse(s.has("--blyrics-long-word-threshold"))
        assertEquals("syllable", s.get("--blyrics-word-wobble-scope"))
        assertEquals("translateY(0.05em) scaleY(1.1) scaleX(0.95)", s.get("--blyrics-word-wobble-transform-peak"))
        assertEquals("cubic-bezier(0.594, 0.251, 0.23, 1.004)", s.get("--blyrics-lyric-scroll-timing-function"))
        assertEquals("0.150s", s.get("--blyrics-richsync-timing-offset"))
        assertEquals(0.15f, Values.time(s.get("--blyrics-richsync-timing-offset"))!!, 1e-6f)
        assertEquals("inline", s.get("display"))
    }

    @Test
    fun syncedContainerDropsScopedProperties() {
        val d = doc("synced")
        val s = engine().computed(d.word)
        assertEquals("300ms", s.get("--blyrics-wobble-duration"))
        assertEquals("1", s.get("--blyrics-animate-word-wobble"))
        assertFalse(s.has("--blyrics-word-wobble-peak-offset"))
        assertFalse(s.has("--blyrics-scroll-timing-offset"))
        assertEquals("", s.get("--blyrics-word-wobble-peak-offset"))
    }

    @Test
    fun longWordGroupMakesWordsInlineBlock() {
        val d = doc("richsync", long = true)
        val e = engine()
        assertEquals("inline-block", e.computed(d.word).get("display"))
        d.container.addClass("blyrics-bidi-sensitive")
        e.invalidate()
        assertEquals("inline", e.computed(d.word).get("display"))
    }
}
