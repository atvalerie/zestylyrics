package com.tx24.spicyplayer.lyrics.braccato.rics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RicsCompilerTest {
    private fun compile(input: String, config: RicsConfig = RicsConfig()) = Rics.compile(input, config).css

    private fun details(input: String) = Rics.compile(input, RicsConfig())

    private fun assertContains(haystack: String, needle: String) =
        assertTrue("expected to find <$needle> in:\n$haystack", needle in haystack)

    private fun assertLacks(haystack: String, needle: String) =
        assertFalse("expected no <$needle> in:\n$haystack", needle in haystack)

    // -- Variables --------------------------------------------

    @Test
    fun `substitutes variables`() {
        val result = compile(
            """
            ${'$'}primary: #007bff;
            .button { color: ${'$'}primary; }
            """,
        )
        assertContains(result, "color: #007bff")
    }

    @Test
    fun `handles variable reassignment`() {
        val result = compile(
            """
            ${'$'}color: red;
            .a { color: ${'$'}color; }
            ${'$'}color: blue;
            .b { color: ${'$'}color; }
            """,
        )
        assertContains(result, ".a")
        assertContains(result, "color: red")
        assertContains(result, ".b")
        assertContains(result, "color: blue")
    }

    @Test
    fun `coexists with CSS var()`() {
        assertContains(compile(".button { color: var(--primary); }"), "var(--primary)")
    }

    @Test
    fun `handles vendor prefixes in font-family lists`() {
        val result = compile(
            """
            ${'$'}font-sans: "DM Sans", -apple-system, BlinkMacSystemFont, sans-serif;
            body { font-family: ${'$'}font-sans; }
            """,
        )
        assertContains(result, "font-family: \"DM Sans\", -apple-system, BlinkMacSystemFont, sans-serif")
    }

    // -- Nesting --------------------------------------------

    @Test
    fun `handles basic nesting`() {
        val result = compile(
            """
            .parent {
              color: red;
              .child { color: blue; }
            }
            """,
        )
        assertContains(result, ".parent")
        assertContains(result, ".parent .child")
    }

    @Test
    fun `handles the parent selector`() {
        val result = compile(
            """
            .button {
              color: blue;
              &:hover { color: red; }
              &--large { font-size: 20px; }
            }
            """,
        )
        assertContains(result, ".button:hover")
        assertContains(result, ".button--large")
    }

    @Test
    fun `handles & + & sibling selector`() {
        assertContains(compile(".item { margin: 0; & + & { margin-left: 10px; } }"), ".item + .item")
    }

    @Test
    fun `handles combinators without &`() {
        assertContains(compile(".parent { color: red; + .sibling { color: blue; } }"), ".parent + .sibling")
        assertContains(compile(".parent { ~ .sibling { color: green; } }"), ".parent ~ .sibling")
        assertContains(compile(".parent { > .child { color: yellow; } }"), ".parent > .child")
    }

    // -- Mixins --------------------------------------------

    @Test
    fun `defines and includes mixins`() {
        val result = compile(
            """
            @mixin button(${'$'}bg) {
              background: ${'$'}bg;
              padding: 10px;
            }
            .btn { @include button(blue); }
            """,
        )
        assertContains(result, "background: blue")
        assertContains(result, "padding: 10px")
    }

    @Test
    fun `handles default parameters`() {
        val result = compile(
            """
            @mixin box(${'$'}size: 100px) {
              width: ${'$'}size;
              height: ${'$'}size;
            }
            .small { @include box(); }
            .large { @include box(200px); }
            """,
        )
        assertContains(result, "width: 100px")
        assertContains(result, "width: 200px")
    }

    @Test
    fun `handles nested selectors in mixins`() {
        val result = compile(
            """
            @mixin interactive(${'$'}color) {
              color: ${'$'}color;
              &:hover { color: darken(${'$'}color, 10%); }
            }
            .link { @include interactive(#3498db); }
            """,
        )
        assertContains(result, ".link")
        assertContains(result, ".link:hover")
    }

    @Test
    fun `handles named mixin arguments`() {
        val result = compile(
            """
            @mixin button(${'$'}bg: blue, ${'$'}color: white, ${'$'}radius: 4px) {
              background: ${'$'}bg;
              color: ${'$'}color;
              border-radius: ${'$'}radius;
            }
            .btn-named { @include button(${'$'}color: yellow); }
            .btn-mixed { @include button(red, ${'$'}radius: 8px); }
            """,
        )
        assertContains(result, "background: blue")
        assertContains(result, "color: yellow")
        assertContains(result, "border-radius: 4px")
        assertContains(result, "background: red")
        assertContains(result, "border-radius: 8px")
    }

    // -- Functions --------------------------------------------

    @Test
    fun `defines and calls custom functions`() {
        val fn = "@function double(${'$'}n) { @return ${'$'}n * 2; }\n"
        assertContains(compile(fn + ".box { width: #{double(50px)}; }"), "width: 100px")
        assertContains(compile(fn + ".box { width: double(50px); }"), "width: 100px")
    }

    @Test
    fun `handles string concatenation in functions`() {
        val result = compile(
            """
            @function prefix(${'$'}name) {
              @return "prefix-" + ${'$'}name;
            }
            .#{prefix("button")} { color: red; }
            """,
        )
        assertContains(result, "prefix-button")
    }

    // -- @for --------------------------------------------

    @Test
    fun `handles through loops`() {
        val result = compile(
            """
            @for ${'$'}i from 1 through 3 {
              .mt-#{${'$'}i} { margin-top: #{${'$'}i * 4}px; }
            }
            """,
        )
        for (i in 1..3) assertContains(result, ".mt-$i")
        assertContains(result, "margin-top: 4px")
        assertContains(result, "margin-top: 8px")
        assertContains(result, "margin-top: 12px")
    }

    @Test
    fun `handles to loops`() {
        val result = compile("@for ${'$'}i from 1 to 3 { .item-#{${'$'}i} { order: ${'$'}i; } }")
        assertContains(result, ".item-1")
        assertContains(result, ".item-2")
        assertLacks(result, ".item-3")
    }

    @Test
    fun `handles float step`() {
        val result = compile("@for ${'$'}i from 0 through 1 by 0.5 { .opacity-#{${'$'}i * 100} { opacity: ${'$'}i; } }")
        assertContains(result, "opacity: 0")
        assertContains(result, "opacity: 0.5")
        assertContains(result, "opacity: 1")
    }

    // -- @each --------------------------------------------

    @Test
    fun `iterates over lists`() {
        val result = compile("@each ${'$'}color in (red, green, blue) { .text-#{${'$'}color} { color: ${'$'}color; } }")
        assertContains(result, ".text-red")
        assertContains(result, ".text-green")
        assertContains(result, ".text-blue")
    }

    @Test
    fun `iterates over maps`() {
        val result = compile(
            """
            ${'$'}breakpoints: (sm: 576px, md: 768px);
            @each ${'$'}name, ${'$'}width in ${'$'}breakpoints {
              .container-#{${'$'}name} { max-width: ${'$'}width; }
            }
            """,
        )
        assertContains(result, ".container-sm")
        assertContains(result, "max-width: 576px")
        assertContains(result, ".container-md")
        assertContains(result, "max-width: 768px")
    }

    // -- @if --------------------------------------------

    @Test
    fun `handles simple conditionals`() {
        val result = compile(
            """
            ${'$'}dark: true;
            .theme {
              @if ${'$'}dark {
                background: black;
              } @else {
                background: white;
              }
            }
            """,
        )
        assertContains(result, "background: black")
        assertLacks(result, "background: white")
    }

    @Test
    fun `handles comparison operators`() {
        val result = compile("${'$'}size: 20;\n.box { @if ${'$'}size > 10 { font-size: large; } }")
        assertContains(result, "font-size: large")
    }

    @Test
    fun `handles else if chains`() {
        val input = "${'$'}n: %s;\n.a { @if ${'$'}n == 1 { x: one; } @else if ${'$'}n == 2 { x: two; } @else { x: other; } }"
        assertContains(compile(input.replace("%s", "1")), "x: one")
        assertContains(compile(input.replace("%s", "2")), "x: two")
        assertContains(compile(input.replace("%s", "3")), "x: other")
    }

    // -- Maths --------------------------------------------

    @Test
    fun `handles basic arithmetic`() {
        val result = compile(".box { width: 100px + 50px; height: 200px - 50px; padding: 8px * 2; }")
        assertContains(result, "width: 150px")
        assertContains(result, "height: 150px")
        assertContains(result, "padding: 16px")
    }

    @Test
    fun `handles division in parentheses`() {
        assertContains(compile(".box { margin: (100px / 4); }"), "margin: 25px")
        assertContains(compile(".text { line-height: (24px / 16px); }"), "line-height: 1.5")
    }

    @Test
    fun `converts em and px in mixed unit maths`() {
        val result = compile(".test { a: 16px + 1em; b: 1em + 16px; }")
        assertContains(result, "a: 32px")
        assertContains(result, "b: 2em")
    }

    // -- Interpolation --------------------------------------------

    @Test
    fun `interpolates in selectors, property names and values`() {
        assertContains(compile("${'$'}prefix: \"app\";\n.#{${'$'}prefix}-button { color: red; }"), ".app-button")
        assertContains(compile("${'$'}prop: \"margin\";\n.box { #{${'$'}prop}-top: 10px; }"), "margin-top: 10px")
        assertContains(compile("${'$'}size: 20;\n.box { font-size: #{${'$'}size}px; }"), "font-size: 20px")
    }

    // -- Native at-rules --------------------------------------------

    @Test
    fun `passes through media queries`() {
        val result = compile("@media (min-width: 768px) { .container { width: 750px; } }")
        assertContains(result, "@media (min-width: 768px)")
        assertContains(result, ".container")
    }

    @Test
    fun `resolves variables in media queries`() {
        val result = compile("${'$'}breakpoint: 768px;\n@media (min-width: ${'$'}breakpoint) { .container { max-width: 720px; } }")
        assertContains(result, "@media (min-width: 768px)")
        assertLacks(result, "${'$'}breakpoint")
    }

    @Test
    fun `passes through keyframes`() {
        val result = compile("@keyframes fade { from { opacity: 0; } to { opacity: 1; } }")
        assertContains(result, "@keyframes fade")
        assertContains(result, "from")
        assertContains(result, "to")
    }

    @Test
    fun `passes through imports`() {
        assertEquals("@import url(\"styles.css\");", compile("@import url(\"styles.css\");"))
    }

    // -- Comments --------------------------------------------

    @Test
    fun `strips single-line comments`() {
        assertLacks(compile("// This is a comment\n.box { color: red; }"), "This is a comment")
    }

    @Test
    fun `preserves multi-line comments`() {
        assertContains(compile("/* This is preserved */\n.box { color: red; }"), "/* This is preserved */")
    }

    @Test
    fun `preserves bang comments when minified`() {
        val result = compile("/*! Important comment */\n/* dropped */\n.box { color: red; }", RicsConfig(minify = true))
        assertContains(result, "/*! Important comment */")
        assertLacks(result, "dropped")
    }

    @Test
    fun `strips inline line comments inside map literals`() {
        val result = compile(
            """
            ${'$'}blur-lines: (
              previous: true,           // Blur lines that have passed
              current: true,             // Blur the line currently playing
              upcoming: true             // Blur the lines coming up next
            );
            ${'$'}blur-amount: 6px;
            .a { filter: if(map-get(${'$'}blur-lines, previous), blur(${'$'}blur-amount), none); }
            .b { filter: if(map-get(${'$'}blur-lines, current), blur(${'$'}blur-amount), none); }
            .c { filter: if(map-get(${'$'}blur-lines, upcoming), blur(${'$'}blur-amount), none); }
            """,
        )
        assertContains(result, ".a")
        assertContains(result, ".b")
        assertContains(result, ".c")
        val filters = Regex("filter:\\s*[^;]+;").findAll(result).map { it.value }.toList()
        assertEquals(3, filters.size)
        filters.forEach { assertContains(it, "blur(6px)") }
        assertLacks(result, "Blur lines")
        assertLacks(result, "Blur the line")
        assertLacks(result, "coming up next")
    }

    @Test
    fun `strips inline line comments between list items`() {
        val result = compile("${'$'}colors: red, // primary\n  blue, green;\n.a { color: nth(${'$'}colors, 2); }")
        assertContains(result, "color: blue")
        assertLacks(result, "primary")
    }

    @Test
    fun `strips a trailing line comment before the semicolon`() {
        val variable = compile("${'$'}size: 6px // intensity\n;\n.a { width: ${'$'}size; }")
        assertContains(variable, "width: 6px")
        assertLacks(variable, "intensity")
        val property = compile(".a { width: 6px // hello\n; }")
        assertContains(property, "width: 6px")
        assertLacks(property, "hello")
    }

    @Test
    fun `keeps urls containing double slashes`() {
        assertContains(
            compile("${'$'}bg: url(https://example.com/image.png);\n.a { background-image: ${'$'}bg; }"),
            "url(https://example.com/image.png)",
        )
        assertContains(
            compile("${'$'}bg: url(//cdn.example.com/image.png);\n.a { background-image: ${'$'}bg; }"),
            "url(//cdn.example.com/image.png)",
        )
    }

    @Test
    fun `matches the no-comment output on the lyric blur theme`() {
        val result = compile(
            """
            ${'$'}lyrics-blur-lines: (
              previous: true,           // Blur lines that have passed
              current: true,             // Blur the line currently playing
              upcoming: true             // Blur the lines coming up next
            );
            ${'$'}lyrics-blur-amount: 6px;     // Intensity of the lyric blur

            .blyrics--line {
              filter: if(map-get(${'$'}lyrics-blur-lines, previous), blur(${'$'}lyrics-blur-amount), none);
            }
            .blyrics-container .blyrics--active ~ .blyrics--line {
              filter: if(map-get(${'$'}lyrics-blur-lines, upcoming), blur(${'$'}lyrics-blur-amount), none);
            }
            .blyrics-container .blyrics--line.blyrics--pre-animating {
              filter: if(map-get(${'$'}lyrics-blur-lines, current), blur(${'$'}lyrics-blur-amount), none);
            }
            .blyrics--line.blyrics--active.blyrics--animating {
              filter: if(map-get(${'$'}lyrics-blur-lines, current), blur(${'$'}lyrics-blur-amount), none);
            }
            """,
        )
        val filters = Regex("filter:\\s*[^;]+;").findAll(result).map { it.value }.toList()
        assertEquals(4, filters.size)
        filters.forEach { assertContains(it, "blur(6px)") }
        assertLacks(result, "none")
    }

    // -- Comments at block boundaries --------------------------------------------

    @Test
    fun `an apostrophe in a comment does not break an if block`() {
        val r = details(
            """
            ${'$'}mode: on;
            @if ${'$'}mode == on {
              /* the cat's toy fell */
              .a { color: red; }
              .b { color: blue; }
            }
            """,
        )
        assertEquals(emptyList<RicsMessage>(), r.errors)
        assertContains(r.css, ".a")
        assertContains(r.css, ".b")
        assertContains(r.css, "/* the cat's toy fell */")
    }

    @Test
    fun `an apostrophe in a comment does not break a mixin block`() {
        val r = details("@mixin extras() {\n  /* the cat's toy fell */\n  .a { color: red; }\n  .b { color: blue; }\n}\n@include extras();")
        assertEquals(emptyList<RicsMessage>(), r.errors)
        assertContains(r.css, ".a")
        assertContains(r.css, ".b")
    }

    @Test
    fun `a brace in a comment does not swallow rules`() {
        val r = details("@mixin m() {\n  /* use } carefully */\n  .a { color: red; }\n}\n@include m();")
        assertEquals(emptyList<RicsMessage>(), r.errors)
        assertContains(r.css, ".a")
        assertContains(r.css, "color: red")
        assertContains(r.css, "/* use } carefully */")
    }

    @Test
    fun `an apostrophe and brace in a comment do not break a for block`() {
        val r = details("@for ${'$'}i from 1 through 2 {\n  /* it's item #{${'$'}i} { row } */\n  .col-#{${'$'}i} { width: ${'$'}i; }\n}")
        assertEquals(emptyList<RicsMessage>(), r.errors)
        assertContains(r.css, ".col-1")
        assertContains(r.css, ".col-2")
    }

    @Test
    fun `an apostrophe in a comment does not break an each block`() {
        val r = details("@each ${'$'}c in red, blue {\n  /* author's note */\n  .#{${'$'}c} { color: ${'$'}c; }\n}")
        assertEquals(emptyList<RicsMessage>(), r.errors)
        assertContains(r.css, ".red")
        assertContains(r.css, ".blue")
    }

    @Test
    fun `a line comment with apostrophe and brace does not break a mixin block`() {
        val r = details("@mixin m() {\n  // it's a { comment\n  .a { color: red; }\n}\n@include m();")
        assertEquals(emptyList<RicsMessage>(), r.errors)
        assertContains(r.css, ".a")
        assertContains(r.css, "color: red")
        assertLacks(r.css, "comment")
    }

    @Test
    fun `a block comment in a value does not desync the parser`() {
        val r = details(".a { margin: 1px /* it's } here */ 2px; }\n.b { color: green; }")
        assertEquals(emptyList<RicsMessage>(), r.errors)
        assertContains(r.css, ".b")
        assertContains(r.css, "color: green")
    }

    // -- Errors --------------------------------------------

    @Test
    fun `reports undefined variables as warnings`() {
        val r = details(".box { color: ${'$'}undefined; }")
        assertTrue(r.warnings.isNotEmpty())
        assertEquals("UNDEFINED_VARIABLE", r.warnings[0].code)
        assertEquals(RicsLocation(1, 14, 14), r.warnings[0].start)
    }

    @Test
    fun `reports undefined mixins`() {
        assertTrue(details(".box { @include nonexistent(); }").errors.isNotEmpty())
    }

    @Test
    fun `reports unclosed blocks`() {
        for (input in listOf(".test { color: red;", "@media screen { .test { color: red; }", "@if true { .test { color: red; }")) {
            val r = details(input)
            assertTrue(input, r.errors.isNotEmpty())
            assertEquals(input, RicsErrorCode.UNCLOSED_BLOCK, r.errors[0].code)
        }
    }

    // -- Minification --------------------------------------------

    @Test
    fun `minifies output`() {
        val result = compile(".button {\n  color: red;\n  padding: 10px;\n}", RicsConfig(minify = true))
        assertLacks(result, "\n")
        assertContains(result, ".button{")
    }

    // -- Edge cases --------------------------------------------

    @Test
    fun `each with an interpolated selector inside a mixin`() {
        val result = compile(
            """
            @mixin test(${'$'}map) {
              @each ${'$'}k, ${'$'}v in ${'$'}map {
                #{${'$'}k} { prop: #{${'$'}v}; }
              }
            }
            @include test((a: 1, b: 2));
            """,
        )
        assertContains(result, "a {")
        assertContains(result, "prop: 1")
        assertContains(result, "b {")
        assertContains(result, "prop: 2")
    }

    @Test
    fun `a semicolon after a mixin definition`() {
        val result = compile(
            """
            @mixin test {
              .inside { color: red; }
            };

            @each ${'$'}item in (a, b) {
              @include test;
            }
            """,
        )
        assertContains(result, ".inside")
        assertContains(result, "color: red")
    }

    @Test
    fun `map-get in each calling a mixin`() {
        val result = compile(
            """
            ${'$'}output: (fade, sweep);
            ${'$'}animation-groups: (
              fade: (#button: background, #ui: opacity),
              sweep: (#progressbar: transform, #slider: left)
            );

            @mixin output-animation(${'$'}animation-map) {
              @each ${'$'}sel, ${'$'}prop in ${'$'}animation-map {
                #{${'$'}sel} { transition: #{${'$'}prop} 1s; }
              }
            };

            @each ${'$'}group in ${'$'}output {
              ${'$'}animation-name: map-get(${'$'}animation-groups, ${'$'}group);
              @if ${'$'}animation-name {
                @include output-animation(${'$'}animation-name);
              }
            }
            """,
        )
        assertContains(result, "#button")
        assertContains(result, "transition: background 1s")
        assertContains(result, "#ui")
        assertContains(result, "transition: opacity 1s")
        assertContains(result, "#progressbar")
        assertContains(result, "transition: transform 1s")
        assertContains(result, "#slider")
        assertContains(result, "transition: left 1s")
    }

    @Test
    fun `a missing semicolon before a closing brace`() {
        val r = details(".a{color: white}.b{color:red;}")
        assertContains(r.css, ".a")
        assertContains(r.css, "color: white")
        assertContains(r.css, ".b")
        assertContains(r.css, "color: red")
        assertEquals(0, r.errors.size)
    }

    // -- Lists --------------------------------------------

    @Test
    fun `an empty list`() {
        assertContains(compile("${'$'}list: ();\n.test { content: \"#{length(${'$'}list)}\"; }"), "content: \"0\"")
    }

    @Test
    fun `variadic mixin parameters`() {
        val result = compile("@mixin test(${'$'}items...) { @each ${'$'}item in ${'$'}items { content: ${'$'}item; } }\n.test { @include test(a, b, c); }")
        assertContains(result, "content: a")
        assertContains(result, "content: b")
        assertContains(result, "content: c")
    }

    @Test
    fun `space-separated variable expressions`() {
        val result = compile("${'$'}timing: 0.3s ease;\n${'$'}prop: opacity;\n.test { transition: ${'$'}prop ${'$'}timing; }")
        assertContains(result, "transition: opacity 0.3s ease")
    }

    @Test
    fun `each over a single value`() {
        val result = compile("${'$'}single: test;\n@each ${'$'}item in ${'$'}single { .#{${'$'}item} { color: red; } }")
        assertContains(result, ".test")
        assertContains(result, "color: red")
    }

    @Test
    fun `a mixin appending in a loop`() {
        val result = compile(
            """
            ${'$'}hover-fade-timing: 0.3s ease;

            @mixin hover-fade(${'$'}props...) {
              ${'$'}transition: ();
              @each ${'$'}prop in ${'$'}props {
                ${'$'}transition: append(${'$'}transition, ${'$'}prop ${'$'}hover-fade-timing, comma);
              }
              transition: ${'$'}transition;
            }

            .test {
              @include hover-fade(opacity, background);
            }
            """,
        )
        assertContains(result, "transition: opacity 0.3s ease, background 0.3s ease")
    }

    // -- Output text --------------------------------------------

    @Test
    fun `formats rules and joins them with blank lines`() {
        val result = compile("/* a */\n.x { color: red; .y { top: 0; } }\n@media (max-width: 10px) { .z { left: 1px; } }")
        assertEquals(
            "/* a */\n\n.x {\n  color: red;\n}\n\n.x .y {\n  top: 0;\n}\n\n@media (max-width: 10px) {\n.z {\n  left: 1px;\n}\n}",
            result,
        )
    }
}
