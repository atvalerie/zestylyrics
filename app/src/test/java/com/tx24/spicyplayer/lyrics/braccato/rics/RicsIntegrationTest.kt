package com.tx24.spicyplayer.lyrics.braccato.rics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RicsIntegrationTest {
    private fun compile(input: String) = Rics.compile(input).css

    private fun assertContains(haystack: String, needle: String) =
        assertTrue("expected to find <$needle> in:\n$haystack", needle in haystack)

    private val durationHack = """
        @function duration-exclusions(${'$'}max) {
          ${'$'}result: "";
          @for ${'$'}i from 0 through (${'$'}max * 1000) {
            ${'$'}val: ${'$'}i / 1000;
            @if ${'$'}result != "" {
              ${'$'}result: ${'$'}result + ", ";
            }
            ${'$'}result: ${'$'}result + '[data-duration="#{${'$'}val}"]';
          }
          @return ${'$'}result;
        }

        .blyrics--word[data-duration]:not(#{duration-exclusions(1.5)})::after {
          --blyrics-glow-color: color(display-p3 1 1 1 / 1);
        }
    """.trimIndent()

    private val siblingBlur = """
        @for ${'$'}i from 1 through 6 {
          ${'$'}selector: ".blyrics--active";
          @for ${'$'}j from 1 through ${'$'}i {
            ${'$'}selector: ${'$'}selector + "+.blyrics--line";
          }

          .blyrics-container:not(.blyrics-user-scrolling) > #{${'$'}selector} {
            filter: blur(#{${'$'}i * 1.5}px) !important;
          }
        }
    """.trimIndent()

    private val breakpoints = """
        ${'$'}sizes: (
          1024: 200px,
          1170: 250px,
          1279: 300px
        );

        @each ${'$'}breakpoint, ${'$'}size in ${'$'}sizes {
          @media (max-width: #{${'$'}breakpoint}px) {
            #player {
              max-width: ${'$'}size;
              max-height: ${'$'}size;
              width: ${'$'}size;
              height: ${'$'}size;
            }
          }
        }
    """.trimIndent()

    @Test
    fun `duration hack generates many selectors`() {
        val result = Rics.compile(durationHack, RicsConfig(maxIterations = 100000, timeoutMs = 30000))
        assertEquals(emptyList<RicsMessage>(), result.errors)
        assertContains(result.css, ":not(")
        assertContains(result.css, "[data-duration=\"0\"]")
        assertContains(result.css, "[data-duration=\"1.5\"]")
        assertTrue(Regex("\\[data-duration=").findAll(result.css).count() >= 1500)
    }

    @Test
    fun `sibling blur generates cascading rules`() {
        val result = compile(siblingBlur)
        assertContains(result, "+.blyrics--line")
        assertContains(result, "blur(1.5px)")
        assertContains(result, "blur(9px)")
        assertEquals(6, Regex("blur\\([\\d.]+px\\)").findAll(result).count())
    }

    @Test
    fun `breakpoints generate media queries from a map`() {
        val result = compile(breakpoints)
        assertContains(result, "@media (max-width: 1024px)")
        assertContains(result, "@media (max-width: 1170px)")
        assertContains(result, "@media (max-width: 1279px)")
        assertContains(result, "max-width: 200px")
        assertContains(result, "max-width: 250px")
        assertContains(result, "max-width: 300px")
    }

    @Test
    fun `glass panel mixin with conditionals`() {
        val result = compile(
            """
            @mixin glass-panel(${'$'}blur: 10px, ${'$'}bg: rgba(0, 0, 0, 0.5)) {
              background: ${'$'}bg;
              backdrop-filter: blur(${'$'}blur);
              border: 1px solid rgba(255, 255, 255, 0.1);
              border-radius: 12px;

              @if ${'$'}blur > 5px {
                box-shadow: 0 8px 32px rgba(0, 0, 0, 0.3);
              }
            }

            .sidebar { @include glass-panel(15px); }
            .modal { @include glass-panel(20px, rgba(20, 20, 20, 0.8)); }
            """,
        )
        assertContains(result, ".sidebar")
        assertContains(result, ".modal")
        assertContains(result, "backdrop-filter: blur(15px)")
        assertContains(result, "backdrop-filter: blur(20px)")
        assertContains(result, "box-shadow")
    }

    @Test
    fun `deeply nested selectors`() {
        val result = compile(
            """
            .app {
              .header {
                .nav {
                  .item {
                    color: blue;
                    &:hover { color: red; }
                    &.active { font-weight: bold; }
                  }
                }
              }
            }
            """,
        )
        assertContains(result, ".app .header .nav .item")
        assertContains(result, ".app .header .nav .item:hover")
        assertContains(result, ".app .header .nav .item.active")
    }

    @Test
    fun `custom properties, calc and clamp pass through`() {
        val result = compile(
            """
            :root {
              --primary: #007bff;
            }
            .button {
              color: var(--primary);
              background: var(--bg, white);
            }
            """,
        )
        assertContains(result, "--primary: #007bff")
        assertContains(result, "var(--primary)")
        assertContains(result, "var(--bg, white)")
        assertContains(compile(".box { width: calc(100% - 20px); }"), "calc(100% - 20px)")
        assertContains(compile(".text { font-size: clamp(1rem, 2vw, 2rem); }"), "clamp(1rem, 2vw, 2rem)")
    }

    @Test
    fun `stops at the iteration limit`() {
        val result = Rics.compile("@for ${'$'}i from 1 through 1000000 { .item-#{${'$'}i} { order: ${'$'}i; } }", RicsConfig(maxIterations = 100))
        assertTrue(result.errors.any { it.code == RicsErrorCode.MAX_ITERATIONS })
        assertEquals(false, result.timedOut)
    }

    @Test
    fun `stops at the time limit`() {
        val input = """
            @function slow(${'$'}n) {
              ${'$'}result: "";
              @for ${'$'}i from 1 through ${'$'}n {
                ${'$'}result: ${'$'}result + "x";
              }
              @return ${'$'}result;
            }
            .box { content: "#{slow(100000)}"; }
        """.trimIndent()
        val result = Rics.compile(input, RicsConfig(timeoutMs = 100, maxIterations = 1000000))
        assertTrue(result.errors.isNotEmpty())
        assertTrue(result.timedOut)
        assertEquals(input, compileTheme(input))
    }

    @Test
    fun `empty and blank input`() {
        assertEquals("", compile(""))
        assertEquals("", compile("   \n\t  ").trim())
    }

    @Test
    fun `nested at-rules`() {
        val result = compile("@supports (display: grid) {\n  @media (min-width: 768px) {\n    .container { display: grid; }\n  }\n}")
        assertContains(result, "@supports (display: grid)")
        assertContains(result, "@media (min-width: 768px)")
    }

    @Test
    fun `multiple selectors with a parent reference`() {
        val result = compile("h1, h2, h3 {\n  margin: 0;\n  &:first-child { margin-top: 20px; }\n}")
        assertContains(result, "h1, h2, h3")
        assertContains(result, "h1:first-child")
        assertContains(result, "h2:first-child")
        assertContains(result, "h3:first-child")
    }

    @Test
    fun `attribute selectors`() {
        assertContains(compile("[data-theme=\"dark\"] {\n  .button { background: #333; }\n}"), "[data-theme=\"dark\"] .button")
    }

    @Test
    fun `oversized input is refused`() {
        val result = Rics.compile("a{}".repeat(10), RicsConfig(maxInputSize = 8))
        assertEquals(RicsErrorCode.MAX_INPUT_SIZE, result.errors.single().code)
        assertEquals("", result.css)
    }
}
