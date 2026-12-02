package com.tx24.spicyplayer.lyrics.braccato.core

import kotlin.math.abs
import kotlin.math.ln

/*
 * Autoscroll: the scroll position jumps straight to its target and every line in view glides from
 * where it was drawn before the jump, each over a slightly different time so the lines spread and
 * settle like a list being pulled.
 */

/** What autoscroll needs to know about one line. [top] and [height] are in scroll content coordinates. */
data class ScrollLine(
    val startS: Float,
    val durationS: Float,
    val top: Float,
    val height: Float,
    /** An instrumental break, which the credits do not wait for. */
    val instrumental: Boolean,
) {
    val endS: Float get() = startS + durationS
    val centre: Float get() = top + height / 2f
}

/** A line's offset easing from [from] px back to zero. */
data class Curve(val from: Float, val startMs: Double, val durationMs: Double, val easing: Easing) {
    fun value(nowMs: Double): Float {
        val progress = ((nowMs - startMs) / durationMs).coerceIn(0.0, 1.0).toFloat()
        return from * (1f - easing.at(progress))
    }

    fun done(nowMs: Double): Boolean = nowMs >= startMs + durationMs
}

/** The sum of a line's running curves; finished ones are dropped. */
fun offset(curves: MutableList<Curve>, nowMs: Double): Float {
    curves.removeAll { it.done(nowMs) }
    var sum = 0f
    for (curve in curves) sum += curve.value(nowMs)
    return sum
}

/** [insetTop] and [insetBottom] are the `scroll-padding` band active lines are kept inside. */
data class Viewport(
    val height: Float = 0f,
    val insetTop: Float = 0f,
    val insetBottom: Float = 0f,
    val maxScroll: Float = 0f,
)

data class ScrollParams(val ratio: Float, val earlyConsiderS: Float, val endingThresholdS: Float)

/**
 * [lead] is the line the scroll is centred on, which the stagger counts out from; [continues] says
 * the scroll carries on from the previous one, which keeps the full stagger.
 */
data class Plan(val to: Float, val lead: Int, val continues: Boolean)

class AutoScroll {
    /** The lines the last committed scroll followed. */
    private var committed: List<Int> = emptyList()
    private var pinned: Int? = null
    /** The line still being sung that held the last scroll back, so it stayed in view. */
    private var held: Int? = null
    private var creditsFocused = false
    /** Set by anything that should re-target on the next tick: a relayout, a resume. */
    var force = false
    /** The scroll position autoscroll last wrote, so a reader's scroll can be told apart. */
    var lastWritten: Float? = null

    fun reset() {
        committed = emptyList()
        pinned = null
        held = null
        creditsFocused = false
        force = true
        lastWritten = null
    }

    /** The first line the last scroll followed. */
    fun followed(): Int? = committed.firstOrNull()

    /** The first and last lines the last scroll followed. */
    fun followedRange(): Pair<Int, Int>? {
        val min = committed.minOrNull() ?: return null
        val max = committed.maxOrNull() ?: return null
        return min to max
    }

    /** Carries the lines being followed over a swap, given where each old line went. */
    fun remap(newIndex: (Int) -> Int?) {
        committed = committed.mapNotNull(newIndex)
        pinned = pinned?.let(newIndex)
        held = held?.let(newIndex)
    }

