package com.tx24.spicyplayer.lyrics.braccato.css

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Straight (not premultiplied) sRGB, four floats 0..1. */
typealias Rgba = FloatArray

/** Colour spaces; [hue] is the index of the hue channel, or -1. */
internal enum class Space(val hue: Int, val cssName: String) {
    SRGB(-1, "srgb"),
    SRGB_LINEAR(-1, "srgb-linear"),
    DISPLAY_P3(-1, "display-p3"),
    A98(-1, "a98-rgb"),
    PROPHOTO(-1, "prophoto-rgb"),
    REC2020(-1, "rec2020"),
    XYZ_D50(-1, "xyz-d50"),
    XYZ_D65(-1, "xyz-d65"),
    LAB(-1, "lab"),
    LCH(2, "lch"),
    OKLAB(-1, "oklab"),
    OKLCH(2, "oklch"),
    HSL(0, "hsl"),
    HWB(0, "hwb");

    companion object {
        fun byName(name: String): Space? = when (name.lowercase()) {
            "xyz" -> XYZ_D65
            else -> entries.firstOrNull { it.cssName == name.lowercase() }
        }
    }
}

/** A colour in its own space, channels in their CSS reference ranges, with missing (`none`) flags. */
internal class Col(val space: Space, val c: DoubleArray, val alpha: Double, val missing: BooleanArray = BooleanArray(4)) {
    fun ch(i: Int) = if (missing[i]) 0.0 else c[i]
    val a: Double get() = if (missing[3]) 0.0 else alpha
}

internal class ColorCtx(val current: Col?, val dark: Boolean = false)

internal object Colors {
    // Matrices are row-major 3x3.
    private val SRGB_TO_XYZ = doubleArrayOf(
        0.41239079926595934, 0.357584339383878, 0.1804807884018343,
        0.21263900587151027, 0.715168678767756, 0.07219231536073371,
        0.01933081871559182, 0.11919477979462598, 0.9505321522496607,
    )
    private val XYZ_TO_SRGB = doubleArrayOf(
        3.2409699419045226, -1.537383177570094, -0.4986107602930034,
        -0.9692436362808796, 1.8759675015077202, 0.04155505740717559,
        0.05563007969699366, -0.20397695888897652, 1.0569715142428786,
    )
    private val P3_TO_XYZ = doubleArrayOf(
        0.4865709486482162, 0.26566769316909306, 0.1982172852343625,
        0.2289745640697488, 0.6917385218365064, 0.079286914093745,
        0.0, 0.04511338185890264, 1.043944368900976,
    )
    private val XYZ_TO_P3 = doubleArrayOf(
        2.493496911941425, -0.9313836179191239, -0.40271078445071684,
        -0.8294889695615747, 1.7626640603183463, 0.023624685841943577,
        0.03584583024378447, -0.07617238926804182, 0.9568845240076872,
    )
    private val A98_TO_XYZ = doubleArrayOf(
        0.5766690429101305, 0.1855582379065463, 0.1882286462349947,
        0.29734497525053605, 0.6273635662554661, 0.07529145849399788,
        0.02703136138641234, 0.07068885253582723, 0.9913375368376388,
    )
    private val XYZ_TO_A98 = doubleArrayOf(
        2.0415879038107465, -0.5650069742788596, -0.34473135077832956,
        -0.9692436362808795, 1.8759675015077202, 0.04155505740717557,
        0.013444280632031142, -0.11836239223101838, 1.0151749943912054,
    )
    private val REC2020_TO_XYZ = doubleArrayOf(
        0.6369580483012914, 0.14461690358620832, 0.1688809751641721,
        0.2627002120112671, 0.6779980715188708, 0.05930171646986196,
        0.0, 0.028072693049087428, 1.060985057710791,
    )
    private val XYZ_TO_REC2020 = doubleArrayOf(
        1.7166511879712674, -0.35567078377639233, -0.25336628137365974,
        -0.6666843518324892, 1.6164812366349395, 0.01576854581391113,
        0.017639857445310783, -0.042770613257808524, 0.9421031212354738,
    )
    private val PROPHOTO_TO_XYZ50 = doubleArrayOf(
        0.7977666449006423, 0.13518129740053308, 0.0313477341283922,
        0.2880748288194013, 0.711835234241873, 0.00008993693872564,
        0.0, 0.0, 0.8251046025104602,
    )
    private val XYZ50_TO_PROPHOTO = doubleArrayOf(
        1.3457868816471583, -0.25557208737979464, -0.05110186497554526,
        -0.5446307051249019, 1.5082477428451468, 0.02052744743642139,
        0.0, 0.0, 1.2119675456389452,
    )
    private val D65_TO_D50 = doubleArrayOf(
        1.0479298208405488, 0.022946793341019088, -0.05019222954313557,
        0.029627815688159344, 0.990434484573249, -0.01707382502938514,
        -0.009243058152591178, 0.015055144896577895, 0.7518742899580008,
    )
    private val D50_TO_D65 = doubleArrayOf(
        0.9554734527042182, -0.023098536874261423, 0.0632593086610217,
        -0.028369706963208136, 1.0099954580058226, 0.021041398966943008,
        0.012314001688319899, -0.020507696433477912, 1.3303659366080753,
    )
    private val XYZ_TO_LMS = doubleArrayOf(
        0.8190224379967030, 0.3619062600528904, -0.1288737815209879,
        0.0329836539323885, 0.9292868615863434, 0.0361446663506424,
        0.0481771893596242, 0.2642395317527308, 0.6335478284694309,
    )
    private val LMS_TO_OKLAB = doubleArrayOf(
        0.2104542683093140, 0.7936177747023054, -0.0040720430116193,
        1.9779985324311684, -2.4285922420485799, 0.4505937096174110,
        0.0259040424655478, 0.7827717124575296, -0.8086757549230774,
    )
    private val OKLAB_TO_LMS = doubleArrayOf(
        1.0, 0.3963377773761749, 0.2158037573099136,
        1.0, -0.1055613458156586, -0.0638541728258133,
        1.0, -0.0894841775298119, -1.2914855480194092,
    )
    private val LMS_TO_XYZ = doubleArrayOf(
        1.2268798758459243, -0.5578149944602171, 0.2813910456659647,
        -0.0405757452148008, 1.1122868032803170, -0.0717110580655164,
        -0.0763729366746601, -0.4214933324022432, 1.5869240198367816,
    )
    private val D50_WHITE = doubleArrayOf(0.3457 / 0.3585, 1.0, (1.0 - 0.3457 - 0.3585) / 0.3585)

