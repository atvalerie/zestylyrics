package com.tx24.spicyplayer.lyrics.braccato.paint

import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.core.Line
import com.tx24.spicyplayer.lyrics.braccato.core.Part
import com.tx24.spicyplayer.lyrics.braccato.core.Strings
import com.tx24.spicyplayer.lyrics.braccato.core.SyncType
import com.tx24.spicyplayer.lyrics.braccato.css.Rgba
import com.tx24.spicyplayer.lyrics.braccato.gpu.Quad
import com.tx24.spicyplayer.lyrics.braccato.gpu.QuadList
import com.tx24.spicyplayer.lyrics.braccato.layout.Glyph
import com.tx24.spicyplayer.lyrics.braccato.layout.Ink
import com.tx24.spicyplayer.lyrics.braccato.layout.LineLayout
import com.tx24.spicyplayer.lyrics.braccato.layout.Owner
import com.tx24.spicyplayer.lyrics.braccato.layout.PartStyle
import com.tx24.spicyplayer.lyrics.braccato.layout.Rect
import com.tx24.spicyplayer.lyrics.braccato.layout.ShadowStates
import com.tx24.spicyplayer.lyrics.braccato.layout.Slot
import com.tx24.spicyplayer.lyrics.braccato.theme.Motion
import com.tx24.spicyplayer.lyrics.braccato.theme.Theme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/*
 * What every line looks like at a given moment, as quads.
 *
 * Everything here is a pure function of the lyric time, the wall clock and a line's phase, so a
 * frame can be drawn for any moment without replaying what came before, and a seek lands in the
 * right pose with no catching up.
 *
 * A word is drawn as one quad per piece (a letter, or the whole word), which mixes its inactive and
 * lit colours across a ramp that is the sweep's edge. Under it, while the word is held, its glow is
 * a blurred copy of the lit text whose radius shrinks to nothing.
 */

/** Where a line is in its life. */
sealed interface Phase {
    /** Drawn in the inactive colour at rest. */
    data object Idle : Phase

    /** Being sung, or about to be: everything follows the lyric clock. */
    data object Live : Phase

    /** Its time is over: the lit words fade out and the line shrinks back, on the wall clock. */
    data class Exiting(val sinceMs: Double, val lyricS: Float) : Phase
}

/** The moment being drawn: lyric time in seconds, wall clock in milliseconds. */
data class Moment(val lyric: Float, val nowMs: Double, val sync: SyncType)

/** Where a line sits on the canvas this frame. */
data class Placement(
    /** The line box's top-left on the canvas, CSS pixels, before scaling. */
    val x: Float,
    val y: Float,
    val dpr: Float,
    /** Opacity applied to the whole line. */
    val opacity: Float = 1f,
    /** How far the decorations' entry has run, 0 to 1. */
    val entry: Float = 1f,
    /** The scale the pointer draws the line toward, and how far, 0 to 1. */
    val hoverScale: Pair<Float, Float> = 1f to 0f,
    /** The inactive colour the pointer draws the line's words toward, and how far, 0 to 1. */
    val hoverColor: Pair<Rgba, Float>? = null,
    /** How far the line has eased to its hover look, 0 to 1. */
    val hovered: Float = 0f,
    /** The line's `saturate()` and `brightness()`, 1 for none. */
    val saturate: Float = 1f,
    val brightness: Float = 1f,
    /**
     * Whether a line at its rest scale is rounded to whole device pixels here. Scrolled lines are
     * not: the view keeps their rest positions on whole pixels and moves them from one to another,
     * so they never jump to the grid as a glide starts or ends.
     */
    val snap: Boolean = true,
)

/**
 * Something drawn blurred: quads from the line's texture, and the blur's standard deviation in CSS
 * pixels. The renderer blurs them and draws the result under the line.
 */
class Blur(val quads: QuadList, var sigma: Float)

/**
 * A list of [Blur]s that keeps them: [clear] sets them aside and [paintLine] fills them again, so a
 * list cleared every frame allocates only while it grows. Blurs must not be held past [clear].
 */
class BlurList : AbstractMutableList<Blur>() {
    private val items = ArrayList<Blur>()
    private val spare = ArrayList<Blur>()

    override val size: Int get() = items.size
    override fun get(index: Int): Blur = items[index]
    override fun set(index: Int, element: Blur): Blur = items.set(index, element)
    override fun add(index: Int, element: Blur) = items.add(index, element)
    override fun removeAt(index: Int): Blur = items.removeAt(index)

    override fun clear() {
        for (i in items.indices) spare.add(items[i])
        items.clear()
    }

    /** An empty blur of [sigma], reused from before the last [clear] where it can be; not yet in the list. */
    fun obtain(sigma: Float): Blur {
        val blur = spare.removeLastOrNull() ?: Blur(QuadList(8), sigma)
        blur.quads.clear()
        blur.sigma = sigma
        return blur
    }
}

private fun obtainBlur(blurs: MutableList<Blur>, sigma: Float): Blur =
    if (blurs is BlurList) blurs.obtain(sigma) else Blur(QuadList(8), sigma)

private val DECORATION_EASE: Easing = Easing.Bezier(0.25f, 1f, 0.5f, 1f)

/** The sweep's start stop when a word is wholly lit. */
internal const val ALL_LIT = 1e6f

/** The note's lowest point in its 24-unit view box, which the fill rises from. */
private const val NOTE_BOTTOM_UNITS = 21f

/** The fill's glow is a blur with a standard deviation of 5 view-box units. */
private const val NOTE_GLOW_UNITS = 5f

private const val PI_F = PI.toFloat()

/** How long the exit takes, after which the line is idle again. */
fun exitMs(theme: Theme): Double {
    val fade = if (theme.animateFade) theme.fadeOutS else 0.001f
    return (maxOf(fade, theme.scaleDurationS) * 1000f).toDouble()
}

