package com.tx24.spicyplayer.lyrics.braccato.css

/**
 * The computed style of an element or pseudo-element. Values are computed on first use.
 * [get] answers like `getPropertyValue`; the typed accessors save reparsing.
 */
class ComputedStyle internal constructor(
    private val engine: StyleEngine,
    val element: Element,
    /** The pseudo-element ("before", "after"), or null for the element itself. */
    val pseudo: String?,
    internal val parent: ComputedStyle?,
    private val cascade: Map<String, List<CascadeEntry>>,
) {
    internal val env: CssEnv get() = engine.env
    internal val isRootElement: Boolean = pseudo == null && element.parent == null
    private val root: ComputedStyle = parent?.root ?: this

    private val values = HashMap<String, CVal>()
    private val inProgress = HashSet<String>()
    private var customState = 0
    private var customMap: Map<String, List<CV>> = emptyMap()

    // ---- public API ----

    /** The computed value serialized as `getPropertyValue(name)` would; "" when there is none. */
    fun get(name: String): String {
        if (name.startsWith("--")) return customs()[name]?.let { valueText(it) } ?: ""
        val n = Declarations.canonical(name.trim().lowercase())
        if (n in Declarations.SHORTHANDS) return shorthand(n)
        return value(n).text
    }

    /** The computed `font-size` in px. */
    val fontPx: Float get() = value("font-size").px

    /** A property computed to an absolute length, in px; NaN when it is a keyword or a percentage. */
    fun px(name: String): Float = value(name).px

    /** A length-percentage property in px, percentages resolved against [percentBasis]; null when not a length. */
    fun length(name: String, percentBasis: Float? = null): Float? {
        val v = value(name)
        if (!v.px.isNaN()) return v.px
        return when (val d = v.data) {
            is Pct -> percentBasis?.let { (d.v * it / 100).toFloat() }
            is PctCalc -> percentBasis?.let { b ->
                CssMath.eval(d.cv, mctx(d.emPx, b.toDouble()))?.takeIf { it.t == QT.LENGTH }?.v?.toFloat()
            }
            else -> null
        }
    }

    /** A colour property as straight sRGB 0..1; null when the property is not a colour. */
    fun color(name: String): Rgba? = value(name).rgba?.copyOf()

    val lineHeight: LineHeight get() = value("line-height").data as? LineHeight ?: LineHeight.Normal

    /** The used line height in px, `normal` taken as 1.2 times the font size. */
    val lineHeightPx: Float get() = value("line-height").px.takeIf { !it.isNaN() } ?: (fontPx * 1.2f)

    /** The `font-family` list, unquoted. */
    val fontFamilies: List<String>
        get() = (value("font-family").data as? List<*>)?.map { it.toString() } ?: listOf("serif")

    /** Every custom property with a value, serialized. */
    val customProperties: Map<String, String> get() = customs().mapValues { valueText(it.value) }

    /** Whether the custom property [name] has a value (the guaranteed-invalid value counts as none). */
    fun has(name: String): Boolean = name in customs()

    override fun toString() = "ComputedStyle(${element}${pseudo?.let { "::$it" } ?: ""})"

    // ---- what the property parsers use ----

    internal val parentFontPx: Float get() = parent?.fontPx ?: env.rootFontPx

    internal val rootPx: Float
        get() = if (root === this) {
            if ("font-size" in inProgress) env.rootFontPx else fontPx
        } else root.fontPx

    internal val dark: Boolean by lazy {
        val words = value("color-scheme").text.lowercase().split(' ')
        "dark" in words && (env.darkScheme || "light" !in words)
    }

    private fun canvasText(): Col = Colors.parseText("canvastext", ColorCtx(null, dark)) ?: Colors.BLACK

    internal fun parentColorCol(): Col = parent?.ownColorCol() ?: canvasText()

    internal fun ownColorCol(): Col = value("color").rgba?.let { Colors.fromRgba(it) } ?: canvasText()

    internal fun parentValue(name: String): CVal? = parent?.value(name)

    internal fun value(name: String): CVal {
        val key = longhandName(name)
        values[key]?.let { return it }
        val def = Props.get(key) ?: Props.generic(key)
        if (!inProgress.add(key)) {
            return def.parse(parseComponents(def.initial).trimWs(), null) ?: CVal(def.initial)
        }
        try {
            val v = compute(key, def)
            values[key] = v
            return v
        } finally {
            inProgress.remove(key)
        }
    }

    // ---- cascade ----

    private val isRtl: Boolean get() = value("direction").text == "rtl"

    private fun longhandName(name: String): String {
        val n = Declarations.canonical(if (name.startsWith("--")) name else name.lowercase())
        if (!Logical.isLogical(n)) return n
        return Logical.physical(n, isRtl) ?: n
    }

    private fun candidates(name: String): List<CascadeEntry> {
        val own = cascade[name]
        val extra = ArrayList<List<CascadeEntry>>(2)
        if (name != "direction" && name != "unicode-bidi") cascade["all"]?.let { extra.add(it) }
        if (Logical.sources(name, false).isNotEmpty()) {
            for (s in Logical.sources(name, isRtl)) cascade[s]?.let { extra.add(it) }
        }
        if (extra.isEmpty()) return own ?: emptyList()
        val merged = ArrayList<CascadeEntry>()
        own?.let { merged.addAll(it) }
        for (l in extra) merged.addAll(l)
        merged.sortWith(ENTRY_ORDER)
        return merged
    }

    /** The winning entry once `revert` and `revert-layer` have rolled back; null for none. */
    private fun pick(list: List<CascadeEntry>): CascadeEntry? {
        var skipAuthor = false
        val skipGroups = HashSet<Long>()
        for (e in list) {
            if (skipAuthor && !e.isUserAgent) continue
            if (e.layerGroup in skipGroups) continue
            when (keywordOf(e.decl)) {
                "revert" -> {
                    if (e.isUserAgent) return null
                    skipAuthor = true
                    continue
                }
                "revert-layer" -> {
                    skipGroups.add(e.layerGroup)
                    continue
                }
            }
            return e
        }
        return null
    }

    private fun compute(name: String, def: PropDef): CVal {
        val entry = pick(candidates(name)) ?: return defaulted(name, def)
        val decl = entry.decl
        keywordOf(decl)?.let { return keyword(it, name, def) }
        val cvs = decl.components.trimWs()
        if (!decl.hasVar && decl.shorthand == null) return def.parse(cvs, this) ?: defaulted(name, def)
        val sub = Substitution.substitute(cvs, ::custom)?.trimWs() ?: return defaulted(name, def)
        val wide = sub.singleOrNull()?.identName?.lowercase()?.takeIf { it in Declarations.WIDE }
        if (decl.name == "all") {
            return if (wide == "inherit" || wide == "initial" || wide == "unset") keyword(wide, name, def) else defaulted(name, def)
        }
        if (wide != null || sub.isEmpty()) return defaulted(name, def)
        val shorthand = decl.shorthand
        val longhand = if (shorthand != null) {
            val pairs = Declarations.expandShorthand(shorthand, sub) ?: return defaulted(name, def)
            val text = pairs.firstOrNull { it.first == decl.name }?.second ?: return defaulted(name, def)
            parseComponents(text).trimWs()
        } else sub
        return def.parse(longhand, this) ?: defaulted(name, def)
    }

    private fun keyword(k: String, name: String, def: PropDef): CVal = when (k) {
        "inherit" -> inheritedValue(name, def)
        "initial" -> initialValue(def)
        else -> defaulted(name, def)
    }

    private fun defaulted(name: String, def: PropDef): CVal =
        if (def.inherited) inheritedValue(name, def) else initialValue(def)

    private fun inheritedValue(name: String, def: PropDef): CVal {
        val p = parent ?: return initialValue(def)
        val v = p.value(name)
        return v.rebind?.invoke(this) ?: v
    }

    private fun initialValue(def: PropDef): CVal {
        if (def.initial.isEmpty()) return CVal("")
        return def.parse(parseComponents(def.initial).trimWs(), this) ?: CVal(def.initial)
    }

    // ---- custom properties ----

    private fun custom(name: String): List<CV>? = customs()[name]

    private fun customs(): Map<String, List<CV>> {
        if (customState == 0) {
            customState = 1
            customMap = CustomResolver().run()
            customState = 2
        }
        return customMap
    }

    private inner class CustomResolver {
        private val regs = engine.registrations
        private val parentMap: Map<String, List<CV>> = parent?.customs() ?: emptyMap()
        private val out = LinkedHashMap<String, List<CV>>()
        private val declared = cascade.keys.filterTo(HashSet()) { it.startsWith("--") }
        private val state = HashMap<String, Int>()
        private val stack = ArrayList<String>()
        private val cyclic = HashSet<String>()

        fun run(): Map<String, List<CV>> {
            for ((k, v) in parentMap) {
                val r = regs[k]
                if (r == null || r.inherits) out[k] = v
            }
            for ((k, r) in regs) {
                if (!r.inherits || parent == null) {
                    val init = registeredInitial(r)
                    if (init != null) out[k] = init else out.remove(k)
                }
            }
            for (name in declared) resolve(name)
            return out
        }

        fun resolve(name: String): List<CV>? {
            if (name !in declared) return out[name]
            when (state[name]) {
                2 -> return out[name]
                1 -> {
                    for (k in stack.indexOf(name) until stack.size) cyclic.add(stack[k])
                    return null
                }
            }
            state[name] = 1
            stack.add(name)
            var v = value(name)
            stack.removeAt(stack.size - 1)
            state[name] = 2
            if (name in cyclic) v = invalid(name)
            if (v != null) out[name] = v else out.remove(name)
            return v
        }

        private fun value(name: String): List<CV>? {
            val entry = pick(cascade.getValue(name)) ?: return unset(name)
            val d = entry.decl
            when (keywordOf(d)) {
                "inherit" -> return parentMap[name] ?: regs[name]?.let { registeredInitial(it) }
                "initial" -> return regs[name]?.let { registeredInitial(it) }
                "unset" -> return unset(name)
            }
            var cvs = d.components.trimWs()
            if (d.hasVar) cvs = Substitution.substitute(cvs, ::resolve)?.trimWs() ?: return invalid(name)
            val r = regs[name]
            if (r != null && r.syntax != "*") return registeredValue(r, cvs) ?: invalid(name)
            return cvs
        }

        private fun unset(name: String): List<CV>? {
            val r = regs[name]
            if (r != null && !r.inherits) return registeredInitial(r)
            return parentMap[name] ?: r?.let { registeredInitial(it) }
        }

        /** Invalid at computed-value time: the guaranteed-invalid value, or unset when registered. */
        private fun invalid(name: String): List<CV>? = if (regs[name] == null) null else unset(name)
    }

    private fun registeredInitial(r: PropertyRegistration): List<CV>? {
        val init = r.initial ?: return null
        val cvs = parseComponents(init).trimWs()
        return if (r.syntax == "*") cvs else registeredValue(r, cvs) ?: cvs
    }

    /** A registered custom property's value computed for its syntax; null when it does not match. */
    private fun registeredValue(r: PropertyRegistration, cvs: List<CV>): List<CV>? {
        val items = cvs.trimWs()
        for (alt in r.syntax.split('|').map { it.trim() }) {
            val text = syntaxValue(alt, items) ?: continue
            return parseComponents(text).trimWs()
        }
        return null
    }

    private fun syntaxValue(alt: String, items: List<CV>): String? {
        if (alt == "*") return valueText(items)
        val mult = alt.lastOrNull()?.takeIf { it == '+' || it == '#' }
        if (mult == null) return syntaxOne(alt, items)
        val base = alt.dropLast(1)
        val parts = if (mult == '#') items.splitTop().map { it.trimWs() } else items.nonWs().map { listOf(it) }
        if (parts.isEmpty()) return null
        return parts.map { syntaxOne(base, it) ?: return null }.joinToString(if (mult == '#') ", " else " ")
    }

    private fun syntaxOne(type: String, items: List<CV>): String? {
        val cv = items.singleOrNull() ?: return null
        if (!type.startsWith("<")) return cv.identName?.takeIf { it == type }
        val rootFont = if (root === this) env.rootFontPx else root.fontPx
        val ctx = MathCtx(parentFontPx.toDouble(), rootFont.toDouble(), env)
        val tok = cv.tok
        fun q() = CssMath.eval(cv, ctx)
        return when (type) {
            "<length>" -> if (tok?.type == T.NUMBER && tok.num == 0.0) "0px" else q()?.takeIf { it.t == QT.LENGTH }?.let { Values.px(it.v) }
            "<number>" -> q()?.takeIf { it.t == QT.NUMBER }?.let { Values.format(it.v) }
            "<integer>" -> {
                if (tok != null && !(tok.type == T.NUMBER && tok.isInt)) return null
                q()?.takeIf { it.t == QT.NUMBER }?.let { Math.round(it.v).toString() }
            }
            "<percentage>" -> q()?.takeIf { it.t == QT.PERCENT }?.let { Values.format(it.v) + "%" }
            "<length-percentage>" -> {
                if (tok?.type == T.NUMBER && tok.num == 0.0) return "0px"
                val v = q()
                when {
                    v?.t == QT.LENGTH -> Values.px(v.v)
                    v?.t == QT.PERCENT -> Values.format(v.v) + "%"
                    v == null && CssMath.isMath(cv) &&
                        CssMath.eval(cv, MathCtx(ctx.emPx, ctx.rootPx, env, 100.0))?.t == QT.LENGTH -> cv.text()
                    else -> null
                }
            }
            "<time>" -> q()?.takeIf { it.t == QT.TIME }?.let { Values.format(it.v) + "s" }
            "<angle>" -> {
                if (tok?.type == T.NUMBER && tok.num == 0.0) return "0deg"
                q()?.takeIf { it.t == QT.ANGLE }?.let { Values.format(it.v) + "deg" }
            }
            "<resolution>" -> q()?.takeIf { it.t == QT.RES }?.let { Values.format(it.v) + "dppx" }
            "<color>" -> {
                val current = parent?.ownColorCol() ?: Colors.BLACK
                Colors.parse(cv, ColorCtx(current, parent?.dark ?: false))?.let { Colors.serialize(Colors.toRgba(it)) }
            }
            "<custom-ident>" -> cv.identName?.takeIf { it.lowercase() !in Declarations.WIDE && it.lowercase() != "default" }
            "<string>" -> tok?.takeIf { it.type == T.STRING }?.let { cv.text() }
            "<url>" -> if (tok?.type == T.URL || (cv is FnCV && cv.name == "url")) cv.text() else null
            "<image>", "<transform-function>" -> if (cv is FnCV || tok?.type == T.URL) cv.text() else null
            else -> null
        }
    }

    // ---- shorthand serialization ----

    private fun shorthand(n: String): String {
        val parts = Declarations.SHORTHANDS.getValue(n)
        val v = parts.map { value(it).text }
        return when (n) {
            "margin", "padding", "inset", "scroll-padding", "scroll-margin", "border-width", "border-style", "border-color" -> shortest(v)
            "border-radius" -> {
                val split = v.map { it.split(' ') }
                val h = split.map { it[0] }
                val vert = split.map { p -> p.getOrElse(1) { p[0] } }
                if (h == vert) shortest(h) else "${shortest(h)} / ${shortest(vert)}"
            }
            "white-space" -> when (v[0] to v[1]) {
                "collapse" to "wrap" -> "normal"
                "preserve" to "nowrap" -> "pre"
                "preserve" to "wrap" -> "pre-wrap"
                "preserve-breaks" to "wrap" -> "pre-line"
                "collapse" to "nowrap" -> "nowrap"
                "break-spaces" to "wrap" -> "break-spaces"
                else -> "${v[0]} ${v[1]}"
            }
            "text-wrap" -> when {
                v[1] == "auto" -> v[0]
                v[0] == "wrap" -> v[1]
                else -> "${v[0]} ${v[1]}"
            }
            "border" -> {
                val sides = v.chunked(3)
                if (sides.all { it == sides[0] }) sides[0].joinToString(" ") else ""
            }
            "outline" -> "${v[2]} ${v[1]} ${v[0]}"
            "text-decoration" -> (listOf(v[0], v[1], v[2]) + listOfNotNull(v[3].takeIf { it != "auto" })).joinToString(" ")
            "transition" -> transitionText(v)
            "font" -> fontText(v)
            "background" -> ""
            else -> when (parts.size) {
                2 -> if (v[0] == v[1]) v[0] else "${v[0]} ${v[1]}"
                3 -> v.joinToString(" ")
                6 -> if (v.subList(0, 3) == v.subList(3, 6)) v.subList(0, 3).joinToString(" ") else ""
                else -> ""
            }
        }
    }

    private fun shortest(v: List<String>): String = when {
        v[1] != v[3] -> v.joinToString(" ")
        v[0] != v[2] -> "${v[0]} ${v[1]} ${v[2]}"
        v[0] != v[1] -> "${v[0]} ${v[1]}"
        else -> v[0]
    }

    private fun transitionText(v: List<String>): String {
        val lists = v.map { Values.splitList(it) }
        val count = lists[0].size
        return (0 until count).joinToString(", ") { i ->
            val p = lists.map { l -> if (l.isEmpty()) "" else l[i % l.size] }
            listOf(p[0], p[1], p[2], p[3]).joinToString(" ") + if (p[4] == "allow-discrete") " allow-discrete" else ""
        }
    }

    private fun fontText(v: List<String>): String {
        val (style, variant, weight, stretch, size) = v
        val lh = v[5]
        val family = v[6]
        val stretchWord = when (stretch) {
            "100%" -> null
            "50%" -> "ultra-condensed"
            "62.5%" -> "extra-condensed"
            "75%" -> "condensed"
            "87.5%" -> "semi-condensed"
            "112.5%" -> "semi-expanded"
            "125%" -> "expanded"
            "150%" -> "extra-expanded"
            "200%" -> "ultra-expanded"
            else -> return ""
        }
        val out = ArrayList<String>()
        if (style != "normal") out.add(style)
        if (variant.isNotEmpty() && variant != "normal") out.add(variant)
        if (weight != "400") out.add(weight)
        stretchWord?.let { out.add(it) }
        out.add(size)
        if (lh != "normal") out.add("/ $lh")
        out.add(family)
        return out.joinToString(" ")
    }
}