    private fun mul(m: DoubleArray, v: DoubleArray) = doubleArrayOf(
        m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
        m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
        m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
    )

    private fun srgbLin(v: Double): Double {
        val a = abs(v)
        return if (a <= 0.04045) v / 12.92 else sign(v) * ((a + 0.055) / 1.055).pow(2.4)
    }

    private fun srgbGam(v: Double): Double {
        val a = abs(v)
        return if (a > 0.0031308) sign(v) * (1.055 * a.pow(1 / 2.4) - 0.055) else 12.92 * v
    }

    private fun a98Lin(v: Double) = sign(v) * abs(v).pow(563.0 / 256.0)
    private fun a98Gam(v: Double) = sign(v) * abs(v).pow(256.0 / 563.0)
    private fun proLin(v: Double) = if (abs(v) <= 16.0 / 512.0) v / 16.0 else sign(v) * abs(v).pow(1.8)
    private fun proGam(v: Double) = if (abs(v) >= 1.0 / 512.0) sign(v) * abs(v).pow(1 / 1.8) else 16.0 * v

    private const val R_A = 1.09929682680944
    private const val R_B = 0.018053968510807
    private fun recLin(v: Double): Double {
        val a = abs(v)
        return if (a < R_B * 4.5) v / 4.5 else sign(v) * ((a + R_A - 1) / R_A).pow(1 / 0.45)
    }

    private fun recGam(v: Double): Double {
        val a = abs(v)
        return if (a > R_B) sign(v) * (R_A * a.pow(0.45) - (R_A - 1)) else 4.5 * v
    }

    private fun map(v: DoubleArray, f: (Double) -> Double) = doubleArrayOf(f(v[0]), f(v[1]), f(v[2]))

    private const val KAPPA = 24389.0 / 27.0
    private const val EPS = 216.0 / 24389.0

    private fun xyz50ToLab(xyz: DoubleArray): DoubleArray {
        val f = DoubleArray(3) { k ->
            val v = xyz[k] / D50_WHITE[k]
            if (v > EPS) cbrt(v) else (KAPPA * v + 16) / 116
        }
        return doubleArrayOf(116 * f[1] - 16, 500 * (f[0] - f[1]), 200 * (f[1] - f[2]))
    }

    private fun labToXyz50(lab: DoubleArray): DoubleArray {
        val f1 = (lab[0] + 16) / 116
        val f0 = lab[1] / 500 + f1
        val f2 = f1 - lab[2] / 200
        val x = if (f0 * f0 * f0 > EPS) f0 * f0 * f0 else (116 * f0 - 16) / KAPPA
        val y = if (lab[0] > KAPPA * EPS) ((lab[0] + 16) / 116).pow(3) else lab[0] / KAPPA
        val z = if (f2 * f2 * f2 > EPS) f2 * f2 * f2 else (116 * f2 - 16) / KAPPA
        return doubleArrayOf(x * D50_WHITE[0], y * D50_WHITE[1], z * D50_WHITE[2])
    }

