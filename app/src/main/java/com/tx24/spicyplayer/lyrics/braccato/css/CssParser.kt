package com.tx24.spicyplayer.lyrics.braccato.css

enum class Origin { USER_AGENT, AUTHOR }

/** A parsed stylesheet: its style rules in source order, flattened out of group rules and nesting. */
class Stylesheet internal constructor(
    val origin: Origin,
    val rules: List<StyleRule>,
    /** Cascade layer names in the order they were first declared (`a`, `a.b`, ...). */
    internal val layerOrder: List<String>,
    internal val registrations: List<PropertyRegistration>,
) {
    companion object {
        /**
         * Parses [css]. `@import` is followed through [importResolver] (url to stylesheet text) when
         * given, and skipped otherwise.
         */
        fun parse(css: String, origin: Origin = Origin.AUTHOR, importResolver: ((String) -> String?)? = null): Stylesheet =
            CssParser(origin, importResolver).parseSheet(css)
    }
}

/** A style rule; [media] must all match the environment for it to apply. */
class StyleRule internal constructor(
    val selectors: SelectorList,
    val declarations: List<Declaration>,
    internal val media: List<MediaQueryList>,
    val layer: String?,
    internal val index: Int,
) {
    override fun toString() = "$selectors { ${declarations.joinToString("; ")} }"
}

/**
 * One longhand declaration (or a custom property). [value] is the text as written, comments dropped
 * and whitespace runs collapsed. [shorthand] is set when the declaration came from a shorthand with
 * `var()` in it, whose value is substituted and expanded at computed-value time.
 */
class Declaration internal constructor(
    val name: String,
    val value: String,
    val important: Boolean,
    internal val shorthand: String? = null,
) {
    internal val components: List<CV> by lazy { parseComponents(value) }
    internal val hasVar: Boolean by lazy { hasSubstitution(components) }

    override fun toString() = "$name: $value${if (important) " !important" else ""}"
}

/** An `@property` registration. */
internal class PropertyRegistration(val name: String, val syntax: String, val inherits: Boolean, val initial: String?)

internal class Scope(val media: List<MediaQueryList>, val layer: String?, val parent: SelectorList?)

internal class CssParser(private val origin: Origin, private val importResolver: ((String) -> String?)?) {
    private val rules = ArrayList<StyleRule>()
    private val layers = ArrayList<String>()
    private val registrations = ArrayList<PropertyRegistration>()
    private var anonymous = 0
    private var importDepth = 0

    fun parseSheet(text: String): Stylesheet {
        topLevel(parseComponents(text), Scope(emptyList(), null, null))
        return Stylesheet(origin, rules.toList(), layers.toList(), registrations.toList())
    }

    private fun topLevel(cvs: List<CV>, scope: Scope) {
        var i = 0
        val n = cvs.size
        while (i < n) {
            val cv = cvs[i]
            val tok = cv.tok
            if (cv.isWs || tok?.type == T.CDO || tok?.type == T.CDC) {
                i++
                continue
            }
            if (tok?.type == T.AT) {
                var j = i + 1
                while (j < n && !cvs[j].isType(T.SEMI) && !(cvs[j] is BlockCV && (cvs[j] as BlockCV).open == T.LBRACE)) j++
                val block = (cvs.getOrNull(j) as? BlockCV)?.takeIf { it.open == T.LBRACE }
                atRule(tok.value.lowercase(), cvs.subList(i + 1, minOf(j, n)), block, scope, nested = false)
                i = j + 1
                continue
            }
            var j = i
            while (j < n && !(cvs[j] is BlockCV && (cvs[j] as BlockCV).open == T.LBRACE)) j++
            if (j >= n) return
            styleRule(cvs.subList(i, j), (cvs[j] as BlockCV).content, scope)
            i = j + 1
        }
    }

    private fun styleRule(prelude: List<CV>, body: List<CV>, scope: Scope) {
        val nested = scope.parent != null
        val selectors = SelectorParser(scope.parent).parseList(prelude.trimWs(), forgiving = false, nested = nested) ?: return
        blockContents(body, Scope(scope.media, scope.layer, selectors))
    }

