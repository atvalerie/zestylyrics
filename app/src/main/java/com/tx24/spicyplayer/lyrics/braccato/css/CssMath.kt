package com.tx24.spicyplayer.lyrics.braccato.css

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.truncate

/** The canonical types of numeric CSS values: px, s, deg, %, Hz, dppx. */
internal enum class QT { NUMBER, LENGTH, TIME, ANGLE, PERCENT, FREQ, RES, FLEX }

internal class Q(val v: Double, val t: QT) {
    override fun toString() = "$v$t"
}

/**
 * What relative units resolve against. [percentBasis] turns percentages into lengths when they mix
 * with them; [vars] binds bare identifiers (relative colour channels).
 */
internal class MathCtx(
    val emPx: Double = 16.0,
    val rootPx: Double = 16.0,
    val env: CssEnv? = null,
    val percentBasis: Double? = null,
    val vars: Map<String, Double>? = null,
    val lhPx: Double = emPx * 1.2,
    val rootLhPx: Double = rootPx * 1.2,
)

internal object CssMath {
    val FUNCTIONS = setOf(
        "calc", "-webkit-calc", "min", "max", "clamp", "round", "mod", "rem", "abs", "sign", "log", "exp", "pow",
        "sqrt", "hypot", "sin", "cos", "tan", "asin", "acos", "atan", "atan2",
    )

    fun isMath(cv: CV) = cv is FnCV && cv.name in FUNCTIONS

    /** Evaluates one numeric component value: a number, percentage, dimension or math function. */
    fun eval(cv: CV, ctx: MathCtx): Q? {
        val q = leaf(cv, ctx, topLevel = true) ?: return null
        return q
    }

    private fun leaf(cv: CV, ctx: MathCtx, topLevel: Boolean): Q? {
        when (cv) {
            is TokCV -> {
                val t = cv.t
                return when (t.type) {
                    T.NUMBER -> Q(t.num, QT.NUMBER)
                    T.PERCENT -> Q(t.num, QT.PERCENT)
                    T.DIMENSION -> unit(t.num, t.unit.lowercase(), ctx)
                    T.IDENT -> if (topLevel) null else constant(t.value.lowercase(), ctx)
                    else -> null
                }
            }
            is FnCV -> {
                if (cv.name !in FUNCTIONS) return null
                val q = function(cv, ctx) ?: return null
                return if (q.v.isNaN()) Q(0.0, q.t) else q
            }
            is BlockCV -> return if (cv.open == T.LPAREN && !topLevel) sum(cv.content, ctx) else null
        }
    }

    private fun constant(name: String, ctx: MathCtx): Q? {
        ctx.vars?.get(name)?.let { return Q(it, QT.NUMBER) }
        return when (name) {
            "e" -> Q(Math.E, QT.NUMBER)
            "pi" -> Q(PI, QT.NUMBER)
            "infinity" -> Q(Double.POSITIVE_INFINITY, QT.NUMBER)
            "-infinity" -> Q(Double.NEGATIVE_INFINITY, QT.NUMBER)
            "nan" -> Q(Double.NaN, QT.NUMBER)
            else -> null
        }
    }

    fun unit(v: Double, unit: String, ctx: MathCtx): Q? {
        val env = ctx.env
        fun vp(f: (CssEnv) -> Float): Q? = env?.let { Q(v * f(it) / 100.0, QT.LENGTH) }
        return when (unit) {
            "px" -> Q(v, QT.LENGTH)
            "cm" -> Q(v * 96.0 / 2.54, QT.LENGTH)
            "mm" -> Q(v * 96.0 / 25.4, QT.LENGTH)
            "q" -> Q(v * 96.0 / 101.6, QT.LENGTH)
            "in" -> Q(v * 96.0, QT.LENGTH)
            "pt" -> Q(v * 96.0 / 72.0, QT.LENGTH)
            "pc" -> Q(v * 16.0, QT.LENGTH)
            "em" -> Q(v * ctx.emPx, QT.LENGTH)
            "rem" -> Q(v * ctx.rootPx, QT.LENGTH)
            "ex", "ch" -> Q(v * ctx.emPx * 0.5, QT.LENGTH)
            "rex", "rch" -> Q(v * ctx.rootPx * 0.5, QT.LENGTH)
            "cap" -> Q(v * ctx.emPx * 0.7, QT.LENGTH)
            "rcap" -> Q(v * ctx.rootPx * 0.7, QT.LENGTH)
            "ic" -> Q(v * ctx.emPx, QT.LENGTH)
            "ric" -> Q(v * ctx.rootPx, QT.LENGTH)
            "lh" -> Q(v * ctx.lhPx, QT.LENGTH)
            "rlh" -> Q(v * ctx.rootLhPx, QT.LENGTH)
            "vw", "svw", "lvw", "dvw", "vi", "svi", "lvi", "dvi", "cqw", "cqi" -> vp { it.viewportWidthPx }
            "vh", "svh", "lvh", "dvh", "vb", "svb", "lvb", "dvb", "cqh", "cqb" -> vp { it.viewportHeightPx }
            "vmin", "svmin", "lvmin", "dvmin", "cqmin" -> vp { min(it.viewportWidthPx, it.viewportHeightPx) }
            "vmax", "svmax", "lvmax", "dvmax", "cqmax" -> vp { max(it.viewportWidthPx, it.viewportHeightPx) }
            "s" -> Q(v, QT.TIME)
            "ms" -> Q(v / 1000.0, QT.TIME)
            "deg" -> Q(v, QT.ANGLE)
            "rad" -> Q(v * 180.0 / PI, QT.ANGLE)
            "grad" -> Q(v * 0.9, QT.ANGLE)
            "turn" -> Q(v * 360.0, QT.ANGLE)
            "hz" -> Q(v, QT.FREQ)
            "khz" -> Q(v * 1000.0, QT.FREQ)
            "dppx", "x" -> Q(v, QT.RES)
            "dpi" -> Q(v / 96.0, QT.RES)
            "dpcm" -> Q(v * 2.54 / 96.0, QT.RES)
            "fr" -> Q(v, QT.FLEX)
            else -> null
        }
    }

