package com.tx24.spicyplayer.lyrics.braccato.css

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** A computed value: its serialization plus typed forms where the property has one. */
internal class CVal(
    val text: String,
    val px: Float = Float.NaN,
    val rgba: Rgba? = null,
    val data: Any? = null,
    /** Recomputes the value for an element that inherits it (currentcolor, unitless line-height). */
    val rebind: ((ComputedStyle) -> CVal)? = null,
)

/** A percentage kept as such. */
internal class Pct(val v: Double)

/** A math expression with percentages, resolved once the basis is known. */
internal class PctCalc(val cv: CV, val emPx: Float)

/** How `line-height` was given. */
sealed class LineHeight {
    object Normal : LineHeight()
    data class Factor(val factor: Float) : LineHeight()
    data class Px(val px: Float) : LineHeight()
}

internal typealias Parse = (List<CV>, ComputedStyle?) -> CVal?

internal class PropDef(val name: String, val inherited: Boolean, val initial: String, val parse: Parse)

internal val DEFAULT_ENV = CssEnv(1000f, 1000f)

internal fun ComputedStyle?.em(): Float = this?.fontPx ?: 16f
internal fun ComputedStyle?.parentEm(): Float = this?.parentFontPx ?: (this?.env?.rootFontPx ?: 16f)
internal fun ComputedStyle?.rootEm(): Float = this?.rootPx ?: 16f
internal fun ComputedStyle?.envOr(): CssEnv = this?.env ?: DEFAULT_ENV
internal fun ComputedStyle?.mctx(em: Float = em(), basis: Double? = null) =
    MathCtx(em.toDouble(), rootEm().toDouble(), envOr(), basis)

internal fun pxVal(v: Double) = CVal(Values.px(v), px = v.toFloat())

internal object Props {
    private val defs = HashMap<String, PropDef>()

    fun get(name: String): PropDef? = defs[name]

    fun generic(name: String) = PropDef(name, name in GENERIC_INHERITED, "", ::textValue)

    /** Whether [name] is a property a browser would recognise (as `@supports` sees it). */
    fun isKnown(name: String) = name in defs || name in GENERIC_INHERITED || name in GENERIC_OTHER

    private val GENERIC_OTHER = setOf(
        "align-items", "align-self", "align-content", "justify-content", "justify-items", "justify-self",
        "place-items", "place-content", "place-self", "flex", "flex-flow", "flex-direction", "flex-wrap", "flex-grow",
        "flex-shrink", "order", "grid", "grid-template", "grid-template-columns", "grid-template-rows",
        "grid-template-areas", "grid-auto-flow", "grid-auto-columns", "grid-auto-rows", "grid-area", "grid-column",
        "grid-row", "grid-column-start", "grid-column-end", "grid-row-start", "grid-row-end", "vertical-align",
        "object-fit", "object-position", "will-change", "contain", "content-visibility", "mix-blend-mode",
        "backface-visibility", "transform-style", "transform-box", "appearance", "-webkit-appearance", "resize",
        "animation", "animation-name", "animation-iteration-count", "animation-direction", "animation-fill-mode",
        "animation-play-state", "animation-composition", "animation-timeline", "animation-range", "mask", "mask-size",
        "mask-position", "mask-repeat", "mask-mode", "mask-composite", "mask-clip", "mask-origin", "-webkit-mask",
        "-webkit-mask-size", "-webkit-mask-position", "-webkit-mask-repeat", "-webkit-mask-composite",
        "background", "background-repeat", "background-clip", "-webkit-background-clip", "background-origin",
        "background-attachment", "background-blend-mode", "aspect-ratio", "scroll-behavior", "scroll-snap-type",
        "scroll-snap-align", "scroll-snap-stop", "overscroll-behavior", "overscroll-behavior-x",
        "overscroll-behavior-y", "touch-action", "text-emphasis", "container", "container-type", "container-name",
        "anchor-name", "position-anchor", "field-sizing", "view-transition-name", "view-transition-class",
        "counter-reset", "counter-increment", "counter-set", "list-style", "columns", "column-count", "column-width",
        "column-rule", "column-rule-width", "column-rule-style", "column-span", "column-fill", "table-layout",
        "shape-outside", "shape-margin", "shape-image-threshold", "-webkit-line-clamp", "line-clamp",
        "-webkit-box-orient", "-webkit-box-align", "-webkit-box-pack", "-webkit-box-flex", "text-box", "text-box-trim",
        "text-box-edge", "hanging-punctuation", "initial-letter", "zoom", "font-palette", "text-spacing-trim",
        "text-autospace", "font-display", "src", "unicode-range", "box-decoration-break", "-webkit-box-decoration-break",
        "image-orientation", "offset", "offset-path", "offset-distance", "offset-rotate", "offset-anchor",
        "scrollbar-width", "scrollbar-color", "scrollbar-gutter", "overflow-anchor", "overflow-clip-margin",
        "contain-intrinsic-size", "contain-intrinsic-width", "contain-intrinsic-height", "clip", "all",
        "vector-effect", "x", "y", "cx", "cy", "r", "rx", "ry", "d", "marker", "marker-start", "marker-mid",
        "marker-end", "mask-type", "lighting-color", "baseline-shift", "alignment-baseline", "buffered-rendering",
        "color-interpolation", "color-interpolation-filters", "color-rendering", "shape-rendering",
        "text-decoration-skip", "text-emphasis-color", "ruby-align", "text-combine-upright", "inset-area",
        "position-area", "position-try", "position-try-fallbacks", "position-visibility", "timeline-scope",
        "scroll-timeline", "view-timeline", "transition", "transition-behavior",
    )

