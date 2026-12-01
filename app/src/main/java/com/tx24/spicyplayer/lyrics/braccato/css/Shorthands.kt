package com.tx24.spicyplayer.lyrics.braccato.css

/** Flow-relative longhands and the physical ones they stand for in horizontal writing. */
internal object Logical {
    private val SIDE_PREFIXES = listOf("margin", "padding", "inset", "scroll-padding", "scroll-margin")
    private val LOGICAL_SIDES = listOf("inline-start", "inline-end", "block-start", "block-end")
    private val SIZES = mapOf(
        "inline-size" to "width", "block-size" to "height", "min-inline-size" to "min-width",
        "max-inline-size" to "max-width", "min-block-size" to "min-height", "max-block-size" to "max-height",
    )

    val ALL: List<String> = buildList {
        for (p in SIDE_PREFIXES) for (s in LOGICAL_SIDES) add("$p-$s")
        for (s in LOGICAL_SIDES) for (k in listOf("width", "style", "color")) add("border-$s-$k")
        for (a in listOf("start", "end")) for (b in listOf("start", "end")) add("border-$a-$b-radius")
        addAll(SIZES.keys)
    }
    private val ALL_SET = ALL.toSet()

    fun isLogical(name: String) = name in ALL_SET

    private fun side(logical: String, rtl: Boolean): String = when (logical) {
        "block-start" -> "top"
        "block-end" -> "bottom"
        "inline-start" -> if (rtl) "right" else "left"
        else -> if (rtl) "left" else "right"
    }

    /** The physical longhand [name] maps to, or null when it is not flow-relative. */
    fun physical(name: String, rtl: Boolean): String? {
        if (name !in ALL_SET) return null
        SIZES[name]?.let { return it }
        if (name.endsWith("-radius")) {
            val parts = name.removePrefix("border-").removeSuffix("-radius").split('-')
            val v = if (parts[0] == "start") "top" else "bottom"
            val h = if ((parts[1] == "start") != rtl) "left" else "right"
            return "border-$v-$h-radius"
        }
        if (name.startsWith("border-")) {
            val rest = name.removePrefix("border-")
            val suffix = rest.substringAfterLast('-')
            val logical = rest.removeSuffix("-$suffix")
            return "border-${side(logical, rtl)}-$suffix"
        }
        for (p in SIDE_PREFIXES) {
            if (name.startsWith("$p-")) {
                val s = side(name.removePrefix("$p-"), rtl)
                return if (p == "inset") s else "$p-$s"
            }
        }
        return null
    }

    private val LTR_SOURCES = ALL.groupBy { physical(it, false)!! }
    private val RTL_SOURCES = ALL.groupBy { physical(it, true)!! }

    /** The flow-relative longhands that map onto [physical]. */
    fun sources(physical: String, rtl: Boolean): List<String> = (if (rtl) RTL_SOURCES else LTR_SOURCES)[physical] ?: emptyList()
}

/** Expands declarations into longhands, validating them the way a parser would. */
internal object Declarations {
    val WIDE = setOf("inherit", "initial", "unset", "revert", "revert-layer")

    private val ALIASES = mapOf(
        "word-wrap" to "overflow-wrap", "-webkit-transform" to "transform", "-webkit-transform-origin" to "transform-origin",
        "-webkit-filter" to "filter", "-webkit-backdrop-filter" to "backdrop-filter", "-webkit-transition" to "transition",
        "-webkit-transition-duration" to "transition-duration", "-webkit-transition-delay" to "transition-delay",
        "-webkit-transition-timing-function" to "transition-timing-function", "-webkit-transition-property" to "transition-property",
        "-webkit-box-shadow" to "box-shadow", "-webkit-user-select" to "user-select", "-webkit-mask-image" to "mask-image",
        "grid-gap" to "gap", "grid-row-gap" to "row-gap", "grid-column-gap" to "column-gap",
        "-webkit-border-radius" to "border-radius", "-webkit-box-sizing" to "box-sizing", "-webkit-animation" to "animation",
        "-webkit-animation-duration" to "animation-duration", "-webkit-animation-delay" to "animation-delay",
        "-webkit-animation-timing-function" to "animation-timing-function",
    )

    private val S = Props.SIDES

