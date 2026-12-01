package com.tx24.spicyplayer.lyrics.braccato.css

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CssParserTest {
    private fun decls(css: String): List<String> =
        Stylesheet.parse(css).rules.flatMap { r -> r.declarations.map { it.toString() } }

    @Test
    fun commentsAndWhitespaceAreDropped() {
        val sheet = Stylesheet.parse("/* a { color: red } */ .x { /* c */ color : /* d */ red ; }")
        assertEquals(1, sheet.rules.size)
        assertEquals(listOf("color: red"), sheet.rules[0].declarations.map { it.toString() })
    }

    @Test
    fun stringsKeepBracesAndSemicolons() {
        val d = decls(""".x { content: "a;}{b"; color: blue }""")
        assertEquals(listOf("content: \"a;}{b\"", "color: blue"), d)
    }

    @Test
    fun importantIsStripped() {
        val d = Stylesheet.parse(".x { color: red ! important; margin-top: 1px !IMPORTANT }").rules[0].declarations
        assertTrue(d.all { it.important })
        assertEquals("red", d[0].value)
    }

    @Test
    fun invalidDeclarationsDropOnlyThemselves() {
        val d = decls(".x { color: 12px; width = 3px; --a = 1; opacity: 0.5; display: flexy; height: 2px }")
        assertEquals(listOf("opacity: 0.5", "height: 2px"), d)
    }

    @Test
    fun badSelectorDropsWholeRule() {
        val sheet = Stylesheet.parse(".a, .b:unknown-thing { color: red } .c { color: blue }")
        assertEquals(1, sheet.rules.size)
        assertEquals(".c", sheet.rules[0].selectors.toString())
    }

    @Test
    fun customPropertiesKeepRawText() {
        val d = Stylesheet.parse(":root { --a:   translateY( 0.05em )  scaleY(1.1) ; --b:; --C: {x} }").rules[0].declarations
        assertEquals("--a", d[0].name)
        assertEquals("translateY( 0.05em ) scaleY(1.1)", d[0].value)
        assertEquals("", d[1].value)
        assertEquals("--C", d[2].name)
    }

    @Test
    fun unknownAtRulesAreSkipped() {
        val sheet = Stylesheet.parse(
            """
            @charset "utf-8";
            @keyframes k { from { color: red } to { color: blue } }
            @font-face { font-family: x; src: url(a.woff) }
            @page { margin: 1in }
            .x { color: red }
            """.trimIndent(),
        )
        assertEquals(1, sheet.rules.size)
    }

    @Test
    fun mediaRulesCarryConditions() {
        val css = "@media (min-width: 600px) { .x { color: red } } @media (prefers-reduced-motion: reduce) { .y { color: blue } }"
        val el = Element("div").addClass("x", "y")
        val wide = StyleEngine(listOf(Stylesheet.parse(css)), CssEnv(800f, 600f)).computed(el)
        assertEquals("rgb(255, 0, 0)", wide.get("color"))
        val narrow = StyleEngine(listOf(Stylesheet.parse(css)), CssEnv(400f, 600f, reducedMotion = true)).computed(el)
        assertEquals("rgb(0, 0, 255)", narrow.get("color"))
    }

    @Test
    fun mediaQueryRangeSyntax() {
        val env = CssEnv(800f, 600f)
        assertTrue(env.matchesMedia("(400px <= width <= 900px)"))
        assertFalse(env.matchesMedia("(width < 800px)"))
        assertTrue(env.matchesMedia("screen and (orientation: landscape)"))
        assertFalse(env.matchesMedia("print"))
        assertTrue(env.matchesMedia("not print"))
        assertTrue(env.matchesMedia("(prefers-color-scheme: dark)"))
        assertTrue(env.matchesMedia("(max-width: 50em)"))
        assertFalse(env.matchesMedia("(unknown-feature)"))
    }

    @Test
    fun supportsIsEvaluated() {
        val sheet = Stylesheet.parse(
            """
            @supports (display: grid) { .a { color: red } }
            @supports (display: not-a-display) { .b { color: red } }
            @supports not (foo: bar) { .c { color: red } }
            @supports selector(:has(a)) and (--x: y) { .d { color: red } }
            """.trimIndent(),
        )
        assertEquals(listOf(".a", ".c", ".d"), sheet.rules.map { it.selectors.toString() })
    }

    @Test
    fun nestingExpandsSelectors() {
        val sheet = Stylesheet.parse(".a { color: red; .b { color: blue } &:not(.c) > .d { color: green } opacity: 0.5 }")
        val root = Element("div").addClass("a")
        val b = root.child("span", "b")
        val d = root.child("span", "d")
        val engine = StyleEngine(listOf(sheet), CssEnv(800f, 600f))
        assertEquals("rgb(0, 0, 255)", engine.computed(b).get("color"))
        assertEquals("rgb(0, 128, 0)", engine.computed(d).get("color"))
        assertEquals("0.5", engine.computed(root).get("opacity"))
    }

    @Test
    fun layersAreRecorded() {
        val sheet = Stylesheet.parse("@layer a, b; @layer b { .x { color: red } } @layer a.c { .x { color: blue } }")
        assertEquals(listOf("a", "b", "a.c"), sheet.layerOrder)
        assertEquals(listOf("b", "a.c"), sheet.rules.map { it.layer })
    }

    @Test
    fun importGoesThroughResolver() {
        val sheet = Stylesheet.parse("@import url(\"x.css\") layer(base); .y { color: red }", importResolver = { if (it == "x.css") ".z { color: blue }" else null })
        assertEquals(listOf("base", null), sheet.rules.map { it.layer })
    }

    @Test
    fun shorthandsExpandToLonghands() {
        assertEquals(
            listOf("margin-top: 1px", "margin-right: 2px", "margin-bottom: 3px", "margin-left: 2px"),
            decls(".x { margin: 1px 2px 3px }"),
        )
        assertEquals(listOf("white-space-collapse: preserve", "text-wrap-mode: nowrap"), decls(".x { white-space: pre }"))
        assertTrue(decls(".x { margin: 1px 2px 3px 4px 5px }").isEmpty())
    }

    @Test
    fun tokenizerHandlesEscapesAndNumbers() {
        val d = Stylesheet.parse(".\\31 a { width: +.5e1px; --x: 1e3 }").rules
        assertEquals(1, d.size)
        val el = Element("div").addClass("1a")
        val style = StyleEngine(listOf(Stylesheet.parse(".\\31 a { width: +.5e1px }")), CssEnv(800f, 600f)).computed(el)
        assertEquals("5px", style.get("width"))
        assertNull(Selectors.parse("..a"))
    }
}
