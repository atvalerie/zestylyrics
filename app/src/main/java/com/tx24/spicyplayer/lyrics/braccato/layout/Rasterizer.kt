package com.tx24.spicyplayer.lyrics.braccato.layout

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.text.TextPaint
import androidx.core.graphics.PathParser
import com.tx24.spicyplayer.lyrics.braccato.css.Values
import com.tx24.spicyplayer.lyrics.braccato.theme.TextShadow
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The note's outline in its 24-unit view box. */
private const val NOTE_PATH =
    "M10 21q-1.65 0-2.825-1.175T6 17t1.175-2.825T10 13q.575 0 1.063.138t.937.412V4q0-.425.288-.712T13 3h4q.425 0 .713.288T18 4v2q0 .425-.288.713T17 7h-3v10q0 1.65-1.175 2.825T10 21"

private const val MAX_TEXTURE_WIDTH = 4096f
private const val GAP = 2f

/**
 * Draws a line's slots once into a bitmap, for upload as the line's texture. Text is drawn as
 * coverage in the red channel, which the shader tints; glyphs with colours of their own (emoji),
 * shadows and image fills keep their colours. Glows and blur happen on the GPU.
 */
class Rasterizer(private val fonts: AndroidFonts) {
    /** Images the view has loaded, by address, for image highlights. */
    val images: MutableMap<String, Bitmap> = HashMap()

    private var bitmap: Bitmap? = null
    private val canvas = Canvas()
    private val note: Path? = runCatching { PathParser.createPathFromPathData(NOTE_PATH) }.getOrNull()
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blurs = HashMap<Float, BlurMaskFilter>()

    /**
     * Packs and draws every slot of [layout], recording where each landed. Returns the bitmap to
     * upload, which the next call draws over, or null when the line has nothing to draw.
     */
    fun drawLine(layout: LineLayout, dpr: Float): Bitmap? {
        if (layout.slots.isEmpty()) return null
        val (w, h) = pack(layout, dpr)
        val target = target(w.roundToInt(), h.roundToInt())
        canvas.setBitmap(target)
        for (slot in layout.slots) {
            val p = slot.placement
            val rw = ceil((slot.rect.right + slot.margin) * dpr) - p.originX
            val rh = ceil((slot.rect.bottom + slot.margin) * dpr) - p.originY
            canvas.save()
            canvas.clipRect(p.texX, p.texY, p.texX + rw, p.texY + rh)
            // Line coordinates to texture pixels.
            canvas.translate(p.texX - p.originX, p.texY - p.originY)
            canvas.scale(dpr, dpr)
            when (val ink = slot.ink) {
                is Ink.Text -> if (slot.color) textLayer(ink.runs, Color.WHITE, null) else textLayer(ink.runs, 0xFFFF0000.toInt(), add)
                Ink.Note -> note(slot.rect)
                is Ink.NoteText -> noteText(slot.rect, ink.text, ink.font)
                Ink.Dots -> dots(slot.rect)
                is Ink.NoteImage -> noteImage(slot.rect, dpr, ink.url)
                is Ink.Pill -> pill(slot.rect, ink.radius, ink.solid)
                is Ink.Shadow -> shadows(ink.runs, ink.shadows)
            }
            canvas.restore()
        }
        canvas.setBitmap(null)
        return target
    }

    /** A cleared bitmap exactly [w] by [h], reusing the last one's memory when it is big enough. */
    private fun target(w: Int, h: Int): Bitmap {
        val old = bitmap
        if (old != null && !old.isRecycled) {
            if (old.width == w && old.height == h) {
                old.eraseColor(Color.TRANSPARENT)
                return old
            }
            if (old.allocationByteCount >= w * h * 4) {
                old.reconfigure(w, h, Bitmap.Config.ARGB_8888)
                old.eraseColor(Color.TRANSPARENT)
                return old
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap = it }
    }

    private fun prepare(run: TextRun, color: Int, mode: PorterDuffXfermode?) {
        fonts.configure(textPaint, run.font, run.letterSpacingPx, run.text, run.lang)
        textPaint.color = color
        textPaint.xfermode = mode
        textPaint.maskFilter = null
        textPaint.textAlign = Paint.Align.LEFT
    }

    /** Draws [run] with its left edge at [x]. The paint spaces letters on both sides, CSS after each. */
    private fun drawRun(run: TextRun, x: Float, y: Float) {
        val shift = run.letterSpacingPx / 2f
        val left = if (run.rtl) x + shift else x - shift
        canvas.drawTextRun(run.text, 0, run.text.length, 0, run.text.length, left, y, run.rtl, textPaint)
    }

    private fun clipTo(clip: Rect, reach: Float) {
        canvas.clipRect(clip.x - reach, clip.y - clip.h - reach, clip.right + reach, clip.y + 2f * clip.h + reach)
    }

    private fun textLayer(runs: List<TextRun>, color: Int, mode: PorterDuffXfermode?) {
        for (run in runs) {
            prepare(run, color, mode)
            val clip = run.clip
            if (clip != null) {
                canvas.save()
                clipTo(clip, 0f)
            }
            drawRun(run, run.x, run.baseline)
            if (clip != null) canvas.restore()
        }
    }

    /** The runs' shadows in their own colours, without the runs. The first shadow ends on top. */
    private fun shadows(runs: List<TextRun>, shadows: List<TextShadow>) {
        for (shadow in shadows.asReversed()) {
            val c = Values.color(shadow.color, null, false) ?: continue
            if (c[3] <= 0f) continue
            val argb = Color.argb((c[3] * 255f).roundToInt(), (c[0] * 255f).roundToInt(), (c[1] * 255f).roundToInt(), (c[2] * 255f).roundToInt())
            // A canvas shadow blurs by a deviation of half its blur length.
            val sigma = shadow.blur / 2f
            val radius = if (sigma > 0.5f) (sigma - 0.5f) / 0.57735f else 0f
            for (run in runs) {
                prepare(run, argb, null)
                if (radius > 0f) textPaint.maskFilter = blurs.getOrPut(radius) { BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) }
                val clip = run.clip
                canvas.save()
                if (clip != null) clipTo(clip, shadow.reach())
                drawRun(run, run.x + shadow.x, run.baseline + shadow.y)
                canvas.restore()
            }
        }
        textPaint.maskFilter = null
    }

