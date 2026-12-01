package com.tx24.spicyplayer.lyrics.braccato.css

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CascadeTest {
    private val env = CssEnv(1000f, 800f)

    private class Doc(val html: Element, val body: Element, val outer: Element, val inner: Element)

    private fun doc(): Doc {
        val html = Element("html")
        val body = html.child("body")
        val outer = body.child("div", "outer")
        val inner = outer.child("span", "inner x")
        inner.id = "target"
        return Doc(html, body, outer, inner)
    }

    private fun engine(vararg css: String) = StyleEngine(css.map { Stylesheet.parse(it) }, env)

    @Test
    fun specificityThenOrder() {
        val d = doc()
        val e = engine("#target { color: red } .inner.x { color: blue } span { color: green }")
        assertEquals("rgb(255, 0, 0)", e.computed(d.inner).get("color"))
        val later = engine(".inner { color: red } .x { color: blue }")
        assertEquals("rgb(0, 0, 255)", later.computed(d.inner).get("color"))
    }

    @Test
    fun whereHasNoSpecificity() {
        val d = doc()
        val e = engine(".x { color: blue } :where(#target) { color: red }")
        assertEquals("rgb(0, 0, 255)", e.computed(d.inner).get("color"))
        val e2 = engine(":is(#target) { color: red } .x { color: blue }")
        assertEquals("rgb(255, 0, 0)", e2.computed(d.inner).get("color"))
    }

    @Test
    fun importantReversesOrder() {
        val d = doc()
        val e = engine("span { color: red !important } #target { color: blue }")
        assertEquals("rgb(255, 0, 0)", e.computed(d.inner).get("color"))
        d.inner.setStyle("color", "green")
        e.invalidate()
        assertEquals("rgb(255, 0, 0)", e.computed(d.inner).get("color"))
        d.inner.setStyle("color", "green !important")
        e.invalidate()
        assertEquals("rgb(0, 128, 0)", e.computed(d.inner).get("color"))
    }

    @Test
    fun inlineBeatsAuthorNormal() {
        val d = doc()
        d.inner.setStyle("opacity", "0.3")
        val e = engine("#target#target { opacity: 0.9 }")
        assertEquals("0.3", e.computed(d.inner).get("opacity"))
    }

    @Test
    fun layersOrderAndImportantReversal() {
        val d = doc()
        val e = engine("@layer base, theme; @layer theme { .x { color: red } } @layer base { #target { color: blue } }")
        assertEquals("rgb(255, 0, 0)", e.computed(d.inner).get("color"))
        val unlayered = engine("@layer theme { #target { color: red } } span { color: blue }")
        assertEquals("rgb(0, 0, 255)", unlayered.computed(d.inner).get("color"))
        val important = engine("@layer a, b; @layer a { span { color: red !important } } @layer b { span { color: blue !important } } span { color: green !important }")
        assertEquals("rgb(255, 0, 0)", important.computed(d.inner).get("color"))
        val nested = engine("@layer a { span { color: red } @layer b { #target { color: blue } } }")
        assertEquals("rgb(255, 0, 0)", nested.computed(d.inner).get("color"))
    }

    @Test
    fun revertAndRevertLayer() {
        val d = doc()
        val e = engine("div { display: inline } .outer { display: revert }")
        assertEquals("block", e.computed(d.outer).get("display"))
        val layered = engine("@layer a, b; @layer a { span { color: red } } @layer b { span { color: revert-layer } }")
        assertEquals("rgb(255, 0, 0)", layered.computed(d.inner).get("color"))
    }

    @Test
    fun wideKeywords() {
        val d = doc()
        val e = engine(
            ".outer { color: red; border-top-color: blue; padding-left: 4px; font-size: 20px }" +
                ".inner { color: initial; border-top-color: inherit; padding-left: inherit; font-size: unset }",
        )
        val s = e.computed(d.inner)
        assertEquals("rgb(0, 0, 0)", s.get("color"))
        assertEquals("rgb(0, 0, 255)", s.get("border-top-color"))
        assertEquals("4px", s.get("padding-left"))
        assertEquals("20px", s.get("font-size"))
        val all = engine(".outer { color: red; opacity: 0.5 } .outer { all: initial }")
        assertEquals("rgb(0, 0, 0)", all.computed(d.outer).get("color"))
        assertEquals("1", all.computed(d.outer).get("opacity"))
        assertEquals("inline", all.computed(d.outer).get("display"))
    }

    @Test
    fun inheritanceFlags() {
        val d = doc()
        val e = engine(".outer { color: red; text-decoration-color: blue; caret-color: lime; opacity: 0.5 } .inner { color: rgb(0 0 255) }")
        val s = e.computed(d.inner)
        assertEquals("rgb(0, 0, 255)", s.get("text-decoration-color"))
        assertEquals("rgb(0, 255, 0)", s.get("caret-color"))
        assertEquals("1", s.get("opacity"))
        val auto = engine(".outer { color: red } .inner { color: blue }")
        assertEquals("rgb(0, 0, 255)", auto.computed(d.inner).get("caret-color"))
        val current = engine(".outer { color: red; caret-color: currentcolor } .inner { color: blue }")
        assertEquals("rgb(0, 0, 255)", current.computed(d.inner).get("caret-color"))
    }

    @Test
    fun customPropertiesInheritAndFallBack() {
        val d = doc()
        val e = engine(
            ":root { --a: 10px; --color: red }" +
                ".outer { --b: calc(var(--a) * 2) }" +
                ".inner { width: var(--b); height: var(--missing, var(--a)); color: var(--nope, var(--color)); --empty:; margin-left: var(--empty) 3px }",
        )
        val s = e.computed(d.inner)
        assertEquals("10px", s.get("--a"))
        assertEquals("calc(10px * 2)", s.get("--b"))
        assertEquals("20px", s.get("width"))
        assertEquals("10px", s.get("height"))
        assertEquals("rgb(255, 0, 0)", s.get("color"))
        assertEquals("", s.get("--empty"))
        assertTrue(s.has("--empty"))
        assertEquals("3px", s.get("margin-left"))
        assertFalse(s.has("--missing"))
    }

    @Test
    fun customPropertyCyclesAreInvalid() {
        val d = doc()
        val e = engine(
            ".inner { --a: var(--b, 1px); --b: var(--a, 2px); --c: var(--a, 3px); --self: var(--self); width: var(--a, 7px); height: var(--c) }",
        )
        val s = e.computed(d.inner)
        assertEquals("", s.get("--a"))
        assertEquals("", s.get("--b"))
        assertEquals("3px", s.get("--c"))
        assertFalse(s.has("--self"))
        assertEquals("7px", s.get("width"))
        assertEquals("3px", s.get("height"))
    }

    @Test
    fun invalidAtComputedValueTimeFallsBackToUnset() {
        val d = doc()
        val e = engine(".outer { color: red; width: 5px } .inner { --x: 12px; color: var(--x); width: var(--x) var(--x); opacity: var(--undefined) }")
        val s = e.computed(d.inner)
        assertEquals("rgb(255, 0, 0)", s.get("color"))
        assertEquals("auto", s.get("width"))
        assertEquals("1", s.get("opacity"))
    }

    @Test
    fun shorthandWithVarExpandsAtComputeTime() {
        val d = doc()
        val e = engine(".inner { --p: 1px 2px; padding: var(--p) 3px; margin: var(--bad) }")
        val s = e.computed(d.inner)
        assertEquals("1px", s.get("padding-top"))
        assertEquals("2px", s.get("padding-right"))
        assertEquals("3px", s.get("padding-bottom"))
        assertEquals("2px", s.get("padding-left"))
        assertEquals("1px 2px 3px", s.get("padding"))
        assertEquals("0px", s.get("margin"))
    }

    @Test
    fun registeredProperties() {
        val d = doc()
        val e = engine(
            "@property --len { syntax: '<length>'; inherits: false; initial-value: 0px }" +
                "@property --col { syntax: '<color>'; inherits: true; initial-value: black }" +
                ".outer { --len: 2em; --col: red; font-size: 10px }" +
                ".inner { --col: 12px }",
        )
        assertEquals("32px", e.computed(d.outer).get("--len"))
        assertEquals("0px", e.computed(d.inner).get("--len"))
        assertEquals("rgb(255, 0, 0)", e.computed(d.inner).get("--col"))
        assertEquals("rgb(0, 0, 0)", e.computed(d.body).get("--col"))
    }

    @Test
    fun fontSizesAndLineHeights() {
        val d = doc()
        val e = engine("html { font-size: 20px } .outer { font-size: 1.5em; line-height: 1.5 } .inner { font-size: 2rem }")
        assertEquals(30f, e.computed(d.outer).fontPx, 0.001f)
        val s = e.computed(d.inner)
        assertEquals(40f, s.fontPx, 0.001f)
        assertEquals(LineHeight.Factor(1.5f), s.lineHeight)
        assertEquals("60px", s.get("line-height"))
        val n = engine("").computed(d.inner)
        assertEquals("normal", n.get("line-height"))
        assertEquals("16px", n.get("font-size"))
        assertEquals("400", n.get("font-weight"))
        val h = Element("html")
        val bold = h.child("body").child("b")
        assertEquals("700", engine("").computed(bold).get("font-weight"))
    }

    @Test
    fun lengthsAndPercentages() {
        val d = doc()
        val e = engine(".inner { padding-left: 10%; padding-right: calc(50% + 2px); width: 50vw; margin-top: 2em; letter-spacing: 0.1em; border-top: 2px solid red }")
        val s = e.computed(d.inner)
        assertEquals("10%", s.get("padding-left"))
        assertEquals(20f, s.length("padding-left", 200f)!!, 0.001f)
        assertEquals(102f, s.length("padding-right", 200f)!!, 0.001f)
        assertEquals("500px", s.get("width"))
        assertEquals(32f, s.px("margin-top"), 0.001f)
        assertEquals("1.6px", s.get("letter-spacing"))
        assertEquals("2px", s.get("border-top-width"))
        assertEquals("0px", s.get("border-left-width"))
        assertEquals("rgb(255, 0, 0)", s.get("border-top-color"))
    }

    @Test
    fun logicalPropertiesFollowDirection() {
        val d = doc()
        val e = engine(".inner { margin-left: 1px; margin-inline-start: 5px; padding-inline: 2px 3px } .outer[dir=rtl] .inner { margin-inline-end: 9px }")
        val s = e.computed(d.inner)
        assertEquals("5px", s.get("margin-left"))
        assertEquals("2px", s.get("padding-left"))
        assertEquals("3px", s.get("padding-right"))
        d.outer.setAttr("dir", "rtl")
        e.invalidate()
        val r = e.computed(d.inner)
        assertEquals("rtl", r.get("direction"))
        assertEquals("5px", r.get("margin-right"))
        assertEquals("9px", r.get("margin-left"))
        assertEquals("3px", r.get("padding-left"))
    }

    @Test
    fun displayIsBlockified() {
        val d = doc()
        val e = engine(".outer { display: flex } .inner { display: inline-block } span.x::before { content: 'a'; position: absolute }")
        assertEquals("block", e.computed(d.inner).get("display"))
        assertEquals("block", e.computed(d.html).get("display"))
        assertEquals("block", e.computed(d.inner, "before").get("display"))
        assertEquals("inline", engine("").computed(d.inner).get("display"))
    }

    @Test
    fun pseudoElementsInherit() {
        val d = doc()
        val e = engine(".inner { color: red; --v: 3 } .inner::after { opacity: 0.5 } .inner:after { font-size: 30px }")
        val after = e.computed(d.inner, "::after")
        assertEquals("rgb(255, 0, 0)", after.get("color"))
        assertEquals("0.5", after.get("opacity"))
        assertEquals("30px", after.get("font-size"))
        assertEquals("3", after.get("--v"))
        assertEquals("1", e.computed(d.inner).get("opacity"))
    }

    @Test
    fun computedSerializations() {
        val d = doc()
        val e = engine(
            ".inner { transition-duration: 750ms, 0.2s; transition-timing-function: step-start; transform: translateY(10px) scale(2);" +
                "translate: 1em 2px; background-color: rgba(255,255,255,.05); border-radius: 4px 4px 4px 4px / 8px;" +
                "white-space: nowrap; overflow: hidden auto; text-decoration: underline red; font-family: 'My Font', serif }",
        )
        val s = e.computed(d.inner)
        assertEquals("0.75s, 0.2s", s.get("transition-duration"))
        assertEquals("steps(1, start)", s.get("transition-timing-function"))
        assertEquals("matrix(2, 0, 0, 2, 0, 10)", s.get("transform"))
        assertEquals("16px 2px", s.get("translate"))
        assertEquals("rgba(255, 255, 255, 0.05)", s.get("background-color"))
        assertEquals("4px / 8px", s.get("border-radius"))
        assertEquals("nowrap", s.get("white-space"))
        assertEquals("collapse", s.get("white-space-collapse"))
        assertEquals("hidden auto", s.get("overflow"))
        assertEquals("auto", s.get("overflow-y"))
        assertEquals("underline", s.get("text-decoration-line"))
        assertEquals("rgb(255, 0, 0)", s.get("text-decoration-color"))
        assertEquals("\"My Font\", serif", s.get("font-family"))
        assertEquals(listOf("My Font", "serif"), s.fontFamilies)
        assertEquals("rgba(0, 0, 0, 0)", engine("").computed(d.inner).get("background-color"))
        assertEquals("none", engine("").computed(d.inner).get("transform"))
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, 0.05f), s.color("background-color"), 0.0001f)
    }

    @Test
    fun rendererProbeTransitionDuration() {
        val d = doc()
        val e = engine(
            ":root { --blyrics-line-scroll-duration: calc(750ms + log(3) * 80ms) }" +
                ".inner { transition-duration: var(--blyrics-line-scroll-below-duration, var(--blyrics-line-scroll-duration, 750ms)) }",
        )
        assertEquals("0.837889s", e.computed(d.inner).get("transition-duration"))
        assertEquals(0.837889f, Values.time(e.computed(d.inner).get("transition-duration"))!!, 1e-5f)
        d.inner.setStyle("--blyrics-line-scroll-below-duration", "200ms")
        e.invalidate()
        assertEquals("0.2s", e.computed(d.inner).get("transition-duration"))
    }

    @Test
    fun userAgentDefaults() {
        val html = Element("html")
        val body = html.child("body")
        val h1 = body.child("h1")
        val hidden = body.child("div").setAttr("hidden", "")
        val e = engine("")
        assertEquals("8px", e.computed(body).get("margin-top"))
        assertEquals("32px", e.computed(h1).get("font-size"))
        assertEquals("700", e.computed(h1).get("font-weight"))
        assertEquals("none", e.computed(hidden).get("display"))
        val bare = StyleEngine(emptyList(), env, userAgentDefaults = false)
        assertEquals("inline", bare.computed(h1).get("display"))
    }
}