    private val GENERIC_INHERITED = setOf(
        "cursor", "pointer-events", "word-break", "overflow-wrap", "hyphens", "line-break", "quotes",
        "list-style-type", "list-style-position", "list-style-image", "writing-mode", "text-orientation",
        "text-rendering", "-webkit-font-smoothing", "font-variant", "font-variant-ligatures", "font-variant-caps",
        "font-variant-numeric", "font-variant-east-asian", "font-feature-settings", "font-variation-settings",
        "font-kerning", "font-optical-sizing", "font-synthesis", "font-size-adjust", "font-language-override",
        "text-wrap-style", "text-align-last", "text-justify", "text-underline-position", "text-underline-offset",
        "text-decoration-skip-ink", "text-emphasis-style", "text-emphasis-position", "text-size-adjust",
        "-webkit-text-size-adjust", "paint-order", "image-rendering", "ruby-position", "orphans", "widows",
        "color-scheme", "user-select", "-webkit-user-select", "-webkit-text-security", "speak", "visibility",
        "border-collapse", "border-spacing", "caption-side", "empty-cells", "dominant-baseline", "text-anchor",
        "fill-rule", "fill-opacity", "stroke-width", "stroke-opacity", "stroke-linecap", "stroke-linejoin",
        "stroke-dasharray", "stroke-dashoffset", "math-depth", "math-style", "forced-color-adjust",
        "print-color-adjust", "-webkit-print-color-adjust", "interpolate-size", "-webkit-line-break",
        "-webkit-locale", "-webkit-rtl-ordering", "-webkit-tap-highlight-color",
    )

    private fun def(name: String, inherited: Boolean, initial: String, parse: Parse) {
        defs[name] = PropDef(name, inherited, initial, parse)
    }

    private fun kw(name: String, inherited: Boolean, initial: String, vararg words: String) {
        val set = words.toSet() + initial
        def(name, inherited, initial) { cvs, _ ->
            cvs.singleOrNull()?.identName?.lowercase()?.takeIf { it in set }?.let { CVal(it) }
        }
    }

    val SIDES = listOf("top", "right", "bottom", "left")
    val CORNERS = listOf("top-left", "top-right", "bottom-right", "bottom-left")
    val BORDER_STYLES = setOf("none", "hidden", "dotted", "dashed", "solid", "double", "groove", "ridge", "inset", "outset")