    private fun blockContents(cvs: List<CV>, scope: Scope) {
        val selectors = scope.parent ?: return
        val decls = ArrayList<Declaration>()
        fun flush() {
            if (decls.isEmpty()) return
            rules.add(StyleRule(selectors, decls.toList(), scope.media, scope.layer, rules.size))
            decls.clear()
        }
        var i = 0
        val n = cvs.size
        while (i < n) {
            val cv = cvs[i]
            if (cv.isWs || cv.isType(T.SEMI)) {
                i++
                continue
            }
            val tok = cv.tok
            if (tok?.type == T.AT) {
                var j = i + 1
                while (j < n && !cvs[j].isType(T.SEMI) && !(cvs[j] is BlockCV && (cvs[j] as BlockCV).open == T.LBRACE)) j++
                val block = (cvs.getOrNull(j) as? BlockCV)?.takeIf { it.open == T.LBRACE }
                if (block != null) flush()
                atRule(tok.value.lowercase(), cvs.subList(i + 1, minOf(j, n)), block, scope, nested = true)
                i = j + 1
                continue
            }
            if (tok?.type == T.IDENT) {
                var c = i + 1
                while (c < n && cvs[c].isWs) c++
                if (c < n && cvs[c].isType(T.COLON)) {
                    var j = c + 1
                    while (j < n && !cvs[j].isType(T.SEMI)) j++
                    val value = cvs.subList(c + 1, j)
                    val custom = tok.value.startsWith("--")
                    if (custom || value.none { it is BlockCV && it.open == T.LBRACE }) {
                        declaration(tok.value, value, decls)
                        i = j + 1
                        continue
                    }
                }
            }
            var j = i
            while (j < n && !cvs[j].isType(T.SEMI) && !(cvs[j] is BlockCV && (cvs[j] as BlockCV).open == T.LBRACE)) j++
            if (j < n && cvs[j] is BlockCV) {
                flush()
                styleRule(cvs.subList(i, j), (cvs[j] as BlockCV).content, scope)
            }
            i = j + 1
        }
        flush()
    }

    private fun declaration(rawName: String, value: List<CV>, out: MutableList<Declaration>) {
        var v = value.trimWs()
        var important = false
        val nonWsIdx = v.indices.filter { !v[it].isWs }
        if (nonWsIdx.size >= 2) {
            val last = nonWsIdx[nonWsIdx.size - 1]
            val bang = nonWsIdx[nonWsIdx.size - 2]
            if (v[last].isIdent("important") && v[bang].isDelim('!')) {
                important = true
                v = v.subList(0, bang).trimWs()
            }
        }
        val name = if (rawName.startsWith("--")) rawName else rawName.lowercase()
        out.addAll(Declarations.expand(name, v, important))
    }

    private fun atRule(name: String, prelude: List<CV>, block: BlockCV?, scope: Scope, nested: Boolean) {
        fun body(inner: Scope) {
            if (block == null) return
            if (nested) blockContents(block.content, inner) else topLevel(block.content, inner)
        }
        when (name) {
            "media" -> if (block != null) {
                body(Scope(scope.media + MediaQueries.parseList(prelude), scope.layer, scope.parent))
            }
            "supports" -> if (block != null && Supports.eval(prelude.nonWs())) body(scope)
            "layer" -> {
                if (block != null) {
                    val names = prelude.nonWs()
                    val layerName = if (names.isEmpty()) "\u0000anonymous${anonymous++}" else layerName(names) ?: return
                    val full = scope.layer?.let { "$it.$layerName" } ?: layerName
                    registerLayer(full)
                    body(Scope(scope.media, full, scope.parent))
                } else {
                    for (part in prelude.splitTop()) {
                        val n = layerName(part.nonWs()) ?: continue
                        registerLayer(scope.layer?.let { "$it.$n" } ?: n)
                    }
                }
            }
            "import" -> if (!nested && block == null) import(prelude.nonWs(), scope)
            "property" -> if (!nested && block != null) property(prelude.nonWs(), block.content)
            else -> {}
        }
    }

