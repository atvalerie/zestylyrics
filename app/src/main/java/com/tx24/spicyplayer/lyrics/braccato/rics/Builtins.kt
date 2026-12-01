package com.tx24.spicyplayer.lyrics.braccato.rics

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.random.Random

/** The built-in functions, by name. A missing required argument throws [UndefinedValueError]. */
internal object Builtins {
    private fun List<Value>.req(i: Int): Value = getOrNull(i) ?: throw UndefinedValueError()

    private fun number(v: Value, fallback: Double = 0.0): Double = when (v) {
        is NumberValue -> v.value
        is StringValue -> Js.parseFloat(v.value).let { if (it.isNaN()) fallback else it }
        else -> fallback
    }

    private fun color(v: Value): ColorValue? = when (v) {
        is ColorValue -> v
        is StringValue -> Colors.parse(v.value)
        else -> null
    }

    private val EDGE_QUOTES = Regex("^[\"']|[\"']\\z")

    private fun string(v: Value): String = Values.toCss(v).replace(EDGE_QUOTES, "")

    private fun unitOf(v: Value) = if (v is NumberValue) v.unit else ""

    private fun adjustLightness(c: ColorValue, amount: Double, darken: Boolean): ColorValue {
        val (h, s, l) = Colors.rgbToHsl(c.r, c.g, c.b)
        val newL = if (darken) jsMax(0.0, l - amount) else jsMin(100.0, l + amount)
        val (r, g, b) = Colors.hslToRgb(h, s, newL)
        return ColorValue(r, g, b, c.a, format = c.format)
    }

    private fun adjustSaturation(c: ColorValue, amount: Double, desaturate: Boolean): ColorValue {
        val (h, s, l) = Colors.rgbToHsl(c.r, c.g, c.b)
        val newS = if (desaturate) jsMax(0.0, s - amount) else jsMin(100.0, s + amount)
        val (r, g, b) = Colors.hslToRgb(h, newS, l)
        return ColorValue(r, g, b, c.a, format = c.format)
    }

    private fun rotateHue(c: ColorValue, degrees: Double): ColorValue {
        val (h, s, l) = Colors.rgbToHsl(c.r, c.g, c.b)
        val (r, g, b) = Colors.hslToRgb(h + degrees, s, l)
        return ColorValue(r, g, b, c.a, format = c.format)
    }

    private fun colorOp(args: List<Value>, op: (ColorValue, Double) -> Value): Value {
        val c = color(args.req(0))
        val amount = number(args.req(1), 10.0)
        return if (c == null) args[0] else op(c, amount)
    }

    private fun hslArgs(args: List<Value>): Triple<Double, Double, Double> {
        val h = number(args.req(0))
        val s = number(args.req(1))
        val l = number(args.req(2))
        return Colors.hslToRgb(h, s, l)
    }

    private fun rounding(args: List<Value>, f: (Double) -> Double): Value {
        val n = number(args.req(0))
        return NumberValue(f(n), unitOf(args[0]))
    }

    private fun separatorOf(args: List<Value>): Char {
        val sep = args.getOrNull(2)?.let { string(it) } ?: ","
        return if (sep == " ") ' ' else ','
    }

