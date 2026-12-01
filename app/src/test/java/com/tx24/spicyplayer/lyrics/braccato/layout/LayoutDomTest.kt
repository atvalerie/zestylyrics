package com.tx24.spicyplayer.lyrics.braccato.layout

import com.tx24.spicyplayer.lyrics.braccato.css.CssEnv
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.css.TextNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutDomTest {
    @Test
    fun `lines nest rows, runs, groups and words`() {
        val m = measureSong(listOf(richLine("Hello ", "wor", "ld")), "/* blyrics-letter-wave = false; */")
        val line = m.dom.lines[0]
        assertEquals("0", line.element.attr("data-line-number"))
        assertEquals("auto", line.element.attr("dir"))
        val run = line.element.querySelector(".blyrics-line-main > .blyrics-bidi-run")
        assertNotNull(run)
        assertEquals(2, line.groups.size)
        assertTrue(line.groups.all { it.parent === run })
        assertEquals(listOf(line.words[1], line.words[2]), line.groups[1].elementChildren)
        assertEquals("Hello wor​ld".replace("​", ""), run!!.textContent())
        assertNull(line.translation)
        assertNull(line.note)
        assertEquals("richsync", m.dom.container.attr("data-sync"))
    }

    @Test
    fun `a long unbroken word gets break opportunities`() {
        val m = measureSong(listOf(richLine("abcdefghijklmnopqrstuvw")), "/* blyrics-letter-wave = false; */")
        val word = m.dom.lines[0].words[0]
        assertEquals(listOf("abcdefghij", "wbr", "klmnopqrst", "wbr", "uvw"), word.children.map {
            when (it) {
                is TextNode -> it.text
                is Element -> it.tag
                else -> "?"
            }
        })
    }

    @Test
    fun `refilling a line keeps its element`() {
        val m = measureSong(listOf(richLine("one"), richLine("two", start = 1000.0)), "/* blyrics-letter-wave = false; */")
        val el = m.dom.lines[0].element
        el.addClass("blyrics-rtl")
        el.setAttr("data-direction", "rtl")
        val again = Layout.fillLine(el, m.song.lines[1], 0, m.theme)
        assertTrue(again.element === el)
        assertNull(el.attr("data-direction"))
        assertEquals("blyrics--line", el.attr("class"))
        assertEquals("two", el.textContent())
    }

    private fun box(width: Float): Pair<Geometry, List<TextNode>> {
        val root = Element("html").child("body").child("div")
        root.setStyle("font-size", "20px")
        root.setStyle("line-height", "30px")
        val p = root.child("div")
        p.appendText("aaaaa")
        p.child("wbr")
        p.appendText("bbbbb")
        val engine = StyleEngine(BuiltInStyles.withTheme(""), CssEnv(width, 800f))
        val (geo, _) = BoxLayout(engine, FakeFonts(), 16f).layout(root, width)
        return geo to p.children.filterIsInstance<TextNode>()
    }

    @Test
    fun `text breaks at a wbr only when it has to`() {
        val (wide, wideText) = box(200f)
        assertEquals(50f, wide.fragments(wideText[1]).single().rect.x)
        val (narrow, narrowText) = box(80f)
        val first = narrow.fragments(narrowText[0]).single().rect
        val second = narrow.fragments(narrowText[1]).single().rect
        assertEquals(0f, second.x)
        assertEquals(30f, second.y - first.y)
    }

    @Test
    fun `slots pack along a shelf on whole device pixels`() {
        val layout = LineLayout()
        val glyph = { r: Rect -> mutableListOf(Glyph(r, null, SweepMap())) }
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(20f, 0.3f, 10f, 10f)
        layout.slots.add(Slot(Ink.Dots, Owner.Note, a, 1f, false, glyph(a)))
        layout.slots.add(Slot(Ink.Dots, Owner.Note, b, 1f, false, glyph(b)))
        val (w, h) = pack(layout, 2f)
        assertEquals(Placement(0f, 0f, -2f, -2f), layout.slots[0].placement)
        assertEquals(Placement(26f, 0f, 38f, -2f), layout.slots[1].placement)
        assertEquals(52f, w)
        assertEquals(25f, h)
    }
}
