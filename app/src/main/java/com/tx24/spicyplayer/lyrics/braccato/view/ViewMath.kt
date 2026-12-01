package com.tx24.spicyplayer.lyrics.braccato.view

import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.layout.LineLayout
import com.tx24.spicyplayer.lyrics.braccato.layout.Rect
import com.tx24.spicyplayer.lyrics.braccato.theme.Theme
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/** How long the distance effects take to ease out while a reader scrolls, and back. */
internal const val EFFECTS_FADE_MS = 300.0
internal const val DECORATION_ENTRY_MS = 350.0
internal val DECORATION_EASE: Easing = Easing.Bezier(0.25f, 1.0f, 0.5f, 1.0f)

/**
 * The atlas scale for a blur of [sigmaPx] device pixels: as coarse as keeps at least 1.5 texels
 * per sigma, by powers of two so it lands on mip levels.
 */
internal fun coarseness(sigmaPx: Float): Float {
    val level = floor(ln(maxOf(sigmaPx, 0.5f) / 1.5f) / ln(2f)).coerceAtLeast(0f)
    return 2f.pow(level)
}

/**
 * The Gaussian to apply at scale [ds]: averaging down and filtering back up already widen the blur
 * by about ds^2 / 4 in variance, which comes out of it.
 */
internal fun blurSigma(sigmaPx: Float, ds: Float): Float =
    if (ds > 1f) sqrt(maxOf(sigmaPx * sigmaPx - ds * ds / 4f, sigmaPx * sigmaPx / 4f)) else sigmaPx

/**
 * The player time that lights what starts at [start], the lyrics lit [shift] seconds ahead of the
 * player: to the microsecond, off the Float times underneath, and never so early that the player
 * reaches it a few nanoseconds before [start].
 */
internal fun seekTime(start: Float, shift: Double): Double {
    val exact = start.toDouble() - shift
    val nearest = roundHalfAway(exact * 1e6) / 1e6
    val time = if ((nearest + shift).toFloat() >= start) nearest else ceil(exact * 1e6) / 1e6
    return maxOf(time, 0.0)
}

/** [seekTime] in whole milliseconds, still never before [start]. */
internal fun seekMs(start: Float, shift: Double): Long {
    val seconds = seekTime(start, shift)
    var ms = roundHalfAway(seconds * 1000.0).toLong()
    if (((ms / 1000.0) + shift).toFloat() < start) ms += 1
    return maxOf(ms, 0L)
}

private fun roundHalfAway(x: Double): Double = if (x < 0) -floor(-x + 0.5) else floor(x + 0.5)

/** Where the audio is against a line: not reached yet, being sung, or past its live window. */
internal enum class LineTime { Before, Sung, Over }

/**
 * The lines the distance effects hold at distance 0: the ones autoscroll follows, minus those already
 * over, and before them any still being sung, since the scroll runs ahead of the audio.
 */
internal inline fun effectsRange(followedFirst: Int, followedLast: Int, timeOf: (Int) -> LineTime): Long {
    var first = followedLast
    for (index in 0 until followedLast) {
        val time = timeOf(index)
        if (time == LineTime.Sung || (index >= followedFirst && time == LineTime.Before)) {
            first = index
            break
        }
    }
    return packRange(first, followedLast)
}

internal fun packRange(first: Int, last: Int): Long = (first.toLong() shl 32) or (last.toLong() and 0xFFFFFFFFL)
internal fun rangeFirst(packed: Long): Int = (packed ushr 32).toInt()
internal fun rangeLast(packed: Long): Int = packed.toInt()

/** How strongly the distance effects apply at [nowMs]: easing from [from] to [to] since [sinceMs]. */
internal fun effectStrength(from: Float, to: Float, sinceMs: Double, nowMs: Double): Float {
    val t = ((nowMs - sinceMs) / EFFECTS_FADE_MS).toFloat().coerceIn(0f, 1f)
    return from + (to - from) * Easing.EASE.at(t)
}

internal fun decorationEntry(decoratedMs: Double, nowMs: Double, theme: Theme): Float {
    if (!theme.animateDecorationEntry) return 1f
    return ((nowMs - decoratedMs) / DECORATION_ENTRY_MS).toFloat().coerceIn(0f, 1f)
}

/**
 * The line drawn at ([x], [y]) in container coordinates, each line [offsetOf] its index away from
 * its box by the glides running on it. Not the box there: while a glide runs the lines are drawn
 * away from their boxes, which are already at its end.
 */
internal inline fun hitLine(lines: List<LineLayout>, x: Float, y: Float, offsetOf: (Int) -> Float): Int? {
    for (index in lines.indices) {
        val layout = lines[index]
        val top = layout.top + offsetOf(index)
        if (y >= top && y < top + layout.height && x >= layout.left && x < layout.left + layout.width) return index
    }
    return null
}

internal fun distance(rect: Rect, x: Float, y: Float): Float {
    val cx = rect.x + rect.w / 2f
    val cy = rect.y + rect.h / 2f
    return sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y))
}

/** A value easing from [from] to [to] since [sinceMs]. */
internal class Tween(var from: Float = 0f, var to: Float = 0f, var sinceMs: Double = 0.0) {
    fun at(nowMs: Double, durationS: Float, easing: Easing): Float {
        if (from == to) return to
        val t = ((nowMs - sinceMs) / (maxOf(durationS, 0.001f).toDouble() * 1000.0)).coerceIn(0.0, 1.0).toFloat()
        // Settled once done, as a finished CSS transition is, whatever the curve's last value.
        if (t >= 1f) return to
        return from + (to - from) * easing.at(t)
    }

    fun moving(nowMs: Double, durationS: Float): Boolean = from != to && nowMs < sinceMs + durationS.toDouble() * 1000.0

    /** Heads for [target] from wherever it is now. */
    fun aim(target: Float, nowMs: Double, durationS: Float, easing: Easing) {
        if (to == target) return
        val current = at(nowMs, durationS, easing)
        from = current
        to = target
        sinceMs = nowMs
    }

    fun set(other: Tween) {
        from = other.from
        to = other.to
        sinceMs = other.sinceMs
    }
}

/**
 * Where the lines being sung are, as a range of line indices that moves smoothly from one set to
 * the next, so a theme's distance effects follow the scroll rather than jump.
 */
internal class Focus {
    var fromFirst = 0f
    var fromLast = 0f
    var toFirst = 0f
    var toLast = 0f
    var startMs = 0.0
    /** Zero until the first lines are followed. */
    var durationMs = 0.0
    var easing: Easing = Easing.Linear

    fun moving(nowMs: Double): Boolean = durationMs > 0.0 && nowMs < startMs + durationMs

    private fun progress(nowMs: Double): Float =
        easing.at(((nowMs - startMs) / durationMs).toFloat().coerceIn(0f, 1f))

    fun first(nowMs: Double): Float = if (!moving(nowMs)) toFirst else fromFirst + (toFirst - fromFirst) * progress(nowMs)
    fun last(nowMs: Double): Float = if (!moving(nowMs)) toLast else fromLast + (toLast - fromLast) * progress(nowMs)

    fun retarget(first: Float, last: Float, nowMs: Double, durationMs: Double, easing: Easing) {
        val started = this.durationMs > 0.0
        fromFirst = if (started) first(nowMs) else first
        fromLast = if (started) last(nowMs) else last
        toFirst = first
        toLast = last
        startMs = nowMs
        this.durationMs = durationMs
        this.easing = easing
    }
}