internal fun premultiply(color: Rgba, alpha: Float, out: FloatArray): FloatArray {
    val a = color[3] * alpha
    out[0] = color[0] * a
    out[1] = color[1] * a
    out[2] = color[2] * a
    out[3] = a
    return out
}

internal fun mix(a: Rgba, b: Rgba, t: Float, out: FloatArray): FloatArray {
    for (i in 0 until 4) out[i] = a[i] + (b[i] - a[i]) * t
    return out
}

private fun FloatArray.put(a: Float, b: Float, c: Float, d: Float): FloatArray {
    this[0] = a
    this[1] = b
    this[2] = c
    this[3] = d
    return this
}

private fun centreX(r: Rect): Float = r.x + r.w / 2f
private fun centreY(r: Rect): Float = r.y + r.h / 2f

private fun seconds(sinceMs: Double, moment: Moment): Float = ((moment.nowMs - sinceMs) / 1000.0).toFloat()

/** The line's scale this moment. */
fun lineScale(line: Line, phase: Phase, moment: Moment, theme: Theme): Float {
    val rest = theme.restScale
    if (!theme.animateLineScale) return rest
    val duration = maxOf(theme.scaleDurationS, 0.001f)
    return when (phase) {
        Phase.Idle -> rest
        Phase.Live -> {
            val t = (moment.lyric - line.startS) / duration
            if (t < 0f) rest else rest + (theme.activeScale - rest) * theme.enterEasing.at(t)
        }
        // At rest once the exit is done: the exit does not hold its last value.
        is Phase.Exiting -> {
            val t = seconds(phase.sinceMs, moment) / duration
            if (t >= 1f) rest else theme.activeScale + (rest - theme.activeScale) * theme.exitEasing.at(t)
        }
    }
}

/** How far the line has eased into being sung, 0 to 1, on its scale transition's timing. */
internal fun activeShare(line: Line, phase: Phase, moment: Moment, theme: Theme): Float {
    val duration = maxOf(theme.scaleDurationS, 0.001f)
    val share = when (phase) {
        Phase.Idle -> 0f
        Phase.Live -> {
            val t = (moment.lyric - line.startS) / duration
            if (t < 0f) 0f else theme.enterEasing.at(t)
        }
        is Phase.Exiting -> {
            val t = seconds(phase.sinceMs, moment) / duration
            if (t >= 1f) return 0f
            1f - theme.exitEasing.at(t)
        }
    }
    return share.coerceIn(0f, 1f)
}

/**
 * The box behind the line, under everything else of it, when it has one this moment. [active] is
 * how far the line has eased into being sung.
 */
private fun pushLineBox(
    under: QuadList,
    layout: LineLayout,
    affine: Affine,
    placement: Placement,
    theme: Theme,
    active: Float,
    s: Scratch,
) {
    val lineBox = layout.lineBox
    val hover = theme.lineHover
    if (lineBox.fill[3] <= 0f &&
        lineBox.border[3] <= 0f &&
        (placement.hovered <= 0f || (hover.bg == null && hover.border == null)) &&
        (active <= 0f || (lineBox.activeFill == null && lineBox.activeBorder == null))
    ) {
        return
    }
    // The line's own box, eased to its sung look, and that to its hovered look.
    val fill = boxColor(lineBox.fill, lineBox.activeFill, hover.bg, placement, active, s.c0, s.c2)
    val border = boxColor(lineBox.border, lineBox.activeBorder, hover.border, placement, active, s.c1, s.c2)
    if (fill[3] <= 0f && border[3] <= 0f) return
    // The border over the fill, as a border or an inset outline paints over a background, and then
    // the whole box faded with the line.
    val q = under.add()
    for (i in 0 until 4) {
        q.lit[i] = (border[i] + fill[i] * (1f - border[3])) * placement.opacity
        q.unlit[i] = fill[i] * placement.opacity
    }
    val dpr = placement.dpr
    val w = layout.width
    val h = layout.height
    val halfW = w * dpr / 2f
    val halfH = h * dpr / 2f
    val borderPx = if (border[3] > 0f) lineBox.borderPx * dpr else 0f
    affine.rectInto(0f, 0f, w, h, placement.x, placement.y, q.rect)
    q.uv.put(0f, 0f, w * dpr, h * dpr)
    q.ramp.put(halfW, halfH, (lineBox.radius * dpr).coerceIn(0f, minOf(halfW, halfH)), borderPx)
    q.wave.put(0f, 0f, Quad.BOX, 0f)
}

/** [own], premultiplied, eased toward [sung] by [active] and that toward [hover] by the hover share. */
private fun boxColor(
    own: Rgba,
    sung: Rgba?,
    hover: Rgba?,
    placement: Placement,
    active: Float,
    out: FloatArray,
    tmp: FloatArray,
): FloatArray {
    premultiply(filtered(own, placement, tmp), 1f, out)
    toward(out, sung, active, placement, tmp)
    toward(out, hover, placement.hovered, placement, tmp)
    return out
}

private fun toward(from: FloatArray, to: Rgba?, share: Float, placement: Placement, tmp: FloatArray) {
    if (to == null || share <= 0f) return
    premultiply(filtered(to, placement, tmp), 1f, tmp)
    for (i in 0 until 4) from[i] += (tmp[i] - from[i]) * share
}

/** How a word looks this moment, before geometry. */
internal class WordLook(
    /** Opacity of the lit copy of the word. */
    var lit: Float = 0f,
    /** Where the sweep's start stop is, in word widths. [ALL_LIT] when the word is wholly lit. */
    var edge: Float = ALL_LIT,
    /** Glow radius as a fraction of its full radius, and its strength; zero for none. */
    var glow: Float = 0f,
    var glowAlpha: Float = 0f,
) {
    fun set(lit: Float, edge: Float, glow: Float, glowAlpha: Float): WordLook {
        this.lit = lit
        this.edge = edge
        this.glow = glow
        this.glowAlpha = glowAlpha
        return this
    }
}