    init {
        def("color", true, "canvastext", ::colorOwn)
        for (p in listOf("background-color")) def(p, false, "transparent") { c, s -> colorProp(c, s) }
        for (p in listOf("text-decoration-color", "outline-color", "column-rule-color", "text-emphasis-color-x")) {
            def(p, false, "currentcolor") { c, s -> colorProp(c, s) }
        }
        for (p in listOf("-webkit-text-fill-color", "-webkit-text-stroke-color", "text-emphasis-color")) {
            def(p, true, "currentcolor") { c, s -> colorProp(c, s) }
        }
        def("caret-color", true, "auto") { c, s -> colorProp(c, s, autoIsCurrent = true) }
        def("accent-color", true, "auto") { c, s -> if (c.singleOrNull()?.isIdent("auto") == true) CVal("auto") else colorProp(c, s) }
        def("fill", true, "black") { c, s -> if (c.singleOrNull()?.isIdent("none") == true) CVal("none") else colorProp(c, s) ?: textValue(c, s) }
        def("stroke", true, "none") { c, s -> if (c.singleOrNull()?.isIdent("none") == true) CVal("none") else colorProp(c, s) ?: textValue(c, s) }
        def("stop-color", false, "black") { c, s -> colorProp(c, s) }
        def("flood-color", false, "black") { c, s -> colorProp(c, s) }

        for (side in SIDES) {
            def("border-$side-color", false, "currentcolor") { c, s -> colorProp(c, s) }
            kw("border-$side-style", false, "none", *BORDER_STYLES.toTypedArray())
            def("border-$side-width", false, "medium") { c, s -> borderWidth(c, s, "border-$side-style") }
            def("margin-$side", false, "0px") { c, s -> lengthProp(c, s, allowNeg = true, keywords = setOf("auto")) }
            def("padding-$side", false, "0px") { c, s -> lengthProp(c, s, allowNeg = false) }
            def(side, false, "auto") { c, s -> lengthProp(c, s, allowNeg = true, keywords = setOf("auto")) }
            def("scroll-padding-$side", false, "auto") { c, s -> lengthProp(c, s, allowNeg = false, keywords = setOf("auto")) }
            def("scroll-margin-$side", false, "0px") { c, s -> lengthProp(c, s, allowNeg = true) }
        }
        def("outline-width", false, "medium") { c, s -> borderWidth(c, s, "outline-style") }
        kw("outline-style", false, "none", *(BORDER_STYLES + "auto").toTypedArray())
        def("outline-offset", false, "0px") { c, s -> lengthProp(c, s, allowNeg = true) }
        for (corner in CORNERS) def("border-$corner-radius", false, "0px", ::radius)

        val sizeWords = setOf("auto", "min-content", "max-content", "fit-content", "stretch", "-webkit-fill-available",
            "-webkit-fit-content", "-webkit-min-content", "-webkit-max-content")
        for (p in listOf("width", "height", "min-width", "min-height")) {
            def(p, false, "auto") { c, s -> sizeProp(c, s, sizeWords) }
        }
        for (p in listOf("max-width", "max-height")) {
            def(p, false, "none") { c, s -> sizeProp(c, s, sizeWords - "auto" + "none") }
        }
        for (p in listOf("flex-basis")) def(p, false, "auto") { c, s -> sizeProp(c, s, sizeWords + "content") }
        def("text-indent", true, "0px") { c, s -> lengthProp(c, s, allowNeg = true) }
        def("row-gap", false, "normal") { c, s -> lengthProp(c, s, allowNeg = false, keywords = setOf("normal")) }
        def("column-gap", false, "normal") { c, s -> lengthProp(c, s, allowNeg = false, keywords = setOf("normal")) }
        def("-webkit-text-stroke-width", true, "0px") { c, s -> borderWidth(c, s, null) }

        def("font-size", true, "medium", ::fontSize)
        def("font-weight", true, "normal", ::fontWeight)
        def("font-style", true, "normal", ::fontStyle)
        def("font-family", true, "serif", ::fontFamily)
        def("font-stretch", true, "normal", ::fontStretch)
        def("line-height", true, "normal", ::lineHeight)
        def("letter-spacing", true, "normal") { c, s -> spacing(c, s, normalText = "normal") }
        def("word-spacing", true, "normal") { c, s -> spacing(c, s, normalText = "0px") }
        def("tab-size", true, "8") { c, s ->
            val cv = c.singleOrNull()
            val n = cv?.let { CssMath.eval(it, s.mctx()) }
            if (n != null && n.t == QT.NUMBER && n.v >= 0) CVal(Values.format(n.v)) else lengthProp(c, s, allowNeg = false)?.takeIf { it.data !is Pct }
        }

        kw("text-transform", true, "none", "capitalize", "uppercase", "lowercase", "full-width", "full-size-kana", "math-auto")
        def("text-align", true, "start", ::textAlign)
        kw("direction", true, "ltr", "rtl")
        kw("unicode-bidi", false, "normal", "embed", "isolate", "bidi-override", "isolate-override", "plaintext")
        kw("white-space-collapse", true, "collapse", "preserve", "preserve-breaks", "preserve-spaces", "break-spaces")
        kw("text-wrap-mode", true, "wrap", "nowrap")
        kw("visibility", true, "visible", "hidden", "collapse")
        kw("position", false, "static", "relative", "absolute", "fixed", "sticky")
        kw("float", false, "none", "left", "right", "inline-start", "inline-end")
        kw("clear", false, "none", "left", "right", "both", "inline-start", "inline-end")
        kw("box-sizing", false, "content-box", "border-box")
        kw("isolation", false, "auto", "isolate")
        kw("overflow-x", false, "visible", "hidden", "clip", "scroll", "auto", "overlay")
        kw("overflow-y", false, "visible", "hidden", "clip", "scroll", "auto", "overlay")
        kw("text-decoration-style", false, "solid", "double", "dotted", "dashed", "wavy")
        kw("word-break", true, "normal", "break-all", "keep-all", "break-word", "auto-phrase")
        kw("overflow-wrap", true, "normal", "break-word", "anywhere")
        kw("text-overflow", false, "clip", "ellipsis")
        kw("pointer-events", true, "auto", "none", "visiblepainted", "visiblefill", "visiblestroke", "visible",
            "painted", "fill", "stroke", "all", "bounding-box")
        kw("text-wrap-style", true, "auto", "balance", "pretty", "stable")
        def("display", false, "inline", ::display)
        def("opacity", false, "1", ::opacity)
        def("z-index", false, "auto") { c, s ->
            val cv = c.singleOrNull() ?: return@def null
            if (cv.isIdent("auto")) return@def CVal("auto")
            val q = CssMath.eval(cv, s.mctx()) ?: return@def null
            if (q.t != QT.NUMBER) return@def null
            if (cv is TokCV && !cv.t.isInt) return@def null
            CVal(q.v.roundToLong().toString())
        }
        def("text-decoration-line", false, "none") { c, _ ->
            val words = c.nonWs().map { it.identName?.lowercase() ?: return@def null }
            if (words == listOf("none")) CVal("none")
            else if (words.isNotEmpty() && words.all { it in setOf("underline", "overline", "line-through", "blink", "spelling-error", "grammar-error") } &&
                words.toSet().size == words.size
            ) CVal(words.joinToString(" "))
            else null
        }
        def("text-decoration-thickness", false, "auto") { c, s -> lengthProp(c, s, allowNeg = true, keywords = setOf("auto", "from-font")) }
        def("text-shadow", true, "none", ::textShadow)
        def("transform", false, "none", ::transform)
        val textLengthInitials = mapOf(
            "filter" to "none", "backdrop-filter" to "none", "translate" to "none", "rotate" to "none", "scale" to "none",
            "box-shadow" to "none", "transform-origin" to "50% 50%", "perspective" to "none", "perspective-origin" to "50% 50%",
            "background-position" to "0% 0%", "background-size" to "auto", "clip-path" to "none",
        )
        for ((p, initial) in textLengthInitials) def(p, false, initial, ::textWithLengths)
        def("background-image", false, "none", ::textValue)
        def("mask-image", false, "none", ::textValue)
        def("transition-duration", false, "0s") { c, s -> timeList(c, s, allowNeg = false) }
        def("transition-delay", false, "0s") { c, s -> timeList(c, s, allowNeg = true) }
        def("animation-duration", false, "0s") { c, s -> timeList(c, s, allowNeg = false, auto = true) }
        def("animation-delay", false, "0s") { c, s -> timeList(c, s, allowNeg = true) }
        def("transition-timing-function", false, "ease") { c, s -> timingList(c, s) }
        def("animation-timing-function", false, "ease") { c, s -> timingList(c, s) }
        def("transition-property", false, "all") { c, _ ->
            val parts = c.splitTop().map { it.nonWs().singleOrNull()?.identName ?: return@def null }
            if (parts.size > 1 && parts.any { it.equals("none", true) }) null else CVal(parts.joinToString(", "))
        }
        def("transition-behavior", false, "normal") { c, _ ->
            val parts = c.splitTop().map {
                it.nonWs().singleOrNull()?.identName?.lowercase()?.takeIf { w -> w == "normal" || w == "allow-discrete" } ?: return@def null
            }
            CVal(parts.joinToString(", "))
        }
        def("content", false, "normal", ::textValue)
    }

