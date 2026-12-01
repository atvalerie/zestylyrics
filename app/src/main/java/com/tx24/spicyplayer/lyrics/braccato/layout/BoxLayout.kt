package com.tx24.spicyplayer.lyrics.braccato.layout

import com.tx24.spicyplayer.lyrics.braccato.core.TextDir
import com.tx24.spicyplayer.lyrics.braccato.css.ComputedStyle
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.LineHeight
import com.tx24.spicyplayer.lyrics.braccato.css.Node
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.css.TextNode
import com.tx24.spicyplayer.lyrics.braccato.css.Values
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One grapheme of a text fragment: its offsets in the node's text, the text drawn for it, and its box. */
internal class GraphemeBox(val start: Int, val end: Int, val text: String, val rect: Rect)

/** A piece of a text node on one line and in one direction, with its text box and baseline. */
internal class TextFrag(
    val node: TextNode,
    /** The text box: the run's advance across, the font's ascent plus descent down. */
    val rect: Rect,
    val baseline: Float,
    val rtl: Boolean,
    /** In the order they appear in the node. */
    val graphemes: List<GraphemeBox>,
) {
    fun moved(dx: Float, dy: Float) = TextFrag(
        node, rect.moved(dx, dy), baseline + dy, rtl,
        graphemes.map { GraphemeBox(it.start, it.end, it.text, it.rect.moved(dx, dy)) },
    )
}

internal fun Rect.moved(dx: Float, dy: Float) = Rect(x + dx, y + dy, w, h)

/** Where every box and text fragment of a laid-out tree landed. */
internal class Geometry {
    val boxes = IdentityHashMap<Element, MutableList<Rect>>()
    val texts = IdentityHashMap<TextNode, MutableList<TextFrag>>()

    fun box(el: Element, rect: Rect) {
        boxes.getOrPut(el) { ArrayList() }.add(rect)
    }

    fun text(frag: TextFrag) {
        texts.getOrPut(frag.node) { ArrayList() }.add(frag)
    }

    fun merge(other: Geometry, dx: Float, dy: Float) {
        for ((el, rects) in other.boxes) for (r in rects) box(el, r.moved(dx, dy))
        for (frags in other.texts.values) for (f in frags) text(f.moved(dx, dy))
    }

    /** The element's border boxes, one per line fragment for an inline element. */
    fun clientRects(el: Element): List<Rect> = boxes[el] ?: emptyList()

    fun fragments(node: TextNode): List<TextFrag> = texts[node] ?: emptyList()

    /** The union of the element's client rects, null when it has none. */
    fun bounds(el: Element): Rect? = boxes[el]?.reduceOrNull { a, b -> a.union(b) }
}

/**
 * Lays out the block and inline boxes of a styled subtree the way CSS 2 flow layout does, for
 * what lyrics use: block boxes with margins (collapsing between siblings and through parents),
 * padding, borders and widths (auto, lengths, fit-content and the other content sizes),
 * absolutely positioned children, and inline formatting with inline boxes, inline blocks, white
 * space collapsing, wrapping at spaces, `<wbr>`, inline blocks and CJK, overflow-wrap,
 * letter and word spacing, bidi reordering, text-align, line-height and vertical-align.
 */