    /**
     * Decides whether to scroll this tick and where to. [s] is the scroll's time, which runs ahead
     * of [lyric], the audio's.
     */
    fun tick(
        lines: List<ScrollLine>,
        credits: ScrollLine?,
        s: Float,
        params: ScrollParams,
        view: Viewport,
        scrollTop: Float,
        jumped: Boolean,
        lyric: Float = s,
    ): Plan? {
        if (lines.isEmpty()) return null
        val focused = focused(lines, s, params.earlyConsiderS)
        val reachedNew = focused.any { s >= lines[it].startS && it !in committed }
        val followed = focused.ifEmpty { listOf(0) }
        val lead = followed.last()

        // The credits take the focus once the last line with words is over, during any closing
        // instrumental too.
        val lastSung = lines.indexOfLast { !it.instrumental }.takeIf { it >= 0 }
        val nowCreditsFocused = credits != null && credits.height > 0f && lastSung != null && s >= lines[lastSung].endS
        val creditsChanged = nowCreditsFocused != creditsFocused

        val sung = followed.filter { it == lead || s < lines[it].endS - params.endingThresholdS }
        val pinnedFinished = pinned.let { p -> p != null && (p !in sung || s >= lines[p].endS) }
        val heldFinished = held.let { h -> h != null && (h >= lines.size || lyric >= lines[h].endS) }

        val mustCommit = jumped || reachedNew || creditsChanged || pinnedFinished || heldFinished || force
        if (!mustCommit) return null
        force = false
        creditsFocused = nowCreditsFocused
        committed = followed

        val targetOffset = view.height * params.ratio
        val visibleBottom = view.height - view.insetBottom
        val clampTo = { scroll: Float, line: ScrollLine ->
            minOf(maxOf(scroll, line.top + line.height - visibleBottom), line.top - view.insetTop)
        }
        val anchor = sung.lastOrNull { lines[it].startS <= s && s < lines[it].endS }
            ?: sung.lastOrNull { lines[it].startS <= s }
            ?: sung[0]
        val first = lines[sung[0]]
        val last = lines[sung.last()]
        var centres = 0f
        for (i in sung) centres += lines[i].centre
        val average = centres / sung.size.toFloat()
        var target = clampTo(average - targetOffset, last)
        target = minOf(target, first.top - view.insetTop)
        // A line still being sung keeps its top in view, though the scroll has moved on from it.
        held = (0..lead).firstOrNull { i ->
            lyric >= lines[i].startS && lyric < lines[i].endS && lines[i].top - view.insetTop < target
        }
        held?.let { target = lines[it].top - view.insetTop }
        target = clampTo(target, lines[anchor])
        val overflows = last.top + last.height - first.top > visibleBottom - view.insetTop
        pinned = if (overflows) anchor else null
        if (nowCreditsFocused) {
            target = minOf(credits.centre - targetOffset, lines[lastSung].top - view.insetTop)
        }
        val to = target.coerceIn(0f, maxOf(view.maxScroll, 0f))
        val written = lastWritten
        val continues = !jumped && written != null && abs(written - scrollTop) <= 2f
        if (abs(to - scrollTop) <= 2f) return null
        return Plan(to, lead, continues)
    }

    companion object {
        /**
         * Lines in focus at scroll time [s]: from [early] before their start until the next line
         * starts or they end, whichever is later.
         */
        fun focused(lines: List<ScrollLine>, s: Float, early: Float): List<Int> = lines.indices.filter { i ->
            val line = lines[i]
            val nextStart = lines.getOrNull(i + 1)?.startS ?: Float.POSITIVE_INFINITY
            s >= line.startS - early && (s < nextStart || s < line.endS)
        }
    }
}

/**
 * Where a line sits against the scroll's motion, as `--blyrics-line-scroll-side` names it: lines
 * ahead of the motion are `above`, the lead line is `active`, the rest `below`.
 */
enum class Side(val cssName: String) {
    Above("above"),
    Active("active"),
    Below("below");

    companion object {
        val ALL: List<Side> = listOf(Above, Active, Below)

        /** The side of line [index] when the lead is [lead] and the lines glide from [delta] px. */
        fun of(index: Int, lead: Int, delta: Float): Side = when {
            index == lead -> Active
            (index < lead) == (delta > 0f) -> Above
            else -> Below
        }
    }
}

/** How far from the lead line the timings are kept for; lines further away take the last one. */
const val TIMED_DISTANCE: Int = 32

/**
 * Each line's glide duration (ms) and easing, by side and distance from the lead line, as the
 * theme's `blyrics-line-scroll-*` settings resolve. Index 0 of every side is the lead line's.
 */
