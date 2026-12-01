package com.tx24.spicyplayer.lyrics.braccato.css

import java.util.IdentityHashMap

/**
 * A declaration that applies to an element, with its cascade position packed into [hi]
 * (origin and importance, element-attached, layer, specificity) and [lo] (source order).
 */
internal class CascadeEntry(val decl: Declaration, val hi: Long, val lo: Long) {
    val isUserAgent: Boolean get() = (hi ushr 60).toInt().let { it == 1 || it == 4 }

    /** Origin, importance, attachment and layer: what `revert-layer` rolls back past. */
    val layerGroup: Long get() = hi ushr 32
}

internal val ENTRY_ORDER: Comparator<CascadeEntry> =
    compareByDescending<CascadeEntry> { it.hi }.thenByDescending { it.lo }

/** The CSS-wide keyword a declaration holds, if that is all it holds. */
internal fun keywordOf(d: Declaration): String? {
    if (d.shorthand != null || d.value.length > 12) return null
    return d.value.lowercase().takeIf { it in Declarations.WIDE }
}

/**
 * Cascades [sheets] (after a built-in user-agent sheet unless [userAgentDefaults] is false) onto
 * elements, answering what `getComputedStyle` would. Results are cached per element until
 * [invalidate] is called; call it after changing the DOM, classes, attributes or inline styles.
 */
class StyleEngine(sheets: List<Stylesheet>, val env: CssEnv, userAgentDefaults: Boolean = true) {
    private class Indexed(val rule: StyleRule, val sheet: Int, val origin: Origin, val normalLayer: Int, val importantLayer: Int)
    private class Sel(val rule: Indexed, val sel: ComplexSelector)

    private val byId = HashMap<String, MutableList<Sel>>()
    private val byClass = HashMap<String, MutableList<Sel>>()
    private val byTag = HashMap<String, MutableList<Sel>>()
    private val universal = ArrayList<Sel>()
    private val inlineCache = HashMap<String, List<Declaration>>()
    private val cache = IdentityHashMap<Element, ComputedStyle>()
    private val pseudoCache = IdentityHashMap<Element, HashMap<String, ComputedStyle>>()
    internal val registrations: Map<String, PropertyRegistration>

    init {
        val all = (if (userAgentDefaults) listOf(UA_SHEET) else emptyList()) + sheets
        val ranks = HashMap<Origin, Map<String, Int>>()
        for (origin in Origin.entries) {
            val names = ArrayList<String>()
            for ((i, sheet) in all.withIndex()) {
                if (sheet.origin != origin) continue
                for (n in sheet.layerOrder) layerKey(n, i).let { if (it !in names) names.add(it) }
            }
            ranks[origin] = layerRanks(names)
        }
        val regs = LinkedHashMap<String, PropertyRegistration>()
        for ((i, sheet) in all.withIndex()) {
            for (r in sheet.registrations) regs[r.name] = r
            val rk = ranks.getValue(sheet.origin)
            val n = rk.size
            for (rule in sheet.rules) {
                if (!rule.media.all { it.matches(env) }) continue
                val rank = rule.layer?.let { rk[layerKey(it, i)] } ?: n
                val ix = Indexed(rule, i, sheet.origin, rank, n - rank)
                for (sel in rule.selectors.selectors) bucket(Sel(ix, sel))
            }
        }
        registrations = regs
    }

    /** Anonymous layer names are only unique within their sheet. */
    private fun layerKey(name: String, sheet: Int) =
        if (name.contains('\u0000')) name.replace("\u0000anonymous", "\u0000anonymous${sheet}_") else name

    /** Ranks layers so that sublayers come before their parent's own rules; unlayered ranks highest. */
    private fun layerRanks(names: List<String>): Map<String, Int> {
        val children = LinkedHashMap<String, MutableList<String>>()
        for (n in names) children.getOrPut(n.substringBeforeLast('.', "")) { ArrayList() }.add(n)
        val out = HashMap<String, Int>()
        fun visit(n: String) {
            children[n]?.forEach { visit(it) }
            out[n] = out.size
        }
        children[""]?.forEach { visit(it) }
        return out
    }

    private fun bucket(s: Sel) {
        val c = s.sel.rightmost
        c.simples.firstNotNullOfOrNull { (it as? Simple.Id)?.name }?.let {
            byId.getOrPut(it) { ArrayList() }.add(s)
            return
        }
        c.simples.firstNotNullOfOrNull { (it as? Simple.Cls)?.name }?.let {
            byClass.getOrPut(it) { ArrayList() }.add(s)
            return
        }
        val tag = c.tag?.lowercase()
        if (tag != null && tag != "*") byTag.getOrPut(tag) { ArrayList() }.add(s) else universal.add(s)
    }