    private fun layerName(items: List<CV>): String? {
        if (items.isEmpty()) return null
        val sb = StringBuilder()
        for ((k, cv) in items.withIndex()) {
            if (k % 2 == 0) sb.append(cv.identName ?: return null)
            else if (cv.isDelim('.')) sb.append('.') else return null
        }
        return if (items.size % 2 == 1) sb.toString() else null
    }

    private fun registerLayer(full: String) {
        val parts = full.split('.')
        for (k in 1..parts.size) {
            val name = parts.subList(0, k).joinToString(".")
            if (name !in layers) layers.add(name)
        }
    }

    private fun import(items: List<CV>, scope: Scope) {
        val resolver = importResolver ?: return
        if (rules.isNotEmpty() || importDepth > 8) return
        val first = items.firstOrNull() ?: return
        val url = when {
            first is TokCV && (first.t.type == T.STRING || first.t.type == T.URL) -> first.t.value
            first is FnCV && first.name == "url" -> first.args.nonWs().singleOrNull()?.tok?.takeIf { it.type == T.STRING }?.value
            else -> null
        } ?: return
        var rest = items.drop(1)
        var layer = scope.layer
        val head = rest.firstOrNull()
        if (head != null && head.isIdent("layer")) {
            val n = "\u0000anonymous${anonymous++}"
            layer = scope.layer?.let { "$it.$n" } ?: n
            registerLayer(layer)
            rest = rest.drop(1)
        } else if (head is FnCV && head.name == "layer") {
            val n = layerName(head.args.nonWs()) ?: return
            layer = scope.layer?.let { "$it.$n" } ?: n
            registerLayer(layer)
            rest = rest.drop(1)
        }
        val sup = rest.firstOrNull()
        if (sup is FnCV && sup.name == "supports") {
            val args = sup.args.nonWs()
            val ok = if (args.size >= 2 && args[0].tok?.type == T.IDENT && args[1].isType(T.COLON)) {
                Supports.declaration(args)
            } else Supports.eval(args)
            if (!ok) return
            rest = rest.drop(1)
        }
        val media = if (rest.isEmpty()) scope.media else scope.media + MediaQueries.parseList(rest)
        val text = resolver(url) ?: return
        importDepth++
        topLevel(parseComponents(text), Scope(media, layer, null))
        importDepth--
    }

    private fun property(prelude: List<CV>, body: List<CV>) {
        val name = prelude.singleOrNull()?.identName?.takeIf { it.startsWith("--") } ?: return
        var syntax: String? = null
        var inherits: Boolean? = null
        var initial: String? = null
        for (part in body.splitTop(T.SEMI)) {
            val items = part.trimWs()
            if (items.size < 2) continue
            val key = items[0].identName?.lowercase() ?: continue
            var c = 1
            while (c < items.size && items[c].isWs) c++
            if (c >= items.size || !items[c].isType(T.COLON)) continue
            val value = items.subList(c + 1, items.size).trimWs()
            when (key) {
                "syntax" -> syntax = value.singleOrNull()?.tok?.takeIf { it.type == T.STRING }?.value
                "inherits" -> inherits = when (value.singleOrNull()?.identName?.lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> null
                }
                "initial-value" -> initial = valueText(value)
            }
        }
        val s = syntax?.trim() ?: return
        val inh = inherits ?: return
        if (s != "*" && initial == null) return
        registrations.add(PropertyRegistration(name, s, inh, initial))
    }
}

/** `@supports` conditions, evaluated when the sheet is parsed. */
internal object Supports {
    fun eval(items: List<CV>): Boolean {
        if (items.isEmpty()) return false
        if (items[0].isIdent("not")) return items.size == 2 && !inParens(items[1])
        var result = inParens(items[0])
        var i = 1
        while (i + 1 < items.size) {
            val op = items[i].identName?.lowercase() ?: return false
            val next = inParens(items[i + 1])
            result = when (op) {
                "and" -> result && next
                "or" -> result || next
                else -> return false
            }
            i += 2
        }
        return i == items.size && result
    }

