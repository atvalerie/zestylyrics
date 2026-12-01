package com.tx24.spicyplayer.lyrics.braccato.css

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs

/** Evaluates CSS values the way a browser computes them: math functions, units and colours. */
object Values {
    private fun single(text: String): CV? = parseComponents(text).trimWs().singleOrNull()

    private fun eval(text: String, ctx: MathCtx): Q? {
        val cv = single(text) ?: return null
        return CssMath.eval(cv, ctx)
    }

    /** A `<time>` in seconds ("750ms", "0.3s", "calc(750ms + log(3) * 80ms)"); null when not a time. */
    fun time(text: String): Float? = eval(text, MathCtx())?.takeIf { it.t == QT.TIME }?.v?.toFloat()

    /**
     * A `<length>` in px, em and rem resolved against [emPx] and [rootPx], viewport (and container)
     * units against [env]. A unitless 0 is 0. Percentages resolve against [percentBasis] when given.
     */
    fun length(text: String, emPx: Float, rootPx: Float, env: CssEnv? = null, percentBasis: Float? = null): Float? {
        val cv = single(text) ?: return null
        if (cv is TokCV && cv.t.type == T.NUMBER) return if (cv.t.num == 0.0) 0f else null
        val q = CssMath.eval(cv, MathCtx(emPx.toDouble(), rootPx.toDouble(), env, percentBasis?.toDouble())) ?: return null
        return when (q.t) {
            QT.LENGTH -> q.v.toFloat()
            QT.PERCENT -> percentBasis?.let { (q.v * it / 100).toFloat() }
            else -> null
        }
    }

    /** A plain `<number>`, math functions included. */
    fun number(text: String): Float? = eval(text, MathCtx())?.takeIf { it.t == QT.NUMBER }?.v?.toFloat()

    /** A `<percentage>` as its number of percent ("50%" is 50). */
    fun percentage(text: String): Float? = eval(text, MathCtx())?.takeIf { it.t == QT.PERCENT }?.v?.toFloat()

    /** A number or a percentage as a fraction ("0.5" and "50%" are both 0.5). */
    fun fraction(text: String): Float? {
        val q = eval(text, MathCtx()) ?: return null
        return when (q.t) {
            QT.NUMBER -> q.v.toFloat()
            QT.PERCENT -> (q.v / 100).toFloat()
            else -> null
        }
    }

    /** An `<angle>` in degrees. */
    fun angle(text: String): Float? = eval(text, MathCtx())?.takeIf { it.t == QT.ANGLE }?.v?.toFloat()

    /**
     * Any CSS colour as straight sRGB, clipped into the sRGB gamut. `currentcolor` resolves to
     * [currentColor] (null without one); `light-dark()` picks by [dark].
     */
    fun color(text: String, currentColor: Rgba? = null, dark: Boolean = false): Rgba? {
        val ctx = ColorCtx(currentColor?.let { Colors.fromRgba(it) }, dark)
        return Colors.parseText(text, ctx)?.let { Colors.toRgba(it) }
    }

    /** A colour as a computed style serializes it: `rgb(r, g, b)` or `rgba(r, g, b, a)`. */
    fun serializeColor(rgba: Rgba): String = Colors.serialize(rgba)

    /** Splits [text] at top-level commas (outside parentheses and strings), pieces trimmed. */
    fun splitList(text: String): List<String> =
        parseComponents(text).splitTop().map { valueText(it) }.filter { it.isNotEmpty() }

    /** A number with up to six significant digits and no trailing zeros, as computed styles print them. */
    fun format(v: Double): String {
        if (v.isNaN()) return "0"
        if (v.isInfinite()) return if (v > 0) "3.40282e+38" else "-3.40282e+38"
        if (v == 0.0) return "0"
        if (v == Math.rint(v) && abs(v) < 1e15) return v.toLong().toString()
        val bd = BigDecimal(v).round(MathContext(6)).stripTrailingZeros()
        val s = bd.toPlainString()
        return if (s == "-0") "0" else s
    }

    fun format(v: Float): String = format(v.toDouble())

    /** "12.5px" from 12.5. */
    fun px(v: Double): String = format(v) + "px"
}
