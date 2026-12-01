package com.tx24.spicyplayer.lyrics.braccato.css

/** Selector specificity packed as a*2^20 + b*2^10 + c, each part capped at 1023. */
object Specificity {
    const val A = 1 shl 20
    const val B = 1 shl 10
    const val C = 1

    fun of(a: Int, b: Int, c: Int): Int = (a.coerceAtMost(1023) shl 20) or (b.coerceAtMost(1023) shl 10) or c.coerceAtMost(1023)
    fun a(s: Int) = s ushr 20
    fun b(s: Int) = (s ushr 10) and 1023
    fun c(s: Int) = s and 1023
    fun add(x: Int, y: Int): Int = of(a(x) + a(y), b(x) + b(y), c(x) + c(y))
}

class SelectorList internal constructor(val selectors: List<ComplexSelector>) {
    /** Whether any selector matches [element] (for the pseudo-element [pseudo], e.g. "after"). */
    fun matches(element: Element, pseudo: String? = null): Boolean = selectors.any { it.matches(element, pseudo) }

    /** The highest specificity among the selectors that match, or -1 when none does. */
    fun matchSpecificity(element: Element, pseudo: String? = null): Int {
        var best = -1
        for (s in selectors) if (s.specificity > best && s.matches(element, pseudo)) best = s.specificity
        return best
    }

    internal val maxSpecificity: Int get() = selectors.maxOfOrNull { it.specificity } ?: 0

    override fun toString() = selectors.joinToString(", ")
}

class ComplexSelector internal constructor(
    internal val compounds: List<Compound>,
    internal val combinators: CharArray,
    /** The pseudo-element name without colons ("before", "after"), or null. */
    val pseudoElement: String?,
    val specificity: Int,
    private val source: String,
) {
    fun matches(element: Element, pseudo: String? = null): Boolean {
        if (pseudoElement != normalizePseudo(pseudo)) return false
        return SelectorMatcher.matchFrom(this, compounds.size - 1, element, null)
    }

    internal val rightmost: Compound get() = compounds.last()

    override fun toString() = source
}

internal class Compound(val tag: String?, val simples: List<Simple>)

internal sealed class Simple {
    class Id(val name: String) : Simple()
    class Cls(val name: String) : Simple()
    class Attr(val name: String, val op: Char, val value: String, val ci: Boolean) : Simple()
    class Not(val list: SelectorList) : Simple()
    class Is(val list: SelectorList, val zero: Boolean) : Simple()
    class Has(val list: SelectorList) : Simple()
    class Nth(val a: Int, val b: Int, val of: SelectorList?, val fromEnd: Boolean, val ofType: Boolean) : Simple()
    class Only(val ofType: Boolean) : Simple()
    class Lang(val ranges: List<String>) : Simple()
    class Dir(val rtl: Boolean) : Simple()
    class Nest(val parent: SelectorList?) : Simple()
    object Root : Simple()
    object Empty : Simple()
    object Never : Simple()
    object Always : Simple()
    object Anchor : Simple()
    object Scope : Simple()
    object Link : Simple()
}

internal fun normalizePseudo(pseudo: String?): String? {
    if (pseudo == null) return null
    val p = pseudo.trimStart(':').lowercase()
    return p.ifEmpty { null }
}

object Selectors {
    /** Parses a selector list; null when it is invalid. */
    fun parse(text: String): SelectorList? = SelectorParser(null).parseList(parseComponents(text), forgiving = false)

    /** The direction an element's `dir` attributes give it, as `:dir()` sees it. */
    fun isRtl(element: Element): Boolean = Directionality.isRtl(element)
}

internal object SelectorMatcher {
    fun matchFrom(sel: ComplexSelector, idx: Int, el: Element, anchor: Element?): Boolean {
        if (!matchCompound(sel.compounds[idx], el, anchor)) return false
        if (idx == 0) return true
        return when (sel.combinators[idx - 1]) {
            '>' -> el.parent?.let { matchFrom(sel, idx - 1, it, anchor) } ?: false
            '+' -> el.previousElementSibling?.let { matchFrom(sel, idx - 1, it, anchor) } ?: false
            '~' -> {
                var s = el.previousElementSibling
                while (s != null) {
                    if (matchFrom(sel, idx - 1, s, anchor)) return true
                    s = s.previousElementSibling
                }
                false
            }
            else -> {
                var p = el.parent
                while (p != null) {
                    if (matchFrom(sel, idx - 1, p, anchor)) return true
                    p = p.parent
                }
                false
            }
        }
    }