    /** The theme's text in the note's square, as coverage, centred on it. */
    private fun noteText(square: Rect, text: String, font: FontSpec) {
        fonts.configure(textPaint, font, 0f, text)
        textPaint.color = 0xFFFF0000.toInt()
        textPaint.xfermode = add
        textPaint.maskFilter = null
        textPaint.textAlign = Paint.Align.CENTER
        val fm = textPaint.fontMetrics
        val baseline = square.y + square.h / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, square.x + square.w / 2f, baseline, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }

    private fun coverage(alpha: Float = 1f) {
        shapePaint.reset()
        shapePaint.isAntiAlias = true
        shapePaint.color = Color.argb((alpha * 255f).roundToInt(), 255, 0, 0)
        shapePaint.xfermode = add
    }

    /** Three dots across [rect], each as tall as it. */
    private fun dots(rect: Rect) {
        val d = rect.h
        val gap = (rect.w - 3f * d) / 2f
        coverage()
        for (i in 0 until 3) canvas.drawCircle(rect.x + d / 2f + i * (d + gap), rect.y + d / 2f, d / 2f, shapePaint)
    }

    private fun note(square: Rect) {
        val path = note ?: return
        val unit = square.h / 24f
        coverage()
        canvas.save()
        canvas.translate(square.x, square.y)
        canvas.scale(unit, unit)
        canvas.drawPath(path, shapePaint)
        canvas.restore()
    }

    /**
     * The note's image fill: the image stretched over the note's view box and cut to its
     * silhouette, over a blur of itself about one view-box unit wide.
     */
    private fun noteImage(square: Rect, dpr: Float, url: String) {
        val path = note ?: return
        val image = images[url]?.takeIf { !it.isRecycled } ?: return
        val side = max(ceil(square.h * dpr), 1f).toInt()
        val scratch = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(scratch).apply {
            scale(side / 24f, side / 24f)
            clipPath(path)
            drawBitmap(image, null, RectF(0f, 0f, 24f, 24f), imagePaint)
        }
        val dst = RectF(square.x, square.y, square.right, square.bottom)
        imagePaint.xfermode = null
        // A blur of about one unit: drawn down to a few texels a unit and stretched back up.
        val small = max(side / 12, 2)
        val reduced = Bitmap.createScaledBitmap(scratch, small, small, true)
        canvas.drawBitmap(reduced, null, dst, imagePaint)
        canvas.drawBitmap(scratch, null, dst, imagePaint)
        reduced.recycle()
        scratch.recycle()
    }

    /**
     * The romanization's background, as coverage the shader tints. A [solid] one is filled in the
     * theme's colour; the default has a border and a fill a third of it.
     */
    private fun pill(rect: Rect, radius: Float, solid: Boolean) {
        val r = min(radius, rect.h / 2f)
        coverage(if (solid) 1f else 0.345f)
        canvas.drawRoundRect(RectF(rect.x, rect.y, rect.right, rect.bottom), r, r, shapePaint)
        if (solid) return
        coverage(0.655f)
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 1f
        val inner = max(r - 0.5f, 0f)
        canvas.drawRoundRect(RectF(rect.x + 0.5f, rect.y + 0.5f, rect.right - 0.5f, rect.bottom - 0.5f), inner, inner, shapePaint)
    }
}

/**
 * Shelf-packs the slots of a line, rows left to right, and returns the texture size. Each slot's
 * origin is a whole device pixel in line space, so drawn at rest every texel lands on one pixel.
 */
internal fun pack(layout: LineLayout, dpr: Float): Pair<Float, Float> {
    class Size(val ox: Float, val oy: Float, val w: Float, val h: Float)
    val sizes = layout.slots.map { slot ->
        val ox = floor((slot.rect.x - slot.margin) * dpr)
        val oy = floor((slot.rect.y - slot.margin) * dpr)
        Size(ox, oy, ceil((slot.rect.right + slot.margin) * dpr) - ox, ceil((slot.rect.bottom + slot.margin) * dpr) - oy)
    }
    val widest = sizes.maxOfOrNull { it.w } ?: 0f
    val shelfWidth = max(min(MAX_TEXTURE_WIDTH, max(widest, sizes.sumOf { (it.w + GAP).toDouble() }.toFloat())), widest)
    var x = 0f
    var y = 0f
    var shelfHeight = 0f
    var usedWidth = 0f
    for ((slot, s) in layout.slots.zip(sizes)) {
        if (x > 0f && x + s.w > shelfWidth) {
            x = 0f
            y += shelfHeight + GAP
            shelfHeight = 0f
        }
        slot.placement = Placement(x, y, s.ox, s.oy)
        x += s.w + GAP
        usedWidth = max(usedWidth, x)
        shelfHeight = max(shelfHeight, s.h)
    }
    return max(usedWidth, 1f) to max(y + shelfHeight, 1f)
}