    val SHORTHANDS: Map<String, List<String>> = buildMap {
        put("margin", S.map { "margin-$it" })
        put("padding", S.map { "padding-$it" })
        put("inset", S)
        put("scroll-padding", S.map { "scroll-padding-$it" })
        put("scroll-margin", S.map { "scroll-margin-$it" })
        for (k in listOf("width", "style", "color")) put("border-$k", S.map { "border-$it-$k" })
        for (p in listOf("margin", "padding", "inset", "scroll-padding", "scroll-margin")) {
            for (axis in listOf("inline", "block")) put("$p-$axis", listOf("$p-$axis-start", "$p-$axis-end"))
        }
        for (axis in listOf("inline", "block")) for (k in listOf("width", "style", "color")) {
            put("border-$axis-$k", listOf("border-$axis-start-$k", "border-$axis-end-$k"))
        }
        val sides = S + listOf("inline-start", "inline-end", "block-start", "block-end")
        for (side in sides) put("border-$side", listOf("border-$side-width", "border-$side-style", "border-$side-color"))
        put("border", S.flatMap { listOf("border-$it-width", "border-$it-style", "border-$it-color") })
        for (axis in listOf("inline", "block")) {
            put("border-$axis", listOf("start", "end").flatMap { e -> listOf("width", "style", "color").map { "border-$axis-$e-$it" } })
        }
        put("border-radius", Props.CORNERS.map { "border-$it-radius" })
        put("outline", listOf("outline-width", "outline-style", "outline-color"))
        put("background", listOf("background-color", "background-image"))
        put("font", listOf("font-style", "font-variant", "font-weight", "font-stretch", "font-size", "line-height", "font-family"))
        put("transition", listOf("transition-property", "transition-duration", "transition-timing-function", "transition-delay", "transition-behavior"))
        put("white-space", listOf("white-space-collapse", "text-wrap-mode"))
        put("text-wrap", listOf("text-wrap-mode", "text-wrap-style"))
        put("text-decoration", listOf("text-decoration-line", "text-decoration-style", "text-decoration-color", "text-decoration-thickness"))
        put("overflow", listOf("overflow-x", "overflow-y"))
        put("-webkit-text-stroke", listOf("-webkit-text-stroke-width", "-webkit-text-stroke-color"))
        put("gap", listOf("row-gap", "column-gap"))
    }

    fun canonical(name: String): String = ALIASES[name] ?: name

    /** The definition a longhand is validated and computed with. */
    fun defFor(name: String): PropDef? = Props.get(Logical.physical(name, false) ?: name)

    fun expand(rawName: String, cvs: List<CV>, important: Boolean): List<Declaration> {
        val value = cvs.trimWs()
        val text = valueText(value)
        if (rawName.startsWith("--")) return listOf(Declaration(rawName, text, important))
        if (value.isEmpty()) return emptyList()
        val name = canonical(rawName)
        val longhands = SHORTHANDS[name]
        val wide = value.singleOrNull()?.identName?.lowercase()?.takeIf { it in WIDE }
        if (wide != null) {
            return (longhands ?: listOf(name)).map { Declaration(it, wide, important) }
        }
        if (name == "all") {
            return if (hasSubstitution(value)) listOf(Declaration("all", text, important)) else emptyList()
        }
        if (hasSubstitution(value)) {
            return longhands?.map { Declaration(it, text, important, shorthand = name) } ?: listOf(Declaration(name, text, important))
        }
        if (longhands != null) {
            val pairs = expandShorthand(name, value) ?: return emptyList()
            for ((lh, v) in pairs) if (!valid(lh, v)) return emptyList()
            return pairs.map { (lh, v) -> Declaration(lh, v, important) }
        }
        if (!valid(name, text)) return emptyList()
        return listOf(Declaration(name, text, important))
    }

    private fun valid(name: String, text: String): Boolean {
        if (text.lowercase() in WIDE) return true
        val def = defFor(name) ?: return true
        return def.parse(parseComponents(text).trimWs(), null) != null
    }

