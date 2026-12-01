package com.tx24.spicyplayer.lyrics.braccato.layout

import com.tx24.spicyplayer.lyrics.braccato.css.ComputedStyle

/** Vertical metrics of a font's primary face, in px, all positive. */
data class FontMetrics(
    val ascent: Float,
    val descent: Float,
    val lineGap: Float = 0f,
    val xHeight: Float = ascent * 0.5f,
)

/** Text measurement, kept behind an interface so layout runs without Android. */
interface Fonts {
    /** The metrics of [font]'s primary face, which line boxes are built from whatever face draws a run. */
    fun metrics(font: FontSpec): FontMetrics

    /** The advance of [text] in [font], with [letterSpacingPx] added after every character. */
    fun advance(text: String, font: FontSpec, letterSpacingPx: Float): Float
}

/** The font a computed style draws text in. */
fun fontSpec(style: ComputedStyle): FontSpec {
    val weight = style.get("font-weight").toFloatOrNull()?.toInt() ?: 400
    val italic = style.get("font-style").let { it.startsWith("italic") || it.startsWith("oblique") }
    return FontSpec(style.fontFamilies, weight, italic, style.fontPx)
}
