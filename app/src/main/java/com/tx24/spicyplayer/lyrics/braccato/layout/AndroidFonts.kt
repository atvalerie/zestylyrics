package com.tx24.spicyplayer.lyrics.braccato.layout

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.tx24.spicyplayer.R
import com.tx24.spicyplayer.lyrics.spicy.canvas.LyricScriptFont
import com.tx24.spicyplayer.lyrics.spicy.canvas.ScriptFontSelector
import java.util.Locale

/**
 * Fonts from the app's bundled faces. The lyrics font stands in for every family but the generic
 * serif and monospace ones; Arabic-script and Georgian text get their own variable faces.
 */
class AndroidFonts(context: Context) : Fonts {
    private val app = context.applicationContext
    private val faces = HashMap<Int, Typeface?>()
    private val measurePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val metricsCache = HashMap<FontSpec, FontMetrics>()
    private val advances = object : LinkedHashMap<AdvanceKey, Float>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<AdvanceKey, Float>?) = size > 8192
    }

    private data class AdvanceKey(val text: String, val font: FontSpec, val letterSpacing: Float)

    private fun face(id: Int): Typeface? = faces.getOrPut(id) {
        runCatching { ResourcesCompat.getFont(app, id) }.getOrNull()
    }

    private enum class Generic { LYRICS, SERIF, MONOSPACE }

    private fun generic(families: List<String>): Generic {
        val first = families.firstOrNull()?.trim()?.lowercase(Locale.ROOT) ?: return Generic.LYRICS
        return when (first) {
            "serif", "ui-serif", "georgia", "times", "times new roman" -> Generic.SERIF
            "monospace", "ui-monospace", "courier", "courier new", "menlo", "consolas", "monaco" -> Generic.MONOSPACE
            else -> Generic.LYRICS
        }
    }

    private fun lyricsFace(weight: Int): Typeface? = face(
        when {
            weight <= 450 -> R.font.lyrics_regular
            weight <= 550 -> R.font.lyrics_medium
            weight <= 650 -> R.font.lyrics_semibold
            else -> R.font.lyrics_bold
        },
    )

    private fun italic(face: Typeface, italic: Boolean): Typeface =
        if (italic) Typeface.create(face, if (face.isBold) Typeface.BOLD_ITALIC else Typeface.ITALIC) else face

    /**
     * Sets [paint] up to draw [text] in [font]: the face the text's script needs, the size, the
     * spacing (in ems, as the paint takes it) and the language.
     */
    fun configure(paint: TextPaint, font: FontSpec, letterSpacingPx: Float, text: String, lang: String = "") {
        var variable = false
        val face: Typeface = when (generic(font.families)) {
            Generic.SERIF -> Typeface.create(Typeface.SERIF, if (font.weight >= 600) Typeface.BOLD else Typeface.NORMAL)
            Generic.MONOSPACE -> Typeface.create(Typeface.MONOSPACE, if (font.weight >= 600) Typeface.BOLD else Typeface.NORMAL)
            Generic.LYRICS -> when (ScriptFontSelector.select(text)) {
                LyricScriptFont.DEFAULT -> lyricsFace(font.weight)
                LyricScriptFont.VAZIRMATN -> face(R.font.vazirmatn_variable).also { variable = true }
                LyricScriptFont.NOTO_SANS_GEORGIAN -> face(R.font.noto_sans_georgian_variable).also { variable = true }
            } ?: Typeface.DEFAULT
        }
        paint.typeface = italic(face, font.italic)
        paint.textSize = font.sizePx
        paint.letterSpacing = if (font.sizePx > 0f) letterSpacingPx / font.sizePx else 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            paint.fontVariationSettings = if (variable) "'wght' ${font.weight}" else null
        }
        val locale = if (lang.isEmpty()) Locale.getDefault() else Locale.forLanguageTag(lang)
        if (paint.textLocale != locale) paint.textLocale = locale
    }

    override fun metrics(font: FontSpec): FontMetrics = metricsCache.getOrPut(font) {
        configure(measurePaint, font, 0f, "")
        val fm = measurePaint.fontMetrics
        val bounds = android.graphics.Rect()
        measurePaint.getTextBounds("x", 0, 1, bounds)
        val xHeight = if (bounds.height() > 0) bounds.height().toFloat() else -fm.ascent * 0.5f
        FontMetrics(-fm.ascent, fm.descent, fm.leading.coerceAtLeast(0f), xHeight)
    }

    override fun advance(text: String, font: FontSpec, letterSpacingPx: Float): Float {
        if (text.isEmpty()) return 0f
        val key = AdvanceKey(text, font, letterSpacingPx)
        advances[key]?.let { return it }
        configure(measurePaint, font, letterSpacingPx, text)
        val width = measurePaint.measureText(text)
        advances[key] = width
        return width
    }
}
