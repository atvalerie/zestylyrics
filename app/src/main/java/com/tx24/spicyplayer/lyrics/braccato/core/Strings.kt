package com.tx24.spicyplayer.lyrics.braccato.core

/** Unicode whitespace, strict number parsing and rounding shared by the text and theme readers. */
object Strings {
    /** The Unicode `White_Space` property. Every such character is in the BMP. */
    fun isWhitespace(c: Char): Boolean = when (c.code) {
        in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }

    fun isAllWhitespace(text: String): Boolean = text.all(::isWhitespace)

    /** [text] without leading and trailing Unicode whitespace. */
    fun trim(text: String): String {
        var start = 0
        var end = text.length
        while (start < end && isWhitespace(text[start])) start++
        while (end > start && isWhitespace(text[end - 1])) end--
        return text.substring(start, end)
    }

    /** Pieces of [text] between runs of Unicode whitespace, empty ones dropped. */
    fun splitWhitespace(text: String): List<String> {
        val out = ArrayList<String>()
        var start = -1
        for (i in text.indices) {
            if (isWhitespace(text[i])) {
                if (start >= 0) out += text.substring(start, i)
                start = -1
            } else if (start < 0) {
                start = i
            }
        }
        if (start >= 0) out += text.substring(start)
        return out
    }

    private val DECIMAL = Regex("""[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?""")
    private val SPECIAL = Regex("""([+-]?)(inf|infinity|nan)""", RegexOption.IGNORE_CASE)

    /**
     * A decimal number with no surrounding whitespace, as `1`, `-.5`, `2.`, `1e3`, `inf` or `NaN`;
     * null for anything else (hex, type suffixes, padding).
     */
    fun parseDouble(text: String): Double? {
        if (DECIMAL.matches(text)) return text.toDoubleOrNull()
        val special = SPECIAL.matchEntire(text) ?: return null
        val negative = special.groupValues[1] == "-"
        return when (special.groupValues[2].lowercase()) {
            "nan" -> Double.NaN
            else -> if (negative) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        }
    }

    fun parseFloat(text: String): Float? {
        if (DECIMAL.matches(text)) return text.toFloatOrNull()
        return parseDouble(text)?.toFloat()
    }

    /** Rounds half away from zero. */
    fun round(x: Double): Double {
        if (x.isNaN() || x.isInfinite()) return x
        val whole = kotlin.math.truncate(x)
        return if (kotlin.math.abs(x - whole) >= 0.5) whole + kotlin.math.sign(x) else whole
    }
}