    private fun matchCompound(c: Compound, el: Element, anchor: Element?): Boolean {
        if (c.tag != null && c.tag != "*" && c.tag != el.tag) return false
        for (s in c.simples) if (!matchSimple(s, el, anchor)) return false
        return true
    }

    private fun matchList(list: SelectorList, el: Element, anchor: Element?): Boolean =
        list.selectors.any { it.pseudoElement == null && matchFrom(it, it.compounds.size - 1, el, anchor) }

    private fun matchSimple(s: Simple, el: Element, anchor: Element?): Boolean = when (s) {
        is Simple.Id -> el.id == s.name
        is Simple.Cls -> s.name in el.classes
        is Simple.Attr -> matchAttr(s, el)
        is Simple.Not -> !matchList(s.list, el, anchor)
        is Simple.Is -> matchList(s.list, el, anchor)
        is Simple.Has -> s.list.selectors.any { matchHas(it, el) }
        is Simple.Nth -> {
            val ofList = s.of
            if (ofList != null && !matchList(ofList, el, anchor)) false
            else {
                val index = el.position(s.fromEnd, s.ofType, ofList?.let { l -> { e: Element -> matchList(l, e, anchor) } })
                nth(s.a, s.b, index)
            }
        }
        is Simple.Only -> el.position(false, s.ofType) == 1 && el.position(true, s.ofType) == 1
        is Simple.Lang -> matchLang(s.ranges, el)
        is Simple.Dir -> Directionality.isRtl(el) == s.rtl
        is Simple.Nest -> s.parent?.let { matchList(it, el, null) } ?: (el.parent == null)
        Simple.Root -> el.parent == null
        Simple.Empty -> el.children.all { it is TextNode && it.text.isEmpty() }
        Simple.Never -> false
        Simple.Always -> true
        Simple.Anchor -> el === anchor
        Simple.Scope -> if (anchor != null) el === anchor else el.parent == null
        Simple.Link -> (el.tag == "a" || el.tag == "area") && el.hasAttr("href")
    }

    fun nth(a: Int, b: Int, index: Int): Boolean {
        if (a == 0) return index == b
        val diff = index - b
        return diff / a >= 0 && diff % a == 0
    }

    private fun matchAttr(s: Simple.Attr, el: Element): Boolean {
        val actual = el.attr(s.name) ?: return false
        if (s.op == 'e') return true
        val v = if (s.ci) s.value.lowercase() else s.value
        val a = if (s.ci) actual.lowercase() else actual
        return when (s.op) {
            '=' -> a == v
            '~' -> v.isNotEmpty() && v.none { it.isWhitespace() } && a.split(' ', '\t', '\n').contains(v)
            '|' -> a == v || a.startsWith("$v-")
            '^' -> v.isNotEmpty() && a.startsWith(v)
            '$' -> v.isNotEmpty() && a.endsWith(v)
            '*' -> v.isNotEmpty() && a.contains(v)
            else -> false
        }
    }

    private fun matchHas(rel: ComplexSelector, el: Element): Boolean {
        val last = rel.compounds.size - 1
        val first = rel.combinators.firstOrNull() ?: ' '
        if (first == ' ' || first == '>') {
            return el.descendants().any { matchFrom(rel, last, it, el) }
        }
        var s = el.nextElementSibling
        while (s != null) {
            if (matchFrom(rel, last, s, el)) return true
            if (s.descendants().any { matchFrom(rel, last, it, el) }) return true
            if (first == '+' && rel.compounds.size == 2) break
            s = s.nextElementSibling
        }
        return false
    }