    private fun toPolar(v: DoubleArray, achromatic: Double): DoubleArray {
        val c = hypot(v[1], v[2])
        var h = atan2(v[2], v[1]) * 180 / PI
        if (h < 0) h += 360
        if (c <= achromatic) h = Double.NaN
        return doubleArrayOf(v[0], c, h)
    }

    private fun fromPolar(v: DoubleArray): DoubleArray {
        val h = if (v[2].isNaN()) 0.0 else v[2] * PI / 180
        return doubleArrayOf(v[0], v[1] * cos(h), v[1] * sin(h))
    }

    fun hslToSrgb(h0: Double, s0: Double, l0: Double): DoubleArray {
        val h = ((if (h0.isNaN()) 0.0 else h0) % 360 + 360) % 360
        val s = s0 / 100
        val l = l0 / 100
        fun f(n: Int): Double {
            val k = (n + h / 30) % 12
            val a = s * min(l, 1 - l)
            return l - a * max(-1.0, min(min(k - 3, 9 - k), 1.0))
        }
        return doubleArrayOf(f(0), f(8), f(4))
    }

    fun srgbToHsl(r: Double, g: Double, b: Double): DoubleArray {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        var h = Double.NaN
        var s = 0.0
        val l = (mn + mx) / 2
        val d = mx - mn
        if (d != 0.0) {
            s = if (l == 0.0 || l == 1.0) 0.0 else (mx - l) / min(l, 1 - l)
            h = when (mx) {
                r -> (g - b) / d + (if (g < b) 6 else 0)
                g -> (b - r) / d + 2
                else -> (r - g) / d + 4
            }
            h *= 60
        }
        if (s < 0) {
            h += 180
            s = abs(s)
        }
        if (h >= 360) h -= 360
        return doubleArrayOf(h, s * 100, l * 100)
    }

    fun hwbToSrgb(h: Double, w0: Double, b0: Double): DoubleArray {
        val w = w0 / 100
        val b = b0 / 100
        if (w + b >= 1) {
            val gray = w / (w + b)
            return doubleArrayOf(gray, gray, gray)
        }
        val rgb = hslToSrgb(h, 100.0, 50.0)
        return map(rgb) { it * (1 - w - b) + w }
    }

    fun srgbToHwb(r: Double, g: Double, b: Double): DoubleArray {
        val hsl = srgbToHsl(r, g, b)
        val w = min(r, min(g, b))
        val bl = 1 - max(r, max(g, b))
        return doubleArrayOf(if (w + bl >= 1 - 1e-9) Double.NaN else hsl[0], w * 100, bl * 100)
    }

    private fun channels(col: Col): DoubleArray {
        val v = DoubleArray(3) { col.ch(it) }
        if (col.space.hue >= 0 && col.missing[col.space.hue]) v[col.space.hue] = Double.NaN
        return v
    }

    /** Channel values to XYZ D65. */
    fun toXyz(space: Space, v: DoubleArray): DoubleArray = when (space) {
        Space.SRGB -> mul(SRGB_TO_XYZ, map(v, ::srgbLin))
        Space.SRGB_LINEAR -> mul(SRGB_TO_XYZ, v)
        Space.DISPLAY_P3 -> mul(P3_TO_XYZ, map(v, ::srgbLin))
        Space.A98 -> mul(A98_TO_XYZ, map(v, ::a98Lin))
        Space.PROPHOTO -> mul(D50_TO_D65, mul(PROPHOTO_TO_XYZ50, map(v, ::proLin)))
        Space.REC2020 -> mul(REC2020_TO_XYZ, map(v, ::recLin))
        Space.XYZ_D50 -> mul(D50_TO_D65, v)
        Space.XYZ_D65 -> v
        Space.LAB -> mul(D50_TO_D65, labToXyz50(v))
        Space.LCH -> mul(D50_TO_D65, labToXyz50(fromPolar(v)))
        Space.OKLAB -> mul(LMS_TO_XYZ, map(mul(OKLAB_TO_LMS, v)) { it * it * it })
        Space.OKLCH -> mul(LMS_TO_XYZ, map(mul(OKLAB_TO_LMS, fromPolar(v))) { it * it * it })
        Space.HSL -> toXyz(Space.SRGB, hslToSrgb(v[0], v[1], v[2]))
        Space.HWB -> toXyz(Space.SRGB, hwbToSrgb(v[0], v[1], v[2]))
    }

