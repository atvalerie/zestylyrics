package com.tx24.spicyplayer.lyrics.braccato.view

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor

/** A reader's scroll stops autoscroll for this long, synced and unsynced. */
const val USER_SCROLL_PAUSE_MS: Double = 25_000.0
const val USER_SCROLL_PAUSE_UNSYNCED_MS: Double = 5_000.0

/** How fast a fling slows: its velocity falls by e every 1 / FLING_FRICTION seconds. */
private const val FLING_FRICTION = 4.2f
/** Slower than this, in CSS px per second, a release is no fling and a fling has stopped. */
private const val FLING_MIN_VELOCITY = 50f
private const val FLING_STOP_VELOCITY = 2f

/**
 * The lyrics' scroll position in CSS px, clamped to the content the way an overflow scroller
 * clamps it, and the reader's touches on it.
 *
 * Drag and fling directions follow the finger: a positive `dy` or velocity moves the content down,
 * toward the start of the lyrics. Any drag, fling step or release pauses autoscroll for [pauseMs]
 * while [pausable], and [resumeIfDue] lifts the pause once that has passed.
 *
 * Not thread-safe: used on the thread that draws.
 */
class ScrollHost {
    var viewHeight: Float = 0f
        private set
    var contentHeight: Float = 0f
        private set
    var scrollTop: Float = 0f
        private set

    /** The largest [scrollTop]: the content's height past the view. */
    val maxScroll: Float get() = maxOf(contentHeight - viewHeight, 0f)

    /** Whether a reader's scroll pauses autoscroll: false with no lyrics to follow. */
    var pausable: Boolean = false
    var pauseMs: Double = USER_SCROLL_PAUSE_MS
    /** Until when autoscroll is paused; 0 when it is not. */
    var pausedUntil: Double = 0.0
        private set
    /** Called when the pause starts or is lifted. */
    var onPauseChanged: ((paused: Boolean) -> Unit)? = null

    /** The running fling, in scroll direction (px/s), 0 for none. */
    private var flingVelocity = 0f
    private var flingStartMs = 0.0
    private var flingFrom = 0f

    val flinging: Boolean get() = flingVelocity != 0f

    /** Whether a finger is dragging the lyrics: from its first move until it lifts. */
    var dragging: Boolean = false
        private set

    /** Whether autoscroll may move the view at [nowMs]. */
    fun following(nowMs: Double): Boolean = pausedUntil <= nowMs

    fun setSize(viewHeight: Float, contentHeight: Float) {
        this.viewHeight = maxOf(viewHeight, 0f)
        this.contentHeight = maxOf(contentHeight, 0f)
        scrollTop = clamp(scrollTop)
    }

    /** Sets the position as a script would: rounded to a whole pixel, then clamped. Returns where it landed. */
    fun write(value: Float): Float {
        val landed = clamp(floor(value + 0.5f))
        // A running fling carries on from the new position.
        if (flinging) flingFrom += landed - scrollTop
        scrollTop = landed
        return landed
    }

    /** The finger moved [dy] CSS px (positive down). */
    fun drag(dy: Float, nowMs: Double) {
        stopFling()
        dragging = true
        scrollTop = clamp(scrollTop - dy)
        userScrolled(nowMs)
    }

    /** The finger left the screen moving at [velocity] CSS px/s (positive down). */
    fun fling(velocity: Float, nowMs: Double) {
        stopFling()
        dragging = false
        userScrolled(nowMs)
        if (abs(velocity) < FLING_MIN_VELOCITY) return
        flingVelocity = -velocity
        flingStartMs = nowMs
        flingFrom = scrollTop
    }

    /** The finger left the screen after a drag. */
    fun release(nowMs: Double) {
        dragging = false
        userScrolled(nowMs)
    }

    fun stopFling() {
        flingVelocity = 0f
    }

    /** Moves a running fling on to [nowMs]. Returns whether it is still running. */
    fun tick(nowMs: Double): Boolean {
        if (!flinging) return false
        val t = (maxOf(nowMs - flingStartMs, 0.0) / 1000.0).toFloat()
        val decay = exp(-FLING_FRICTION * t)
        val reach = flingVelocity / FLING_FRICTION
        val done = abs(flingVelocity * decay) < FLING_STOP_VELOCITY
        val target = flingFrom + reach * (if (done) 1f else 1f - decay)
        val landed = clamp(target)
        if (landed != scrollTop) {
            scrollTop = landed
            userScrolled(nowMs)
        }
        // Against an edge it stops, as an overflow scroller does without overscroll.
        if (done || landed != target) stopFling()
        return flinging
    }

    /** Lifts the pause. Returns whether there was one. */
    fun resume(): Boolean {
        if (pausedUntil <= 0.0) return false
        pausedUntil = 0.0
        onPauseChanged?.invoke(false)
        return true
    }

    /** Lifts the pause once it has run out. Returns whether it did. */
    fun resumeIfDue(nowMs: Double): Boolean = pausedUntil > 0.0 && nowMs >= pausedUntil && resume()

    private fun userScrolled(nowMs: Double) {
        if (!pausable) return
        val was = pausedUntil > 0.0
        pausedUntil = nowMs + pauseMs
        if (!was) onPauseChanged?.invoke(true)
    }

    private fun clamp(value: Float): Float = value.coerceIn(0f, maxScroll)
}