    private fun matchLang(ranges: List<String>, el: Element): Boolean {
        var e: Element? = el
        var lang: String? = null
        while (e != null) {
            lang = e.attr("xml:lang") ?: e.attr("lang")
            if (lang != null) break
            e = e.parent
        }
        val tag = (lang ?: return false).lowercase()
        return ranges.any { r ->
            val range = r.lowercase()
            when {
                range == "*" -> tag.isNotEmpty()
                range.startsWith("*-") -> tag.contains(range.substring(1))
                range.isEmpty() -> tag.isEmpty()
                else -> tag == range || tag.startsWith("$range-")
            }
        }
    }
}

internal object Directionality {
    fun isRtl(el: Element): Boolean {
        var e: Element? = el
        while (e != null) {
            when (e.attr("dir")?.lowercase()) {
                "rtl" -> return true
                "ltr" -> return false
                "auto" -> return firstStrong(e) == true
            }
            if (e.tag == "bdi" && e.attr("dir") == null) return firstStrong(e) == true
            e = e.parent
        }
        return false
    }

    /** True for a right-to-left first strong character, false for left-to-right, null for none. */
    fun firstStrong(el: Element): Boolean? {
        for (child in el.children) {
            when (child) {
                is TextNode -> textStrong(child.text)?.let { return it }
                is Element -> {
                    if (child.attr("dir") != null || child.tag in SKIPPED) continue
                    firstStrong(child)?.let { return it }
                }
            }
        }
        return null
    }

    fun textStrong(text: String): Boolean? {
        var k = 0
        while (k < text.length) {
            val cp = text.codePointAt(k)
            when (Character.getDirectionality(cp)) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            }
            k += Character.charCount(cp)
        }
        return null
    }

    private val SKIPPED = setOf("script", "style", "textarea", "bdi")
}

internal class SelectorParser(private val nestParent: SelectorList?) {
    private var nestSeen = false

    /**
     * Parses a comma-separated list. A forgiving list drops the selectors it cannot read; otherwise one
     * bad selector makes the whole list invalid. [nested] gives selectors without `&` an implicit
     * leading `&`.
     */
    fun parseList(
        cvs: List<CV>,
        forgiving: Boolean,
        relative: Boolean = false,
        allowPseudoElement: Boolean = true,
        nested: Boolean = false,
    ): SelectorList? {
        val out = ArrayList<ComplexSelector>()
        for (part in cvs.splitTop()) {
            val sel = parseComplex(part.trimWs(), relative, allowPseudoElement, nested)
            if (sel == null) {
                if (!forgiving) return null
            } else out.add(sel)
        }
        if (out.isEmpty() && !forgiving) return null
        return SelectorList(out)
    }

    private fun parseComplex(items: List<CV>, relative: Boolean, allowPe: Boolean, nested: Boolean): ComplexSelector? {
        if (items.isEmpty()) return null
        val before = nestSeen
        nestSeen = false
        val compounds = ArrayList<Compound>()
        val combs = StringBuilder()
        var pseudoElement: String? = null
        val pos = intArrayOf(0)
        val n = items.size
        var leading: Char? = null
        if ((relative || nested) && items[0].isCombinator()) {
            leading = (items[0] as TokCV).t.value[0]
            pos[0] = 1
        }
        while (true) {
            var sawWs = false
            while (pos[0] < n && items[pos[0]].isWs) { pos[0]++; sawWs = true }
            if (pos[0] >= n) break
            if (compounds.isNotEmpty()) {
                var comb: Char? = if (sawWs) ' ' else null
                if (items[pos[0]].isCombinator()) {
                    comb = (items[pos[0]] as TokCV).t.value[0]
                    pos[0]++
                    while (pos[0] < n && items[pos[0]].isWs) pos[0]++
                }
                if (comb == null || pos[0] >= n) return restore(before)
                if (pseudoElement != null) return restore(before)
                combs.append(comb)
            } else if (leading == null && items[pos[0]].isCombinator()) return restore(before)
            val result = parseCompound(items, pos) ?: return restore(before)
            if (result.second != null) {
                if (!allowPe) return restore(before)
                pseudoElement = result.second
            }
            compounds.add(result.first)
        }
        if (compounds.isEmpty()) return restore(before)
        if (relative) {
            compounds.add(0, Compound(null, listOf(Simple.Anchor)))
            combs.insert(0, leading ?: ' ')
        } else if (nested && (leading != null || !nestSeen)) {
            compounds.add(0, Compound(null, listOf(Simple.Nest(nestParent))))
            combs.insert(0, leading ?: ' ')
        } else if (leading != null) return restore(before)
        var spec = 0
        for (c in compounds) spec = Specificity.add(spec, compoundSpecificity(c))
        if (pseudoElement != null) spec = Specificity.add(spec, Specificity.C)
        val sel = ComplexSelector(compounds, combs.toString().toCharArray(), pseudoElement, spec, cvText(items))
        nestSeen = before || nestSeen
        return sel
    }