    /** XYZ D65 to channel values of [space]. */
    fun fromXyz(space: Space, xyz: DoubleArray): DoubleArray = when (space) {
        Space.SRGB -> map(mul(XYZ_TO_SRGB, xyz), ::srgbGam)
        Space.SRGB_LINEAR -> mul(XYZ_TO_SRGB, xyz)
        Space.DISPLAY_P3 -> map(mul(XYZ_TO_P3, xyz), ::srgbGam)
        Space.A98 -> map(mul(XYZ_TO_A98, xyz), ::a98Gam)
        Space.PROPHOTO -> map(mul(XYZ50_TO_PROPHOTO, mul(D65_TO_D50, xyz)), ::proGam)
        Space.REC2020 -> map(mul(XYZ_TO_REC2020, xyz), ::recGam)
        Space.XYZ_D50 -> mul(D65_TO_D50, xyz)
        Space.XYZ_D65 -> xyz
        Space.LAB -> xyz50ToLab(mul(D65_TO_D50, xyz))
        Space.LCH -> toPolar(xyz50ToLab(mul(D65_TO_D50, xyz)), 0.0015)
        Space.OKLAB -> mul(LMS_TO_OKLAB, map(mul(XYZ_TO_LMS, xyz), ::cbrt))
        Space.OKLCH -> toPolar(mul(LMS_TO_OKLAB, map(mul(XYZ_TO_LMS, xyz), ::cbrt)), 0.000004)
        Space.HSL -> fromXyz(Space.SRGB, xyz).let { srgbToHsl(it[0], it[1], it[2]) }
        Space.HWB -> fromXyz(Space.SRGB, xyz).let { srgbToHwb(it[0], it[1], it[2]) }
    }

    /** [col] in [space]; a hue that comes out powerless is marked missing. */
    fun convert(col: Col, space: Space): Col {
        if (col.space == space) return col
        val v: DoubleArray = when {
            col.space == Space.HSL && space == Space.SRGB -> hslToSrgb(col.ch(0), col.ch(1), col.ch(2))
            col.space == Space.HWB && space == Space.SRGB -> hwbToSrgb(col.ch(0), col.ch(1), col.ch(2))
            col.space == Space.SRGB && space == Space.HSL -> srgbToHsl(col.ch(0), col.ch(1), col.ch(2))
            col.space == Space.SRGB && space == Space.HWB -> srgbToHwb(col.ch(0), col.ch(1), col.ch(2))
            else -> fromXyz(space, toXyz(col.space, channels(col)))
        }
        val missing = BooleanArray(4)
        missing[3] = col.missing[3]
        if (space.hue >= 0 && v[space.hue].isNaN()) {
            missing[space.hue] = true
            v[space.hue] = 0.0
        }
        return Col(space, v, col.alpha, missing)
    }

    fun toRgba(col: Col): Rgba {
        val s = convert(col, Space.SRGB)
        return floatArrayOf(
            s.ch(0).coerceIn(0.0, 1.0).toFloat(),
            s.ch(1).coerceIn(0.0, 1.0).toFloat(),
            s.ch(2).coerceIn(0.0, 1.0).toFloat(),
            col.a.coerceIn(0.0, 1.0).toFloat(),
        )
    }

    fun fromRgba(rgba: Rgba) = Col(Space.SRGB, doubleArrayOf(rgba[0].toDouble(), rgba[1].toDouble(), rgba[2].toDouble()), rgba[3].toDouble())

    val TRANSPARENT = Col(Space.SRGB, doubleArrayOf(0.0, 0.0, 0.0), 0.0)
    val BLACK = Col(Space.SRGB, doubleArrayOf(0.0, 0.0, 0.0), 1.0)

    fun parseText(text: String, ctx: ColorCtx): Col? {
        val cvs = parseComponents(text).trimWs()
        return parse(cvs.singleOrNull() ?: return null, ctx)
    }

    fun parse(cv: CV, ctx: ColorCtx): Col? {
        when (cv) {
            is TokCV -> {
                val t = cv.t
                if (t.type == T.HASH) return hex(t.value)
                if (t.type != T.IDENT) return null
                val name = t.value.lowercase()
                return when (name) {
                    "transparent" -> TRANSPARENT
                    "currentcolor" -> ctx.current
                    else -> NAMED[name]?.let { hex(it) } ?: SYSTEM[name]?.let { hex(it) }
                }
            }
            is FnCV -> return function(cv, ctx)
            else -> return null
        }
    }