    // ---- value parsers ----

    fun textValue(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val t = valueText(cvs)
        return if (t.isEmpty()) null else CVal(t)
    }

    /** The colour of the [cv], `currentcolor` being [current]. */
    private fun colorOf(cv: CV, current: Col, s: ComputedStyle?): Col? =
        Colors.parse(cv, ColorCtx(current, s?.dark ?: false))

    private fun colorVal(col: Col): CVal {
        val rgba = Colors.toRgba(col)
        return CVal(Colors.serialize(rgba), rgba = rgba)
    }

    fun colorOwn(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        val current = s?.parentColorCol() ?: Colors.BLACK
        return colorVal(colorOf(cv, current, s) ?: return null)
    }

    fun colorProp(cvs: List<CV>, s: ComputedStyle?, autoIsCurrent: Boolean = false): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        val current = s?.ownColorCol() ?: Colors.BLACK
        val usesCurrent = (autoIsCurrent && cv.isIdent("auto")) || cv.text().contains("currentcolor", ignoreCase = true)
        val col = if (autoIsCurrent && cv.isIdent("auto")) current else colorOf(cv, current, s) ?: return null
        val v = colorVal(col)
        if (!usesCurrent) return v
        return CVal(v.text, rgba = v.rgba, rebind = { child -> colorProp(cvs, child, autoIsCurrent)!! })
    }

    /** A `<length-percentage>` (or keyword); percentages and percentage math kept for later. */
    fun lengthPct(cv: CV, s: ComputedStyle?, em: Float, allowNeg: Boolean): CVal? {
        if (cv is TokCV) {
            val t = cv.t
            return when (t.type) {
                T.NUMBER -> if (t.num == 0.0) pxVal(0.0) else null
                T.PERCENT -> if (!allowNeg && t.num < 0) null else CVal(Values.format(t.num) + "%", data = Pct(t.num))
                T.DIMENSION -> {
                    val q = CssMath.unit(t.num, t.unit.lowercase(), s.mctx(em)) ?: return null
                    if (q.t != QT.LENGTH || (!allowNeg && q.v < 0)) null else pxVal(q.v)
                }
                else -> null
            }
        }
        if (!CssMath.isMath(cv)) return null
        val q = CssMath.eval(cv, s.mctx(em))
        if (q != null) {
            return when (q.t) {
                QT.LENGTH -> pxVal(if (allowNeg) q.v else max(0.0, q.v))
                QT.PERCENT -> CVal(Values.format(if (allowNeg) q.v else max(0.0, q.v)) + "%", data = Pct(q.v))
                else -> null
            }
        }
        val withBasis = CssMath.eval(cv, s.mctx(em, 100.0)) ?: return null
        if (withBasis.t != QT.LENGTH) return null
        return CVal(cv.text(), data = PctCalc(cv, em))
    }

    fun lengthProp(cvs: List<CV>, s: ComputedStyle?, allowNeg: Boolean, keywords: Set<String> = emptySet()): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        cv.identName?.lowercase()?.let { return if (it in keywords) CVal(it) else null }
        return lengthPct(cv, s, s.em(), allowNeg)
    }

    private fun sizeProp(cvs: List<CV>, s: ComputedStyle?, keywords: Set<String>): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        if (cv is FnCV && cv.name == "fit-content") {
            lengthPct(cv.args.trimWs().singleOrNull() ?: return null, s, s.em(), false) ?: return null
            return CVal(cv.text())
        }
        return lengthProp(cvs, s, allowNeg = false, keywords = keywords)
    }

    private fun borderWidth(cvs: List<CV>, s: ComputedStyle?, styleProp: String?): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        val v = when (cv.identName?.lowercase()) {
            "thin" -> pxVal(1.0)
            "medium" -> pxVal(3.0)
            "thick" -> pxVal(5.0)
            null -> lengthPct(cv, s, s.em(), allowNeg = false)?.takeIf { !it.px.isNaN() } ?: return null
            else -> return null
        }
        if (s != null && styleProp != null) {
            val style = s.value(styleProp).text
            if (style == "none" || style == "hidden") return pxVal(0.0)
        }
        return v
    }

    private fun radius(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val items = cvs.nonWs()
        if (items.isEmpty() || items.size > 2) return null
        val vals = items.map { lengthPct(it, s, s.em(), allowNeg = false) ?: return null }
        val text = if (vals.size == 2 && vals[0].text != vals[1].text) "${vals[0].text} ${vals[1].text}" else vals[0].text
        return CVal(text, px = vals[0].px, data = vals[0].data)
    }

    private val FONT_SIZE_KEYWORDS = mapOf(
        "xx-small" to 9f, "x-small" to 10f, "small" to 13f, "medium" to 16f, "large" to 18f,
        "x-large" to 24f, "xx-large" to 32f, "xxx-large" to 48f,
    )

    private fun fontSize(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        val parent = s.parentEm()
        val base = s.envOr().rootFontPx / 16f
        cv.identName?.lowercase()?.let { word ->
            FONT_SIZE_KEYWORDS[word]?.let { return pxVal((it * base).toDouble()) }
            return when (word) {
                "larger" -> pxVal(parent * 1.2)
                "smaller" -> pxVal(parent / 1.2)
                "math" -> pxVal(parent.toDouble())
                else -> null
            }
        }
        if (cv is TokCV && cv.t.type == T.PERCENT) {
            return if (cv.t.num < 0) null else pxVal(parent * cv.t.num / 100)
        }
        if (cv is TokCV && cv.t.type == T.NUMBER) return if (cv.t.num == 0.0) pxVal(0.0) else null
        if (cv is TokCV && cv.t.type != T.DIMENSION) return null
        if (cv is TokCV && (cv.t.num < 0)) return null
        val q = CssMath.eval(cv, s.mctx(parent, parent.toDouble())) ?: return null
        return when (q.t) {
            QT.LENGTH -> pxVal(max(0.0, q.v))
            QT.PERCENT -> pxVal(max(0.0, parent * q.v / 100))
            else -> null
        }
    }

    private fun fontWeight(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        val parentWeight = (s?.parentValue("font-weight")?.data as? Double) ?: 400.0
        val w = when (cv.identName?.lowercase()) {
            "normal" -> 400.0
            "bold" -> 700.0
            "bolder" -> when {
                parentWeight < 350 -> 400.0
                parentWeight < 550 -> 700.0
                parentWeight < 900 -> 900.0
                else -> parentWeight
            }
            "lighter" -> when {
                parentWeight < 100 -> parentWeight
                parentWeight < 550 -> 100.0
                parentWeight < 750 -> 400.0
                else -> 700.0
            }
            null -> {
                val q = CssMath.eval(cv, s.mctx()) ?: return null
                if (q.t != QT.NUMBER) return null
                if (cv is TokCV && (q.v < 1 || q.v > 1000)) return null
                q.v.coerceIn(1.0, 1000.0)
            }
            else -> return null
        }
        return CVal(Values.format(w), data = w)
    }

    private fun fontStyle(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val items = cvs.nonWs()
        val word = items.firstOrNull()?.identName?.lowercase() ?: return null
        return when {
            items.size == 1 && word in setOf("normal", "italic", "oblique") -> CVal(word)
            items.size == 2 && word == "oblique" -> {
                val q = CssMath.eval(items[1], s.mctx())?.takeIf { it.t == QT.ANGLE } ?: return null
                CVal("oblique ${Values.format(q.v)}deg")
            }
            else -> null
        }
    }

    private val STRETCH = mapOf(
        "ultra-condensed" to 50.0, "extra-condensed" to 62.5, "condensed" to 75.0, "semi-condensed" to 87.5,
        "normal" to 100.0, "semi-expanded" to 112.5, "expanded" to 125.0, "extra-expanded" to 150.0, "ultra-expanded" to 200.0,
    )

    private fun fontStretch(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        cv.identName?.lowercase()?.let { w -> return STRETCH[w]?.let { CVal(Values.format(it) + "%") } }
        val q = CssMath.eval(cv, s.mctx())?.takeIf { it.t == QT.PERCENT && it.v >= 0 } ?: return null
        return CVal(Values.format(q.v) + "%")
    }

    /** The families of a `font-family` value, unquoted; null when the list is invalid. */
    fun families(cvs: List<CV>): List<Pair<String, Boolean>>? {
        val out = ArrayList<Pair<String, Boolean>>()
        for (part in cvs.splitTop()) {
            val items = part.nonWs()
            if (items.isEmpty()) return null
            if (items.size == 1 && items[0].tok?.type == T.STRING) {
                out.add(items[0].tok!!.value to true)
                continue
            }
            val words = items.map { it.identName ?: return null }
            out.add(words.joinToString(" ") to false)
        }
        return out
    }

    private fun fontFamily(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val list = families(cvs) ?: return null
        val text = list.joinToString(", ") { (name, quoted) ->
            if (quoted) "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" else name
        }
        return CVal(text, data = list.map { it.first })
    }

    private fun lineHeight(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        if (cv.isIdent("normal")) return CVal("normal", data = LineHeight.Normal)
        val em = s.em()
        val q = when {
            cv is TokCV && cv.t.type == T.NUMBER -> Q(cv.t.num, QT.NUMBER)
            cv is TokCV && cv.t.type == T.PERCENT -> Q(cv.t.num, QT.PERCENT)
            cv is TokCV && cv.t.type == T.DIMENSION -> CssMath.unit(cv.t.num, cv.t.unit.lowercase(), s.mctx(em))
            CssMath.isMath(cv) -> CssMath.eval(cv, s.mctx(em, em.toDouble()))
            else -> null
        } ?: return null
        if (cv is TokCV && q.v < 0) return null
        val v = max(0.0, q.v)
        return when (q.t) {
            QT.NUMBER -> factorLineHeight(v.toFloat(), em)
            QT.PERCENT -> (em * v / 100).let { CVal(Values.px(it), px = it.toFloat(), data = LineHeight.Px(it.toFloat())) }
            QT.LENGTH -> CVal(Values.px(v), px = v.toFloat(), data = LineHeight.Px(v.toFloat()))
            else -> null
        }
    }

    private fun factorLineHeight(factor: Float, em: Float): CVal {
        val px = factor.toDouble() * em
        return CVal(Values.px(px), px = px.toFloat(), data = LineHeight.Factor(factor), rebind = { child -> factorLineHeight(factor, child.fontPx) })
    }

    private fun spacing(cvs: List<CV>, s: ComputedStyle?, normalText: String): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        if (cv.isIdent("normal")) return CVal(normalText, px = 0f)
        val em = s.em()
        if (cv is TokCV && cv.t.type == T.PERCENT) return pxVal(em * cv.t.num / 100)
        val v = lengthPct(cv, s, em, allowNeg = true) ?: return null
        return when (val d = v.data) {
            is Pct -> pxVal(em * d.v / 100)
            is PctCalc -> CssMath.eval(d.cv, s.mctx(em, em.toDouble()))?.let { pxVal(it.v) }
            else -> v
        }
    }

    private fun textAlign(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val word = cvs.singleOrNull()?.identName?.lowercase() ?: return null
        val ok = setOf("start", "end", "left", "right", "center", "justify", "justify-all", "match-parent",
            "-webkit-left", "-webkit-right", "-webkit-center", "-webkit-match-parent", "-webkit-auto")
        if (word !in ok) return null
        if ((word == "match-parent" || word == "-webkit-match-parent") && s != null) {
            val parent = s.parentValue("text-align")?.text ?: "start"
            val rtl = s.parentValue("direction")?.text == "rtl"
            return CVal(when (parent) {
                "start" -> if (rtl) "right" else "left"
                "end" -> if (rtl) "left" else "right"
                else -> parent
            })
        }
        return CVal(word)
    }

    private val DISPLAY_SINGLE = setOf(
        "none", "contents", "block", "inline", "inline-block", "flex", "inline-flex", "grid", "inline-grid", "flow-root",
        "list-item", "table", "inline-table", "table-row", "table-cell", "table-row-group", "table-header-group",
        "table-footer-group", "table-column", "table-column-group", "table-caption", "ruby", "ruby-text", "ruby-base",
        "ruby-text-container", "ruby-base-container", "run-in", "-webkit-box", "-webkit-inline-box", "math",
        "-webkit-flex", "-webkit-inline-flex",
    )

    private fun display(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val words = cvs.nonWs().map { it.identName?.lowercase() ?: return null }
        var d = when (words.size) {
            1 -> words[0].takeIf { it in DISPLAY_SINGLE }?.let {
                when (it) {
                    "-webkit-flex" -> "flex"
                    "-webkit-inline-flex" -> "inline-flex"
                    else -> it
                }
            } ?: return null
            2, 3 -> {
                val set = words.toSet()
                if (set.size != words.size) return null
                val outer = words.firstOrNull { it in setOf("block", "inline", "run-in") } ?: "block"
                val inner = words.firstOrNull { it in setOf("flow", "flow-root", "table", "flex", "grid", "ruby") } ?: "flow"
                val listItem = "list-item" in set
                if (words.any { it !in setOf("block", "inline", "run-in", "flow", "flow-root", "table", "flex", "grid", "ruby", "list-item") }) return null
                when {
                    listItem -> if (outer == "inline") "inline list-item" else "list-item"
                    inner == "flow" -> if (outer == "inline") "inline" else if (outer == "run-in") "run-in" else "block"
                    inner == "flow-root" -> if (outer == "inline") "inline-block" else "flow-root"
                    inner == "ruby" -> if (outer == "inline") "ruby" else "block ruby"
                    else -> if (outer == "inline") "inline-$inner" else inner
                }
            }
            else -> return null
        }
        if (s != null && needsBlockify(s)) d = blockify(d)
        return CVal(d)
    }

    private fun needsBlockify(s: ComputedStyle): Boolean {
        if (s.isRootElement) return true
        val pos = s.value("position").text
        if (pos == "absolute" || pos == "fixed") return true
        if (s.value("float").text != "none") return true
        var p = s.parent
        while (p != null) {
            val pd = p.value("display").text
            if (pd == "contents") {
                p = p.parent
                continue
            }
            return pd in setOf("flex", "inline-flex", "grid", "inline-grid", "-webkit-box", "-webkit-inline-box")
        }
        return false
    }

    private fun blockify(d: String): String = when (d) {
        "inline", "inline-block", "run-in", "ruby", "table-row", "table-cell", "table-row-group", "table-header-group",
        "table-footer-group", "table-column", "table-column-group", "table-caption", "ruby-text", "ruby-base",
        "ruby-text-container", "ruby-base-container", "math" -> "block"
        "inline-flex" -> "flex"
        "inline-grid" -> "grid"
        "inline-table" -> "table"
        "-webkit-inline-box" -> "-webkit-box"
        "inline list-item" -> "list-item"
        else -> d
    }

    private fun opacity(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val cv = cvs.singleOrNull() ?: return null
        val q = CssMath.eval(cv, s.mctx()) ?: return null
        val v = when (q.t) {
            QT.NUMBER -> q.v
            QT.PERCENT -> q.v / 100
            else -> return null
        }.coerceIn(0.0, 1.0)
        return CVal(Values.format(v), data = v)
    }

    private class Shadow(val color: Rgba, val current: Boolean, val x: Double, val y: Double, val blur: Double)

    private fun textShadow(cvs: List<CV>, s: ComputedStyle?): CVal? {
        if (cvs.singleOrNull()?.isIdent("none") == true) return CVal("none")
        val own = s?.ownColorCol() ?: Colors.BLACK
        val shadows = ArrayList<Shadow>()
        for (part in cvs.splitTop()) {
            val items = part.nonWs()
            var color: Rgba? = null
            var current = true
            val lengths = ArrayList<Double>()
            var lengthsDone = false
            for (cv in items) {
                val len = lengthPct(cv, s, s.em(), allowNeg = true)?.takeIf { !it.px.isNaN() }
                if (len != null) {
                    if (lengthsDone || lengths.size == 3) return null
                    lengths.add(len.px.toDouble())
                    continue
                }
                if (lengths.isNotEmpty()) lengthsDone = true
                if (color != null) return null
                val col = colorOf(cv, own, s) ?: return null
                current = cv.text().contains("currentcolor", ignoreCase = true)
                color = Colors.toRgba(col)
            }
            if (lengths.size !in 2..3) return null
            if (lengths.size == 3 && lengths[2] < 0) return null
            shadows.add(Shadow(color ?: Colors.toRgba(own), color == null || current, lengths[0], lengths[1], lengths.getOrElse(2) { 0.0 }))
        }
        val text = shadows.joinToString(", ") {
            "${Colors.serialize(it.color)} ${Values.px(it.x)} ${Values.px(it.y)} ${Values.px(it.blur)}"
        }
        val rebind: ((ComputedStyle) -> CVal)? = if (shadows.any { it.current }) {
            { child ->
                val c = Colors.toRgba(child.ownColorCol())
                CVal(shadows.joinToString(", ") {
                    "${Colors.serialize(if (it.current) c else it.color)} ${Values.px(it.x)} ${Values.px(it.y)} ${Values.px(it.blur)}"
                })
            }
        } else null
        return CVal(text, rebind = rebind)
    }

    /** Text with every absolute or font-relative length converted to px. */
    private fun textWithLengths(cvs: List<CV>, s: ComputedStyle?): CVal? {
        if (cvs.isEmpty()) return null
        val sb = StringBuilder()
        fun walk(list: List<CV>) {
            for (cv in list) {
                when (cv) {
                    is TokCV -> {
                        val t = cv.t
                        if (t.type == T.DIMENSION) {
                            val q = CssMath.unit(t.num, t.unit.lowercase(), s.mctx())
                            if (q != null && q.t == QT.LENGTH) {
                                sb.append(Values.px(q.v))
                                continue
                            }
                        }
                        appendCv(cv, sb)
                    }
                    is FnCV -> {
                        if (CssMath.isMath(cv)) {
                            val q = CssMath.eval(cv, s.mctx())
                            if (q != null && q.t == QT.LENGTH) {
                                sb.append(Values.px(q.v))
                                continue
                            }
                        }
                        sb.append(cv.rawName).append('(')
                        walk(cv.args)
                        sb.append(')')
                    }
                    is BlockCV -> appendCv(cv, sb)
                }
            }
        }
        walk(cvs)
        return CVal(sb.toString().trim())
    }

    private fun timeList(cvs: List<CV>, s: ComputedStyle?, allowNeg: Boolean, auto: Boolean = false): CVal? {
        val out = ArrayList<String>()
        val secs = ArrayList<Double>()
        for (part in cvs.splitTop()) {
            val cv = part.nonWs().singleOrNull() ?: return null
            if (auto && cv.isIdent("auto")) {
                out.add("auto")
                secs.add(0.0)
                continue
            }
            val q = CssMath.eval(cv, s.mctx())?.takeIf { it.t == QT.TIME } ?: return null
            if (!allowNeg && q.v < 0 && cv is TokCV) return null
            val v = if (allowNeg) q.v else max(0.0, q.v)
            out.add(Values.format(v) + "s")
            secs.add(v)
        }
        return CVal(out.joinToString(", "), data = secs)
    }

    /** A single easing function serialized, or null. */
    fun timing(cv: CV, s: ComputedStyle?): String? {
        cv.identName?.lowercase()?.let {
            return when (it) {
                "ease", "linear", "ease-in", "ease-out", "ease-in-out" -> it
                "step-start" -> "steps(1, start)"
                "step-end" -> "steps(1)"
                else -> null
            }
        }
        if (cv !is FnCV) return null
        val args = cv.args.splitTop().map { it.trimWs() }
        return when (cv.name) {
            "cubic-bezier" -> {
                if (args.size != 4) return null
                val n = args.map { a -> CssMath.eval(a.singleOrNull() ?: return null, s.mctx())?.takeIf { it.t == QT.NUMBER }?.v ?: return null }
                if (n[0] !in 0.0..1.0 || n[2] !in 0.0..1.0) return null
                "cubic-bezier(${n.joinToString(", ") { Values.format(it) }})"
            }
            "steps" -> {
                if (args.isEmpty() || args.size > 2) return null
                val count = CssMath.eval(args[0].singleOrNull() ?: return null, s.mctx())?.takeIf { it.t == QT.NUMBER }?.v ?: return null
                val pos = if (args.size == 2) args[1].singleOrNull()?.identName?.lowercase() ?: return null else "end"
                if (pos !in setOf("start", "end", "jump-start", "jump-end", "jump-none", "jump-both")) return null
                val n = count.roundToLong()
                if (n < 1 || (pos == "jump-none" && n < 2)) return null
                if (pos == "end" || pos == "jump-end") "steps($n)" else "steps($n, $pos)"
            }
            "linear" -> if (args.isEmpty() || args.any { it.isEmpty() }) null else "linear(" + args.joinToString(", ") { valueText(it) } + ")"
            else -> null
        }
    }

    private fun timingList(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val parts = cvs.splitTop().map { timing(it.nonWs().singleOrNull() ?: return null, s) ?: return null }
        return CVal(parts.joinToString(", "))
    }

    // ---- transforms ----

    private fun transform(cvs: List<CV>, s: ComputedStyle?): CVal? {
        val items = cvs.nonWs()
        if (items.singleOrNull()?.isIdent("none") == true) return CVal("none")
        if (items.isEmpty() || items.any { it !is FnCV }) return null
        var m = identity()
        var resolvable = true
        for (f in items.map { it as FnCV }) {
            val step = transformFunction(f, s) ?: run {
                if (!validTransform(f)) return null
                resolvable = false
                identity()
            }
            m = multiply(m, step)
        }
        if (!resolvable) return textWithLengths(cvs, s)
        return CVal(serializeMatrix(m), data = m)
    }

    private val TRANSFORM_FUNCTIONS = setOf(
        "matrix", "matrix3d", "translate", "translatex", "translatey", "translatez", "translate3d", "scale", "scalex",
        "scaley", "scalez", "scale3d", "rotate", "rotatex", "rotatey", "rotatez", "rotate3d", "skew", "skewx", "skewy",
        "perspective",
    )

    private fun validTransform(f: FnCV) = f.name in TRANSFORM_FUNCTIONS

    private fun identity() = DoubleArray(16).also { it[0] = 1.0; it[5] = 1.0; it[10] = 1.0; it[15] = 1.0 }

    private fun multiply(a: DoubleArray, b: DoubleArray): DoubleArray {
        val out = DoubleArray(16)
        for (c in 0..3) for (r in 0..3) {
            var sum = 0.0
            for (k in 0..3) sum += a[k * 4 + r] * b[c * 4 + k]
            out[c * 4 + r] = sum
        }
        return out
    }

    private fun transformFunction(f: FnCV, s: ComputedStyle?): DoubleArray? {
        val args = f.args.splitTop().map { it.trimWs().singleOrNull() ?: return null }
        fun len(cv: CV): Double? {
            val v = lengthPct(cv, s, s.em(), allowNeg = true) ?: return null
            return if (v.px.isNaN()) null else v.px.toDouble()
        }
        fun num(cv: CV): Double? {
            val q = CssMath.eval(cv, s.mctx()) ?: return null
            return when (q.t) {
                QT.NUMBER -> q.v
                QT.PERCENT -> q.v / 100
                else -> null
            }
        }
        fun ang(cv: CV): Double? {
            if (cv is TokCV && cv.t.type == T.NUMBER && cv.t.num == 0.0) return 0.0
            val q = CssMath.eval(cv, s.mctx())?.takeIf { it.t == QT.ANGLE } ?: return null
            return q.v * PI / 180
        }
        val m = identity()
        when (f.name) {
            "translate" -> {
                if (args.isEmpty() || args.size > 2) return null
                m[12] = len(args[0]) ?: return null
                if (args.size == 2) m[13] = len(args[1]) ?: return null
            }
            "translatex" -> m[12] = len(args.singleOrNull() ?: return null) ?: return null
            "translatey" -> m[13] = len(args.singleOrNull() ?: return null) ?: return null
            "translatez" -> m[14] = len(args.singleOrNull() ?: return null) ?: return null
            "translate3d" -> {
                if (args.size != 3) return null
                m[12] = len(args[0]) ?: return null
                m[13] = len(args[1]) ?: return null
                m[14] = len(args[2]) ?: return null
            }
            "scale" -> {
                if (args.isEmpty() || args.size > 2) return null
                m[0] = num(args[0]) ?: return null
                m[5] = if (args.size == 2) num(args[1]) ?: return null else m[0]
            }
            "scalex" -> m[0] = num(args.singleOrNull() ?: return null) ?: return null
            "scaley" -> m[5] = num(args.singleOrNull() ?: return null) ?: return null
            "scalez" -> m[10] = num(args.singleOrNull() ?: return null) ?: return null
            "scale3d" -> {
                if (args.size != 3) return null
                m[0] = num(args[0]) ?: return null
                m[5] = num(args[1]) ?: return null
                m[10] = num(args[2]) ?: return null
            }
            "rotate", "rotatez" -> {
                val a = ang(args.singleOrNull() ?: return null) ?: return null
                m[0] = cos(a); m[1] = sin(a); m[4] = -sin(a); m[5] = cos(a)
            }
            "rotatex" -> {
                val a = ang(args.singleOrNull() ?: return null) ?: return null
                m[5] = cos(a); m[6] = sin(a); m[9] = -sin(a); m[10] = cos(a)
            }
            "rotatey" -> {
                val a = ang(args.singleOrNull() ?: return null) ?: return null
                m[0] = cos(a); m[2] = -sin(a); m[8] = sin(a); m[10] = cos(a)
            }
            "rotate3d" -> {
                if (args.size != 4) return null
                var x = num(args[0]) ?: return null
                var y = num(args[1]) ?: return null
                var z = num(args[2]) ?: return null
                val a = ang(args[3]) ?: return null
                val l = sqrt(x * x + y * y + z * z)
                if (l == 0.0) return m
                x /= l; y /= l; z /= l
                val c = cos(a)
                val sn = sin(a)
                val t = 1 - c
                m[0] = t * x * x + c; m[1] = t * x * y + sn * z; m[2] = t * x * z - sn * y
                m[4] = t * x * y - sn * z; m[5] = t * y * y + c; m[6] = t * y * z + sn * x
                m[8] = t * x * z + sn * y; m[9] = t * y * z - sn * x; m[10] = t * z * z + c
            }
            "skew" -> {
                if (args.isEmpty() || args.size > 2) return null
                m[4] = tan(ang(args[0]) ?: return null)
                if (args.size == 2) m[1] = tan(ang(args[1]) ?: return null)
            }
            "skewx" -> m[4] = tan(ang(args.singleOrNull() ?: return null) ?: return null)
            "skewy" -> m[1] = tan(ang(args.singleOrNull() ?: return null) ?: return null)
            "matrix" -> {
                if (args.size != 6) return null
                val v = args.map { a -> CssMath.eval(a, s.mctx())?.takeIf { it.t == QT.NUMBER }?.v ?: return null }
                m[0] = v[0]; m[1] = v[1]; m[4] = v[2]; m[5] = v[3]; m[12] = v[4]; m[13] = v[5]
            }
            "matrix3d" -> {
                if (args.size != 16) return null
                val v = args.map { a -> CssMath.eval(a, s.mctx())?.takeIf { it.t == QT.NUMBER }?.v ?: return null }
                for (k in 0..15) m[k] = v[k]
            }
            "perspective" -> {
                val a = args.singleOrNull() ?: return null
                if (a.isIdent("none")) return m
                val d = len(a) ?: return null
                if (d < 0) return null
                m[11] = -1 / max(d, 1.0)
            }
            else -> return null
        }
        return m
    }

    private fun serializeMatrix(m: DoubleArray): String {
        val is2d = m[2] == 0.0 && m[3] == 0.0 && m[6] == 0.0 && m[7] == 0.0 && m[8] == 0.0 && m[9] == 0.0 &&
            m[11] == 0.0 && m[14] == 0.0 && m[10] == 1.0 && m[15] == 1.0
        return if (is2d) {
            "matrix(${listOf(m[0], m[1], m[4], m[5], m[12], m[13]).joinToString(", ") { Values.format(it) }})"
        } else {
            "matrix3d(${m.joinToString(", ") { Values.format(it) }})"
        }
    }
}