    private fun restore(before: Boolean): ComplexSelector? {
        nestSeen = before || nestSeen
        return null
    }

    private fun CV.isCombinator() = this is TokCV && t.type == T.DELIM && t.value.length == 1 && t.value[0] in ">+~"

    /** Parses one compound starting at pos[0]; returns it and its pseudo-element, null when invalid. */
    private fun parseCompound(items: List<CV>, pos: IntArray): Pair<Compound, String?>? {
        var tag: String? = null
        val simples = ArrayList<Simple>()
        var pseudoElement: String? = null
        val n = items.size
        var any = false
        while (pos[0] < n) {
            val cv = items[pos[0]]
            if (cv.isWs || cv.isCombinator()) break
            val first = !any
            any = true
            if (pseudoElement != null) {
                // Only user-action pseudo-classes may follow a pseudo-element; they never match here.
                if (cv.isType(T.COLON) && pos[0] + 1 < n && !items[pos[0] + 1].isType(T.COLON)) {
                    pos[0] += 2
                    simples.add(Simple.Never)
                    continue
                }
                return null
            }
            when {
                cv.isDelim('*') || cv.isDelim('|') || (cv is TokCV && cv.t.type == T.IDENT) -> {
                    if (!first) return null
                    tag = parseTypeSelector(items, pos) ?: return null
                }
                cv is TokCV && cv.t.type == T.HASH -> {
                    simples.add(Simple.Id(cv.t.value))
                    pos[0]++
                }
                cv.isDelim('.') -> {
                    val name = items.getOrNull(pos[0] + 1)?.identName ?: return null
                    simples.add(Simple.Cls(name))
                    pos[0] += 2
                }
                cv.isDelim('&') -> {
                    simples.add(Simple.Nest(nestParent))
                    nestSeen = true
                    pos[0]++
                }
                cv is BlockCV && cv.open == T.LBRACKET -> {
                    simples.add(parseAttr(cv.content) ?: return null)
                    pos[0]++
                }
                cv.isType(T.COLON) -> {
                    val next = items.getOrNull(pos[0] + 1) ?: return null
                    if (next.isType(T.COLON)) {
                        val target = items.getOrNull(pos[0] + 2) ?: return null
                        pseudoElement = pseudoElementName(target) ?: return null
                        pos[0] += 3
                    } else {
                        val legacy = next.identName?.lowercase()
                        if (legacy != null && legacy in LEGACY_PSEUDO_ELEMENTS) {
                            pseudoElement = legacy
                        } else {
                            simples.add(pseudoClass(next) ?: return null)
                        }
                        pos[0] += 2
                    }
                }
                else -> return null
            }
        }
        if (!any) return null
        return Compound(tag, simples) to pseudoElement
    }

    private fun parseTypeSelector(items: List<CV>, pos: IntArray): String? {
        fun name(cv: CV?): String? = when {
            cv == null -> null
            cv.isDelim('*') -> "*"
            else -> cv.identName?.lowercase()
        }
        val cv = items[pos[0]]
        if (cv.isDelim('|')) {
            val n = name(items.getOrNull(pos[0] + 1)) ?: return null
            pos[0] += 2
            return n
        }
        val first = name(cv) ?: return null
        pos[0]++
        if (items.getOrNull(pos[0])?.isDelim('|') == true) {
            val n = name(items.getOrNull(pos[0] + 1)) ?: return null
            pos[0] += 2
            return n
        }
        return first
    }