    private fun hex(h: String): Col? {
        if (h.any { !Tokenizer.isHex(it) }) return null
        fun d(i: Int) = Character.digit(h[i], 16)
        val (r, g, b, a) = when (h.length) {
            3 -> listOf(d(0) * 17, d(1) * 17, d(2) * 17, 255)
            4 -> listOf(d(0) * 17, d(1) * 17, d(2) * 17, d(3) * 17)
            6 -> listOf(d(0) * 16 + d(1), d(2) * 16 + d(3), d(4) * 16 + d(5), 255)
            8 -> listOf(d(0) * 16 + d(1), d(2) * 16 + d(3), d(4) * 16 + d(5), d(6) * 16 + d(7))
            else -> return null
        }
        return Col(Space.SRGB, doubleArrayOf(r / 255.0, g / 255.0, b / 255.0), a / 255.0)
    }

    private fun function(f: FnCV, ctx: ColorCtx): Col? = when (f.name) {
        "rgb", "rgba" -> rgbLike(f, ctx, Space.SRGB)
        "hsl", "hsla" -> rgbLike(f, ctx, Space.HSL)
        "hwb" -> modern(f.args.nonWs(), ctx, Space.HWB)
        "lab" -> modern(f.args.nonWs(), ctx, Space.LAB)
        "lch" -> modern(f.args.nonWs(), ctx, Space.LCH)
        "oklab" -> modern(f.args.nonWs(), ctx, Space.OKLAB)
        "oklch" -> modern(f.args.nonWs(), ctx, Space.OKLCH)
        "color" -> colorFn(f.args.nonWs(), ctx)
        "color-mix" -> mix(f, ctx)
        "light-dark" -> {
            val parts = f.args.splitTop().map { it.trimWs() }
            if (parts.size != 2) null
            else parse(parts[if (ctx.dark) 1 else 0].singleOrNull() ?: return null, ctx)?.also {
                parse(parts[if (ctx.dark) 0 else 1].singleOrNull() ?: return null, ctx) ?: return null
            }
        }
        else -> null
    }

    /** Channel names bound in relative colour syntax, by space. */
    private fun channelNames(space: Space): List<String> = when (space) {
        Space.SRGB, Space.SRGB_LINEAR, Space.DISPLAY_P3, Space.A98, Space.PROPHOTO, Space.REC2020 -> listOf("r", "g", "b")
        Space.XYZ_D50, Space.XYZ_D65 -> listOf("x", "y", "z")
        Space.LAB, Space.OKLAB -> listOf("l", "a", "b")
        Space.LCH, Space.OKLCH -> listOf("l", "c", "h")
        Space.HSL -> listOf("h", "s", "l")
        Space.HWB -> listOf("h", "w", "b")
    }

    /** What 100% means for each channel. */
    private fun percentScale(space: Space, rgbFn: Boolean): DoubleArray = when (space) {
        Space.SRGB -> if (rgbFn) doubleArrayOf(255.0, 255.0, 255.0) else doubleArrayOf(1.0, 1.0, 1.0)
        Space.HSL, Space.HWB -> doubleArrayOf(Double.NaN, 100.0, 100.0)
        Space.LAB -> doubleArrayOf(100.0, 125.0, 125.0)
        Space.LCH -> doubleArrayOf(100.0, 150.0, Double.NaN)
        Space.OKLAB -> doubleArrayOf(1.0, 0.4, 0.4)
        Space.OKLCH -> doubleArrayOf(1.0, 0.4, Double.NaN)
        else -> doubleArrayOf(1.0, 1.0, 1.0)
    }

    private fun rgbLike(f: FnCV, ctx: ColorCtx, space: Space): Col? {
        val items = f.args.nonWs()
        if (items.any { it.isType(T.COMMA) }) return legacy(f.args, space)
        return modern(items, ctx, space, rgbFn = space == Space.SRGB)
    }

    private fun legacy(args: List<CV>, space: Space): Col? {
        val parts = args.splitTop().map { it.trimWs() }
        if (parts.size != 3 && parts.size != 4) return null
        val cvs = parts.map { it.singleOrNull() ?: return null }
        val ctx = MathCtx()
        val qs = cvs.map { CssMath.eval(it, ctx) ?: return null }
        val v = DoubleArray(3)
        if (space == Space.SRGB) {
            val pct = qs[0].t == QT.PERCENT
            for (k in 0..2) {
                val q = qs[k]
                if (q.t != (if (pct) QT.PERCENT else QT.NUMBER)) return null
                v[k] = (if (pct) q.v / 100 else q.v / 255).coerceIn(0.0, 1.0)
            }
        } else {
            v[0] = when (qs[0].t) {
                QT.NUMBER, QT.ANGLE -> qs[0].v
                else -> return null
            }
            for (k in 1..2) {
                if (qs[k].t != QT.PERCENT) return null
                v[k] = qs[k].v
            }
            v[1] = max(0.0, v[1])
            v[2] = v[2].coerceIn(0.0, 100.0)
        }
        val alpha = if (qs.size == 4) alphaOf(qs[3]) ?: return null else 1.0
        return Col(space, v, alpha)
    }