    private fun inParens(cv: CV): Boolean = when (cv) {
        is BlockCV -> {
            val items = cv.content.nonWs()
            when {
                cv.open != T.LPAREN -> false
                items.firstOrNull() is BlockCV || items.firstOrNull()?.isIdent("not") == true -> eval(items)
                items.size >= 2 && items[0].tok?.type == T.IDENT && items[1].isType(T.COLON) -> declaration(cv.content.trimWs())
                else -> false
            }
        }
        is FnCV -> when (cv.name) {
            "selector" -> SelectorParser(null).parseList(cv.args.trimWs(), forgiving = false) != null
            "font-tech", "font-format" -> true
            else -> false
        }
        else -> false
    }

    fun declaration(items: List<CV>): Boolean {
        val trimmed = items.trimWs()
        val name = trimmed.firstOrNull()?.identName ?: return false
        val colon = trimmed.indexOfFirst { it.isType(T.COLON) }
        if (colon < 0) return false
        val value = trimmed.subList(colon + 1, trimmed.size).trimWs()
        if (name.startsWith("--")) return true
        val n = Declarations.canonical(name.lowercase())
        if (!Props.isKnown(n) && n !in Declarations.SHORTHANDS && !Logical.isLogical(n)) return false
        return Declarations.expand(n, value, false).isNotEmpty()
    }
}

/** The environment media queries and viewport units are evaluated against. */
data class CssEnv(
    val viewportWidthPx: Float,
    val viewportHeightPx: Float,
    val rootFontPx: Float = 16f,
    val reducedMotion: Boolean = false,
    val darkScheme: Boolean = true,
    val forcedColors: Boolean = false,
    val hover: Boolean = false,
    val finePointer: Boolean = false,
    val devicePixelRatio: Float = 1f,
    val wideGamut: Boolean = true,
) {
    /** Like `matchMedia(query).matches`. */
    fun matchesMedia(query: String): Boolean = MediaQueries.parseList(parseComponents(query)).matches(this)
}

internal class MediaQueryList(private val queries: List<MediaQuery?>) {
    fun matches(env: CssEnv): Boolean = queries.isEmpty() || queries.any { it?.matches(env) == true }
}

internal class MediaQuery(private val not: Boolean, private val type: String?, private val cond: MCond?) {
    fun matches(env: CssEnv): Boolean {
        val typeOk = type == null || type == "all" || type == "screen"
        val r = typeOk && (cond?.eval(env) ?: true)
        return if (not) !r else r
    }
}

internal sealed class MCond {
    abstract fun eval(env: CssEnv): Boolean

    class And(val list: List<MCond>) : MCond() {
        override fun eval(env: CssEnv) = list.all { it.eval(env) }
    }

    class Or(val list: List<MCond>) : MCond() {
        override fun eval(env: CssEnv) = list.any { it.eval(env) }
    }

    class Not(val c: MCond) : MCond() {
        override fun eval(env: CssEnv) = !c.eval(env)
    }

    class Test(val f: (CssEnv) -> Boolean) : MCond() {
        override fun eval(env: CssEnv) = f(env)
    }

    object False : MCond() {
        override fun eval(env: CssEnv) = false
    }
}

internal object MediaQueries {
    fun parseList(cvs: List<CV>): MediaQueryList {
        val trimmed = cvs.trimWs()
        if (trimmed.isEmpty()) return MediaQueryList(emptyList())
        return MediaQueryList(trimmed.splitTop().map { parseQuery(it.nonWs()) })
    }