    private fun pseudoElementName(cv: CV): String? {
        val name = when (cv) {
            is TokCV -> cv.identName?.lowercase()
            is FnCV -> cv.name
            else -> null
        } ?: return null
        if (name in PSEUDO_ELEMENTS || name.startsWith("-webkit-") || name.startsWith("-moz-") ||
            name.startsWith("view-transition") || name.startsWith("scroll-")
        ) return name
        return null
    }

    private fun parseAttr(content: List<CV>): Simple? {
        val items = content.nonWs()
        var k = 0
        fun at(i: Int) = items.getOrNull(i)
        // Optional namespace prefix.
        if ((at(0)?.isDelim('*') == true || at(0)?.identName != null) && at(1)?.isDelim('|') == true && at(2)?.identName != null) k = 2
        else if (at(0)?.isDelim('|') == true && at(1)?.identName != null) k = 1
        val name = at(k)?.identName?.lowercase() ?: return null
        k++
        if (k >= items.size) return Simple.Attr(name, 'e', "", false)
        val op: Char
        val opCv = at(k)!!
        if (opCv.isDelim('=')) {
            op = '='
            k++
        } else {
            val c = (opCv as? TokCV)?.t?.takeIf { it.type == T.DELIM }?.value?.singleOrNull() ?: return null
            if (c !in "~|^$*" || at(k + 1)?.isDelim('=') != true) return null
            op = c
            k += 2
        }
        val valueCv = at(k) as? TokCV ?: return null
        val value = when (valueCv.t.type) {
            T.IDENT, T.STRING -> valueCv.t.value
            else -> return null
        }
        k++
        var ci = false
        if (k < items.size) {
            val flag = at(k)?.identName?.lowercase() ?: return null
            ci = when (flag) {
                "i" -> true
                "s" -> false
                else -> return null
            }
            k++
        }
        if (k != items.size) return null
        return Simple.Attr(name, op, value, ci)
    }

    private fun pseudoClass(cv: CV): Simple? {
        if (cv is TokCV) {
            val name = cv.identName?.lowercase() ?: return null
            return when (name) {
                "root" -> Simple.Root
                "empty" -> Simple.Empty
                "first-child" -> Simple.Nth(0, 1, null, false, false)
                "last-child" -> Simple.Nth(0, 1, null, true, false)
                "only-child" -> Simple.Only(false)
                "first-of-type" -> Simple.Nth(0, 1, null, false, true)
                "last-of-type" -> Simple.Nth(0, 1, null, true, true)
                "only-of-type" -> Simple.Only(true)
                "scope" -> Simple.Scope
                "defined", "read-only" -> Simple.Always
                "link", "any-link" -> Simple.Link
                in DYNAMIC -> Simple.Never
                else -> if (name.startsWith("-webkit-") || name.startsWith("-moz-") || name.startsWith("-ms-")) Simple.Never else null
            }
        }
        if (cv !is FnCV) return null
        return when (cv.name) {
            "not" -> Simple.Not(parseList(cv.args, forgiving = false, allowPseudoElement = false) ?: return null)
            "is", "matches", "any", "-webkit-any" ->
                Simple.Is(parseList(cv.args, forgiving = true, allowPseudoElement = false) ?: return null, zero = false)
            "where" -> Simple.Is(parseList(cv.args, forgiving = true, allowPseudoElement = false) ?: return null, zero = true)
            "has" -> Simple.Has(parseList(cv.args, forgiving = false, relative = true, allowPseudoElement = false) ?: return null)
            "nth-child", "nth-last-child" -> nthWithOf(cv.args, cv.name == "nth-last-child")
            "nth-of-type", "nth-last-of-type" -> {
                val (a, b) = parseAnB(cv.args) ?: return null
                Simple.Nth(a, b, null, cv.name == "nth-last-of-type", true)
            }
            "lang" -> {
                val ranges = cv.args.splitTop().map { part ->
                    val t = part.nonWs().singleOrNull() as? TokCV ?: return null
                    when (t.t.type) {
                        T.IDENT, T.STRING -> t.t.value
                        else -> return null
                    }
                }
                Simple.Lang(ranges)
            }
            "dir" -> when (cv.args.nonWs().singleOrNull()?.identName?.lowercase()) {
                "rtl" -> Simple.Dir(true)
                "ltr" -> Simple.Dir(false)
                else -> null
            }
            "host", "host-context", "state", "current", "past", "future", "active-view-transition-type" -> Simple.Never
            else -> if (cv.name.startsWith("-webkit-") || cv.name.startsWith("-moz-")) Simple.Never else null
        }
    }

