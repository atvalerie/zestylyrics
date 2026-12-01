package com.tx24.spicyplayer.lyrics.braccato.rics

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class ColorFormat { Hex, Rgb, Hsl, Oklch }

internal sealed class Value {
    /** The name `type-of` reports. */
    abstract val typeName: String
}

internal data class NumberValue(val value: Double, val unit: String = "") : Value() {
    override val typeName get() = "number"
}

internal data class StringValue(val value: String, val quoted: Boolean) : Value() {
    override val typeName get() = "string"
}

internal data class ColorValue(
    val r: Double,
    val g: Double,
    val b: Double,
    val a: Double,
    /** Text to print the colour as, kept for named colours. */
    val original: String? = null,
    val format: ColorFormat? = null,
) : Value() {
    override val typeName get() = "color"
}

internal data class BooleanValue(val value: Boolean) : Value() {
    override val typeName get() = "boolean"
}

/** A list separated by ',' or ' '. */
internal data class ListValue(val values: List<Value>, val separator: Char) : Value() {
    override val typeName get() = "list"
}

internal data class MapValue(val entries: LinkedHashMap<String, Value>) : Value() {
    override val typeName get() = "map"
}

internal object NullValue : Value() {
    override val typeName get() = "null"
}

internal object Values {
    fun toCss(value: Value): String = when (value) {
        is NumberValue -> numberToCss(value)
        is StringValue -> if (value.quoted) "\"${value.value}\"" else value.value
        is ColorValue -> Colors.toCss(value)
        is BooleanValue -> if (value.value) "true" else "false"
        is ListValue -> value.values.joinToString(if (value.separator == ',') ", " else " ") { toCss(it) }
        is MapValue -> value.entries.entries.joinToString(", ", "(", ")") { "${it.key}: ${toCss(it.value)}" }
        NullValue -> "null"
    }

    private val TRAILING_ZEROS = Regex("\\.?0+$")

    private fun numberToCss(n: NumberValue): String {
        if (Js.isInteger(n.value)) return Js.numberToString(n.value) + n.unit
        val rounded = Js.round(n.value * 1e6) / 1e6
        val text = Js.numberToString(rounded)
        if ('e' in text || 'E' in text) {
            return Js.toFixed(rounded, 10).replaceFirst(TRAILING_ZEROS, "") + n.unit
        }
        return text + n.unit
    }
}

internal object Colors {
    private val NAMED = mapOf(
        "black" to intArrayOf(0, 0, 0),
        "white" to intArrayOf(255, 255, 255),
        "red" to intArrayOf(255, 0, 0),
        "green" to intArrayOf(0, 128, 0),
        "blue" to intArrayOf(0, 0, 255),
        "yellow" to intArrayOf(255, 255, 0),
        "cyan" to intArrayOf(0, 255, 255),
        "magenta" to intArrayOf(255, 0, 255),
        "gray" to intArrayOf(128, 128, 128),
        "grey" to intArrayOf(128, 128, 128),
        "silver" to intArrayOf(192, 192, 192),
        "maroon" to intArrayOf(128, 0, 0),
        "olive" to intArrayOf(128, 128, 0),
        "lime" to intArrayOf(0, 255, 0),
        "aqua" to intArrayOf(0, 255, 255),
        "teal" to intArrayOf(0, 128, 128),
        "navy" to intArrayOf(0, 0, 128),
        "fuchsia" to intArrayOf(255, 0, 255),
        "purple" to intArrayOf(128, 0, 128),
        "orange" to intArrayOf(255, 165, 0),
        "pink" to intArrayOf(255, 192, 203),
        "brown" to intArrayOf(165, 42, 42),
        "transparent" to intArrayOf(0, 0, 0),
    )

    private val HEX = Regex("#([0-9a-f]{3,8})", RegexOption.IGNORE_CASE)
    private val RGB = Regex("rgba?$WS*\\($WS*(\\d+)$WS*,$WS*(\\d+)$WS*,$WS*(\\d+)$WS*(?:,$WS*([\\d.]+))?$WS*\\)")
    private val OKLCH = Regex(
        "oklch$WS*\\($WS*([\\d.]+)(%?)$WS+([\\d.]+)$WS+([\\d.]+)(?:deg)?$WS*(?:/$WS*([\\d.]+)(%?))?$WS*\\)",
    )