internal fun wordLook(
    part: Part,
    phase: Phase,
    moment: Moment,
    theme: Theme,
    glowColor: Rgba,
    out: WordLook = WordLook(),
): WordLook {
    if (moment.sync == SyncType.None) return out.set(0f, ALL_LIT, 0f, 0f)
    return when (phase) {
        Phase.Idle -> out.set(0f, ALL_LIT, 0f, 0f)
        is Phase.Exiting -> {
            if (part.startS > phase.lyricS) return out.set(0f, ALL_LIT, 0f, 0f)
            val fade = if (theme.animateFade) {
                theme.fadeOutEasing.at(seconds(phase.sinceMs, moment) / theme.fadeOutS)
            } else {
                1f
            }
            out.set(1f - fade, ALL_LIT, 0f, 0f)
        }
        Phase.Live -> {
            val t = moment.lyric - part.startS
            if (t < 0f) return out.set(0f, ALL_LIT, 0f, 0f)
            val swept = !part.lineSynced && part.durationS > 0f
            val lit = when {
                swept -> 1f
                theme.animateFade -> theme.fadeInEasing.at(t / theme.fadeInS)
                else -> 1f
            }
            val edge = if (swept && theme.animateSwipe) {
                val d = part.durationS
                val lead = theme.settings.swipeLeadRatio * d
                val swipe = maxOf(theme.settings.swipeDurationRatio * d, 1e-4f)
                val progress = theme.swipeEasing.at((t + lead) / swipe)
                theme.swipeStartFrom + (theme.swipeStartTo - theme.swipeStartFrom) * progress
            } else {
                ALL_LIT
            }
            // The glow: one drop shadow on the lit word, shrinking from its full radius.
            val span = if (swept) maxOf(part.durationS * theme.glowDurationRatio, theme.glowMinS) else theme.glowMinS
            if (theme.animateGlow && glowColor[3] > 0f && (t < span || !theme.glowRestsInvisible)) {
                val shrink = theme.glowEasing.at(t / span)
                out.set(lit, edge, 1f - shrink, glowColor[3] * lit)
            } else {
                out.set(lit, edge, 0f, 0f)
            }
        }
    }
}

/** Samples keyframed motion [frames] at eased [progress], into [out]. */
internal fun keyframes(frames: Keyframes, progress: Float, out: Pose): Pose {
    if (progress <= frames.offset(0)) return out.set(frames.value(0))
    for (i in 0 until frames.count - 1) {
        val from = frames.offset(i)
        val to = frames.offset(i + 1)
        if (progress <= to) {
            val span = maxOf(to - from, 1e-6f)
            return out.lerp(frames.value(i), frames.value(i + 1), frames.easing(i).at((progress - from) / span))
        }
    }
    return out.set(frames.value(frames.count - 1))
}

/** The word wobble on a word or syllable sung from [startS] for [durationS], into [out]. */
internal fun wobble(
    startS: Float,
    durationS: Float,
    groupLong: Boolean,
    phase: Phase,
    moment: Moment,
    theme: Theme,
    frames: Keyframes,
    out: Pose,
): Pose {
    if (!theme.animateWobble || groupLong || phase != Phase.Live || moment.sync == SyncType.None) return out.identity()
    val t = moment.lyric - startS
    if (t < 0f) return out.identity()
    val length = theme.wobbleS + theme.wobbleDurationRatio * maxOf(durationS, 0f)
    val progress = theme.wobbleEasing.at(t / length)
    val settle = maxOf(theme.wobbleSettleOffset, theme.wobblePeakOffset)
    frames.clear()
    frames.add(0f, theme.wobbleFrom, Easing.Linear)
    frames.add(theme.wobblePeakOffset, theme.wobblePeak, theme.wobblePeakEasing)
    frames.add(settle, theme.wobbleSettle, Easing.Linear)
    frames.add(1f, theme.wobbleTo, Easing.Linear)
    return keyframes(frames, progress, out)
}

/**
 * The letter wave on letter [index] of [count], into [out]: each letter rises to its crest as the
 * sweep finishes lighting it, then settles a little below. [outward] is where the letter sits from
 * the word's centre, -1 for its leftmost letter to 1 for its rightmost, which the spread moves it
 * along. Returns how near its crest the letter is, 0 to 1, which its glow peak follows.
 */