    private fun alphaOf(q: Q): Double? = when (q.t) {
        QT.NUMBER -> q.v.coerceIn(0.0, 1.0)
        QT.PERCENT -> (q.v / 100).coerceIn(0.0, 1.0)
        else -> null
    }

    /** `space(c1 c2 c3 [/ a])` or `space(from <color> c1 c2 c3 [/ a])`. */
    private fun modern(items: List<CV>, ctx: ColorCtx, space: Space, rgbFn: Boolean = false): Col? {
        var rest = items
        var vars: Map<String, Double>? = null
        var origin: Col? = null
        if (rest.firstOrNull()?.isIdent("from") == true) {
            val base = parse(rest.getOrNull(1) ?: return null, ctx) ?: return null
            origin = convert(base, space)
            vars = bind(origin, space, rgbFn)
            rest = rest.drop(2)
        }
        return channelsAndAlpha(rest, space, vars, origin, percentScale(space, rgbFn), if (rgbFn) 255.0 else 1.0, clampLegacy = origin == null)
    }

    private fun bind(origin: Col, space: Space, rgbFn: Boolean): Map<String, Double> {
        val names = channelNames(space)
        val scale = if (rgbFn) 255.0 else 1.0
        return mapOf(
            names[0] to origin.ch(0) * scale,
            names[1] to origin.ch(1) * scale,
            names[2] to origin.ch(2) * scale,
            "alpha" to origin.a,
        )
    }

    private fun channelsAndAlpha(
        items: List<CV>,
        space: Space,
        vars: Map<String, Double>?,
        origin: Col?,
        pct: DoubleArray,
        numberScale: Double,
        clampLegacy: Boolean,
    ): Col? {
        val slash = items.indexOfFirst { it.isDelim('/') }
        val chans = if (slash >= 0) items.subList(0, slash) else items
        if (chans.size != 3) return null
        val alphaCvs = if (slash >= 0) items.subList(slash + 1, items.size) else emptyList()
        if (slash >= 0 && alphaCvs.size != 1) return null
        val mctx = MathCtx(vars = vars)
        val v = DoubleArray(3)
        val missing = BooleanArray(4)
        for (k in 0..2) {
            val cv = chans[k]
            if (cv.isIdent("none")) {
                missing[k] = true
                continue
            }
            val q = channelQ(cv, mctx, vars) ?: return null
            v[k] = when (q.t) {
                QT.NUMBER -> if (space.hue == k) q.v else q.v / numberScale
                QT.PERCENT -> if (pct[k].isNaN()) return null else q.v / 100 * pct[k] / numberScale
                QT.ANGLE -> if (space.hue == k) q.v else return null
                else -> return null
            }
        }
        var alpha = origin?.a ?: 1.0
        if (alphaCvs.isNotEmpty()) {
            val cv = alphaCvs[0]
            if (cv.isIdent("none")) {
                missing[3] = true
                alpha = 0.0
            } else {
                alpha = alphaOf(channelQ(cv, mctx, vars) ?: return null) ?: return null
            }
        }
        when (space) {
            Space.SRGB -> if (clampLegacy) for (k in 0..2) v[k] = v[k].coerceIn(0.0, 1.0)
            Space.HSL -> {
                v[1] = max(0.0, v[1])
                v[2] = v[2].coerceIn(0.0, 100.0)
            }
            Space.LAB -> v[0] = v[0].coerceIn(0.0, 100.0)
            Space.LCH -> {
                v[0] = v[0].coerceIn(0.0, 100.0)
                v[1] = max(0.0, v[1])
            }
            Space.OKLAB -> v[0] = v[0].coerceIn(0.0, 1.0)
            Space.OKLCH -> {
                v[0] = v[0].coerceIn(0.0, 1.0)
                v[1] = max(0.0, v[1])
            }
            else -> {}
        }
        return Col(space, v, alpha, missing)
    }

    private fun channelQ(cv: CV, ctx: MathCtx, vars: Map<String, Double>?): Q? {
        val name = cv.identName?.lowercase()
        if (name != null) {
            vars?.get(name)?.let { return Q(it, QT.NUMBER) }
            return when (name) {
                "pi" -> Q(PI, QT.NUMBER)
                "e" -> Q(Math.E, QT.NUMBER)
                else -> null
            }
        }
        return CssMath.eval(cv, ctx)
    }