    private const val DEG_TO_RAD = PI / 180
    private const val RAD_TO_DEG = 180 / PI

    fun parse(input: String): ColorValue? {
        val trimmed = Js.trim(input).lowercase()

        NAMED[trimmed]?.let { c ->
            return ColorValue(
                c[0].toDouble(), c[1].toDouble(), c[2].toDouble(),
                if (trimmed == "transparent") 0.0 else 1.0,
                original = trimmed,
                format = ColorFormat.Hex,
            )
        }

        HEX.matchEntire(trimmed)?.let { m ->
            val hex = m.groupValues[1]
            fun pair(i: Int) = hex.substring(i, i + 2).toInt(16).toDouble()
            fun single(i: Int) = "${hex[i]}${hex[i]}".toInt(16).toDouble()
            return when (hex.length) {
                3 -> ColorValue(single(0), single(1), single(2), 1.0, format = ColorFormat.Hex)
                4 -> ColorValue(single(0), single(1), single(2), single(3) / 255, format = ColorFormat.Hex)
                6 -> ColorValue(pair(0), pair(2), pair(4), 1.0, format = ColorFormat.Hex)
                8 -> ColorValue(pair(0), pair(2), pair(4), pair(6) / 255, format = ColorFormat.Hex)
                else -> null
            }
        }

        RGB.matchEntire(trimmed)?.let { m ->
            val g = m.groupValues
            return ColorValue(
                g[1].toDouble(), g[2].toDouble(), g[3].toDouble(),
                if (g[4].isNotEmpty()) Js.parseFloat(g[4]) else 1.0,
                format = ColorFormat.Rgb,
            )
        }

        OKLCH.matchEntire(trimmed)?.let { m ->
            val g = m.groupValues
            var l = Js.parseFloat(g[1])
            if (g[2] == "%") l /= 100
            val c = Js.parseFloat(g[3])
            val h = Js.parseFloat(g[4])
            var a = 1.0
            if (g[5].isNotEmpty()) {
                a = Js.parseFloat(g[5])
                if (g[6] == "%") a /= 100
            }
            val (r, gg, b) = oklchToRgb(l, c, h)
            return ColorValue(r, gg, b, a, format = ColorFormat.Oklch)
        }

        return null
    }

    fun toCss(value: ColorValue): String {
        value.original?.let { if (it.isNotEmpty()) return it }
        val (r, g, b, a) = listOf(value.r, value.g, value.b, value.a)
        fun n(d: Double) = Js.numberToString(d)
        fun ri(d: Double) = n(Js.round(d))
        return when (value.format) {
            ColorFormat.Oklch -> {
                val (l, c, h) = rgbToOklch(r, g, b)
                if (a == 1.0) "oklch(${n(round(l * 100, 1))}% ${n(round(c, 3))} ${n(round(h, 3))})"
                else "oklch(${n(round(l * 100, 1))}% ${n(round(c, 3))} ${n(round(h, 3))} / ${n(round(a, 2))})"
            }
            ColorFormat.Hsl -> {
                val (h, s, l) = rgbToHsl(r, g, b)
                if (a == 1.0) "hsl(${n(round(h, 1))}, ${n(round(s, 1))}%, ${n(round(l, 1))}%)"
                else "hsla(${n(round(h, 1))}, ${n(round(s, 1))}%, ${n(round(l, 1))}%, ${n(round(a, 2))})"
            }
            ColorFormat.Rgb ->
                if (a == 1.0) "rgb(${ri(r)}, ${ri(g)}, ${ri(b)})"
                else "rgba(${ri(r)}, ${ri(g)}, ${ri(b)}, ${n(round(a, 2))})"
            ColorFormat.Hex, null ->
                if (a == 1.0) "#${hex(r)}${hex(g)}${hex(b)}"
                else "rgba(${ri(r)}, ${ri(g)}, ${ri(b)}, ${n(round(a, 2))})"
        }
    }