internal fun letterWave(
    part: Part,
    index: Int,
    count: Int,
    outward: Float,
    phase: Phase,
    moment: Moment,
    theme: Theme,
    frames: Keyframes,
    out: Pose,
): Float {
    if (!theme.animateWobble || !part.lettered || phase != Phase.Live || moment.sync == SyncType.None) {
        out.identity()
        return 0f
    }
    val waveMs = theme.waveS * 1000f
    val riseMs = 0.4f * waveMs
    val delayMs: Float
    val durationMs: Float
    if (part.lineSynced || part.durationS <= 0f) {
        delayMs = 0f
        durationMs = waveMs
    } else {
        val d = part.durationS * 1000f
        val n = maxOf(count, 1).toFloat()
        val i = index.toFloat()
        val swipe = theme.settings.swipeDurationRatio * d
        val lead = theme.settings.swipeLeadRatio * d
        val endSpan = maxOf(theme.swipeEndTo - theme.swipeEndFrom, 1e-6f)
        val startSpan = maxOf(theme.swipeStartTo - theme.swipeStartFrom, 1e-6f)
        val top = maxOf(swipe, 0f)
        val begin = (swipe * ((i / n) - theme.swipeEndFrom) / endSpan).coerceIn(0f, top)
        val finish = (swipe * (((i + 1f) / n) - theme.swipeStartFrom) / startSpan).coerceIn(0f, top)
        val touched = begin - lead
        val lighting = maxOf(finish - begin, 1f)
        if (lighting > riseMs) {
            delayMs = touched
            durationMs = lighting / 0.4f
        } else {
            delayMs = touched + lighting - riseMs
            durationMs = waveMs
        }
    }
    val local = (moment.lyric - part.startS) * 1000f - delayMs
    if (local < 0f) {
        out.identity()
        return 0f
    }
    // Only held words swell at the crest, whatever scale the crest transform has.
    val emphasis = if (part.longWord) theme.waveEmphasisScale else 1f
    frames.clear()
    frames.add(0f, Motion.IDENTITY, theme.waveRiseEasing)
    val crest = frames.add(0.4f, theme.waveCrest, theme.waveFallEasing)
    crest.sx = emphasis
    crest.sy = emphasis
    if (part.longWord) {
        crest.txEm += theme.waveSpread.txEm * outward
        crest.txPx += theme.waveSpread.txPx * outward
    }
    frames.add(1f, theme.waveSettle, Easing.Linear)
    val progress = local / durationMs
    keyframes(frames, progress, out)
    return when {
        !part.longWord || theme.waveGlow == 0f -> 0f
        progress < 0.4f -> theme.waveRiseEasing.at(progress / 0.4f)
        else -> 1f - theme.waveFallEasing.at((progress - 0.4f) / 0.6f)
    }
}

/** Whether a part is timed word by word, which the rest pose and the past opacity need. */
private fun wordTimed(part: Part, moment: Moment): Boolean =
    moment.sync == SyncType.Richsync && !part.lineSynced && part.durationS > 0f

/** How far a word has risen out of its rest pose at lyric time [lyric], in its line being sung. */
internal fun rise(part: Part, lyric: Float, theme: Theme): Float {
    val t = lyric - part.startS
    if (t < 0f) return 0f
    return theme.wordRiseEasing.at(t / maxOf(part.durationS + theme.wordRiseExtraS, 1e-3f))
}

/**
 * The word's rest pose (`--blyrics-word-rest-transform`) as far as it holds this moment, into
 * [out]: whole until the sung line reaches the word, gone once it has risen, and back as the line ends.
 */
internal fun restPose(part: Part, style: PartStyle, phase: Phase, moment: Moment, theme: Theme, out: Pose): Pose {
    if (style.rest == Motion.IDENTITY || theme.reducedMotion || !wordTimed(part, moment)) return out.identity()
    val risen = when (phase) {
        Phase.Idle -> 0f
        Phase.Live -> rise(part, moment.lyric, theme)
        is Phase.Exiting -> rise(part, phase.lyricS, theme) * (1f - exitFade(phase.sinceMs, moment, theme))
    }
    return out.lerp(style.rest, Motion.IDENTITY, risen)
}

/** How far a word has faded to its past opacity at lyric time [lyric], in its line being sung. */
internal fun past(part: Part, lyric: Float, theme: Theme): Float {
    val t = lyric - part.startS - part.durationS
    if (t <= 0f) return 0f
    return if (theme.animateFade) theme.fadeOutEasing.at(t / theme.fadeOutS) else 1f
}

/**
 * The opacity a word is drawn at for having been sung (`--blyrics-word-past-opacity`): 1 until its
 * time is over, easing to the past opacity, and back to 1 as the line ends.
 */
internal fun pastOpacity(part: Part, style: PartStyle, phase: Phase, moment: Moment, theme: Theme): Float {
    if (style.pastOpacity == 1f || !wordTimed(part, moment)) return 1f
    val faded = when (phase) {
        Phase.Idle -> 0f
        Phase.Live -> past(part, moment.lyric, theme)
        is Phase.Exiting -> past(part, phase.lyricS, theme) * (1f - exitFade(phase.sinceMs, moment, theme))
    }
    return 1f + (style.pastOpacity - 1f) * faded
}

/** How far a line's exit fade has run. */
internal fun exitFade(sinceMs: Double, moment: Moment, theme: Theme): Float =
    if (theme.animateFade) theme.fadeOutEasing.at(seconds(sinceMs, moment) / theme.fadeOutS) else 1f

/** [color] through the line's `saturate()` and `brightness()`, as CSS filters apply them, into [out]. */
internal fun filtered(color: Rgba, placement: Placement, out: FloatArray): FloatArray {
    val s = placement.saturate
    val b = placement.brightness
    if (s == 1f && b == 1f) {
        if (out !== color) color.copyInto(out)
        return out
    }
    val r = color[0]
    val g = color[1]
    val bl = color[2]
    val a = color[3]
    out[0] = ((0.213f + 0.787f * s) * r + (0.715f - 0.715f * s) * g + (0.072f - 0.072f * s) * bl) * b
    out[1] = ((0.213f - 0.213f * s) * r + (0.715f + 0.285f * s) * g + (0.072f - 0.072f * s) * bl) * b
    out[2] = ((0.213f - 0.213f * s) * r + (0.715f - 0.715f * s) * g + (0.072f + 0.928f * s) * bl) * b
    for (i in 0 until 3) out[i] = out[i].coerceIn(0f, 1f)
    out[3] = a
    return out
}

/** The shadows of a text slot, in their own colours, under where its text is drawn. */
private fun pushShadow(under: QuadList, slot: Slot, affine: Affine, alpha: Float, placement: Placement) {
    if (alpha <= 0f) return
    val m = slot.margin
    val r = slot.rect
    val x = r.x - m
    val y = r.y - m
    val w = r.w + 2f * m
    val h = r.h + 2f * m
    val q = under.add()
    affine.rectInto(x, y, w, h, placement.x, placement.y, q.rect)
    uvOf(slot, x, y, w, h, placement.dpr, q.uv)
    q.unlit.put(0f, 0f, 0f, alpha)
    q.lit.put(0f, 0f, 0f, alpha)
    q.ramp.put(0f, 0f, 1f, 0f)
    q.wave.put(0f, 0f, Quad.COLOR, 0f)
}