    private fun parseQuery(items: List<CV>): MediaQuery? {
        if (items.isEmpty()) return null
        var i = 0
        var not = false
        val first = items[0].identName?.lowercase()
        if ((first == "not" || first == "only") && items.size > 1 && items[1].identName != null) {
            not = first == "not"
            i = 1
        }
        val typeName = items[i].identName?.lowercase()
        if (typeName != null && typeName != "not") {
            if (typeName in setOf("and", "or", "only", "layer")) return null
            i++
            if (i >= items.size) return MediaQuery(not, typeName, null)
            if (!items[i].isIdent("and")) return null
            val cond = condition(items.subList(i + 1, items.size), allowOr = false) ?: return null
            return MediaQuery(not, typeName, cond)
        }
        if (not) return null
        val cond = condition(items.subList(i, items.size), allowOr = true) ?: return null
        return MediaQuery(false, null, cond)
    }

    private fun condition(items: List<CV>, allowOr: Boolean): MCond? {
        if (items.isEmpty()) return null
        if (items[0].isIdent("not")) {
            if (items.size != 2) return null
            return MCond.Not(inParens(items[1]) ?: return null)
        }
        val parts = arrayListOf(inParens(items[0]) ?: return null)
        var op: String? = null
        var i = 1
        while (i < items.size) {
            val o = items[i].identName?.lowercase() ?: return null
            if (o != "and" && o != "or") return null
            if (o == "or" && !allowOr) return null
            if (op != null && op != o) return null
            op = o
            parts.add(inParens(items.getOrNull(i + 1) ?: return null) ?: return null)
            i += 2
        }
        return when (op) {
            null -> parts[0]
            "and" -> MCond.And(parts)
            else -> MCond.Or(parts)
        }
    }

    private fun inParens(cv: CV): MCond? {
        if (cv is FnCV) return MCond.False
        if (cv !is BlockCV || cv.open != T.LPAREN) return null
        val items = cv.content.nonWs()
        if (items.isEmpty()) return null
        if (items[0] is BlockCV || items[0].isIdent("not")) return condition(items, allowOr = true) ?: MCond.False
        return feature(items) ?: MCond.False
    }

    private fun feature(items: List<CV>): MCond? {
        if (items.size == 1) {
            val name = items[0].identName?.lowercase() ?: return null
            return MCond.Test { env -> truthy(name, env) }
        }
        if (items.size >= 3 && items[0].tok?.type == T.IDENT && items[1].isType(T.COLON)) {
            val raw = items[0].identName!!.lowercase()
            val value = items.subList(2, items.size)
            val prefix = when {
                raw.startsWith("min-") -> "min"
                raw.startsWith("max-") -> "max"
                else -> null
            }
            val name = if (prefix != null) raw.substring(4) else raw
            if (name in NUMERIC) {
                return MCond.Test { env ->
                    val target = number(value, env)
                    val actual = numeric(name, env)
                    if (target == null || actual == null) false
                    else when (prefix) {
                        "min" -> actual >= target - 1e-9
                        "max" -> actual <= target + 1e-9
                        else -> kotlin.math.abs(actual - target) < 1e-9
                    }
                }
            }
            if (prefix != null) return null
            val ident = value.singleOrNull()?.identName?.lowercase() ?: return null
            return MCond.Test { env -> discrete(name, ident, env) }
        }
        return range(items)
    }