    private fun colorFn(items: List<CV>, ctx: ColorCtx): Col? {
        var rest = items
        var origin: Col? = null
        var base: Col? = null
        if (rest.firstOrNull()?.isIdent("from") == true) {
            base = parse(rest.getOrNull(1) ?: return null, ctx) ?: return null
            rest = rest.drop(2)
        }
        val spaceName = rest.firstOrNull()?.identName ?: return null
        val space = Space.byName(spaceName) ?: return null
        if (space.hue >= 0 || space == Space.LAB || space == Space.OKLAB) return null
        var vars: Map<String, Double>? = null
        if (base != null) {
            origin = convert(base, space)
            vars = bind(origin, space, false)
        }
        return channelsAndAlpha(rest.drop(1), space, vars, origin, doubleArrayOf(1.0, 1.0, 1.0), 1.0, clampLegacy = false)
    }

    private fun mix(f: FnCV, ctx: ColorCtx): Col? {
        val parts = f.args.splitTop().map { it.nonWs() }
        var colorParts = parts
        var space = Space.OKLAB
        var hueMethod = "shorter"
        val head = parts.firstOrNull() ?: return null
        if (head.firstOrNull()?.isIdent("in") == true) {
            space = Space.byName(head.getOrNull(1)?.identName ?: return null) ?: return null
            if (head.size == 4) {
                if (space.hue < 0 || head[3].identName?.lowercase() != "hue") return null
                hueMethod = head[2].identName?.lowercase() ?: return null
                if (hueMethod !in setOf("shorter", "longer", "increasing", "decreasing")) return null
            } else if (head.size != 2) return null
            colorParts = parts.drop(1)
        }
        if (colorParts.size != 2) return null
        val cols = ArrayList<Col>()
        val pcts = ArrayList<Double?>()
        for (part in colorParts) {
            if (part.isEmpty() || part.size > 2) return null
            var color: Col? = null
            var p: Double? = null
            for (cv in part) {
                val maybePct = if (cv is TokCV && cv.t.type == T.PERCENT || CssMath.isMath(cv)) CssMath.eval(cv, MathCtx()) else null
                if (maybePct != null && maybePct.t == QT.PERCENT && p == null) {
                    if (maybePct.v < 0 || maybePct.v > 100) return null
                    p = maybePct.v
                } else if (color == null) {
                    color = parse(cv, ctx) ?: return null
                } else return null
            }
            cols.add(color ?: return null)
            pcts.add(p)
        }
        val given1 = pcts[0]
        val given2 = pcts[1]
        val p1 = given1 ?: if (given2 == null) 50.0 else 100 - given2
        val p2 = given2 ?: (100 - p1)
        val total = p1 + p2
        if (total == 0.0) return null
        val alphaMul = if (total < 100) total / 100 else 1.0
        val t = p2 / total
        val a = convertForMix(cols[0], space)
        val b = convertForMix(cols[1], space)
        val out = DoubleArray(3)
        val missing = BooleanArray(4)
        for (k in 0..3) {
            if (a.missing[k] && b.missing[k]) missing[k] = true
        }
        val aa = if (a.missing[3]) b.a else a.a
        val ba = if (b.missing[3]) a.a else b.a
        val alpha = aa + (ba - aa) * t
        for (k in 0..2) {
            var x = if (a.missing[k]) b.ch(k) else a.ch(k)
            var y = if (b.missing[k]) a.ch(k) else b.ch(k)
            if (k == space.hue) {
                x = ((x % 360) + 360) % 360
                y = ((y % 360) + 360) % 360
                val d = y - x
                when (hueMethod) {
                    "shorter" -> if (d > 180) x += 360 else if (d < -180) y += 360
                    "longer" -> if (d in 0.0..180.0 && d > 0) x += 360 else if (d > -180 && d <= 0) y += 360
                    "increasing" -> if (d < 0) y += 360
                    "decreasing" -> if (d > 0) x += 360
                }
                out[k] = x + (y - x) * t
            } else {
                val xp = x * aa
                val yp = y * ba
                val m = xp + (yp - xp) * t
                out[k] = if (alpha == 0.0) x + (y - x) * t else m / alpha
            }
        }
        return Col(space, out, alpha * alphaMul, missing)
    }

    private fun convertForMix(col: Col, space: Space): Col {
        if (col.space == space) return col
        return convert(col, space)
    }

    /** Serializes like a computed legacy colour: `rgb(r, g, b)` or `rgba(r, g, b, a)`, channels rounded to bytes. */
    fun serialize(rgba: Rgba): String {
        fun byte(v: Float) = Math.round(v.coerceIn(0f, 1f) * 255.0).toString()
        val r = byte(rgba[0])
        val g = byte(rgba[1])
        val b = byte(rgba[2])
        if (rgba[3] >= 1f) return "rgb($r, $g, $b)"
        val a = Math.round(rgba[3].coerceIn(0f, 1f) * 1000.0) / 1000.0
        return "rgba($r, $g, $b, ${Values.format(a)})"
    }