    private fun hex(d: Double): String {
        val v = Js.round(max(0.0, min(255.0, d)))
        if (v.isNaN()) return "NaN"
        val text = v.toInt().toString(16)
        return if (text.length == 1) "0$text" else text
    }

    private fun round(d: Double, decimals: Int): Double {
        val factor = when (decimals) { 0 -> 1.0; 1 -> 10.0; 2 -> 100.0; else -> 1000.0 }
        return Js.round(d * factor) / factor
    }

    fun rgbToHsl(r0: Double, g0: Double, b0: Double): Triple<Double, Double, Double> {
        val r = r0 / 255
        val g = g0 / 255
        val b = b0 / 255
        val mx = jsMax(r, g, b)
        val mn = jsMin(r, g, b)
        val l = (mx + mn) / 2
        var h = 0.0
        var s = 0.0
        if (mx != mn) {
            val d = mx - mn
            s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
            h = when {
                mx == r -> ((g - b) / d + (if (g < b) 6 else 0)) * 60
                mx == g -> ((b - r) / d + 2) * 60
                mx == b -> ((r - g) / d + 4) * 60
                else -> 0.0
            }
        }
        return Triple(h, s * 100, l * 100)
    }

    fun hslToRgb(h0: Double, s0: Double, l0: Double): Triple<Double, Double, Double> {
        val h = ((h0 % 360) + 360) % 360
        val s = jsMax(0.0, jsMin(100.0, s0)) / 100
        val l = jsMax(0.0, jsMin(100.0, l0)) / 100
        val c = (1 - kotlin.math.abs(2 * l - 1)) * s
        val x = c * (1 - kotlin.math.abs((h / 60) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when {
            h < 60 -> Triple(c, x, 0.0)
            h < 120 -> Triple(x, c, 0.0)
            h < 180 -> Triple(0.0, c, x)
            h < 240 -> Triple(0.0, x, c)
            h < 300 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        return Triple(Js.round((r + m) * 255), Js.round((g + m) * 255), Js.round((b + m) * 255))
    }

    private fun toLinear(x0: Double): Double {
        val x = x0 / 255
        return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
    }

    private fun toSrgb(x: Double): Double {
        if (x <= 0) return 0.0
        if (x >= 1) return 255.0
        return Js.round((if (x <= 0.0031308) 12.92 * x else 1.055 * x.pow(1 / 2.4) - 0.055) * 255)
    }

    private fun rgbToOklch(r: Double, g: Double, b: Double): Triple<Double, Double, Double> {
        val lr = toLinear(r)
        val lg = toLinear(g)
        val lb = toLinear(b)
        val l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
        val m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
        val s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
        val bigL = 0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s
        val a = 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s
        val bb = 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s
        val c = sqrt(a * a + bb * bb)
        var h = atan2(bb, a) * RAD_TO_DEG
        if (h < 0) h += 360
        return Triple(bigL, c, h)
    }

    private fun oklchToRgb(l: Double, c: Double, h: Double): Triple<Double, Double, Double> {
        val hRad = h * DEG_TO_RAD
        val a = c * cos(hRad)
        val b = c * sin(hRad)
        val l1 = l + 0.3963377774 * a + 0.2158037573 * b
        val m1 = l - 0.1055613458 * a - 0.0638541728 * b
        val s1 = l - 0.0894841775 * a - 1.291485548 * b
        val l3 = l1 * l1 * l1
        val m3 = m1 * m1 * m1
        val s3 = s1 * s1 * s1
        return Triple(
            toSrgb(4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3),
            toSrgb(-1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3),
            toSrgb(-0.0041960863 * l3 - 0.7034186147 * m3 + 1.707614701 * s3),
        )
    }
}

/** The largest of [xs], or NaN when any is NaN. */
internal fun jsMax(vararg xs: Double): Double {
    var result = Double.NEGATIVE_INFINITY
    for (x in xs) {
        if (x.isNaN()) return Double.NaN
        if (x > result) result = x
    }
    return result
}

internal fun jsMin(vararg xs: Double): Double {
    var result = Double.POSITIVE_INFINITY
    for (x in xs) {
        if (x.isNaN()) return Double.NaN
        if (x < result) result = x
    }
    return result
}