    private fun range(items: List<CV>): MCond? {
        val segments = ArrayList<List<CV>>()
        val ops = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < items.size) {
            val c = items[i].tok?.takeIf { it.type == T.DELIM }?.value?.singleOrNull()
            if (c == '<' || c == '>' || c == '=') {
                var op = c.toString()
                if (c != '=' && items.getOrNull(i + 1)?.isDelim('=') == true) {
                    op += "="
                    segments.add(items.subList(start, i))
                    i += 2
                } else {
                    segments.add(items.subList(start, i))
                    i++
                }
                ops.add(op)
                start = i
                continue
            }
            i++
        }
        segments.add(items.subList(start, items.size))
        if (segments.size !in 2..3 || segments.any { it.isEmpty() }) return null
        fun featureName(seg: List<CV>) = seg.singleOrNull()?.identName?.lowercase()?.takeIf { it in NUMERIC }
        fun cmp(a: Double, op: String, b: Double) = when (op) {
            "<" -> a < b
            "<=" -> a <= b + 1e-9
            ">" -> a > b
            ">=" -> a >= b - 1e-9
            else -> kotlin.math.abs(a - b) < 1e-9
        }
        if (segments.size == 2) {
            val left = featureName(segments[0])
            val right = featureName(segments[1])
            return when {
                left != null -> MCond.Test { env ->
                    val a = numeric(left, env)
                    val b = number(segments[1], env)
                    a != null && b != null && cmp(a, ops[0], b)
                }
                right != null -> MCond.Test { env ->
                    val a = number(segments[0], env)
                    val b = numeric(right, env)
                    a != null && b != null && cmp(a, ops[0], b)
                }
                else -> null
            }
        }
        val name = featureName(segments[1]) ?: return null
        return MCond.Test { env ->
            val a = number(segments[0], env)
            val f = numeric(name, env)
            val b = number(segments[2], env)
            a != null && f != null && b != null && cmp(a, ops[0], f) && cmp(f, ops[1], b)
        }
    }

    private val NUMERIC = setOf(
        "width", "height", "device-width", "device-height", "aspect-ratio", "device-aspect-ratio", "resolution",
        "color", "color-index", "monochrome", "grid",
    )

    private fun numeric(name: String, env: CssEnv): Double? = when (name) {
        "width", "device-width" -> env.viewportWidthPx.toDouble()
        "height", "device-height" -> env.viewportHeightPx.toDouble()
        "aspect-ratio", "device-aspect-ratio" -> env.viewportWidthPx.toDouble() / env.viewportHeightPx
        "resolution" -> env.devicePixelRatio.toDouble()
        "color" -> 8.0
        "color-index", "monochrome", "grid" -> 0.0
        else -> null
    }

    private fun number(value: List<CV>, env: CssEnv): Double? {
        val items = value.nonWs()
        if (items.size == 3 && items[1].isDelim('/')) {
            val a = items[0].tok?.takeIf { it.type == T.NUMBER }?.num ?: return null
            val b = items[2].tok?.takeIf { it.type == T.NUMBER }?.num ?: return null
            return if (b == 0.0) Double.POSITIVE_INFINITY else a / b
        }
        val cv = items.singleOrNull() ?: return null
        val root = env.rootFontPx.toDouble()
        val q = CssMath.eval(cv, MathCtx(root, root, env)) ?: return null
        return when (q.t) {
            QT.NUMBER, QT.LENGTH, QT.RES -> q.v
            else -> null
        }
    }

    private fun discreteValue(name: String, env: CssEnv): String? = when (name) {
        "orientation" -> if (env.viewportHeightPx >= env.viewportWidthPx) "portrait" else "landscape"
        "prefers-reduced-motion" -> if (env.reducedMotion) "reduce" else "no-preference"
        "prefers-color-scheme" -> if (env.darkScheme) "dark" else "light"
        "forced-colors" -> if (env.forcedColors) "active" else "none"
        "hover", "any-hover" -> if (env.hover) "hover" else "none"
        "pointer", "any-pointer" -> if (env.finePointer) "fine" else "coarse"
        "prefers-contrast" -> "no-preference"
        "dynamic-range", "video-dynamic-range" -> "standard"
        "scripting" -> "enabled"
        "update" -> "fast"
        "display-mode" -> "browser"
        "inverted-colors" -> "none"
        "prefers-reduced-transparency", "prefers-reduced-data" -> "no-preference"
        "overflow-block", "overflow-inline" -> "scroll"
        "device-posture" -> "continuous"
        "color-gamut" -> if (env.wideGamut) "p3" else "srgb"
        else -> null
    }

    private fun discrete(name: String, value: String, env: CssEnv): Boolean {
        if (name == "color-gamut") return value == "srgb" || (value == "p3" && env.wideGamut)
        return discreteValue(name, env) == value
    }

    private fun truthy(name: String, env: CssEnv): Boolean {
        if (name in NUMERIC) return (numeric(name, env) ?: 0.0) != 0.0
        val v = discreteValue(name, env) ?: return false
        return v != "none" && v != "no-preference"
    }
}