    private fun nthWithOf(args: List<CV>, fromEnd: Boolean): Simple? {
        val ofIndex = args.indexOfFirst { it.isIdent("of") }
        val anb = if (ofIndex >= 0) args.subList(0, ofIndex) else args
        val (a, b) = parseAnB(anb) ?: return null
        val of = if (ofIndex >= 0) {
            parseList(args.subList(ofIndex + 1, args.size), forgiving = false, allowPseudoElement = false) ?: return null
        } else null
        return Simple.Nth(a, b, of, fromEnd, false)
    }

    private fun compoundSpecificity(c: Compound): Int {
        var s = if (c.tag != null && c.tag != "*") Specificity.C else 0
        for (simple in c.simples) s = Specificity.add(s, simpleSpecificity(simple))
        return s
    }

    private fun simpleSpecificity(s: Simple): Int = when (s) {
        is Simple.Id -> Specificity.A
        is Simple.Not -> s.list.maxSpecificity
        is Simple.Is -> if (s.zero) 0 else s.list.maxSpecificity
        is Simple.Has -> s.list.maxSpecificity
        is Simple.Nth -> Specificity.add(Specificity.B, s.of?.maxSpecificity ?: 0)
        is Simple.Nest -> s.parent?.maxSpecificity ?: Specificity.B
        Simple.Anchor -> 0
        else -> Specificity.B
    }

    companion object {
        private val LEGACY_PSEUDO_ELEMENTS = setOf("before", "after", "first-line", "first-letter")
        private val PSEUDO_ELEMENTS = setOf(
            "before", "after", "first-line", "first-letter", "marker", "placeholder", "selection", "backdrop",
            "file-selector-button", "cue", "cue-region", "grammar-error", "spelling-error", "target-text", "highlight",
            "part", "slotted", "details-content", "picker", "picker-icon", "checkmark", "column",
        )
        private val DYNAMIC = setOf(
            "hover", "active", "focus", "focus-visible", "focus-within", "visited", "target", "target-within",
            "checked", "disabled", "enabled", "default", "indeterminate", "valid", "invalid", "in-range",
            "out-of-range", "required", "optional", "read-write", "placeholder-shown", "autofill", "fullscreen",
            "modal", "picture-in-picture", "popover-open", "open", "closed", "playing", "paused", "seeking",
            "buffering", "stalled", "muted", "volume-locked", "user-valid", "user-invalid", "blank", "current",
            "past", "future", "local-link", "host", "first", "left", "right", "drop", "user-error", "has-slotted",
            "target-current", "interest-source", "interest-target",
        )

        private val NTH = Regex("^([+-]?\\d*)n([+-]\\d+)?$")

        fun parseAnB(cvs: List<CV>): Pair<Int, Int>? {
            val text = cvText(cvs).filterNot { it.isWhitespace() }.lowercase()
            if (text == "odd") return 2 to 1
            if (text == "even") return 2 to 0
            text.toIntOrNull()?.let { return 0 to it }
            if (text.startsWith("+") && text.drop(1).toIntOrNull() != null) return 0 to text.drop(1).toInt()
            val m = NTH.matchEntire(text) ?: return null
            val coefficient = when (val g = m.groupValues[1]) {
                "", "+" -> 1
                "-" -> -1
                else -> g.toIntOrNull() ?: return null
            }
            val offset = m.groupValues[2].takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: return null } ?: 0
            return coefficient to offset
        }
    }
}