    private fun function(f: FnCV, ctx: MathCtx): Q? {
        val args = f.args.splitTop().map { it.trimWs() }
        fun one(): Q? = if (args.size == 1) sum(args[0], ctx) else null
        fun all(): List<Q>? = args.map { sum(it, ctx) ?: return null }
        return when (f.name) {
            "calc", "-webkit-calc" -> one()
            "min", "max" -> {
                val qs = unify(all() ?: return null, ctx) ?: return null
                val v = if (f.name == "min") qs.minOf { it.v } else qs.maxOf { it.v }
                Q(v, qs[0].t)
            }
            "clamp" -> {
                if (args.size != 3) return null
                val lo = if (args[0].singleOrNull()?.isIdent("none") == true) null else sum(args[0], ctx) ?: return null
                val v = sum(args[1], ctx) ?: return null
                val hi = if (args[2].singleOrNull()?.isIdent("none") == true) null else sum(args[2], ctx) ?: return null
                val qs = unify(listOfNotNull(lo, v, hi), ctx) ?: return null
                var r = qs[if (lo != null) 1 else 0].v
                if (hi != null) r = min(r, qs.last().v)
                if (lo != null) r = max(qs[0].v, r)
                Q(r, qs[0].t)
            }
            "round" -> {
                var rest = args
                var strategy = "nearest"
                val first = args.firstOrNull()?.singleOrNull()?.identName?.lowercase()
                if (first in setOf("nearest", "up", "down", "to-zero")) {
                    strategy = first!!
                    rest = args.drop(1)
                }
                if (rest.isEmpty() || rest.size > 2) return null
                val a = sum(rest[0], ctx) ?: return null
                val b = if (rest.size == 2) sum(rest[1], ctx) ?: return null else Q(1.0, a.t)
                val (x, y) = unify(listOf(a, b), ctx) ?: return null
                if (y.v == 0.0) return Q(Double.NaN, x.t)
                val k = x.v / y.v
                val n = when (strategy) {
                    "up" -> ceil(k)
                    "down" -> floor(k)
                    "to-zero" -> truncate(k)
                    else -> floor(k + 0.5)
                }
                Q(n * y.v, x.t)
            }
            "mod", "rem" -> {
                if (args.size != 2) return null
                val (a, b) = unify(all() ?: return null, ctx) ?: return null
                if (b.v == 0.0) return Q(Double.NaN, a.t)
                val q = if (f.name == "mod") floor(a.v / b.v) else truncate(a.v / b.v)
                Q(a.v - b.v * q, a.t)
            }
            "abs" -> one()?.let { Q(abs(it.v), it.t) }
            "sign" -> one()?.let { Q(sign(it.v), QT.NUMBER) }
            "log" -> {
                val qs = all() ?: return null
                if (qs.isEmpty() || qs.size > 2 || qs.any { it.t != QT.NUMBER }) return null
                val v = if (qs.size == 2) ln(qs[0].v) / ln(qs[1].v) else ln(qs[0].v)
                Q(v, QT.NUMBER)
            }
            "exp" -> one()?.takeIf { it.t == QT.NUMBER }?.let { Q(exp(it.v), QT.NUMBER) }
            "sqrt" -> one()?.takeIf { it.t == QT.NUMBER }?.let { Q(sqrt(it.v), QT.NUMBER) }
            "pow" -> {
                val qs = all() ?: return null
                if (qs.size != 2 || qs.any { it.t != QT.NUMBER }) return null
                Q(qs[0].v.pow(qs[1].v), QT.NUMBER)
            }
            "hypot" -> {
                val qs = unify(all() ?: return null, ctx) ?: return null
                Q(sqrt(qs.sumOf { it.v * it.v }), qs[0].t)
            }
            "sin", "cos", "tan" -> {
                val q = one() ?: return null
                val rad = when (q.t) {
                    QT.NUMBER -> q.v
                    QT.ANGLE -> q.v * PI / 180.0
                    else -> return null
                }
                Q(when (f.name) { "sin" -> sin(rad); "cos" -> cos(rad); else -> tan(rad) }, QT.NUMBER)
            }
            "asin", "acos", "atan" -> {
                val q = one()?.takeIf { it.t == QT.NUMBER } ?: return null
                val r = when (f.name) { "asin" -> asin(q.v); "acos" -> acos(q.v); else -> atan(q.v) }
                Q(r * 180.0 / PI, QT.ANGLE)
            }
            "atan2" -> {
                if (args.size != 2) return null
                val (a, b) = unify(all() ?: return null, ctx) ?: return null
                Q(atan2(a.v, b.v) * 180.0 / PI, QT.ANGLE)
            }
            else -> null
        }
    }