data class LineScrollTimings(private val rows: List<List<Pair<Double, Easing>>>) {
    fun at(side: Side, distance: Int): Pair<Double, Easing> {
        val row = rows[side.ordinal]
        return row[minOf(distance, row.size - 1)]
    }

    companion object {
        /**
         * Lines ahead of the motion move a little faster than the lead, lines behind it a little
         * slower, so they drift apart and settle. Without [differential] (reduced motion) both
         * sides take the slower timing.
         */
        fun defaults(easing: Easing, differential: Boolean): LineScrollTimings {
            val trailing = { k: Double -> 750.0 + ln(k + 2.0) * 80.0 + (k + 1.0) * 20.0 }
            val row = { duration: (Double) -> Double ->
                (0..TIMED_DISTANCE).map { k -> (if (k == 0) trailing(0.0) else duration(k.toDouble())) to easing }
            }
            val above = if (differential) row { k -> 750.0 + minOf(k, 6.0) * 20.0 } else row(trailing)
            return LineScrollTimings(listOf(above, row(trailing), row(trailing)))
        }

        /**
         * From resolved timings: [at] for every side and distance up to [TIMED_DISTANCE] (the
         * distance is 0 for [Side.Active] only).
         */
        fun fromFn(at: (Side, Int) -> Pair<Double, Easing>): LineScrollTimings {
            val lead = at(Side.Active, 0)
            val row = { side: Side -> listOf(lead) + (1..TIMED_DISTANCE).map { k -> at(side, k) } }
            val above = row(Side.Above)
            val below = row(Side.Below)
            return LineScrollTimings(listOf(above, listOf(lead), below))
        }
    }
}

/**
 * How far [at], in CSS pixels, is from the nearest whole device pixel: where a line at rest is
 * drawn, so its texels land one to one.
 */
fun pixelShift(at: Float, dpr: Float): Float = roundHalfAway(at * dpr) / dpr - at

private fun roundHalfAway(x: Float): Float = Strings.round(x.toDouble()).toFloat()

/**
 * Adds a glide to every line the scroll moves through view. [tops] are (top, height) in scroll
 * content positions. [shifts] (one per line, or none) is how far each line's whole-pixel rest
 * position moved against its exact one, which the glide also starts from, so a line starts exactly
 * where it was drawn.
 */
fun startGlides(
    curves: List<MutableList<Curve>>,
    tops: List<Pair<Float, Float>>,
    shifts: List<Float>,
    plan: Plan,
    from: Float,
    viewHeight: Float,
    nowMs: Double,
    timings: LineScrollTimings,
) {
    val delta = plan.to - from
    val bandTop = minOf(from, plan.to)
    val bandBottom = maxOf(from, plan.to) + viewHeight
    val active = timings.at(Side.Active, 0).first
    // A big jump squeezes every duration toward the lead's so lines do not overtake each other.
    val squeeze = if (plan.continues) {
        1.0
    } else {
        val leadTop = tops.getOrNull(plan.lead)?.first ?: 0f
        val neighbours = listOfNotNull(if (plan.lead >= 1) plan.lead - 1 else null, plan.lead + 1)
        var step = Float.POSITIVE_INFINITY
        for (i in neighbours) {
            val t = tops.getOrNull(i) ?: continue
            step = minOf(step, abs(t.first - leadTop))
        }
        if (!step.isFinite()) step = tops.getOrNull(plan.lead)?.second ?: 1f
        minOf(step / maxOf(abs(delta), 1e-3f), 1f).toDouble()
    }
    for ((index, box) in tops.withIndex()) {
        val (top, height) = box
        if (top + height < bandTop || top > bandBottom) continue
        val (own, easing) = timings.at(Side.of(index, plan.lead, delta), abs(index - plan.lead))
        val duration = active + (own - active) * squeeze
        val start = delta + (shifts.getOrNull(index) ?: 0f)
        curves[index].add(Curve(start, nowMs, maxOf(duration, 1.0), easing))
    }
}