internal class BoxLayout(
    private val styles: StyleEngine,
    private val fonts: Fonts,
    private val rootPx: Float,
) {
    private val intrinsicCache = IdentityHashMap<Element, FloatArray>()

    /** Lays [root] out as a block [width] wide, its border box at the origin; returns its geometry and height. */
    fun layout(root: Element, width: Float): Pair<Geometry, Float> {
        val st = styles.computed(root)
        val e = edges(st, width)
        val geo = Geometry()
        var fixed: Float? = null
        if (outOfFlow(st) && st.get("height") == "auto") {
            val top = inset(st, "top", 0f)
            val bottom = inset(st, "bottom", 0f)
            if (top != null && bottom != null) fixed = styles.env.viewportHeightPx - top - bottom
        }
        val out = layoutBlockBox(root, st, 0f, 0f, width, e, geo, fixed)
        return geo to out.height
    }

    // ---- box model ----

    private class Edges(
        val mt: Float, val mb: Float, val ml: Float?, val mr: Float?,
        val pt: Float, val pr: Float, val pb: Float, val pl: Float,
        val bt: Float, val br: Float, val bb: Float, val bl: Float,
    ) {
        val padBorderH get() = pl + pr + bl + br
        val padBorderV get() = pt + pb + bt + bb
        val start get() = (ml ?: 0f) + bl + pl
        val end get() = (mr ?: 0f) + br + pr
    }

    private fun edges(st: ComputedStyle, cbW: Float): Edges {
        fun margin(n: String): Float? = if (st.get(n) == "auto") null else st.length(n, cbW) ?: 0f
        fun pad(n: String): Float = st.length(n, cbW)?.coerceAtLeast(0f) ?: 0f
        fun border(n: String): Float = st.px(n).takeIf { !it.isNaN() } ?: 0f
        return Edges(
            margin("margin-top") ?: 0f, margin("margin-bottom") ?: 0f, margin("margin-left"), margin("margin-right"),
            pad("padding-top"), pad("padding-right"), pad("padding-bottom"), pad("padding-left"),
            border("border-top-width"), border("border-right-width"), border("border-bottom-width"), border("border-left-width"),
        )
    }

    private fun inset(st: ComputedStyle, name: String, basis: Float): Float? =
        if (st.get(name) == "auto") null else st.length(name, basis)

    private fun outOfFlow(st: ComputedStyle) = st.get("position").let { it == "absolute" || it == "fixed" }

    private fun isAtomic(display: String) = display in ATOMIC_DISPLAYS

    private fun isInlineLevel(display: String) = display == "inline" || display == "ruby" || isAtomic(display)

    private fun isBfcRoot(st: ComputedStyle): Boolean {
        val d = st.get("display")
        if (d != "block" && d != "list-item") return true
        if (st.get("overflow-x") != "visible" || st.get("overflow-y") != "visible") return true
        if (outOfFlow(st) || st.get("float") != "none") return true
        return false
    }

    private fun rtl(st: ComputedStyle) = st.get("direction") == "rtl"

    private fun borderBox(st: ComputedStyle) = st.get("box-sizing") == "border-box"

    // ---- block flow ----

    private sealed class Flow {
        class Block(val el: Element, val st: ComputedStyle) : Flow()
        class Inline(val nodes: List<Node>) : Flow()
        class Abs(val el: Element, val st: ComputedStyle) : Flow()
    }

    private fun flatChildren(el: Element): List<Node> {
        val out = ArrayList<Node>()
        for (c in el.children) {
            when (c) {
                is TextNode -> out.add(c)
                is Element -> when (styles.computed(c).get("display")) {
                    "none" -> {}
                    else -> out.add(c)
                }
            }
        }
        return out
    }

    /** The children of a block container as block boxes, runs of inline content and positioned boxes. */
    private fun flows(el: Element): List<Flow> {
        val out = ArrayList<Flow>()
        var run = ArrayList<Node>()
        fun walk(nodes: List<Node>) {
            for (n in nodes) {
                if (n is TextNode) {
                    run.add(n)
                    continue
                }
                val c = n as Element
                val st = styles.computed(c)
                val d = st.get("display")
                when {
                    d == "contents" -> walk(flatChildren(c))
                    outOfFlow(st) -> out.add(Flow.Abs(c, st))
                    isInlineLevel(d) -> run.add(c)
                    else -> {
                        if (run.isNotEmpty()) out.add(Flow.Inline(run))
                        run = ArrayList()
                        out.add(Flow.Block(c, st))
                    }
                }
            }
        }
        walk(flatChildren(el))
        if (run.isNotEmpty()) out.add(Flow.Inline(run))
        return out
    }

    private fun isCollapsibleWs(c: Char) = c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000c'

    private fun collapses(st: ComputedStyle) = st.get("white-space-collapse").let { it == "collapse" || it == "preserve-breaks" }

    /** Whether a run of inline content puts anything on a line. */
    private fun inlineHasContent(nodes: List<Node>): Boolean = nodes.any { n ->
        when (n) {
            is TextNode -> {
                val st = n.parent?.let { styles.computed(it) }
                if (st == null || collapses(st)) n.text.any { !isCollapsibleWs(it) } else n.text.isNotEmpty()
            }
            is Element -> {
                val st = styles.computed(n)
                val d = st.get("display")
                when {
                    n.tag == "br" -> true
                    d == "none" -> false
                    isAtomic(d) -> true
                    else -> {
                        val e = edges(st, 0f)
                        e.start != 0f || e.end != 0f || inlineHasContent(flatChildren(n))
                    }
                }
            }
        }
    }

    private fun inFlow(el: Element): List<Flow> =
        flows(el).filter { it !is Flow.Abs && !(it is Flow.Inline && !inlineHasContent(it.nodes)) }

    private fun collapsesTop(el: Element, st: ComputedStyle, e: Edges): Boolean =
        e.pt == 0f && e.bt == 0f && !isBfcRoot(st) && inFlow(el).firstOrNull() is Flow.Block

    private fun collapsesBottom(el: Element, st: ComputedStyle, e: Edges): Boolean =
        e.pb == 0f && e.bb == 0f && !isBfcRoot(st) && st.get("height") == "auto" &&
            (st.length("min-height", 0f) ?: 0f) == 0f && inFlow(el).lastOrNull() is Flow.Block

    private class Margin(val pos: Float = 0f, val neg: Float = 0f) {
        val value: Float get() = pos + neg
        operator fun plus(o: Margin) = Margin(max(pos, o.pos), min(neg, o.neg))

        companion object {
            val ZERO = Margin()
            fun of(v: Float) = if (v >= 0f) Margin(v, 0f) else Margin(0f, v)
        }
    }

    /** The element's top margin joined with those of the first children it collapses through. */
    private fun collapsedTop(el: Element, st: ComputedStyle, cbW: Float): Margin {
        val e = edges(st, cbW)
        var m = Margin.of(e.mt)
        if (collapsesTop(el, st, e)) {
            val first = inFlow(el).first() as Flow.Block
            m += collapsedTop(first.el, first.st, cbW)
        }
        return m
    }

    private fun collapsedBottom(el: Element, st: ComputedStyle, cbW: Float): Margin {
        val e = edges(st, cbW)
        var m = Margin.of(e.mb)
        if (collapsesBottom(el, st, e)) {
            val last = inFlow(el).last() as Flow.Block
            m += collapsedBottom(last.el, last.st, cbW)
        }
        return m
    }

    private class BlockOut(val height: Float, val firstBaseline: Float?, val lastBaseline: Float?)

    private class ContentOut(
        val height: Float,
        val firstBaseline: Float?,
        val lastBaseline: Float?,
        val abs: List<Pair<Flow.Abs, Float>>,
    )

    /** Lays out a block box with its border box at ([bx], [by]), [bw] wide; baselines are from its top. */
    private fun layoutBlockBox(
        el: Element, st: ComputedStyle, bx: Float, by: Float, bw: Float, e: Edges, geo: Geometry?,
        fixedHeight: Float? = null,
    ): BlockOut {
        val cx = bx + e.bl + e.pl
        val cy = by + e.bt + e.pt
        val cw = max(0f, bw - e.padBorderH)
        val c = layoutContents(el, st, cx, cy, cw, geo, collapsesTop(el, st, e), collapsesBottom(el, st, e))
        var contentH = c.height
        st.get("height").takeIf { it != "auto" }?.let { st.length("height", null) }?.let {
            contentH = if (borderBox(st)) max(0f, it - e.padBorderV) else it
        }
        st.length("max-height", null)?.let { contentH = min(contentH, if (borderBox(st)) it - e.padBorderV else it) }
        st.length("min-height", null)?.let { contentH = max(contentH, if (borderBox(st)) it - e.padBorderV else it) }
        val h = fixedHeight ?: (contentH + e.padBorderV)
        geo?.box(el, Rect(bx, by, bw, h))
        if (c.abs.isNotEmpty()) {
            val pw = bw - e.bl - e.br
            val ph = h - e.bt - e.bb
            for ((f, staticY) in c.abs) placeAbs(f.el, f.st, bx + e.bl, by + e.bt, pw, ph, cx, staticY, geo, rtl(st))
        }
        return BlockOut(h, c.firstBaseline?.minus(by), c.lastBaseline?.minus(by))
    }

    private fun layoutContents(
        el: Element, st: ComputedStyle, cx: Float, cy: Float, cw: Float, geo: Geometry?,
        collapseTop: Boolean, collapseBottom: Boolean,
    ): ContentOut {
        var cursor = cy
        var pending = Margin.ZERO
        var first = true
        var firstBase: Float? = null
        var lastBase: Float? = null
        val abs = ArrayList<Pair<Flow.Abs, Float>>()
        for (f in flows(el)) {
            when (f) {
                is Flow.Abs -> abs.add(f to cursor + pending.value)
                is Flow.Inline -> {
                    val r = layoutInline(f.nodes, st, cw, Mode.NORMAL)
                    if (r.lines == 0) continue
                    val top = if (first && collapseTop) cursor else cursor + pending.value
                    pending = Margin.ZERO
                    first = false
                    r.geo?.let { geo?.merge(it, cx, top) }
                    if (firstBase == null) firstBase = top + r.firstBaseline
                    lastBase = top + r.lastBaseline
                    cursor = top + r.height
                }
                is Flow.Block -> {
                    val top = if (first && collapseTop) cursor else cursor + (pending + collapsedTop(f.el, f.st, cw)).value
                    val out = placeBlock(f.el, f.st, cx, cw, top, geo, rtl(st))
                    if (firstBase == null) out.firstBaseline?.let { firstBase = top + it }
                    out.lastBaseline?.let { lastBase = top + it }
                    cursor = top + out.height
                    pending = collapsedBottom(f.el, f.st, cw)
                    first = false
                }
            }
        }
        if (!collapseBottom) cursor += pending.value
        return ContentOut(cursor - cy, firstBase, lastBase, abs)
    }

    private fun placeBlock(el: Element, st: ComputedStyle, cbX: Float, cbW: Float, top: Float, geo: Geometry?, cbRtl: Boolean): BlockOut {
        val e = edges(st, cbW)
        val (x, w) = horizontal(el, st, e, cbX, cbW, cbRtl)
        return layoutBlockBox(el, st, x, top, w, e, geo)
    }

    /** The border box's x and width of an in-flow block in a containing block at [cbX], [cbW] wide. */
    private fun horizontal(el: Element, st: ComputedStyle, e: Edges, cbX: Float, cbW: Float, cbRtl: Boolean): Pair<Float, Float> {
        val ml = e.ml ?: 0f
        val mr = e.mr ?: 0f
        val avail = cbW - ml - mr - e.padBorderH
        val specified = specifiedWidth(el, st, e, avail, cbW)
        val content = clampWidth(st, e, specified ?: max(0f, avail), cbW)
        val bw = content + e.padBorderH
        if (specified == null && content == max(0f, avail)) return (cbX + ml) to bw
        val free = cbW - bw - ml - mr
        if (free < 0f) return (if (cbRtl) cbX + cbW - mr - bw else cbX + ml) to bw
        val x = when {
            e.ml == null && e.mr == null -> cbX + free / 2f
            e.ml == null -> cbX + free
            e.mr == null -> cbX + ml
            cbRtl -> cbX + cbW - mr - bw
            else -> cbX + ml
        }
        return x to bw
    }

    /** The content width `width` asks for, null for auto. */
    private fun specifiedWidth(el: Element, st: ComputedStyle, e: Edges, availContent: Float, cbW: Float?): Float? {
        val w = st.get("width")
        return when {
            w == "auto" || w == "stretch" || w == "-webkit-fill-available" -> null
            w == "fit-content" || w == "-webkit-fit-content" -> shrinkToFit(el, st, availContent)
            w == "min-content" || w == "-webkit-min-content" -> intrinsic(el, st)[0]
            w == "max-content" || w == "-webkit-max-content" -> intrinsic(el, st)[1]
            w.startsWith("fit-content(") -> {
                val limit = Values.length(w.removePrefix("fit-content(").removeSuffix(")"), st.fontPx, rootPx, styles.env, cbW)
                shrinkToFit(el, st, limit ?: availContent)
            }
            else -> st.length("width", cbW)?.let { if (borderBox(st)) it - e.padBorderH else it }?.coerceAtLeast(0f)
        }
    }

    private fun clampWidth(st: ComputedStyle, e: Edges, content: Float, cbW: Float?): Float {
        var w = content
        if (st.get("max-width") != "none") {
            st.length("max-width", cbW)?.let { w = min(w, if (borderBox(st)) it - e.padBorderH else it) }
        }
        st.length("min-width", cbW)?.let { w = max(w, if (borderBox(st)) it - e.padBorderH else it) }
        return max(0f, w)
    }

    private fun shrinkToFit(el: Element, st: ComputedStyle, avail: Float): Float {
        val (mn, mx) = intrinsic(el, st).let { it[0] to it[1] }
        return min(max(mn, avail), mx)
    }

    /** The min-content and max-content widths of the element's content box. */
    private fun intrinsic(el: Element, st: ComputedStyle): FloatArray {
        intrinsicCache[el]?.let { return it }
        val e = edges(st, 0f)
        val w = st.get("width")
        val fixed = if (w.endsWith("px")) st.length("width", null)?.let { if (borderBox(st)) it - e.padBorderH else it } else null
        val out = if (fixed != null) {
            floatArrayOf(fixed, fixed)
        } else {
            var mn = 0f
            var mx = 0f
            for (f in flows(el)) {
                when (f) {
                    is Flow.Block -> {
                        val ce = edges(f.st, 0f)
                        val ci = intrinsic(f.el, f.st)
                        val outer = ce.padBorderH + (ce.ml ?: 0f) + (ce.mr ?: 0f)
                        mn = max(mn, ci[0] + outer)
                        mx = max(mx, ci[1] + outer)
                    }
                    is Flow.Inline -> {
                        mn = max(mn, layoutInline(f.nodes, st, 0f, Mode.MIN).width)
                        mx = max(mx, layoutInline(f.nodes, st, Float.POSITIVE_INFINITY, Mode.MAX).width)
                    }
                    is Flow.Abs -> {}
                }
            }
            floatArrayOf(clampWidth(st, e, mn, null), clampWidth(st, e, mx, null))
        }
        intrinsicCache[el] = out
        return out
    }

    private fun placeAbs(
        el: Element, st: ComputedStyle, px: Float, py: Float, pw: Float, ph: Float,
        staticX: Float, staticY: Float, geo: Geometry?, cbRtl: Boolean,
    ) {
        val e = edges(st, pw)
        val left = inset(st, "left", pw)
        val right = inset(st, "right", pw)
        val top = inset(st, "top", ph)
        val bottom = inset(st, "bottom", ph)
        val avail = pw - (left ?: 0f) - (right ?: 0f) - (e.ml ?: 0f) - (e.mr ?: 0f) - e.padBorderH
        val specified = specifiedWidth(el, st, e, avail, pw)
        val content = clampWidth(
            st, e,
            specified ?: if (left != null && right != null) max(0f, avail) else shrinkToFit(el, st, avail),
            pw,
        )
        val bw = content + e.padBorderH
        val x = when {
            left != null && right != null -> {
                val free = pw - left - right - bw - (e.ml ?: 0f) - (e.mr ?: 0f)
                val ml = when {
                    e.ml == null && e.mr == null -> if (free >= 0f) free / 2f else if (cbRtl) free else 0f
                    e.ml == null -> free
                    else -> e.ml
                }
                px + left + ml
            }
            left != null -> px + left + (e.ml ?: 0f)
            right != null -> px + pw - right - (e.mr ?: 0f) - bw
            else -> staticX + (e.ml ?: 0f)
        }
        val local = Geometry()
        val out = layoutBlockBox(el, st, 0f, 0f, bw, e, local)
        val y = when {
            top != null -> py + top + e.mt
            bottom != null -> py + ph - bottom - e.mb - out.height
            else -> staticY + e.mt
        }
        geo?.merge(local, x, y)
    }

    // ---- inline formatting ----

    private enum class Mode { NORMAL, MIN, MAX }

    private class InlineOut(
        val geo: Geometry?,
        /** The widest line, for content sizes. */
        val width: Float,
        val height: Float,
        val lines: Int,
        val firstBaseline: Float,
        val lastBaseline: Float,
    )

    /** An inline box, or the root box of an inline formatting context (no element). */
    private inner class IBox(val el: Element?, val st: ComputedStyle, val parent: IBox?, val transparent: Boolean, cbW: Float) {
        val font = fontSpec(st)
        private val m = fonts.metrics(font)
        val ascent = m.ascent.roundToInt().toFloat()
        val descent = m.descent.roundToInt().toFloat()
        val xHeight = m.xHeight
        val lineHeight: Float = when (st.lineHeight) {
            LineHeight.Normal -> ascent + descent + m.lineGap.roundToInt()
            else -> floor(st.lineHeightPx * 64f) / 64f
        }
        private val half = floor((lineHeight - (ascent + descent)) / 2f)

        /** The leading-adjusted box, relative to the box's own baseline. */
        val top = -(ascent + half)
        val bottom = top + lineHeight
        val e = if (el != null && !transparent) edges(st, cbW) else null
        val start = e?.start ?: 0f
        val end = e?.end ?: 0f
        val wrap = st.get("text-wrap-mode") != "nowrap"
        val collapse = st.get("white-space-collapse")
        val letterSpacing = st.px("letter-spacing").takeIf { !it.isNaN() } ?: 0f
        val wordSpacing = st.px("word-spacing").takeIf { !it.isNaN() } ?: 0f
        val overflowWrap = st.get("overflow-wrap")
        val wordBreak = st.get("word-break")
        val transform = st.get("text-transform")
        val rtl = st.get("direction") == "rtl"
        val isolate = el != null && st.get("unicode-bidi") in ISOLATING
        val depth: Int = (parent?.depth ?: -1) + 1
        var shift = Float.NaN
    }

    private class Atomic(
        val marginW: Float,
        val marginH: Float,
        /** The baseline's distance below the margin box's top. */
        val baseline: Float,
        val geo: Geometry?,
        val ml: Float,
        val mt: Float,
    )

    private class Piece(
        val kind: Int,
        val box: IBox,
        val node: TextNode? = null,
        val start: Int = 0,
        val end: Int = 0,
        val text: String = "",
        val space: Boolean = false,
        val collapsible: Boolean = false,
        val el: Element? = null,
        val atomic: Atomic? = null,
        val st: ComputedStyle? = null,
    ) {
        var lead = 0f
        var trail = 0f
        var breakAfter = false
        var cls = ON
        var level = 0
        var isolates: List<IBox> = emptyList()
    }

    private fun layoutInline(nodes: List<Node>, rootSt: ComputedStyle, width: Float, mode: Mode): InlineOut {
        val basis = if (width.isFinite()) width else 0f
        val root = IBox(null, rootSt, null, false, basis)
        val units = ArrayList<Piece>()
        collectUnits(nodes, root, units, basis, mode)
        markBreaks(units)
        val avail = when (mode) {
            Mode.MIN -> 0f
            Mode.MAX -> Float.POSITIVE_INFINITY
            Mode.NORMAL -> width
        }
        val indent = rootSt.length("text-indent", basis) ?: 0f
        val lines = breakLines(units, avail, indent, mode)
        if (mode != Mode.NORMAL) {
            val widest = lines.withIndex().maxOfOrNull { (i, l) -> widthOf(units, l.first, l.last) + if (i == 0) indent else 0f } ?: 0f
            return InlineOut(null, widest, 0f, lines.size, 0f, 0f)
        }
        val paraRtl = resolveBidi(units, root, rootSt)
        val geo = Geometry()
        var y = 0f
        var firstBase = 0f
        var lastBase = 0f
        for ((i, line) in lines.withIndex()) {
            val (h, base) = placeLine(units, line, root, rootSt, width, if (i == 0) indent else 0f, paraRtl, y, geo)
            if (i == 0) firstBase = base
            lastBase = base
            y += h
        }
        return InlineOut(geo, width, y, lines.size, firstBase, lastBase)
    }

    private fun collectUnits(nodes: List<Node>, box: IBox, units: MutableList<Piece>, width: Float, mode: Mode) {
        for (n in nodes) {
            if (n is TextNode) {
                addText(n, box, units)
                continue
            }
            val el = n as Element
            val st = styles.computed(el)
            val d = st.get("display")
            when {
                d == "none" || outOfFlow(st) -> {}
                d == "contents" -> collectUnits(flatChildren(el), IBox(el, st, box, true, width), units, width, mode)
                el.tag == "br" -> units.add(Piece(FORCED, box, el = el))
                el.tag == "wbr" -> units.add(Piece(WBR, box, el = el))
                isAtomic(d) -> units.add(Piece(ATOMIC, box, el = el, atomic = sizeAtomic(el, st, width, mode), st = st))
                else -> {
                    val child = IBox(el, st, box, false, width)
                    val from = units.size
                    collectUnits(flatChildren(el), child, units, width, mode)
                    if (units.size == from && (child.start != 0f || child.end != 0f)) units.add(Piece(EMPTY, child, el = el))
                    val content = (from until units.size).filter { units[it].kind != WBR }
                    content.firstOrNull()?.let { units[it].lead += child.start }
                    content.lastOrNull()?.let { units[it].trail += child.end }
                }
            }
        }
    }

    private fun addText(node: TextNode, box: IBox, units: MutableList<Piece>) {
        val text = node.text
        val collapseSpaces = box.collapse == "collapse" || box.collapse == "preserve-breaks"
        val keepBreaks = box.collapse == "preserve" || box.collapse == "preserve-breaks" || box.collapse == "break-spaces"
        for ((s, e) in TextDir.graphemeRanges(text)) {
            val g = text.substring(s, e)
            if (keepBreaks && (g == "\n" || g == "\r\n" || g == "\r")) {
                units.add(Piece(FORCED, box, node, s, e))
                continue
            }
            val ws = g.length == 1 && isCollapsibleWs(g[0]) || g == "\r\n"
            if (ws) {
                if (collapseSpaces) {
                    // A space right after another collapses into it.
                    val prev = units.lastOrNull { it.kind != WBR }
                    if (prev != null && prev.kind == TEXT && prev.collapsible) continue
                    units.add(Piece(TEXT, box, node, s, e, " ", space = true, collapsible = true))
                } else {
                    units.add(Piece(TEXT, box, node, s, e, " ", space = true))
                }
                continue
            }
            val prev = units.lastOrNull()
            val wordStart = prev == null || prev.space || prev.kind != TEXT
            val shown = when (box.transform) {
                "uppercase" -> g.uppercase(Locale.ROOT)
                "lowercase" -> g.lowercase(Locale.ROOT)
                "capitalize" -> if (wordStart) g.uppercase(Locale.ROOT) else g
                else -> g
            }
            units.add(Piece(TEXT, box, node, s, e, shown))
        }
    }

    private fun sizeAtomic(el: Element, st: ComputedStyle, width: Float, mode: Mode): Atomic {
        val e = edges(st, if (mode == Mode.NORMAL) width else 0f)
        val ml = e.ml ?: 0f
        val mr = e.mr ?: 0f
        if (mode != Mode.NORMAL) {
            val i = intrinsic(el, st)
            val content = specifiedWidth(el, st, e, i[if (mode == Mode.MIN) 0 else 1], null)
                ?: i[if (mode == Mode.MIN) 0 else 1]
            return Atomic(ml + content + e.padBorderH + mr, 0f, 0f, null, ml, e.mt)
        }
        val avail = width - ml - mr - e.padBorderH
        val content = clampWidth(st, e, specifiedWidth(el, st, e, avail, width) ?: shrinkToFit(el, st, avail), width)
        val bw = content + e.padBorderH
        val geo = Geometry()
        val out = layoutBlockBox(el, st, 0f, 0f, bw, e, geo)
        val marginH = e.mt + out.height + e.mb
        val clips = st.get("overflow-x") != "visible" || st.get("overflow-y") != "visible"
        val baseline = out.lastBaseline?.takeIf { !clips }?.let { e.mt + it } ?: marginH
        return Atomic(ml + bw + mr, marginH, baseline, geo, ml, e.mt)
    }

    // ---- line breaking ----

    private fun nearestCommonBox(a: IBox, b: IBox): IBox {
        var x = a
        var y = b
        while (x.depth > y.depth) x = x.parent!!
        while (y.depth > x.depth) y = y.parent!!
        while (x !== y) {
            x = x.parent!!
            y = y.parent!!
        }
        return x
    }

    private fun markBreaks(units: List<Piece>) {
        for (i in 0 until units.size - 1) {
            val a = units[i]
            val b = units[i + 1]
            val opportunity = when {
                a.kind == FORCED -> false
                a.kind == WBR -> true
                b.kind == WBR || b.kind == FORCED -> false
                a.kind == EMPTY || b.kind == EMPTY -> false
                a.space -> !b.space
                b.space -> false
                a.kind == ATOMIC || b.kind == ATOMIC -> true
                else -> textBreak(a, b)
            }
            a.breakAfter = opportunity && nearestCommonBox(a.box, b.box).wrap
        }
    }

    private fun textBreak(a: Piece, b: Piece): Boolean {
        if (a.box.wordBreak == "break-all" || b.box.wordBreak == "break-all") return true
        if (a.box.wordBreak == "keep-all" && b.box.wordBreak == "keep-all") return false
        val x = a.text.codePointBefore(a.text.length)
        val y = b.text.codePointAt(0)
        if (x == 0x200B) return true
        if ((x == '-'.code || x == 0x2010) && Character.isLetterOrDigit(y)) return true
        if (y in NO_BREAK_BEFORE || x in NO_BREAK_AFTER) return false
        return isCjk(x) || isCjk(y)
    }

    private fun isCjk(cp: Int): Boolean = when (Character.UnicodeBlock.of(cp)) {
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS, Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B, Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS,
        Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA, Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS,
        Character.UnicodeBlock.BOPOMOFO, Character.UnicodeBlock.BOPOMOFO_EXTENDED,
        Character.UnicodeBlock.YI_SYLLABLES, Character.UnicodeBlock.YI_RADICALS,
        Character.UnicodeBlock.CJK_RADICALS_SUPPLEMENT, Character.UnicodeBlock.KANGXI_RADICALS -> true
        else -> cp in 0x3000..0x303F || cp in 0xFF00..0xFFEF
    }

    /** The width the units from [from] to [to] take on a line, in logical order. */
    private fun widthOf(units: List<Piece>, from: Int, to: Int): Float {
        var w = 0f
        var i = from
        while (i <= to) {
            val u = units[i]
            w += u.lead + u.trail
            when (u.kind) {
                ATOMIC -> w += u.atomic!!.marginW
                TEXT -> {
                    var j = i
                    val sb = StringBuilder()
                    var spaces = 0
                    while (j <= to && units[j].kind == TEXT && units[j].node === u.node && units[j].box === u.box) {
                        sb.append(units[j].text)
                        if (units[j].space) spaces++
                        if (j > i) w += units[j].lead + units[j].trail
                        j++
                    }
                    w += fonts.advance(sb.toString(), u.box.font, u.box.letterSpacing) + spaces * u.box.wordSpacing
                    i = j
                    continue
                }
            }
            i++
        }
        return w
    }

    private fun canSplit(u: Piece, mode: Mode): Boolean {
        val anywhere = u.box.overflowWrap == "anywhere" || u.box.wordBreak == "break-word"
        return when (mode) {
            Mode.MIN -> anywhere
            Mode.NORMAL -> anywhere || u.box.overflowWrap == "break-word"
            Mode.MAX -> false
        }
    }

    /** Greedy line breaking: each line as a logical range of units, its edge spaces taken off. */
    private fun breakLines(units: List<Piece>, avail: Float, indent: Float, mode: Mode): List<IntRange> {
        val lines = ArrayList<IntRange>()
        val n = units.size
        var lineStart = -1
        var lineW = 0f
        fun emit(from: Int, to: Int) {
            var b = to
            while (b >= from && (units[b].space || units[b].kind == WBR)) b--
            val hasContent = (from..b).any { units[it].kind != WBR }
            if (hasContent || (from..to).any { units[it].kind == FORCED }) lines.add(from..max(b, from))
        }
        var i = 0
        while (i < n) {
            var segEnd = i
            while (segEnd < n - 1 && !units[segEnd].breakAfter && units[segEnd].kind != FORCED) segEnd++
            var s = i
            if (lineStart < 0) {
                while (s <= segEnd && units[s].collapsible) s++
                if (s > segEnd) {
                    i = segEnd + 1
                    continue
                }
            }
            val segW = widthOf(units, s, segEnd)
            var t = segEnd
            while (t >= s && units[t].space) t--
            val fitW = if (t < s) 0f else widthOf(units, s, t)
            val room = avail - if (lines.isEmpty()) indent else 0f
            if (lineStart >= 0 && lineW + fitW > room + EPS) {
                emit(lineStart, s - 1)
                lineStart = -1
                lineW = 0f
                i = s
                continue
            }
            if (lineStart < 0 && fitW > room + EPS && t > s && canSplit(units[s], mode)) {
                var k = s
                while (k < t && widthOf(units, s, k + 1) <= room + EPS) k++
                emit(s, k)
                i = k + 1
                continue
            }
            if (lineStart < 0) lineStart = s
            lineW += segW
            i = segEnd + 1
            if (units[segEnd].kind == FORCED) {
                emit(lineStart, segEnd)
                lineStart = -1
                lineW = 0f
            }
        }
        if (lineStart >= 0) emit(lineStart, n - 1)
        return lines
    }

    // ---- bidi ----

    private fun classOf(u: Piece): Int {
        if (u.kind != TEXT || u.text.isEmpty()) return ON
        return when (Character.getDirectionality(u.text.codePointAt(0))) {
            Character.DIRECTIONALITY_LEFT_TO_RIGHT, Character.DIRECTIONALITY_LEFT_TO_RIGHT_EMBEDDING,
            Character.DIRECTIONALITY_LEFT_TO_RIGHT_OVERRIDE -> L
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING, Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE -> R
            Character.DIRECTIONALITY_EUROPEAN_NUMBER -> EN
            Character.DIRECTIONALITY_ARABIC_NUMBER -> AN
            Character.DIRECTIONALITY_WHITESPACE, Character.DIRECTIONALITY_SEGMENT_SEPARATOR -> WS
            else -> ON
        }
    }

    /** Gives every unit its embedding level; returns whether the paragraph runs right to left. */
    private fun resolveBidi(units: List<Piece>, root: IBox, rootSt: ComputedStyle): Boolean {
        for (u in units) {
            u.cls = classOf(u)
            val chain = ArrayList<IBox>()
            var b: IBox? = u.box
            while (b != null && b !== root) {
                if (b.isolate) chain.add(b)
                b = b.parent
            }
            chain.reverse()
            u.isolates = chain
        }
        var paraRtl = rtl(rootSt)
        if (rootSt.get("unicode-bidi") == "plaintext") {
            units.firstOrNull { it.isolates.isEmpty() && (it.cls == L || it.cls == R) }?.let { paraRtl = it.cls == R }
        }
        resolveLevels(units, units.indices.toList(), 0, if (paraRtl) 1 else 0)
        return paraRtl
    }

    private fun resolveLevels(units: List<Piece>, idx: List<Int>, depth: Int, base: Int) {
        class Entry(val members: List<Int>, val iso: IBox?, var cls: Int)
        val entries = ArrayList<Entry>()
        var k = 0
        while (k < idx.size) {
            val u = units[idx[k]]
            if (u.isolates.size > depth) {
                val iso = u.isolates[depth]
                val members = ArrayList<Int>()
                while (k < idx.size && units[idx[k]].isolates.size > depth && units[idx[k]].isolates[depth] === iso) {
                    members.add(idx[k])
                    k++
                }
                entries.add(Entry(members, iso, ON))
            } else {
                entries.add(Entry(listOf(idx[k]), null, u.cls))
                k++
            }
        }
        val e = base % 2
        var last = if (e == 0) L else R
        for (en in entries) {
            when (en.cls) {
                L, R -> last = en.cls
                EN -> en.cls = if (last == L) L else NUM
                AN -> en.cls = NUM
            }
        }
        fun dirOf(c: Int) = when (c) {
            L -> 0
            R, NUM -> 1
            else -> -1
        }
        var j = 0
        while (j < entries.size) {
            if (dirOf(entries[j].cls) >= 0) {
                j++
                continue
            }
            var end = j
            while (end < entries.size && dirOf(entries[end].cls) < 0) end++
            val before = if (j == 0) e else dirOf(entries[j - 1].cls)
            val after = if (end == entries.size) e else dirOf(entries[end].cls)
            val resolved = if (before == after) before else e
            for (m in j until end) entries[m].cls = if (resolved == 0) NL else NR
            j = end
        }
        for (en in entries) {
            val level = when (en.cls) {
                L, NL -> if (e == 0) base else base + 1
                R, NR -> if (e == 0) base + 1 else base
                else -> if (e == 0) base + 2 else base + 1
            }
            val iso = en.iso
            if (iso == null) {
                units[en.members[0]].level = level
            } else {
                val inner = if (iso.rtl) (if (base % 2 == 0) base + 1 else base + 2) else (if (base % 2 == 0) base + 2 else base + 1)
                resolveLevels(units, en.members, depth + 1, inner)
            }
        }
    }

    /** The line's units in visual order. */
    private fun reorder(units: List<Piece>, line: IntRange): List<Int> {
        val order = line.toMutableList()
        val levels = order.map { units[it].level }.toMutableList()
        val maxLevel = levels.maxOrNull() ?: return order
        val minLevel = levels.min()
        val lowestOdd = if (minLevel % 2 == 1) minLevel else minLevel + 1
        for (level in maxLevel downTo lowestOdd) {
            var a = 0
            while (a < order.size) {
                if (levels[a] < level) {
                    a++
                    continue
                }
                var b = a
                while (b < order.size && levels[b] >= level) b++
                order.subList(a, b).reverse()
                levels.subList(a, b).reverse()
                a = b
            }
        }
        return order
    }

    // ---- placing a line ----

    private fun alignShift(st: ComputedStyle, parent: IBox, top: Float, bottom: Float, lineHeight: Float): Float {
        return when (val va = st.get("vertical-align").trim()) {
            "", "baseline", "top", "bottom" -> 0f
            "sub" -> parent.font.sizePx / 5f + 1f
            "super" -> -(parent.font.sizePx / 3f + 1f)
            "middle" -> -parent.xHeight / 2f - (top + bottom) / 2f
            "text-top" -> -parent.ascent - top
            "text-bottom" -> parent.descent - bottom
            else -> -(Values.length(va, st.fontPx, rootPx, styles.env, lineHeight) ?: 0f)
        }
    }

    private fun shiftOf(box: IBox): Float {
        if (!box.shift.isNaN()) return box.shift
        val p = box.parent
        box.shift = if (p == null || box.transparent) (p?.let { shiftOf(it) } ?: 0f)
        else shiftOf(p) + alignShift(box.st, p, box.top, box.bottom, box.lineHeight)
        return box.shift
    }

    private class Run(val members: List<Int>, val rtl: Boolean)

    /** Places one line at [top]; returns its height and baseline. */
    private fun placeLine(
        units: List<Piece>, line: IntRange, root: IBox, rootSt: ComputedStyle, width: Float, indent: Float,
        paraRtl: Boolean, top: Float, geo: Geometry,
    ): Pair<Float, Float> {
        val visual = reorder(units, line)
        val runs = ArrayList<Run>()
        for (i in visual) {
            val u = units[i]
            val last = runs.lastOrNull()
            if (last != null && u.kind == TEXT) {
                val p = units[last.members.last()]
                val odd = u.level % 2 == 1
                val adjacent = if (odd) last.members.last() == i + 1 else last.members.last() == i - 1
                if (p.kind == TEXT && p.node === u.node && p.box === u.box && p.level == u.level && adjacent) {
                    (last.members as MutableList).add(i)
                    continue
                }
            }
            runs.add(Run(mutableListOf(i), u.level % 2 == 1))
        }
        val widths = runs.map { run -> runWidth(units, run) }
        val lineW = widths.sum()
        val startIndent = if (paraRtl) 0f else indent
        val endIndent = if (paraRtl) indent else 0f
        val free = width - indent - lineW
        var align = when (rootSt.get("text-align")) {
            "left", "-webkit-left" -> 0
            "right", "-webkit-right" -> 2
            "center", "-webkit-center" -> 1
            "end" -> if (paraRtl) 0 else 2
            else -> if (paraRtl) 2 else 0
        }
        if (free < 0f) align = if (paraRtl) 2 else 0
        var x = when (align) {
            0 -> startIndent
            2 -> width - endIndent - lineW
            else -> startIndent + free / 2f
        }

        // Vertical extents: the root's strut, every inline box on the line, every inline block.
        val boxes = LinkedHashSet<IBox>()
        boxes.add(root)
        for (i in line) {
            var b: IBox? = units[i].box
            while (b != null && boxes.add(b)) b = b.parent
        }
        var minTop = 0f
        var maxBottom = 0f
        var first = true
        fun extend(t: Float, b: Float) {
            if (first) {
                minTop = t
                maxBottom = b
                first = false
            } else {
                minTop = min(minTop, t)
                maxBottom = max(maxBottom, b)
            }
        }
        for (b in boxes) {
            if (b.transparent) continue
            val s = shiftOf(b)
            extend(s + b.top, s + b.bottom)
        }
        val atomicShift = HashMap<Int, Float>()
        for (i in line) {
            val u = units[i]
            if (u.kind != ATOMIC) continue
            val a = u.atomic!!
            val s = shiftOf(u.box) + alignShift(u.st!!, u.box, -a.baseline, a.marginH - a.baseline, u.box.lineHeight)
            atomicShift[i] = s
            extend(s - a.baseline, s + a.marginH - a.baseline)
        }
        val lineH = maxBottom - minTop
        val baseline = top - minTop

        val extents = IdentityHashMap<IBox, FloatArray>()
        for ((r, run) in runs.withIndex()) {
            val w = widths[r]
            val head = units[run.members.first()]
            when (head.kind) {
                TEXT -> placeText(units, run, x, baseline, geo)
                ATOMIC -> {
                    val a = head.atomic!!
                    val ax = x + head.lead
                    val ay = baseline + atomicShift.getValue(run.members.first()) - a.baseline
                    a.geo?.let { geo.merge(it, ax + a.ml, ay + a.mt) }
                }
            }
            var b: IBox? = head.box
            while (b != null && b !== root) {
                val ext = extents.getOrPut(b) { floatArrayOf(Float.MAX_VALUE, -Float.MAX_VALUE) }
                ext[0] = min(ext[0], x)
                ext[1] = max(ext[1], x + w)
                b = b.parent
            }
            x += w
        }
        for (b in boxes) {
            val el = b.el ?: continue
            if (b.transparent) continue
            val ext = extents[b] ?: continue
            val e = b.e!!
            val s = baseline + shiftOf(b)
            geo.box(el, Rect(ext[0], s - b.ascent - e.pt - e.bt, ext[1] - ext[0], b.ascent + b.descent + e.padBorderV))
        }
        return lineH to baseline
    }

    private fun runText(units: List<Piece>, run: Run): List<Int> = if (run.rtl) run.members.reversed() else run.members

    private fun runWidth(units: List<Piece>, run: Run): Float {
        val head = units[run.members.first()]
        val edges = run.members.sumOf { (units[it].lead + units[it].trail).toDouble() }.toFloat()
        return when (head.kind) {
            ATOMIC -> edges + head.atomic!!.marginW
            TEXT -> {
                val logical = runText(units, run)
                val text = logical.joinToString("") { units[it].text }
                val spaces = logical.count { units[it].space }
                edges + fonts.advance(text, head.box.font, head.box.letterSpacing) + spaces * head.box.wordSpacing
            }
            else -> edges
        }
    }

    private fun placeText(units: List<Piece>, run: Run, x: Float, baseline: Float, geo: Geometry) {
        val logical = runText(units, run)
        val head = units[logical.first()]
        val box = head.box
        val leads = logical.sumOf { units[it].lead.toDouble() }.toFloat()
        val trails = logical.sumOf { units[it].trail.toDouble() }.toFloat()
        val text = StringBuilder()
        val prefix = FloatArray(logical.size + 1)
        for ((k, i) in logical.withIndex()) {
            text.append(units[i].text)
            prefix[k + 1] = fonts.advance(text.toString(), box.font, box.letterSpacing) +
                (logical.subList(0, k + 1).count { units[it].space }) * box.wordSpacing
        }
        val contentW = prefix[logical.size]
        val textX = x + if (run.rtl) trails else leads
        val base = baseline + shiftOf(box)
        val y = base - box.ascent
        val h = box.ascent + box.descent
        val graphemes = logical.mapIndexed { k, i ->
            val u = units[i]
            val gx = if (run.rtl) textX + contentW - prefix[k + 1] else textX + prefix[k]
            GraphemeBox(u.start, u.end, u.text, Rect(gx, y, prefix[k + 1] - prefix[k], h))
        }
        geo.text(TextFrag(head.node!!, Rect(textX, y, contentW, h), base, run.rtl, graphemes))
    }

    companion object {
        private const val EPS = 0.01f
        private const val TEXT = 0
        private const val ATOMIC = 1
        private const val WBR = 2
        private const val FORCED = 3
        private const val EMPTY = 4

        private const val L = 0
        private const val R = 1
        private const val EN = 2
        private const val AN = 3
        private const val WS = 4
        private const val ON = 5
        private const val NUM = 6
        private const val NL = 7
        private const val NR = 8

        private val ATOMIC_DISPLAYS = setOf(
            "inline-block", "inline-flex", "inline-grid", "inline-table", "inline list-item", "-webkit-inline-box",
        )
        private val ISOLATING = setOf("isolate", "isolate-override", "embed", "bidi-override", "plaintext")

        private val NO_BREAK_BEFORE: Set<Int> = (
            "、。，．・：；？！ー」』）】〕〉》〙〗〟’”ゝゞヽヾぁぃぅぇぉっゃゅょゎゕゖァィゥェォッャュョヮヵヶ々〻‐–〜～" +
                ",.:;?!)]}"
            ).codePointSet()
        private val NO_BREAK_AFTER: Set<Int> = "「『（【〔〈《〘〖〝‘“([{".codePointSet()

        private fun String.codePointSet(): Set<Int> {
            val out = HashSet<Int>()
            var i = 0
            while (i < length) {
                val cp = Character.codePointAt(this, i)
                out += cp
                i += Character.charCount(cp)
            }
            return out
        }
    }
}
