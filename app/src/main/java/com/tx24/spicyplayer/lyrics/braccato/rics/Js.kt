package com.tx24.spicyplayer.lyrics.braccato.rics

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Whitespace as `\s` matches it in a web regex, for use inside patterns. */
internal const val WS = "[\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]"

/** Thrown when a built-in function is missing a required argument; reported as a syntax error. */
internal class UndefinedValueError : RuntimeException("Cannot read properties of undefined (reading 'type')") {
    override fun toString() = "TypeError: $message"
}

/** Number, string and regex behaviour the language's output text depends on. */
internal object Js {
    private val WHITESPACE = intArrayOf(
        0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x20, 0xA0, 0x1680, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF,
    )

    fun isWhitespace(c: Char): Boolean = c.code in 0x2000..0x200A || c.code in WHITESPACE

    fun trim(s: String): String {
        var start = 0
        var end = s.length
        while (start < end && isWhitespace(s[start])) start++
        while (end > start && isWhitespace(s[end - 1])) end--
        return if (start == 0 && end == s.length) s else s.substring(start, end)
    }

    fun isInteger(d: Double): Boolean = d.isFinite() && d == floor(d)

    /** Rounds half up, toward positive infinity. */
    fun round(x: Double): Double {
        if (x.isNaN() || x.isInfinite()) return x
        val f = floor(x)
        return if (x - f >= 0.5) f + 1 else f
    }

    /** The shortest text that reads back as [d], in the exponent forms a browser prints. */
    fun numberToString(d: Double): String {
        if (d.isNaN()) return "NaN"
        if (d == Double.POSITIVE_INFINITY) return "Infinity"
        if (d == Double.NEGATIVE_INFINITY) return "-Infinity"
        if (d == 0.0) return "0"
        val a = abs(d)
        val bd = BigDecimal(d.toString()).stripTrailingZeros()
        if (a >= 1e21 || a < 1e-6) {
            val digits = bd.unscaledValue().abs().toString()
            val exp = digits.length - 1 - bd.scale()
            val mantissa = if (digits.length > 1) digits[0] + "." + digits.substring(1) else digits
            return (if (d < 0) "-" else "") + mantissa + "e" + (if (exp >= 0) "+" else "-") + abs(exp)
        }
        return bd.toPlainString()
    }

    fun toFixed(d: Double, digits: Int): String {
        if (!d.isFinite() || abs(d) >= 1e21) return numberToString(d)
        val text = BigDecimal(abs(d)).setScale(digits, RoundingMode.HALF_UP).toPlainString()
        return if (d < 0) "-$text" else text
    }

    private val FLOAT_PREFIX = Regex("^[+-]?(?:Infinity|(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?)")

    /** Reads the longest number at the start of [s], or NaN. */
    fun parseFloat(s: String): Double {
        var i = 0
        while (i < s.length && isWhitespace(s[i])) i++
        val text = FLOAT_PREFIX.find(s.substring(i))?.value ?: return Double.NaN
        return when {
            text.endsWith("Infinity") -> if (text.startsWith("-")) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
            else -> text.toDouble()
        }
    }

    private fun relativeIndex(d: Double, len: Int): Int {
        val i = if (d.isNaN()) 0.0 else d
        return if (i < 0) max(len + i, 0.0).toInt() else min(i, len.toDouble()).toInt()
    }

    /** `slice` with negative indices counting from the end. */
    fun slice(s: String, start: Double, end: Double = s.length.toDouble()): String {
        val from = relativeIndex(start, s.length)
        val to = relativeIndex(end, s.length)
        return if (from >= to) "" else s.substring(from, to)
    }

    /** Replaces every [search] in [subject] with [replacement], expanding `$$`, `$&`, `` $` `` and `$'`. */
    fun replaceAll(subject: String, search: Char, replacement: String): String {
        if (search !in subject) return subject
        val special = '$' in replacement
        val out = StringBuilder()
        var last = 0
        var i = subject.indexOf(search)
        while (i >= 0) {
            out.append(subject, last, i)
            if (!special) {
                out.append(replacement)
            } else {
                var k = 0
                while (k < replacement.length) {
                    val c = replacement[k]
                    if (c == '$' && k + 1 < replacement.length) {
                        when (replacement[k + 1]) {
                            '$' -> { out.append('$'); k += 2; continue }
                            '&' -> { out.append(search); k += 2; continue }
                            '`' -> { out.append(subject, 0, i); k += 2; continue }
                            '\'' -> { out.append(subject, i + 1, subject.length); k += 2; continue }
                        }
                    }
                    out.append(c)
                    k++
                }
            }
            last = i + 1
            i = subject.indexOf(search, last)
        }
        out.append(subject, last, subject.length)
        return out.toString()
    }
}
