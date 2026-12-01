package com.tx24.spicyplayer.lyrics.braccato.theme

import com.tx24.spicyplayer.lyrics.braccato.core.Strings
import kotlin.math.abs

/** Seconds from a CSS time ("0.166s", "750ms"); null when it is not one. */
fun parseSeconds(text: String): Float? {
    val t = Strings.trim(text)
    if (t.endsWith("ms")) return Strings.parseFloat(Strings.trim(t.dropLast(2)))?.let { it / 1000f }
    if (t.endsWith("s")) return Strings.parseFloat(Strings.trim(t.dropLast(1)))
    return null
}

/** The address in a single CSS `url()`: not gradients or lists. */
fun cssUrl(value: String): String? {
    val v = Strings.trim(value)
    val afterOpen = when {
        v.startsWith("url(") -> v.substring(4)
        v.startsWith("URL(") -> v.substring(4)
        else -> return null
    }
    if (!afterOpen.endsWith(")")) return null
    val inner = Strings.trim(afterOpen.dropLast(1))
    val unquoted = when (inner.firstOrNull()) {
        '"', '\'' -> {
            val q = inner[0]
            if (inner.length < 2 || inner.last() != q) return null
            inner.substring(1, inner.length - 1)
        }
        else -> {
            if (inner.any { Strings.isWhitespace(it) || it in "'\"()" }) return null
            inner
        }
    }
    return unquoted.ifEmpty { null }
}

/**
 * The text of a quoted CSS string (`"♫"`, `'No lyrics'`), with escapes undone; null when the
 * value is not a string.
 */
fun cssString(value: String): String? {
    val v = Strings.trim(value)
    val quote = v.firstOrNull()?.takeIf { it == '"' || it == '\'' } ?: return null
    if (v.length < 2 || v.last() != quote) return null
    val inner = v.substring(1, v.length - 1)
    val out = StringBuilder(inner.length)
    var i = 0
    while (i < inner.length) {
        val c = inner[i++]
        if (c != '\\') {
            out.append(c)
            continue
        }
        // A hex escape (`\266B`) or an escaped character.
        var j = i
        while (j < inner.length && j - i < 6 && isHex(inner[j])) j++
        if (j == i) {
            if (i < inner.length) out.append(inner[i++])
            continue
        }
        val code = inner.substring(i, j).toInt(16)
        i = j
        if (i < inner.length && inner[i] == ' ') i++
        if (code <= 0x10FFFF && code !in 0xD800..0xDFFF) out.appendCodePoint(code)
    }
    return out.toString()
}

private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

/** A number or a percentage as an opacity: `0.5` or `50%`, clamped to 0..1. Null when unset or unreadable. */
fun fraction(value: String): Float? = numberOrPercent(value)?.coerceIn(0f, 1f)

/** `0.5` or `50%` as 0.5; null when unreadable or not finite. */
internal fun numberOrPercent(value: String): Float? {
    val v = Strings.trim(value)
    val parsed = if (v.endsWith("%")) Strings.parseFloat(Strings.trim(v.dropLast(1)))?.let { it / 100f } else Strings.parseFloat(v)
    return parsed?.takeIf { it.isFinite() }
}

/**
 * [text] cut at [separator] (or any whitespace, for a space) outside parentheses, pieces trimmed
 * and empty ones dropped.
 */
fun splitTopLevel(text: String, separator: Char): List<String> {
    val pieces = ArrayList<String>()
    var depth = 0
    var start = 0
    for ((i, c) in text.withIndex()) {
        when {
            c == '(' -> depth++
            c == ')' -> depth--
            depth == 0 && (c == separator || (separator == ' ' && Strings.isWhitespace(c))) -> {
                pieces += text.substring(start, i)
                start = i + 1
            }
        }
    }
    pieces += text.substring(start)
    return pieces.map(Strings::trim).filter { it.isNotEmpty() }
}

/**
 * A list of numbers or lengths, as `1 0.88 0.72` or `0 1.125px 2.5px`, separated by spaces or
 * commas. Lengths are px or rem; anything else ends the list where it is.
 */
fun parseList(value: String, rootFontPx: Float): List<Float> {
    val out = ArrayList<Float>()
    val tokens = ArrayList<String>()
    val token = StringBuilder()
    for (c in value) {
        if (Strings.isWhitespace(c) || c == ',') {
            if (token.isNotEmpty()) tokens += token.toString()
            token.clear()
        } else {
            token.append(c)
        }
    }
    if (token.isNotEmpty()) tokens += token.toString()
    for (t in tokens) {
        val parsed = when {
            t.endsWith("rem") -> Strings.parseFloat(t.dropLast(3))?.let { it * rootFontPx }
            t.endsWith("px") -> Strings.parseFloat(t.dropLast(2))
            else -> Strings.parseFloat(t)
        }
        if (parsed == null || !parsed.isFinite()) break
        out += parsed
    }
    return out
}

/** One shadow of a `text-shadow` list, lengths in CSS pixels. */
data class TextShadow(
    /** The colour as the theme wrote it; the text's own colour when it gave none. */
    val color: String,
    val x: Float,
    val y: Float,
    val blur: Float,
) {
    /** How far past the text the shadow can reach, CSS pixels. */
    fun reach(): Float = maxOf(abs(x), abs(y)) + 1.5f * blur
}

/**
 * A `text-shadow` value: comma-separated shadows of an optional colour and two or three lengths in
 * px, em or rem. A shadow that cannot be read is left out. `none` and the empty value give none.
 */
fun parseTextShadows(value: String, emPx: Float, rootFontPx: Float, currentColor: String): List<TextShadow> {
    val v = Strings.trim(value)
    if (v.isEmpty() || v == "none") return emptyList()
    fun length(token: String): Float? {
        val parsed = when {
            token.endsWith("rem") -> Strings.parseFloat(token.dropLast(3))?.let { it * rootFontPx }
            token.endsWith("em") -> Strings.parseFloat(token.dropLast(2))?.let { it * emPx }
            token.endsWith("px") -> Strings.parseFloat(token.dropLast(2))
            else -> Strings.parseFloat(token)?.takeIf { it == 0f }
        }
        return parsed?.takeIf { it.isFinite() }
    }
    return splitTopLevel(v, ',').mapNotNull { shadow ->
        val lengths = ArrayList<Float>()
        var color: String? = null
        for (token in splitTopLevel(shadow, ' ')) {
            val len = length(token)
            when {
                len != null -> lengths += len
                color == null && token.equals("currentcolor", ignoreCase = true) -> color = currentColor
                color == null -> color = token
                else -> return@mapNotNull null
            }
        }
        if (lengths.size !in 2..3) return@mapNotNull null
        TextShadow(
            color = color ?: currentColor,
            x = lengths[0],
            y = lengths[1],
            blur = maxOf(lengths.getOrElse(2) { 0f }, 0f),
        )
    }
}