/** The texels of rect ([x], [y], [w], [h]) of [slot], into [out] as u0, v0, u1, v1. */
internal fun uvOf(slot: Slot, x: Float, y: Float, w: Float, h: Float, dpr: Float, out: FloatArray): FloatArray {
    val p = slot.placement
    return out.put(
        x * dpr - p.originX + p.texX,
        y * dpr - p.originY + p.texY,
        (x + w) * dpr - p.originX + p.texX,
        (y + h) * dpr - p.originY + p.texY,
    )
}

internal fun uvOf(slot: Slot, rect: Rect, dpr: Float, out: FloatArray = FloatArray(4)): FloatArray =
    uvOf(slot, rect.x, rect.y, rect.w, rect.h, dpr, out)

internal fun toCanvas(rect: Rect, placement: Placement, out: FloatArray = FloatArray(4)): FloatArray =
    out.put(rect.x + placement.x, rect.y + placement.y, rect.w, rect.h)

/**
 * The sweep's ramp across one glyph, into [out]: 1 behind the edge, 0 ahead of it, soft over the
 * swipe's [fade].
 */
internal fun sweepRamp(
    slot: Slot,
    glyph: Glyph,
    edge: Float,
    fade: Float,
    dpr: Float,
    out: FloatArray = FloatArray(4),
): FloatArray {
    if (edge >= ALL_LIT) return out.put(0f, 0f, 1f, 0f)
    val p = slot.placement
    val sweep = glyph.sweep
    val x0 = sweep.x0
    val x1 = maxOf(sweep.x1, sweep.x0 + 1e-3f)
    val u0 = x0 * dpr - p.originX + p.texX
    val u1 = x1 * dpr - p.originX + p.texX
    val v0 = (edge + fade - sweep.at(x0)) / fade
    val v1 = (edge + fade - sweep.at(x1)) / fade
    val k = (v1 - v0) / (u1 - u0)
    return out.put(k, 0f, v0 - k * u0, 0f)
}

/** Reused per-frame state, so painting a line allocates nothing per quad. */
private class Scratch {
    val line = Affine()
    val word = Affine()
    val glyph = Affine()
    val step = Affine()
    val note = Affine()
    val slide = Affine()
    val wobble = Pose()
    val rest = Pose()
    val letter = Pose()
    val frames = Keyframes()
    val look = WordLook()
    val c0 = FloatArray(4)
    val c1 = FloatArray(4)
    val c2 = FloatArray(4)
    val c3 = FloatArray(4)
    val c4 = FloatArray(4)
    val unlit = FloatArray(4)
    val lit = FloatArray(4)
    val glowColor = FloatArray(4)
    val rect = FloatArray(4)
    val uv = FloatArray(4)
    val ramp = FloatArray(4)
    val wave = FloatArray(4)
}

private val scratchLocal = object : ThreadLocal<Scratch>() {
    override fun initialValue() = Scratch()
}

/**
 * Draws one line into [out], its text-shadows into [under] (drawn before its glows), and what of it
 * glows into [blurs].
 */
fun paintLine(
    out: QuadList,
    under: QuadList,
    blurs: MutableList<Blur>,
    line: Line,
    layout: LineLayout,
    phase: Phase,
    moment: Moment,
    placement: Placement,
    theme: Theme,
) {
    val s = scratchLocal.get()!!
    val base = lineScale(line, phase, moment, theme)
    val hoverTo = placement.hoverScale.first
    val hovered = placement.hoverScale.second
    val scale = base + (hoverTo - base) * hovered
    val lineAffine = s.line.scaleAbout(layout.originX, layout.height / 2f, scale)
    val dpr = placement.dpr
    // Lines at rest are drawn on whole device pixels, so their texels land one to one.
    val at = if (placement.snap && abs(scale - 1f) < 1e-4f) {
        placement.copy(
            x = Strings.round((placement.x * dpr).toDouble()).toFloat() / dpr,
            y = Strings.round((placement.y * dpr).toDouble()).toFloat() / dpr,
        )
    } else {
        placement
    }
    val fade = theme.swipeFade()
    val lineBox = layout.lineBox
    val sungLooks = layout.stateShadows ||
        lineBox.activeFill != null ||
        lineBox.activeBorder != null ||
        layout.staticActive != null ||
        layout.romanizationActive != null
    val active = if (sungLooks) activeShare(line, phase, moment, theme) else 0f
    pushLineBox(under, layout, lineAffine, at, theme, active, s)
    // What goes under the line's text but over its box.
    val floor = under.size

    for (si in layout.slots.indices) {
        val slot = layout.slots[si]
        val ink = slot.ink
        val shadow = ink is Ink.Shadow
        val shadowShare = if (ink is Ink.Shadow) {
            if (ink.states == ShadowStates.ALL) 1f else ink.states.share(active, at.hovered)
        } else {
            1f
        }
        if (shadow && shadowShare <= 0f) continue
        when (val owner = slot.owner) {
            is Owner.Part -> paintPart(out, under, blurs, slot, owner.index, line, layout, phase, moment, at, theme, shadow, shadowShare, fade, s)
            Owner.Note -> {
                val swell = swell(line, phase, moment, theme)
                val pulse = s.step.scaleAbout(
                    centreX(slot.rect),
                    centreY(slot.rect),
                    1f + (theme.instrumentalPulseScale - 1f) * swell,
                )
                val affine = s.note.set(lineAffine).then(pulse)
                val idle = theme.instrumentalIdleOpacity
                val shown = if (idle < 1f) idle + (1f - idle) * activeShare(line, phase, moment, theme) else 1f
                val notePlacement = at.copy(
                    opacity = at.opacity * shown * (1f + (theme.instrumentalPulseOpacity - 1f) * swell),
                )
                if (slot.ink == Ink.Dots) {
                    pushDots(out, slot, layout, line, phase, moment, affine, notePlacement, theme, s)
                } else {
                    pushNote(out, blurs, slot, layout, line, phase, moment, affine, notePlacement, theme, s)
                }
            }
            // Drawn by pushNote, with the note it fills.
            Owner.NoteImage -> {}
            Owner.Pill, Owner.Translation, Owner.Romanization, Owner.Credits, Owner.Icon -> {
                val color = when (owner) {
                    Owner.Pill -> layout.pillColor
                    Owner.Romanization -> sung(layout.romanizationColor, layout.romanizationActive, active, s.c0)
                    Owner.Translation -> sung(layout.staticColor, layout.staticActive, active, s.c0)
                    else -> layout.staticColor
                }
                // Decorations fade in and settle from 0.4em above when they first appear.
                val entry = if (owner == Owner.Credits || owner == Owner.Icon) 1f else DECORATION_EASE.at(at.entry)
                val slid = s.word.set(lineAffine).then(s.slide.set(1f, 1f, 0f, -0.4f * layout.staticEm * (1f - entry)))
                if (shadow) {
                    pushShadow(under, slot, slid, at.opacity * entry * shadowShare, at)
                    continue
                }
                val flat = premultiply(filtered(color, at, s.c1), at.opacity * entry, s.c2)
                val kind = if (slot.color) Quad.COLOR else Quad.TEXT
                for (gi in slot.glyphs.indices) {
                    val rect = slot.glyphs[gi].rect
                    // The romanization's box goes under everything but the line's own box, the
                    // shadows of its text included, whether that text was laid out before it
                    // (timed) or after.
                    val q = if (owner == Owner.Pill) under.insert(floor) else out.add()
                    slid.rectInto(rect.x, rect.y, rect.w, rect.h, at.x, at.y, q.rect)
                    uvOf(slot, rect.x, rect.y, rect.w, rect.h, dpr, q.uv)
                    flat.copyInto(q.unlit)
                    flat.copyInto(q.lit)
                    q.ramp.put(0f, 0f, 1f, 0f)
                    q.wave.put(0f, 0f, kind, 0f)
                }
            }
        }
    }
}