    private val SYSTEM = mapOf(
        "canvas" to "ffffff", "canvastext" to "000000", "linktext" to "0000ee", "visitedtext" to "551a8b",
        "activetext" to "ff0000", "buttonface" to "efefef", "buttontext" to "000000", "buttonborder" to "767676",
        "field" to "ffffff", "fieldtext" to "000000", "highlight" to "b5d5ff", "highlighttext" to "000000",
        "selecteditem" to "0075ff", "selecteditemtext" to "ffffff", "mark" to "ffff00", "marktext" to "000000",
        "graytext" to "808080", "accentcolor" to "0075ff", "accentcolortext" to "ffffff",
    )

    val NAMED: Map<String, String> = (
        "aliceblue f0f8ff antiquewhite faebd7 aqua 00ffff aquamarine 7fffd4 azure f0ffff beige f5f5dc bisque ffe4c4 " +
            "black 000000 blanchedalmond ffebcd blue 0000ff blueviolet 8a2be2 brown a52a2a burlywood deb887 " +
            "cadetblue 5f9ea0 chartreuse 7fff00 chocolate d2691e coral ff7f50 cornflowerblue 6495ed cornsilk fff8dc " +
            "crimson dc143c cyan 00ffff darkblue 00008b darkcyan 008b8b darkgoldenrod b8860b darkgray a9a9a9 " +
            "darkgreen 006400 darkgrey a9a9a9 darkkhaki bdb76b darkmagenta 8b008b darkolivegreen 556b2f " +
            "darkorange ff8c00 darkorchid 9932cc darkred 8b0000 darksalmon e9967a darkseagreen 8fbc8f " +
            "darkslateblue 483d8b darkslategray 2f4f4f darkslategrey 2f4f4f darkturquoise 00ced1 darkviolet 9400d3 " +
            "deeppink ff1493 deepskyblue 00bfff dimgray 696969 dimgrey 696969 dodgerblue 1e90ff firebrick b22222 " +
            "floralwhite fffaf0 forestgreen 228b22 fuchsia ff00ff gainsboro dcdcdc ghostwhite f8f8ff gold ffd700 " +
            "goldenrod daa520 gray 808080 green 008000 greenyellow adff2f grey 808080 honeydew f0fff0 hotpink ff69b4 " +
            "indianred cd5c5c indigo 4b0082 ivory fffff0 khaki f0e68c lavender e6e6fa lavenderblush fff0f5 " +
            "lawngreen 7cfc00 lemonchiffon fffacd lightblue add8e6 lightcoral f08080 lightcyan e0ffff " +
            "lightgoldenrodyellow fafad2 lightgray d3d3d3 lightgreen 90ee90 lightgrey d3d3d3 lightpink ffb6c1 " +
            "lightsalmon ffa07a lightseagreen 20b2aa lightskyblue 87cefa lightslategray 778899 lightslategrey 778899 " +
            "lightsteelblue b0c4de lightyellow ffffe0 lime 00ff00 limegreen 32cd32 linen faf0e6 magenta ff00ff " +
            "maroon 800000 mediumaquamarine 66cdaa mediumblue 0000cd mediumorchid ba55d3 mediumpurple 9370db " +
            "mediumseagreen 3cb371 mediumslateblue 7b68ee mediumspringgreen 00fa9a mediumturquoise 48d1cc " +
            "mediumvioletred c71585 midnightblue 191970 mintcream f5fffa mistyrose ffe4e1 moccasin ffe4b5 " +
            "navajowhite ffdead navy 000080 oldlace fdf5e6 olive 808000 olivedrab 6b8e23 orange ffa500 " +
            "orangered ff4500 orchid da70d6 palegoldenrod eee8aa palegreen 98fb98 paleturquoise afeeee " +
            "palevioletred db7093 papayawhip ffefd5 peachpuff ffdab9 peru cd853f pink ffc0cb plum dda0dd " +
            "powderblue b0e0e6 purple 800080 rebeccapurple 663399 red ff0000 rosybrown bc8f8f royalblue 4169e1 " +
            "saddlebrown 8b4513 salmon fa8072 sandybrown f4a460 seagreen 2e8b57 seashell fff5ee sienna a0522d " +
            "silver c0c0c0 skyblue 87ceeb slateblue 6a5acd slategray 708090 slategrey 708090 snow fffafa " +
            "springgreen 00ff7f steelblue 4682b4 tan d2b48c teal 008080 thistle d8bfd8 tomato ff6347 " +
            "turquoise 40e0d0 violet ee82ee wheat f5deb3 white ffffff whitesmoke f5f5f5 yellow ffff00 " +
            "yellowgreen 9acd32"
        ).split(' ').chunked(2).associate { it[0] to it[1] }
}
