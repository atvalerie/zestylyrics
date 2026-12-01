package com.tx24.spicyplayer.lyrics.braccato.css

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectorsTest {
    private fun spec(sel: String): Triple<Int, Int, Int> {
        val s = Selectors.parse(sel)!!.selectors.single().specificity
        return Triple(Specificity.a(s), Specificity.b(s), Specificity.c(s))
    }

    private fun tree(): Element {
        val html = Element("html").setAttr("lang", "en-US")
        val body = html.child("body")
        val list = body.child("ul", "list")
        for (i in 1..5) list.child("li", if (i % 2 == 0) "item even" else "item").setAttr("data-i", "$i")
        body.child("p", "note").setAttr("data-kind", "Warning-High").also { it.appendText("hi") }
        body.child("div", "empty")
        return html
    }

    @Test
    fun specificity() {
        assertEquals(Triple(0, 0, 0), spec("*"))
        assertEquals(Triple(0, 0, 1), spec("li"))
        assertEquals(Triple(0, 1, 1), spec("li.a"))
        assertEquals(Triple(1, 1, 1), spec("#x li.a"))
        assertEquals(Triple(0, 1, 0), spec("[data-x]"))
        assertEquals(Triple(0, 0, 2), spec("p::before"))
        assertEquals(Triple(0, 0, 2), spec("p:after"))
        assertEquals(Triple(0, 0, 0), spec(":where(#a, .b)"))
        assertEquals(Triple(1, 0, 0), spec(":is(#a, .b)"))
        assertEquals(Triple(1, 0, 0), spec(":not(.b, #a)"))
        assertEquals(Triple(0, 0, 1), spec(":has(> li)"))
        assertEquals(Triple(0, 1, 1), spec("li:has(.a)"))
        assertEquals(Triple(0, 2, 0), spec(":nth-child(2n of .a)"))
        assertEquals(Triple(0, 1, 0), spec(":root"))
    }

    @Test
    fun combinators() {
        val html = tree()
        assertEquals(5, html.querySelectorAll("ul > li").size)
        assertEquals(5, html.querySelectorAll("body li").size)
        assertEquals(0, html.querySelectorAll("body > li").size)
        assertEquals(1, html.querySelectorAll("ul + p").size)
        assertEquals(1, html.querySelectorAll("ul ~ div").size)
        assertEquals(4, html.querySelectorAll("li ~ li").size)
        assertEquals("3", html.querySelector("li.even + li")!!.attr("data-i"))
    }

    @Test
    fun attributes() {
        val html = tree()
        assertNotNull(html.querySelector("[data-kind]"))
        assertNotNull(html.querySelector("[data-kind=Warning-High]"))
        assertNull(html.querySelector("[data-kind=warning-high]"))
        assertNotNull(html.querySelector("[data-kind=warning-high i]"))
        assertNotNull(html.querySelector("[data-kind|=Warning]"))
        assertNotNull(html.querySelector("[data-kind^=Warn]"))
        assertNotNull(html.querySelector("[data-kind$=High]"))
        assertNotNull(html.querySelector("[data-kind*=ing-H]"))
        assertNotNull(html.querySelector("[class~=note]"))
        assertNull(html.querySelector("[class~=no]"))
    }

    @Test
    fun structuralPseudoClasses() {
        val html = tree()
        fun ids(sel: String) = html.querySelectorAll(sel).map { it.attr("data-i")!!.toInt() }
        assertEquals(listOf(1), ids("li:first-child"))
        assertEquals(listOf(5), ids("li:last-child"))
        assertEquals(listOf(2, 4), ids("li:nth-child(2n)"))
        assertEquals(listOf(1, 3, 5), ids("li:nth-child(odd)"))
        assertEquals(listOf(4, 5), ids("li:nth-last-child(-n + 2)"))
        assertEquals(listOf(4), ids("li:nth-child(2 of .even)"))
        assertEquals(listOf(2), ids("li:nth-last-child(2 of .even)"))
        assertEquals(listOf(1), ids("li:first-of-type"))
        assertEquals(listOf(3), ids("li:nth-of-type(3)"))
        assertTrue(html.querySelector("p")!!.matches("p:only-of-type"))
        assertTrue(html.querySelector("div")!!.matches(":empty"))
        assertFalse(html.querySelector("p")!!.matches(":empty"))
        assertTrue(html.matches(":root"))
        assertFalse(html.querySelector("body")!!.matches(":root"))
    }

    @Test
    fun logicalPseudoClasses() {
        val html = tree()
        assertEquals(3, html.querySelectorAll("li:not(.even)").size)
        assertEquals(2, html.querySelectorAll("li:is(.even, .nope)").size)
        assertEquals(2, html.querySelectorAll("li:where(.even)").size)
        assertEquals(1, html.querySelectorAll("ul:has(> li.even)").size)
        assertEquals(1, html.querySelectorAll("body:has(.note)").size)
        assertEquals(1, html.querySelectorAll("ul:has(+ p)").size)
        assertEquals(0, html.querySelectorAll("ul:has(+ div)").size)
        assertEquals(3, html.querySelectorAll("li:not(.list .even)").size)
        assertEquals(5, html.querySelectorAll(":is(ul, ol) > li").size)
        assertEquals(5, html.querySelectorAll("li:is(:unknown-forgiving, .item)").size)
    }

    @Test
    fun langAndDir() {
        val html = tree()
        assertTrue(html.querySelector("li")!!.matches(":lang(en)"))
        assertFalse(html.querySelector("li")!!.matches(":lang(fr)"))
        val p = html.querySelector("p")!!
        p.setAttr("dir", "rtl")
        assertTrue(p.matches(":dir(rtl)"))
        assertTrue(html.querySelector("li")!!.matches(":dir(ltr)"))
        val auto = html.querySelector("body")!!.child("span").setAttr("dir", "auto")
        auto.appendText("שלום")
        assertTrue(auto.matches(":dir(rtl)"))
    }

    @Test
    fun dynamicStatesNeverMatch() {
        val html = tree()
        assertNull(html.querySelector("li:hover"))
        assertNull(html.querySelector("li:focus-within"))
        assertNull(html.querySelector("li:-webkit-any-link"))
        assertEquals(5, html.querySelectorAll("li:not(:hover)").size)
    }

    @Test
    fun pseudoElementsOnlyMatchWhenAsked() {
        val html = tree()
        val p = html.querySelector("p")!!
        val sel = Selectors.parse("p::after, p:before")!!
        assertFalse(sel.matches(p))
        assertTrue(sel.matches(p, "after"))
        assertTrue(sel.matches(p, "::before"))
        assertNull(Selectors.parse("p::after.x"))
    }
}