private fun sung(rest: Rgba, to: Rgba?, active: Float, out: FloatArray): Rgba =
    if (to != null && active > 0f) mix(rest, to, active, out) else rest

/** A timed word's slot: its glyphs, swept and waved, its shadow, or its glow. */
private fun paintPart(
    out: QuadList,
    under: QuadList,
    blurs: MutableList<Blur>,
    slot: Slot,
    index: Int,
    line: Line,
    layout: LineLayout,
    phase: Phase,
    moment: Moment,
    placement: Placement,
    theme: Theme,
    shadow: Boolean,
    shadowShare: Float,
    fade: Float,
    s: Scratch,
) {
    val dpr = placement.dpr
    val part = line.parts[index]
    val style = layout.parts[index]
    val group = line.groups[part.group]
    val groupRect = layout.groups.getOrNull(part.group) ?: slot.rect
    val wobbleX: Float
    val wobbleY: Float
    if (theme.wobblePerSyllable) {
        wobble(part.startS, part.durationS, group.long, phase, moment, theme, s.frames, s.wobble)
        wobbleX = centreX(slot.rect)
        wobbleY = centreY(slot.rect)
    } else {
        val first = line.parts[group.parts[0]]
        val last = line.parts[group.parts[group.parts.size - 1]]
        wobble(first.startS, last.endS - first.startS, group.long, phase, moment, theme, s.frames, s.wobble)
        wobbleX = centreX(groupRect)
        wobbleY = centreY(groupRect)
    }
    restPose(part, style, phase, moment, theme, s.rest)
    val wordAffine = s.word.set(s.line)
        .then(s.step.about(wobbleX, wobbleY, s.wobble, style.em))
        .then(s.step.about(centreX(groupRect), centreY(groupRect), s.rest, style.em))
    val opacity = placement.opacity * pastOpacity(part, style, phase, moment, theme)
    if (shadow) {
        pushShadow(under, slot, wordAffine, opacity * shadowShare, placement)
        return
    }
    val look = wordLook(part, phase, moment, theme, style.glow, s.look)

    val hoverColor = placement.hoverColor
    val rawInactive = if (hoverColor != null && hoverColor.second > 0f) {
        mix(style.inactive, hoverColor.first, hoverColor.second, s.c0)
    } else {
        style.inactive
    }
    val inactive = filtered(rawInactive, placement, s.c1)
    val active = filtered(style.active, placement, s.c2)
    val unlit = premultiply(inactive, opacity, s.unlit)
    val lit = premultiply(mix(inactive, active, look.lit, s.c3), opacity, s.lit)
    // The glow: one drop shadow of the lit part of the word, which is the word's own letters, where
    // they are, in the glow colour behind the sweep, blurred.
    val glowing = slot.halo && !slot.color && look.glowAlpha > 0f && look.glow > 0f
    val glow = if (glowing) obtainBlur(blurs, theme.glowRadiusPx * look.glow) else null
    val glowColor = premultiply(
        filtered(style.glow, placement, s.c4),
        look.glowAlpha / maxOf(style.glow[3], 1e-6f) * opacity,
        s.glowColor,
    )
    val peak = if (part.longWord) theme.waveGlow else 0f
    val kind = if (slot.color) Quad.COLOR else Quad.TEXT
    for (gi in slot.glyphs.indices) {
        val glyph = slot.glyphs[gi]
        val rect = glyph.rect
        // Each letter's wave, which the glyph and the glow under it both follow.
        val letter = glyph.letter
        val near = if (letter != null) {
            // From the word's centre to where the outermost letter's centre would be.
            val reach = maxOf((groupRect.w - rect.w) / 2f, 1e-3f)
            val outward = ((centreX(rect) - centreX(groupRect)) / reach).coerceIn(-1f, 1f)
            letterWave(part, letter, style.letters, outward, phase, moment, theme, s.frames, s.letter)
        } else {
            s.letter.identity()
            0f
        }
        val affine = s.glyph.set(wordAffine).then(s.step.about(centreX(rect), centreY(rect), s.letter, style.em))
        val q = out.add()
        affine.rectInto(rect.x, rect.y, rect.w, rect.h, placement.x, placement.y, q.rect)
        uvOf(slot, rect.x, rect.y, rect.w, rect.h, dpr, q.uv)
        unlit.copyInto(q.unlit)
        lit.copyInto(q.lit)
        sweepRamp(slot, glyph, look.edge, fade, dpr, q.ramp)
        q.wave.put(0f, 0f, kind, 0f)
        if (glow != null) {
            val boost = minOf(1f + peak * near, 1f / maxOf(glowColor[3], 1e-6f))
            val g = glow.quads.add(q)
            g.unlit.fill(0f)
            for (i in 0 until 4) g.lit[i] = glowColor[i] * boost
        }
    }
    if (glow != null) blurs.add(glow)
}

