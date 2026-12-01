package com.tx24.spicyplayer.lyrics.braccato.rics

import com.tx24.spicyplayer.lyrics.braccato.theme.CommentSettings
import com.tx24.spicyplayer.lyrics.braccato.theme.LetterWave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Compiling themes the way Better Lyrics applies them. */
class RicsThemeTest {
    private fun assertContains(haystack: String, needle: String) =
        assertTrue("expected to find <$needle> in:\n$haystack", needle in haystack)

    private fun impatient(): String {
        val res = javaClass.getResource("/braccato/impatient.css")
        return res?.readText() ?: File("src/test/resources/braccato/impatient.css").readText()
    }

    // -- The theme compile wrapper --------------------------------------------

    @Test
    fun `plain CSS passes through`() {
        val result = Rics.compile("body { color: red; }")
        assertEquals(emptyList<RicsMessage>(), result.errors)
        assertFalse(result.timedOut)
        assertEquals("body {\n  color: red;\n}", result.css)
    }

    @Test
    fun `nesting compiles`() {
        val result = Rics.compile(".parent {\n  color: blue;\n  .child {\n    color: green;\n  }\n}")
        assertEquals(emptyList<RicsMessage>(), result.errors)
        assertEquals(".parent {\n  color: blue;\n}\n\n.parent .child {\n  color: green;\n}", result.css)
    }

    @Test
    fun `variables compile`() {
        val result = Rics.compile("${'$'}primary: #ff0000;\n.test {\n  color: ${'$'}primary;\n}")
        assertEquals(emptyList<RicsMessage>(), result.errors)
        assertContains(result.css, "#ff0000")
    }

    @Test
    fun `invalid source still gives CSS`() {
        val input = "this is {{ not valid css at all %%"
        assertTrue(compileTheme(input).isNotEmpty())
    }

    @Test
    fun `respects the limits it is given`() {
        val result = Rics.compile("body { color: red; }", timeoutMs = 100, maxIterations = 100)
        assertContains(result.css, "color")
    }

    @Test
    fun `compileTheme returns the compiled CSS`() {
        assertEquals("body {\n  color: blue;\n}", compileTheme("body { color: blue; }"))
    }

    @Test
    fun `compileTheme returns the source on errors`() {
        val input = ".a { @include missing; }"
        assertEquals(input, compileTheme(input))
        val unclosed = ".a { color: red;"
        assertEquals(unclosed, compileTheme(unclosed))
    }

    // -- Comments --------------------------------------------

    @Test
    fun `comment settings survive compiling`() {
        val source = """
            /* blyrics-letter-wave = false; blyrics-target-scroll-pos-ratio = 0.42; */
            ${'$'}c: red;
            .a { color: ${'$'}c; /* blyrics-hide-credits = true; */ }
            @media (min-width: 1px) {
              /* blyrics-long-word-max-letters = 8; */
              .b { color: blue; }
            }
        """.trimIndent()
        val css = compileTheme(source)
        assertNotEquals(source, css)
        val settings = CommentSettings.parse(css)
        assertEquals(LetterWave.Off, settings.letterWave)
        assertEquals(0.42f, settings.targetScrollRatio)
        assertEquals(8, settings.longWordMaxLetters)
        assertFalse("comments inside a rule are dropped", settings.hideCredits)
    }

    // -- Plain CSS --------------------------------------------

    @Test
    fun `plain CSS keeps its meaning`() {
        val css = """
            @import url("x.css");
            @font-face { font-family: "X"; src: url(x.woff2) format("woff2"); }
            :root { --a: 1px; --b: calc(var(--a) * 2); }
            .a > .b, .c:not(.d) ~ .e::after { transform: translateY(-50%) scale(1.1); }
            .f { font: 16px/1.5 sans-serif; margin: 0 -1px; transition: opacity 0.3s cubic-bezier(0.2, 0, 0, 1); }
            @keyframes spin { from { transform: rotate(0deg); } 50% { opacity: 0.5; } to { transform: rotate(360deg); } }
            @media (max-width: 600px) { .g { display: none !important; } }
        """.trimIndent()
        val result = Rics.compile(css)
        assertEquals(emptyList<RicsMessage>(), result.errors)
        assertEquals(
            """
            @import url("x.css");

            @font-face  {
              font-family: "X";
              src: url(x.woff2) format("woff2");
            }

            :root {
              --a: 1px;
              --b: calc(var(--a) * 2);
            }

            .a > .b, .c:not(.d) ~ .e::after {
              transform: translateY(-50%) scale(1.1);
            }

            .f {
              font: 16px/1.5 sans-serif;
              margin: 0 -1px;
              transition: opacity 0.3s cubic-bezier(0.2, 0, 0, 1);
            }

            @keyframes spin {
            from {
              transform: rotate(0deg);
            }
            50% {
              opacity: 0.5;
            }
            to {
              transform: rotate(360deg);
            }
            }

            @media (max-width: 600px) {
            .g {
              display: none !important;
            }
            }
            """.trimIndent(),
            result.css,
        )
    }

    @Test
    fun `some plain CSS is rewritten by the language's own functions and maths`() {
        fun css(decl: String) = Rics.compile(".a { $decl }").css
        assertEquals(".a {\n  width: 100%;\n}", css("width: min(100%, 500px);"))
        assertEquals(".a {\n  width: 50vh;\n}", css("width: max(10px, 50vh);"))
        assertEquals(".a {\n  color: rgba(255, 255, 255, 0.1);\n}", css("color: rgba(255,255,255,.1);"))
        assertEquals(".a {\n  grid-area: 0.166667;\n}", css("grid-area: 1 / 2 / 3;"))
        assertEquals(".a {\n  color: red;\n}", css("color: red; @media (min-width: 1px) { color: blue; }"))
    }

    // -- The Impatient theme --------------------------------------------

    @Test
    fun `impatient compiles without errors`() {
        val source = impatient()
        val result = Rics.compile(source)
        assertEquals(emptyList<RicsMessage>(), result.errors)
        assertFalse(result.timedOut)
        assertEquals(result.css, compileTheme(source))

        // `--blyrics-letter-wave = 0;` has no colon, so it is skipped rather than failing the theme.
        assertFalse(result.css.contains("--blyrics-letter-wave"))
        assertFalse(result.css.contains("--blyrics-long-word-threshold"))
        assertContains(result.css, ":root {\n  --blyrics-animate-word-wobble: 1;\n  --blyrics-wobble-duration: 300ms;")
        assertContains(result.css, "--blyrics-lyric-scroll-timing-function: cubic-bezier(0.594, 0.251, 0.23, 1.004);")
        assertContains(result.css, "--blyrics-richsync-timing-offset: 0.150s;")
        assertContains(result.css, "--blyrics-word-wobble-transform-peak: translateY(0.05em) scaleY(1.1) scaleX(0.95);")
        assertContains(result.css, ".blyrics-word-group-long .blyrics--word:not(.blyrics-bidi-sensitive *) {\n  display: inline-block;\n}")

        // The top-level settings comment survives; the comment inside a rule does not.
        assertEquals(CommentSettings.parse(source), CommentSettings.parse(result.css))
        assertEquals(LetterWave.Off, CommentSettings.parse(result.css).letterWave)
        assertContains(result.css, "blyrics-line-scroll-duration = 0.4s;")
        assertFalse(result.css.contains("WebGL syllable wobble"))
    }
}
