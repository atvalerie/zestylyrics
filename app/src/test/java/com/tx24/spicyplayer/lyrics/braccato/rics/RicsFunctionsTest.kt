package com.tx24.spicyplayer.lyrics.braccato.rics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RicsFunctionsTest {
    private fun compile(input: String) = Rics.compile(input).css

    private fun assertContains(haystack: String, needle: String) =
        assertTrue("expected to find <$needle> in:\n$haystack", needle in haystack)

    private fun assertLacks(haystack: String, needle: String) =
        assertFalse("expected no <$needle> in:\n$haystack", needle in haystack)

    // -- Colours --------------------------------------------

    @Test
    fun `lighten and darken change lightness`() {
        val light = compile(".box { color: #{lighten(#000000, 50%)}; }")
        assertContains(light, "color: #808080")
        val dark = compile(".box { color: #{darken(#ffffff, 50%)}; }")
        assertContains(dark, "color: #808080")
        assertLacks(dark, "#ffffff")
    }

    @Test
    fun `rgba sets alpha`() {
        assertContains(compile(".box { color: #{rgba(#ff0000, 0.5)}; }"), "color: rgba(255, 0, 0, 0.5)")
    }

    @Test
    fun `mix blends colours`() {
        assertContains(compile(".box { color: #{mix(#ff0000, #0000ff, 50%)}; }"), "color: #800080")
    }

    @Test
    fun `complement and invert`() {
        assertContains(compile(".box { color: #{complement(#ff0000)}; }"), "color: #00ffff")
        assertContains(compile(".box { color: #{invert(#ff0000)}; }"), "#00ffff")
    }

    @Test
    fun `channel functions`() {
        assertContains(compile(".box { --r: #{red(#ff8040)}; }"), "--r: 255")
        assertContains(compile(".box { --g: #{green(#ff8040)}; }"), "--g: 128")
        assertContains(compile(".box { --b: #{blue(#ff8040)}; }"), "--b: 64")
    }

    @Test
    fun `colour formats print as written`() {
        assertContains(compile("${'$'}c: rgb(10, 20, 30);\n.a { color: ${'$'}c; }"), "color: rgb(10, 20, 30)")
        assertContains(compile(".a { color: #{hsl(120, 100%, 50%)}; }"), "color: hsl(120, 100%, 50%)")
        assertContains(compile(".a { color: #{hsla(120, 100%, 50%, 0.5)}; }"), "color: hsla(120, 100%, 50%, 0.5)")
        assertContains(compile("${'$'}c: #FFF;\n.a { color: ${'$'}c; }"), "color: #ffffff")
        assertContains(compile("${'$'}c: red;\n.a { color: ${'$'}c; }"), "color: red")
        assertContains(compile(".a { color: #{darken(oklch(70% 0.1 200), 10%)}; }"), "color: oklch(")
    }

    // -- Maths --------------------------------------------

    @Test
    fun `rounding functions keep the unit`() {
        assertContains(compile(".box { width: #{round(10.6px)}; }"), "width: 11px")
        assertContains(compile(".box { width: #{ceil(10.1px)}; }"), "width: 11px")
        assertContains(compile(".box { width: #{floor(10.9px)}; }"), "width: 10px")
        assertContains(compile(".box { margin: #{abs(-10px)}; }"), "margin: 10px")
    }

    @Test
    fun `min and max`() {
        assertContains(compile(".box { width: #{min(100px, 50px, 75px)}; }"), "width: 50px")
        assertContains(compile(".box { width: #{max(100px, 50px, 75px)}; }"), "width: 100px")
    }

    @Test
    fun `percentage converts to percent`() {
        assertContains(compile(".box { width: #{percentage(0.5)}; }"), "width: 50%")
    }

    // -- Strings --------------------------------------------

    @Test
    fun `string functions`() {
        assertContains(compile(".box { --len: #{str-length(\"hello\")}; }"), "--len: 5")
        assertContains(compile(".box { --sub: #{str-slice(\"hello\", 1, 3)}; }"), "--sub: hel")
        assertContains(compile(".box { --idx: #{str-index(\"hello\", \"l\")}; }"), "--idx: 3")
        assertContains(compile(".box { --ins: #{str-insert(\"hllo\", \"e\", 2)}; }"), "--ins: hello")
        assertContains(compile(".box { --upper: #{to-upper-case(\"hello\")}; }"), "--upper: HELLO")
        assertContains(compile(".box { --lower: #{to-lower-case(\"HELLO\")}; }"), "--lower: hello")
    }

    @Test
    fun `quote and unquote`() {
        assertContains(compile(".box { content: \"#{quote(hello)}\"; }"), "content: \"hello\"")
        assertContains(compile(".#{unquote(\"button\")} { color: red; }"), ".button")
    }

    // -- Lists --------------------------------------------

    @Test
    fun `length, nth and index`() {
        assertContains(compile("${'$'}list: (a, b, c);\n.box { --len: #{length(${'$'}list)}; }"), "--len: 3")
        assertContains(compile("${'$'}list: (10px, 20px, 30px);\n.box { width: #{nth(${'$'}list, 2)}; }"), "width: 20px")
        assertContains(compile("${'$'}list: (a, b, c);\n.box { --idx: #{index(${'$'}list, b)}; }"), "--idx: 2")
    }

    @Test
    fun `nth without interpolation`() {
        assertContains(compile("${'$'}blur-values: (2px, 3.5px, 5px);\n.box { width: nth(${'$'}blur-values, 2); }"), "width: 3.5px")
    }

    @Test
    fun `nth inside a for loop`() {
        val result = compile(
            "${'$'}values: (10px, 20px, 30px);\n@for ${'$'}i from 1 through 3 { .item-#{${'$'}i} { width: nth(${'$'}values, ${'$'}i); } }",
        )
        assertContains(result, "width: 10px")
        assertContains(result, "width: 20px")
        assertContains(result, "width: 30px")
    }

    @Test
    fun `nth inside a CSS function`() {
        assertContains(compile("${'$'}blur-values: (2px, 4px, 6px);\n.box { filter: blur(nth(${'$'}blur-values, 2)); }"), "filter: blur(4px)")
    }

    @Test
    fun `nth with negative indices`() {
        assertContains(compile("${'$'}list: (10px, 20px, 30px);\n.box { width: nth(${'$'}list, -1); }"), "width: 30px")
        assertContains(compile("${'$'}list: (a, b, c, d);\n.box { content: nth(${'$'}list, -2); }"), "content: c")
    }

    @Test
    fun `lists with colons in quoted strings`() {
        val result = compile(
            """
            ${'$'}selectors: ("#button:hover", "#link:active");
            @each ${'$'}sel in ${'$'}selectors {
              #{unquote(${'$'}sel)} {
                color: red;
              }
            }
            """,
        )
        assertContains(result, "#button:hover")
        assertContains(result, "#link:active")
        assertContains(result, "color: red")
    }

    @Test
    fun `join and append`() {
        assertContains(compile("${'$'}l: join((a, b), (c, d));\n.box { x: ${'$'}l; }"), "x: a, b, c, d")
        assertContains(compile("${'$'}l: append((a b), c, \" \");\n.box { x: ${'$'}l; }"), "x: a b c")
    }

    // -- Maps --------------------------------------------

    @Test
    fun `map-get and map-has-key`() {
        assertContains(compile("${'$'}map: (width: 100px, height: 200px);\n.box { width: #{map-get(${'$'}map, width)}; }"), "width: 100px")
        val result = compile("${'$'}map: (width: 100px);\n.box { @if map-has-key(${'$'}map, width) { width: map-get(${'$'}map, width); } }")
        assertContains(result, "width: 100px")
    }

    @Test
    fun `map-keys and map-values`() {
        val result = compile("${'$'}m: (a: 1, b: 2);\n.box { k: #{map-keys(${'$'}m)}; v: #{map-values(${'$'}m)}; }")
        assertContains(result, "k: a, b")
        assertContains(result, "v: 1, 2")
    }

    @Test
    fun `quoted keys with colons`() {
        val result = compile(
            """
            ${'$'}selectors: (
              "#button": "background",
              "#slider:not([disabled])": "left"
            );
            @each ${'$'}sel, ${'$'}prop in ${'$'}selectors {
              #{unquote(${'$'}sel)} {
                transition: #{unquote(${'$'}prop)} 1s;
              }
            }
            """,
        )
        assertContains(result, "#button")
        assertContains(result, "transition: background 1s")
        assertContains(result, "#slider:not([disabled])")
        assertContains(result, "transition: left 1s")
    }

    // -- Types --------------------------------------------

    @Test
    fun `type functions`() {
        assertContains(compile(".box { --type: #{type-of(100px)}; }"), "--type: number")
        assertContains(compile(".box { --unit: #{unit(100px)}; }"), "--unit: px")
        assertContains(compile("${'$'}n: 100;\n.box { @if unitless(${'$'}n) { width: #{${'$'}n}px; } }"), "width: 100px")
    }

    // -- Conditionals --------------------------------------------

    @Test
    fun `if picks a branch`() {
        assertContains(compile(".box { color: #{if(true, red, blue)}; }"), "color: red")
        assertContains(compile(".box { color: #{if(false, red, blue)}; }"), "color: blue")
    }
}