    /** Brings values to one type, turning percentages into lengths where a basis is known. */
    private fun unify(qs: List<Q>, ctx: MathCtx): List<Q>? {
        if (qs.isEmpty()) return null
        val types = qs.map { it.t }.toSet()
        if (types.size == 1) return qs
        if (types.size == 2 && QT.PERCENT in types) {
            val other = types.first { it != QT.PERCENT }
            if (other == QT.NUMBER) return null
            val basis = ctx.percentBasis ?: return null
            return qs.map { if (it.t == QT.PERCENT) Q(it.v * basis / 100.0, other) else it }
        }
        return null
    }

    /** Parses and evaluates a sum: products joined by whitespace-surrounded `+` and `-`. */
    fun sum(items: List<CV>, ctx: MathCtx): Q? {
        val list = items.trimWs()
        if (list.isEmpty()) return null
        val pos = intArrayOf(0)
        var acc = product(list, pos, ctx) ?: return null
        while (true) {
            val wsBefore = skipWs(list, pos)
            if (pos[0] >= list.size) return acc
            val op = list[pos[0]]
            val plus = op.isDelim('+')
            if (!plus && !op.isDelim('-')) return null
            if (!wsBefore) return null
            pos[0]++
            if (!skipWs(list, pos)) return null
            val rhs = product(list, pos, ctx) ?: return null
            val (a, b) = unify(listOf(acc, rhs), ctx) ?: return null
            acc = Q(if (plus) a.v + b.v else a.v - b.v, a.t)
        }
    }

    private fun skipWs(list: List<CV>, pos: IntArray): Boolean {
        var any = false
        while (pos[0] < list.size && list[pos[0]].isWs) {
            pos[0]++
            any = true
        }
        return any
    }

    private fun product(list: List<CV>, pos: IntArray, ctx: MathCtx): Q? {
        skipWs(list, pos)
        if (pos[0] >= list.size) return null
        var acc = leaf(list[pos[0]++], ctx, topLevel = false) ?: return null
        while (true) {
            val save = pos[0]
            skipWs(list, pos)
            if (pos[0] >= list.size) return acc
            val op = list[pos[0]]
            val mul = op.isDelim('*')
            if (!mul && !op.isDelim('/')) {
                pos[0] = save
                return acc
            }
            pos[0]++
            skipWs(list, pos)
            if (pos[0] >= list.size) return null
            val rhs = leaf(list[pos[0]++], ctx, topLevel = false) ?: return null
            acc = if (mul) {
                when {
                    acc.t == QT.NUMBER -> Q(acc.v * rhs.v, rhs.t)
                    rhs.t == QT.NUMBER -> Q(acc.v * rhs.v, acc.t)
                    else -> return null
                }
            } else {
                when {
                    rhs.t == QT.NUMBER -> Q(acc.v / rhs.v, acc.t)
                    rhs.t == acc.t -> Q(acc.v / rhs.v, QT.NUMBER)
                    else -> {
                        val (a, b) = unify(listOf(acc, rhs), ctx) ?: return null
                        Q(a.v / b.v, QT.NUMBER)
                    }
                }
            }
        }
    }
}