    private fun hi(origin: Origin, important: Boolean, attached: Boolean, rule: Indexed?, spec: Int): Long {
        val oi = when {
            !important -> if (origin == Origin.USER_AGENT) 1 else 2
            else -> if (origin == Origin.AUTHOR) 3 else 4
        }
        val layer = rule?.let { if (important) it.importantLayer else it.normalLayer } ?: 0
        return (oi.toLong() shl 60) or ((if (attached) 1L else 0L) shl 59) or (layer.toLong() shl 32) or spec.toLong()
    }

    /** Every declaration that applies to [element] (or its [pseudo] element), by property, winner first. */
    internal fun cascadeFor(element: Element, pseudo: String?): Map<String, List<CascadeEntry>> {
        val matched = IdentityHashMap<Indexed, Int>()
        fun scan(list: List<Sel>?) {
            if (list == null) return
            for (s in list) {
                if (s.sel.pseudoElement != pseudo) continue
                val prev = matched[s.rule]
                if (prev != null && prev >= s.sel.specificity) continue
                if (s.sel.matches(element, pseudo)) matched[s.rule] = s.sel.specificity
            }
        }
        element.id?.let { scan(byId[it]) }
        for (c in element.classes) scan(byClass[c])
        scan(byTag[element.tag])
        scan(universal)
        val out = HashMap<String, MutableList<CascadeEntry>>()
        for ((ix, spec) in matched) {
            for ((k, d) in ix.rule.declarations.withIndex()) {
                val lo = (ix.sheet.toLong() shl 40) or (ix.rule.index.toLong() shl 16) or k.toLong()
                out.getOrPut(d.name) { ArrayList() }.add(CascadeEntry(d, hi(ix.origin, d.important, false, ix, spec), lo))
            }
        }
        if (pseudo == null) {
            for ((k, d) in inline(element).withIndex()) {
                out.getOrPut(d.name) { ArrayList() }.add(CascadeEntry(d, hi(Origin.AUTHOR, d.important, true, null, 0), k.toLong()))
            }
        }
        for (l in out.values) l.sortWith(ENTRY_ORDER)
        return out
    }

    private fun inline(element: Element): List<Declaration> {
        if (element.inlineStyle.isEmpty()) return emptyList()
        val out = ArrayList<Declaration>()
        for ((name, value) in element.inlineStyle) {
            out.addAll(inlineCache.getOrPut("$name\u0000$value") { parseInline(name, value) })
        }
        return out
    }

    private fun parseInline(rawName: String, value: String): List<Declaration> {
        var v = parseComponents(value).trimWs()
        var important = false
        val idx = v.indices.filter { !v[it].isWs }
        if (idx.size >= 2 && v[idx.last()].isIdent("important") && v[idx[idx.size - 2]].isDelim('!')) {
            important = true
            v = v.subList(0, idx[idx.size - 2]).trimWs()
        }
        val name = rawName.trim().let { if (it.startsWith("--")) it else it.lowercase() }
        return Declarations.expand(name, v, important)
    }

    /** The computed style of [element], or of its pseudo-element ("before", "::after", ":after"). */
    fun computed(element: Element, pseudo: String? = null): ComputedStyle {
        val p = normalizePseudo(pseudo)
        if (p == null) {
            cache[element]?.let { return it }
            val parentStyle = element.parent?.let { computed(it) }
            return ComputedStyle(this, element, null, parentStyle, cascadeFor(element, null)).also { cache[element] = it }
        }
        val map = pseudoCache.getOrPut(element) { HashMap() }
        map[p]?.let { return it }
        return ComputedStyle(this, element, p, computed(element), cascadeFor(element, p)).also { map[p] = it }
    }

    /** Drops every cached style. */
    fun invalidate() {
        cache.clear()
        pseudoCache.clear()
    }

    /** Like `window.matchMedia(query).matches`. */
    fun matchMedia(query: String): Boolean = env.matchesMedia(query)

