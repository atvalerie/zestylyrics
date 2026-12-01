package com.tx24.spicyplayer.lyrics.braccato.theme

import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.core.Strings
import com.tx24.spicyplayer.lyrics.braccato.css.Rgba
import kotlin.math.abs
import kotlin.math.floor

/**
 * How lines look by their distance from the lines being sung, before them (sung already) and after
 * them (still to come): a value for each whole line away, starting at 0. Between whole lines the
 * values are interpolated; past the last, the last holds. Blur is a standard deviation in CSS px.
 */
data class LineEffects(
    val opacityBefore: List<Float> = emptyList(),
    val opacityAfter: List<Float> = emptyList(),
    val blurBefore: List<Float> = emptyList(),
    val blurAfter: List<Float> = emptyList(),
    val saturateBefore: List<Float> = emptyList(),
    val saturateAfter: List<Float> = emptyList(),
    val brightnessBefore: List<Float> = emptyList(),
    val brightnessAfter: List<Float> = emptyList(),
) {
    fun isEmpty(): Boolean = listOf(
        opacityBefore, opacityAfter, blurBefore, blurAfter,
        saturateBefore, saturateAfter, brightnessBefore, brightnessAfter,
    ).all { it.isEmpty() }

    /** The look at [distance] lines away, before (negative) or after (positive). */
    fun at(distance: Float): LineLook {
        val before = distance < 0f
        val d = abs(distance)
        fun pick(b: List<Float>, a: List<Float>, empty: Float) = sample(if (before) b else a, d, empty)
        return LineLook(
            opacity = pick(opacityBefore, opacityAfter, 1f),
            blur = pick(blurBefore, blurAfter, 0f),
            saturate = pick(saturateBefore, saturateAfter, 1f),
            brightness = pick(brightnessBefore, brightnessAfter, 1f),
        )
    }
}

/** What the distance curves give one line. Blur is a standard deviation in CSS px. */
data class LineLook(val opacity: Float, val blur: Float, val saturate: Float, val brightness: Float) {
    /** This look eased toward plain by `1 - strength`. */
    fun scaled(strength: Float): LineLook {
        fun toward(plain: Float, v: Float) = plain + (v - plain) * strength
        return LineLook(
            opacity = toward(1f, opacity),
            blur = toward(0f, blur),
            saturate = toward(1f, saturate),
            brightness = toward(1f, brightness),
        )
    }

    companion object {
        val PLAIN = LineLook(opacity = 1f, blur = 0f, saturate = 1f, brightness = 1f)
    }
}

/** [values] at [d], linear between whole indices, the last value past the end, [empty] with none. */
private fun sample(values: List<Float>, d: Float, empty: Float): Float {
    val last = values.lastOrNull() ?: return empty
    val i = floor(d).toInt().coerceAtLeast(0)
    if (i >= values.size - 1) return last
    val t = d - i
    return values[i] + (values[i + 1] - values[i]) * t
}

/**
 * What a theme makes the line under the pointer look like: each value it sets replaces the line's
 * own (its distance opacity and blur, its scale) while the pointer is over it.
 */
class LineHover(
    val opacity: Float? = null,
    /** Blur standard deviation, CSS px. */
    val blurPx: Float? = null,
    val scale: Float? = null,
    /** The inactive colour the line's words ease to (`--blyrics-line-hover-color`). */
    val color: Rgba? = null,
    /** The fill and border colours the line's box eases to. */
    val bg: Rgba? = null,
    val border: Rgba? = null,
    val durationS: Float = 0.2f,
    val easing: Easing = Easing.EASE,
) {
    fun isSet(): Boolean =
        opacity != null || blurPx != null || scale != null || color != null || bg != null || border != null

    fun copy(
        opacity: Float? = this.opacity,
        blurPx: Float? = this.blurPx,
        scale: Float? = this.scale,
        color: Rgba? = this.color,
        bg: Rgba? = this.bg,
        border: Rgba? = this.border,
        durationS: Float = this.durationS,
        easing: Easing = this.easing,
    ) = LineHover(opacity, blurPx, scale, color, bg, border, durationS, easing)

    override fun equals(other: Any?): Boolean = other is LineHover &&
        opacity == other.opacity && blurPx == other.blurPx && scale == other.scale &&
        color.contentEquals(other.color) && bg.contentEquals(other.bg) && border.contentEquals(other.border) &&
        durationS == other.durationS && easing == other.easing

    override fun hashCode(): Int {
        var h = listOf(opacity, blurPx, scale, durationS, easing).hashCode()
        h = 31 * h + color.contentHashCode()
        h = 31 * h + bg.contentHashCode()
        return 31 * h + border.contentHashCode()
    }

    override fun toString(): String =
        "LineHover(opacity=$opacity, blurPx=$blurPx, scale=$scale, color=${color?.contentToString()}, " +
            "bg=${bg?.contentToString()}, border=${border?.contentToString()}, durationS=$durationS, easing=$easing)"

    companion object {
        /** Reads the hover variables from their raw values. A blur may be written as `blur(4px)`. */
        fun parse(opacity: String, blur: String, scale: String, durationS: Float, easing: Easing, rootFontPx: Float): LineHover {
            var b = Strings.trim(blur)
            if (b.startsWith("blur(") && b.endsWith(")")) b = b.substring(5, b.length - 1)
            val blurPx = if (b == "none") 0f else parseList(b, rootFontPx).firstOrNull()
            return LineHover(
                opacity = numberOrPercent(opacity)?.coerceIn(0f, 1f),
                blurPx = blurPx?.let { maxOf(it, 0f) },
                scale = numberOrPercent(scale)?.takeIf { it > 0f },
                durationS = durationS,
                easing = easing,
            )
        }
    }
}