/**
 * The instrumental note: the inactive note, and over it the note filling up from the bottom behind
 * a rippling surface that flattens as it rises.
 */
private fun pushNote(
    out: QuadList,
    blurs: MutableList<Blur>,
    slot: Slot,
    layout: LineLayout,
    line: Line,
    phase: Phase,
    moment: Moment,
    affine: Affine,
    placement: Placement,
    theme: Theme,
    s: Scratch,
) {
    val dpr = placement.dpr
    val rect = slot.glyphs[0].rect
    val uv = uvOf(slot, rect.x, rect.y, rect.w, rect.h, dpr, s.uv)
    val canvasRect = affine.rectInto(rect.x, rect.y, rect.w, rect.h, placement.x, placement.y, s.rect)
    val base = premultiply(filtered(layout.inactive, placement, s.c0), placement.opacity, s.c1)
    out.add().apply {
        canvasRect.copyInto(this.rect)
        uv.copyInto(this.uv)
        base.copyInto(unlit)
        base.copyInto(lit)
        ramp.put(0f, 0f, 1f, 0f)
        wave.put(0f, 0f, Quad.TEXT, 0f)
    }

    // The fill's pose, in view-box units (the note spans y 3 to 21 of 24).
    val span = maxOf(line.durationS, 0.001f)
    val t = moment.lyric - line.startS
    val opacity: Float
    val rise: Float
    val flat: Float
    val towardLow: Float
    when (phase) {
        Phase.Idle -> return
        is Phase.Exiting -> {
            val fade = if (theme.animateFade && theme.animateInstrumental) {
                theme.fadeOutEasing.at(seconds(phase.sinceMs, moment) / theme.fadeOutS)
            } else {
                1f
            }
            opacity = 1f - fade
            rise = 0f
            flat = 1.2f
            towardLow = 0f
        }
        Phase.Live -> {
            if (theme.animateInstrumental) {
                // Lines go live a little before they start, to be ready; the note fills only from its start.
                if (t < 0f) return
                val progress = (t / span).coerceIn(0f, 1f)
                rise = 18.72f + (-0.96f - 18.72f) * progress
                flat = 1.2f + (0.0001f - 1.2f) * Easing.EASE_IN.at(progress)
                val cycle = (t / theme.instrumentalOscillationS).mod(1f)
                towardLow = 1f - abs(2f * Easing.EASE_IN_OUT.at(cycle) - 1f)
                // The fill fades in as it starts (`--blyrics-instrumental-fill-fade-duration`).
                opacity = theme.instrumentalFillFadeEasing.at(t / theme.instrumentalFillFadeS)
            } else {
                val progress = ((t + 2f) / span).coerceIn(0f, 1f)
                opacity = 1f
                rise = -0.96f * progress
                flat = 1.2f * (1f - Easing.EASE_IN.at(progress))
                towardLow = 0f
            }
        }
    }
    if (opacity <= 0f) return
    // The surface: y = 4 + (wave(x) - 4) * flat + rise, with wave(x) = 3 - a * sin(pi (x + 4) / 8.5).
    val unit = rect.h / 24f
    val texelsPerUnit = unit * dpr
    val level = 4f - flat + rise
    val amplitude = 0.5f * (1f - 2f * towardLow) * flat
    val freq = PI_F / (8.5f * texelsPerUnit)

    // With image highlights the fill is the image, glow and all, in its own colours.
    val image = layout.slots.firstOrNull { it.owner == Owner.NoteImage }
    if (image != null) {
        val m = image.margin
        val r = image.rect
        val q = out.add()
        affine.rectInto(r.x - m, r.y - m, r.w + 2f * m, r.h + 2f * m, placement.x, placement.y, q.rect)
        uvOf(image, r.x - m, r.y - m, r.w + 2f * m, r.h + 2f * m, dpr, q.uv)
        q.lit.put(0f, 0f, 0f, opacity * placement.opacity)
        // The fill's surface is antialiased over one device pixel.
        surfaceRamp(image, texelsPerUnit, 0f, rect, unit, texelsPerUnit, level, amplitude, freq, q.ramp, q.wave)
        q.wave[2] = Quad.COLOR
        return
    }
    val lit = premultiply(filtered(layout.active, placement, s.c0), opacity * placement.opacity, s.c2)
    // Its glow is the filled part blurred by 5 units. Until the surface has reached the note there
    // is nothing filled, and nothing glows.
    val lowestSurface = level - abs(amplitude)
    if (lowestSurface < NOTE_BOTTOM_UNITS) {
        val glow = obtainBlur(blurs, NOTE_GLOW_UNITS * unit)
        val q = glow.quads.add()
        fillQuad(q, canvasRect, uv, slot, texelsPerUnit, rect, unit, level, amplitude, freq)
        premultiply(filtered(layout.active, placement, s.c0), 0.6f * opacity * placement.opacity, q.lit)
        blurs.add(glow)
    }
    val q = out.add()
    fillQuad(q, canvasRect, uv, slot, texelsPerUnit, rect, unit, level, amplitude, freq)
    lit.copyInto(q.lit)
}