    companion object {
        private val UA_CSS = """
            html, body, address, blockquote, center, dialog, div, figure, figcaption, footer, form, header, hr,
            legend, listing, main, p, plaintext, pre, search, xmp, article, aside, h1, h2, h3, h4, h5, h6, hgroup,
            nav, section, dir, dd, dl, dt, menu, ol, ul, fieldset, details, summary, optgroup { display: block }
            li { display: list-item }
            head, link, meta, script, style, title, template, area, base, basefont, datalist, noscript, param, rp,
            [hidden]:not([hidden="until-found" i]) { display: none }
            table { display: table }
            caption { display: table-caption }
            colgroup { display: table-column-group }
            col { display: table-column }
            thead { display: table-header-group }
            tbody { display: table-row-group }
            tfoot { display: table-footer-group }
            tr { display: table-row }
            td, th { display: table-cell }
            ruby { display: ruby }
            rt { display: ruby-text }
            body { margin: 8px }
            p, blockquote, figure, listing, plaintext, pre, xmp, dl, ol, ul, menu, dir { margin-block: 1em }
            blockquote, figure { margin-inline: 40px }
            dd { margin-inline-start: 40px }
            ol, ul, menu, dir { padding-inline-start: 40px }
            h1 { font-size: 2em; margin-block: 0.67em }
            h2 { font-size: 1.5em; margin-block: 0.83em }
            h3 { font-size: 1.17em; margin-block: 1em }
            h4 { margin-block: 1.33em }
            h5 { font-size: 0.83em; margin-block: 1.67em }
            h6 { font-size: 0.67em; margin-block: 2.33em }
            h1, h2, h3, h4, h5, h6, th { font-weight: bold }
            b, strong { font-weight: bolder }
            i, cite, em, var, dfn, address { font-style: italic }
            pre, xmp, plaintext, listing, code, kbd, samp, tt { font-family: monospace }
            pre, xmp, plaintext, listing { white-space: pre }
            small { font-size: smaller }
            big { font-size: larger }
            sub, sup { font-size: smaller }
            u, ins { text-decoration: underline }
            s, strike, del { text-decoration: line-through }
            a:any-link { color: #0000ee; text-decoration: underline; cursor: pointer }
            center, th { text-align: center }
            hr { color: gray; border-style: inset; border-width: 1px; margin-block: 0.5em; margin-inline: auto; overflow: hidden }
            [dir="ltr" i] { direction: ltr }
            [dir="rtl" i] { direction: rtl }
            [dir="auto" i]:dir(rtl) { direction: rtl }
            bdi, [dir="auto" i], output { unicode-bidi: isolate }
            bdo { unicode-bidi: isolate-override }
            bdo[dir="auto" i] { unicode-bidi: isolate-override }
        """.trimIndent()

        private val UA_SHEET: Stylesheet by lazy { Stylesheet.parse(UA_CSS, Origin.USER_AGENT) }
    }
}

/** Replaces `var()` and `env()` in a value. */
internal object Substitution {
    private val ZERO_PX: List<CV> by lazy { parseComponents("0px") }

    /** [cvs] with every substitution done, or null when one fails with no fallback. */
    fun substitute(cvs: List<CV>, lookup: (String) -> List<CV>?): List<CV>? {
        val out = ArrayList<CV>(cvs.size)
        for (cv in cvs) {
            when (cv) {
                is FnCV -> when {
                    cv.name == "var" || cv.name == "env" -> out.addAll(function(cv, lookup) ?: return null)
                    hasSubstitution(cv.args) -> out.add(FnCV(cv.rawName, substitute(cv.args, lookup) ?: return null))
                    else -> out.add(cv)
                }
                is BlockCV -> {
                    if (hasSubstitution(cv.content)) out.add(BlockCV(cv.open, substitute(cv.content, lookup) ?: return null))
                    else out.add(cv)
                }
                else -> out.add(cv)
            }
        }
        return out
    }

    private fun function(fn: FnCV, lookup: (String) -> List<CV>?): List<CV>? {
        val args = fn.args
        val comma = args.indexOfFirst { it.isType(T.COMMA) }
        val head = (if (comma >= 0) args.subList(0, comma) else args).nonWs()
        val fallback = if (comma >= 0) args.subList(comma + 1, args.size).trimWs() else null
        val name = head.singleOrNull()?.tok?.takeIf { it.type == T.IDENT }?.value ?: return null
        val value = if (fn.name == "var") {
            if (!name.startsWith("--")) return null
            lookup(name)
        } else {
            envValue(name.lowercase())
        }
        if (value != null) return value
        return fallback?.let { substitute(it, lookup) }
    }

    private fun envValue(name: String): List<CV>? =
        if (name.startsWith("safe-area-inset-") || name.startsWith("safe-area-max-inset-") || name.startsWith("keyboard-inset-")) {
            ZERO_PX
        } else null
}