    /** Longhand texts for a shorthand value with no `var()` in it; null when it does not parse. */
    fun expandShorthand(name: String, cvs: List<CV>): List<Pair<String, String>>? {
        val longhands = SHORTHANDS[name] ?: return null
        val items = cvs.nonWs()
        return when (name) {
            "margin", "padding", "inset", "scroll-padding", "scroll-margin", "border-width", "border-style", "border-color" ->
                box4(items)?.let { longhands.zip(it) }
            "border-radius" -> radius(cvs)?.let { longhands.zip(it) }
            "border" -> borderParts(items)?.let { (w, s, c) -> S.flatMap { listOf("border-$it-width" to w, "border-$it-style" to s, "border-$it-color" to c) } }
            "outline" -> outline(items)?.let { longhands.zip(it) }
            "background" -> background(cvs)?.let { longhands.zip(it) }
            "font" -> font(cvs)?.let { longhands.zip(it) }
            "transition" -> transition(cvs)?.let { longhands.zip(it) }
            "white-space" -> whiteSpace(items)?.let { longhands.zip(it) }
            "text-wrap" -> textWrap(items)?.let { longhands.zip(it) }
            "text-decoration" -> textDecoration(items)?.let { longhands.zip(it) }
            "overflow" -> {
                if (items.isEmpty() || items.size > 2) null
                else listOf("overflow-x" to items[0].text(), "overflow-y" to items.last().text())
            }
            "-webkit-text-stroke" -> stroke(items)?.let { longhands.zip(it) }
            "gap" -> {
                if (items.isEmpty() || items.size > 2) null
                else listOf("row-gap" to items[0].text(), "column-gap" to items.last().text())
            }
            else -> when {
                name.startsWith("border-") && longhands.size == 3 -> borderParts(items)?.toList()?.let { longhands.zip(it) }
                name.startsWith("border-") && longhands.size == 6 ->
                    borderParts(items)?.toList()?.let { p -> longhands.zip(p + p) }
                longhands.size == 2 -> {
                    if (items.isEmpty() || items.size > 2) null
                    else longhands.zip(listOf(items[0].text(), items.last().text()))
                }
                else -> null
            }
        }
    }

    private fun box4(items: List<CV>): List<String>? {
        val t = items.map { it.text() }
        return when (t.size) {
            1 -> listOf(t[0], t[0], t[0], t[0])
            2 -> listOf(t[0], t[1], t[0], t[1])
            3 -> listOf(t[0], t[1], t[2], t[1])
            4 -> t
            else -> null
        }
    }

    private fun radius(cvs: List<CV>): List<String>? {
        val parts = cvs.nonWs()
        val slash = parts.indexOfFirst { it.isDelim('/') }
        val h = box4((if (slash >= 0) parts.subList(0, slash) else parts).let { swapCorners(it) } ?: return null) ?: return null
        val v = if (slash >= 0) box4(swapCorners(parts.subList(slash + 1, parts.size)) ?: return null) ?: return null else h
        return h.indices.map { if (h[it] == v[it]) h[it] else "${h[it]} ${v[it]}" }
    }

    /** Radius lists go top-left, top-right, bottom-right, bottom-left: the box4 order already. */
    private fun swapCorners(items: List<CV>): List<CV>? = items.takeIf { it.isNotEmpty() && it.size <= 4 }

    private fun isWidth(cv: CV) = Props.get("border-top-width")!!.parse(listOf(cv), null) != null
    private fun isColor(cv: CV) = Props.colorProp(listOf(cv), null) != null

    private fun borderParts(items: List<CV>): Triple<String, String, String>? {
        if (items.isEmpty() || items.size > 3) return null
        var w: String? = null
        var s: String? = null
        var c: String? = null
        for (cv in items) {
            val id = cv.identName?.lowercase()
            when {
                s == null && id != null && id in Props.BORDER_STYLES -> s = id
                w == null && isWidth(cv) -> w = cv.text()
                c == null && isColor(cv) -> c = cv.text()
                else -> return null
            }
        }
        return Triple(w ?: "medium", s ?: "none", c ?: "currentcolor")
    }

    private fun outline(items: List<CV>): List<String>? {
        if (items.isEmpty() || items.size > 3) return null
        var w: String? = null
        var s: String? = null
        var c: String? = null
        for (cv in items) {
            val id = cv.identName?.lowercase()
            when {
                s == null && id != null && (id in Props.BORDER_STYLES || id == "auto") -> s = id
                w == null && isWidth(cv) -> w = cv.text()
                c == null && isColor(cv) -> c = cv.text()
                else -> return null
            }
        }
        return listOf(w ?: "medium", s ?: "none", c ?: "currentcolor")
    }