    val all: Map<String, (List<Value>) -> Value> = mapOf(
        "lighten" to { a -> colorOp(a) { c, n -> adjustLightness(c, n, false) } },
        "darken" to { a -> colorOp(a) { c, n -> adjustLightness(c, n, true) } },
        "saturate" to { a -> colorOp(a) { c, n -> adjustSaturation(c, n, false) } },
        "desaturate" to { a -> colorOp(a) { c, n -> adjustSaturation(c, n, true) } },
        "adjust-hue" to { a ->
            val c = color(a.req(0))
            val degrees = number(a.req(1), 0.0)
            if (c == null) a[0] else rotateHue(c, degrees)
        },
        "rgba" to { a ->
            if (a.size == 2) {
                val c = color(a[0])
                val alpha = number(a[1], 1.0)
                if (c == null) a[0] else ColorValue(c.r, c.g, c.b, alpha, format = c.format)
            } else {
                val r = Js.round(number(a.req(0)))
                val g = Js.round(number(a.req(1)))
                val b = Js.round(number(a.req(2)))
                val alpha = a.getOrNull(3)?.let { number(it, 1.0) } ?: 1.0
                ColorValue(r, g, b, alpha, format = ColorFormat.Rgb)
            }
        },
        "rgb" to { a ->
            ColorValue(
                Js.round(number(a.req(0))), Js.round(number(a.req(1))), Js.round(number(a.req(2))), 1.0,
                format = ColorFormat.Rgb,
            )
        },
        "hsl" to { a ->
            val (r, g, b) = hslArgs(a)
            ColorValue(r, g, b, 1.0, format = ColorFormat.Hsl)
        },
        "hsla" to { a ->
            val h = number(a.req(0))
            val s = number(a.req(1))
            val l = number(a.req(2))
            val alpha = a.getOrNull(3)?.let { number(it, 1.0) } ?: 1.0
            val (r, g, b) = Colors.hslToRgb(h, s, l)
            ColorValue(r, g, b, alpha, format = ColorFormat.Hsl)
        },
        "mix" to { a ->
            val c1 = color(a.req(0))
            val c2 = color(a.req(1))
            val weight = a.getOrNull(2)?.let { number(it, 50.0) / 100 } ?: 0.5
            if (c1 == null || c2 == null) {
                a[0]
            } else {
                val w = weight * 2 - 1
                val alpha = c1.a - c2.a
                val w1 = ((if (w * alpha == -1.0) w else (w + alpha) / (1 + w * alpha)) + 1) / 2
                val w2 = 1 - w1
                ColorValue(
                    Js.round(c1.r * w1 + c2.r * w2),
                    Js.round(c1.g * w1 + c2.g * w2),
                    Js.round(c1.b * w1 + c2.b * w2),
                    c1.a * weight + c2.a * (1 - weight),
                    format = c1.format,
                )
            }
        },
        "red" to { a -> NumberValue(color(a.req(0))?.r ?: 0.0) },
        "green" to { a -> NumberValue(color(a.req(0))?.g ?: 0.0) },
        "blue" to { a -> NumberValue(color(a.req(0))?.b ?: 0.0) },
        "alpha" to { a -> NumberValue(color(a.req(0))?.a ?: 1.0) },
        "opacity" to { a -> NumberValue(color(a.req(0))?.a ?: 1.0) },
        "hue" to { a ->
            val c = color(a.req(0))
            NumberValue(if (c == null) 0.0 else Colors.rgbToHsl(c.r, c.g, c.b).first, "deg")
        },
        "saturation" to { a ->
            val c = color(a.req(0))
            NumberValue(if (c == null) 0.0 else Colors.rgbToHsl(c.r, c.g, c.b).second, "%")
        },
        "lightness" to { a ->
            val c = color(a.req(0))
            NumberValue(if (c == null) 0.0 else Colors.rgbToHsl(c.r, c.g, c.b).third, "%")
        },
        "complement" to { a ->
            val c = color(a.req(0))
            if (c == null) a[0] else rotateHue(c, 180.0)
        },
        "invert" to { a ->
            val c = color(a.req(0))
            if (c == null) a[0] else ColorValue(255 - c.r, 255 - c.g, 255 - c.b, c.a, format = c.format)
        },
        "grayscale" to { a ->
            val c = color(a.req(0))
            if (c == null) a[0] else adjustSaturation(c, 100.0, true)
        },
        "percentage" to { a -> NumberValue(number(a.req(0)) * 100, "%") },
        "round" to { a -> rounding(a) { Js.round(it) } },
        "ceil" to { a -> rounding(a) { ceil(it) } },
        "floor" to { a -> rounding(a) { floor(it) } },
        "abs" to { a -> rounding(a) { abs(it) } },
        "min" to { a ->
            val numbers = a.map { number(it, Double.POSITIVE_INFINITY) }
            val m = jsMin(*numbers.toDoubleArray())
            val idx = numbers.indexOfFirst { it == m }
            NumberValue(m, a.getOrNull(idx)?.let { unitOf(it) } ?: "")
        },
        "max" to { a ->
            val numbers = a.map { number(it, Double.NEGATIVE_INFINITY) }
            val m = jsMax(*numbers.toDoubleArray())
            val idx = numbers.indexOfFirst { it == m }
            NumberValue(m, a.getOrNull(idx)?.let { unitOf(it) } ?: "")
        },
        "random" to { a ->
            val limit = if (a.isNotEmpty()) number(a[0], 1.0) else 1.0
            if (limit <= 1) NumberValue(Random.nextDouble()) else NumberValue(floor(Random.nextDouble() * limit) + 1)
        },
        "unit" to { a -> StringValue(unitOf(a.req(0)), true) },
        "unitless" to { a ->
            val v = a.req(0)
            BooleanValue(if (v is NumberValue) v.unit.isEmpty() else true)
        },
        "str-length" to { a -> NumberValue(string(a.req(0)).length.toDouble()) },
        "str-slice" to { a ->
            val str = string(a.req(0))
            val start = floor(number(a.req(1), 1.0)) - 1
            val end = a.getOrNull(2)?.let { floor(number(it, str.length.toDouble())) } ?: str.length.toDouble()
            StringValue(Js.slice(str, start, end), false)
        },
        "str-index" to { a ->
            val idx = string(a.req(0)).indexOf(string(a.req(1)))
            NumberValue(if (idx == -1) 0.0 else idx + 1.0)
        },
        "str-insert" to { a ->
            val str = string(a.req(0))
            val insert = string(a.req(1))
            val idx = floor(number(a.req(2), 1.0)) - 1
            StringValue(Js.slice(str, 0.0, idx) + insert + Js.slice(str, idx), false)
        },
        "to-upper-case" to { a -> StringValue(string(a.req(0)).uppercase(), false) },
        "to-lower-case" to { a -> StringValue(string(a.req(0)).lowercase(), false) },
        "quote" to { a -> StringValue(string(a.req(0)), true) },
        "unquote" to { a -> StringValue(string(a.req(0)), false) },
        "length" to { a ->
            when (val v = a.req(0)) {
                is ListValue -> NumberValue(v.values.size.toDouble())
                is MapValue -> NumberValue(v.entries.size.toDouble())
                else -> NumberValue(1.0)
            }
        },
        "nth" to { a ->
            var n = floor(number(a.req(1), 1.0))
            val list = a.req(0)
            if (list is ListValue) {
                if (n < 0) n += list.values.size + 1
                if (n >= 1 && n <= list.values.size) list.values[n.toInt() - 1] else NullValue
            } else {
                NullValue
            }
        },
        "join" to { a ->
            val l1 = a.req(0)
            val l2 = a.req(1)
            val values = (if (l1 is ListValue) l1.values else listOf(l1)) + (if (l2 is ListValue) l2.values else listOf(l2))
            ListValue(values, separatorOf(a))
        },
        "append" to { a ->
            val list = a.req(0)
            val values = if (list is ListValue) list.values + a.req(1) else listOf(list, a.req(1))
            ListValue(values, separatorOf(a))
        },
        "index" to { a ->
            val list = a.req(0)
            if (list !is ListValue) {
                NullValue
            } else {
                val target = Values.toCss(a.req(1))
                val idx = list.values.indexOfFirst { Values.toCss(it) == target }
                NumberValue(if (idx == -1) 0.0 else idx + 1.0)
            }
        },
        "map-get" to { a ->
            val key = string(a.req(1))
            val map = a.req(0)
            if (map is MapValue) map.entries[key] ?: NullValue else NullValue
        },
        "map-keys" to { a ->
            val map = a.req(0)
            ListValue(if (map is MapValue) map.entries.keys.map { StringValue(it, false) } else emptyList(), ',')
        },
        "map-values" to { a ->
            val map = a.req(0)
            ListValue(if (map is MapValue) map.entries.values.toList() else emptyList(), ',')
        },
        "map-has-key" to { a ->
            val key = string(a.req(1))
            val map = a.req(0)
            BooleanValue(map is MapValue && key in map.entries)
        },
        "type-of" to { a -> StringValue(a.req(0).typeName, false) },
        "inspect" to { a -> StringValue(Values.toCss(a.req(0)), true) },
        "if" to { a ->
            val condition = a.req(0)
            val truthy = if (condition is BooleanValue) condition.value else condition !is NullValue
            if (truthy) a.req(1) else a.getOrNull(2) ?: NullValue
        },
    )
}