private fun fillQuad(
    q: Quad,
    canvasRect: FloatArray,
    uv: FloatArray,
    slot: Slot,
    texelsPerUnit: Float,
    rect: Rect,
    unit: Float,
    level: Float,
    amplitude: Float,
    freq: Float,
) {
    canvasRect.copyInto(q.rect)
    uv.copyInto(q.uv)
    surfaceRamp(slot, texelsPerUnit, 0f, rect, unit, texelsPerUnit, level, amplitude, freq, q.ramp, q.wave)
    q.wave[2] = Quad.TEXT
}

/**
 * How lit a texel of [slot] is, into [ramp] and [wave]: [slope] per view-box unit below the note's
 * surface, plus [bias].
 */
private fun surfaceRamp(
    slot: Slot,
    slope: Float,
    bias: Float,
    rect: Rect,
    unit: Float,
    texelsPerUnit: Float,
    level: Float,
    amplitude: Float,
    freq: Float,
    ramp: FloatArray,
    wave: FloatArray,
) {
    val p = slot.placement
    // View-box x and y of texel (0, 0).
    val ux0 = (-p.texX + p.originX) / texelsPerUnit - rect.x / unit
    val vy0 = (-p.texY + p.originY) / texelsPerUnit - rect.y / unit
    val phaseShift = PI_F * (ux0 + 4f) / 8.5f
    ramp.put(0f, slope / texelsPerUnit, slope * (vy0 - level) + bias, slope * amplitude)
    wave.put(freq, phaseShift, 0f, 0f)
}

/**
 * How far the instrumental icon's beat has swelled, 0 to 1: it swells and settles once a period
 * (`--blyrics-instrumental-pulse-duration`) while the instrumental plays, and back to 0 as it ends.
 * The icon's scale goes toward `--blyrics-instrumental-pulse-scale` and its opacity toward
 * `--blyrics-instrumental-pulse-opacity` with it.
 */
internal fun swell(line: Line, phase: Phase, moment: Moment, theme: Theme): Float {
    val still = theme.instrumentalPulseScale == 1f && theme.instrumentalPulseOpacity == 1f
    if (still || theme.reducedMotion || !theme.animateInstrumental) return 0f
    fun at(lyric: Float): Float {
        val t = lyric - line.startS
        if (t < 0f) return 0f
        return 0.5f - 0.5f * cos(2f * PI_F * t / theme.instrumentalPulseS)
    }
    return when (phase) {
        Phase.Idle -> 0f
        Phase.Live -> at(moment.lyric)
        is Phase.Exiting -> at(phase.lyricS) * (1f - exitFade(phase.sinceMs, moment, theme))
    }
}

/**
 * The instrumental as three dots: inactive, and over them the lit colour sweeping across in reading
 * order over the instrumental, a dot's width soft.
 */
private fun pushDots(
    out: QuadList,
    slot: Slot,
    layout: LineLayout,
    line: Line,
    phase: Phase,
    moment: Moment,
    affine: Affine,
    placement: Placement,
    theme: Theme,
    s: Scratch,
) {
    val dpr = placement.dpr
    val rect = slot.rect
    val uv = uvOf(slot, rect.x, rect.y, rect.w, rect.h, dpr, s.uv)
    val canvasRect = affine.rectInto(rect.x, rect.y, rect.w, rect.h, placement.x, placement.y, s.rect)
    val base = premultiply(filtered(layout.inactive, placement, s.c0), placement.opacity, s.c1)
    out.add().apply {
        canvasRect.copyInto(this.rect)
        uv.copyInto(this.uv)
        base.copyInto(unlit)
        base.copyInto(lit)
        ramp.put(0f, 0f, 1f, 0f)
        wave.put(0f, 0f, Quad.TEXT, 0f)
    }
    val opacity: Float
    val progress: Float
    when (phase) {
        Phase.Idle -> return
        is Phase.Exiting -> {
            opacity = 1f - exitFade(phase.sinceMs, moment, theme)
            progress = 1f
        }
        Phase.Live -> {
            val t = moment.lyric - line.startS
            if (t < 0f) return
            opacity = 1f
            progress = if (theme.animateInstrumental) (t / maxOf(line.durationS, 0.001f)).coerceIn(0f, 1f) else 1f
        }
    }
    if (opacity <= 0f || progress <= 0f) return
    // How lit a texel is, as a ramp in the line's texels: 1 behind the edge, 0 a dot past it.
    val soft = maxOf(rect.h, 1e-3f)
    val toX = (slot.placement.texX - slot.placement.originX) / dpr
    val q = out.add()
    canvasRect.copyInto(q.rect)
    uv.copyInto(q.uv)
    if (line.rtl) {
        val edge = rect.right - progress * (rect.w + soft)
        q.ramp.put(1f / (dpr * soft), 0f, (-edge - toX) / soft, 0f)
    } else {
        val edge = rect.x + progress * (rect.w + soft)
        q.ramp.put(-1f / (dpr * soft), 0f, (edge + toX) / soft, 0f)
    }
    premultiply(filtered(layout.active, placement, s.c0), opacity * placement.opacity, q.lit)
    q.wave.put(0f, 0f, Quad.TEXT, 0f)
}