    private val IMAGE_FUNCTIONS = setOf(
        "url", "linear-gradient", "radial-gradient", "conic-gradient", "repeating-linear-gradient",
        "repeating-radial-gradient", "repeating-conic-gradient", "image-set", "-webkit-image-set", "cross-fade",
        "-webkit-cross-fade", "element", "image", "-webkit-linear-gradient", "-webkit-radial-gradient", "-webkit-gradient",
        "paint", "light-dark",
    )

    private fun background(cvs: List<CV>): List<String>? {
        val layers = cvs.splitTop()
        var color = "transparent"
        val images = ArrayList<String>()
        for ((index, layer) in layers.withIndex()) {
            val items = layer.nonWs()
            if (items.isEmpty()) return null
            var image = "none"
            for (cv in items) {
                val isImage = (cv is FnCV && cv.name in IMAGE_FUNCTIONS && !(cv.name == "light-dark" && isColor(cv))) ||
                    (cv is TokCV && cv.t.type == T.URL)
                when {
                    isImage -> image = cv.text()
                    cv.isIdent("none") -> image = "none"
                    index == layers.size - 1 && isColor(cv) -> color = cv.text()
                    cv is TokCV && (cv.t.type == T.IDENT || cv.t.type == T.PERCENT || cv.t.type == T.DIMENSION ||
                        cv.t.type == T.NUMBER || cv.t.isDelim('/')) -> {}
                    CssMath.isMath(cv) -> {}
                    else -> return null
                }
            }
            images.add(image)
        }
        return listOf(color, images.joinToString(", "))
    }

    private val SYSTEM_FONTS = setOf("caption", "icon", "menu", "message-box", "small-caption", "status-bar")
    private val STRETCH_WORDS = setOf(
        "ultra-condensed", "extra-condensed", "condensed", "semi-condensed", "semi-expanded", "expanded",
        "extra-expanded", "ultra-expanded",
    )

    private fun font(cvs: List<CV>): List<String>? {
        val idx = cvs.indices.filter { !cvs[it].isWs }
        val items = idx.map { cvs[it] }
        if (items.isEmpty()) return null
        if (items.size == 1 && items[0].identName?.lowercase() in SYSTEM_FONTS) {
            return listOf("normal", "normal", "normal", "normal", "13.3333px", "normal", "system-ui")
        }
        var style = "normal"
        var variant = "normal"
        var weight = "normal"
        var stretch = "normal"
        var i = 0
        var count = 0
        while (i < items.size && count < 4) {
            val cv = items[i]
            val id = cv.identName?.lowercase()
            when {
                id == "normal" -> {}
                id == "italic" -> style = "italic"
                id == "oblique" -> {
                    style = "oblique"
                    val next = items.getOrNull(i + 1)
                    if (next != null && next.tok?.type == T.DIMENSION && CssMath.eval(next, MathCtx())?.t == QT.ANGLE) {
                        style = "oblique ${next.text()}"
                        i++
                    }
                }
                id == "small-caps" -> variant = "small-caps"
                id == "bold" || id == "bolder" || id == "lighter" -> weight = id
                id != null && id in STRETCH_WORDS -> stretch = id
                id == null && i + 1 < items.size && Props.get("font-weight")!!.parse(listOf(cv), null) != null &&
                    (cv.tok?.type == T.NUMBER || CssMath.eval(cv, MathCtx())?.t == QT.NUMBER) -> weight = cv.text()
                else -> break
            }
            i++
            count++
        }
        val sizeCv = items.getOrNull(i) ?: return null
        if (Props.get("font-size")!!.parse(listOf(sizeCv), null) == null) return null
        val size = sizeCv.text()
        i++
        var lineHeight = "normal"
        if (items.getOrNull(i)?.isDelim('/') == true) {
            val lh = items.getOrNull(i + 1) ?: return null
            if (Props.get("line-height")!!.parse(listOf(lh), null) == null) return null
            lineHeight = lh.text()
            i += 2
        }
        if (i >= items.size) return null
        val family = valueText(cvs.subList(idx[i], cvs.size))
        if (Props.families(parseComponents(family).trimWs()) == null) return null
        return listOf(style, variant, weight, stretch, size, lineHeight, family)
    }

    private fun transition(cvs: List<CV>): List<String>? {
        val singles = cvs.splitTop()
        val props = ArrayList<String>()
        val durations = ArrayList<String>()
        val timings = ArrayList<String>()
        val delays = ArrayList<String>()
        val behaviors = ArrayList<String>()
        for (single in singles) {
            val items = single.nonWs()
            if (items.isEmpty()) return null
            var prop: String? = null
            var duration: String? = null
            var timing: String? = null
            var delay: String? = null
            var behavior: String? = null
            for (cv in items) {
                val q = if (cv.tok?.type == T.DIMENSION || CssMath.isMath(cv)) CssMath.eval(cv, MathCtx()) else null
                val id = cv.identName?.lowercase()
                when {
                    q != null && q.t == QT.TIME -> when {
                        duration == null -> duration = cv.text()
                        delay == null -> delay = cv.text()
                        else -> return null
                    }
                    timing == null && Props.timing(cv, null) != null -> timing = cv.text()
                    behavior == null && (id == "normal" || id == "allow-discrete") -> behavior = id
                    prop == null && id != null -> {
                        if (id == "none" && singles.size > 1) return null
                        prop = cv.identName
                    }
                    else -> return null
                }
            }
            props.add(prop ?: "all")
            durations.add(duration ?: "0s")
            timings.add(timing ?: "ease")
            delays.add(delay ?: "0s")
            behaviors.add(behavior ?: "normal")
        }
        return listOf(props, durations, timings, delays, behaviors).map { it.joinToString(", ") }
    }

    private fun whiteSpace(items: List<CV>): List<String>? {
        val words = items.map { it.identName?.lowercase() ?: return null }
        if (words.size == 1) {
            when (words[0]) {
                "normal" -> return listOf("collapse", "wrap")
                "pre" -> return listOf("preserve", "nowrap")
                "pre-wrap" -> return listOf("preserve", "wrap")
                "pre-line" -> return listOf("preserve-breaks", "wrap")
                "nowrap" -> return listOf("collapse", "nowrap")
                "break-spaces" -> return listOf("break-spaces", "wrap")
            }
        }
        var collapse: String? = null
        var mode: String? = null
        for (w in words) {
            when {
                collapse == null && w in setOf("collapse", "preserve", "preserve-breaks", "preserve-spaces", "break-spaces") -> collapse = w
                mode == null && (w == "wrap" || w == "nowrap") -> mode = w
                else -> return null
            }
        }
        if (words.isEmpty()) return null
        return listOf(collapse ?: "collapse", mode ?: "wrap")
    }

    private fun textWrap(items: List<CV>): List<String>? {
        var mode: String? = null
        var style: String? = null
        if (items.isEmpty() || items.size > 2) return null
        for (cv in items) {
            val w = cv.identName?.lowercase() ?: return null
            when {
                mode == null && (w == "wrap" || w == "nowrap") -> mode = w
                style == null && w in setOf("auto", "balance", "pretty", "stable") -> style = w
                else -> return null
            }
        }
        return listOf(mode ?: "wrap", style ?: "auto")
    }

    private fun textDecoration(items: List<CV>): List<String>? {
        if (items.isEmpty()) return null
        val lines = ArrayList<String>()
        var style: String? = null
        var color: String? = null
        var thickness: String? = null
        val lineWords = setOf("underline", "overline", "line-through", "blink", "spelling-error", "grammar-error")
        for (cv in items) {
            val id = cv.identName?.lowercase()
            when {
                id == "none" && lines.isEmpty() -> lines.add("none")
                id != null && id in lineWords && "none" !in lines && id !in lines -> lines.add(id)
                style == null && id != null && id in setOf("solid", "double", "dotted", "dashed", "wavy") -> style = id
                thickness == null && (id == "auto" || id == "from-font" ||
                    Props.lengthProp(listOf(cv), null, allowNeg = true) != null) -> thickness = cv.text()
                color == null && isColor(cv) -> color = cv.text()
                else -> return null
            }
        }
        return listOf(
            if (lines.isEmpty()) "none" else lines.joinToString(" "),
            style ?: "solid",
            color ?: "currentcolor",
            thickness ?: "auto",
        )
    }

    private fun stroke(items: List<CV>): List<String>? {
        if (items.isEmpty() || items.size > 2) return null
        var w: String? = null
        var c: String? = null
        for (cv in items) {
            when {
                w == null && isWidth(cv) -> w = cv.text()
                c == null && isColor(cv) -> c = cv.text()
                else -> return null
            }
        }
        return listOf(w ?: "0px", c ?: "currentcolor")
    }
}
