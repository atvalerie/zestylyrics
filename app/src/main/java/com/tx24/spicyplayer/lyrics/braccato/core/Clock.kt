package com.tx24.spicyplayer.lyrics.braccato.core

/**
 * Turns a coarse, jittery playback position into one that advances smoothly every frame: it runs
 * on frame timestamps at the playback rate, is nudged toward each new report, and snaps only when
 * the two disagree by more than a seek would.
 */
class Clock {
    private var smoothed = 0.0
    private var lastFrameMs: Double? = null
    private var lastReport = 0.0
    private var lastReportMs = 0.0
    private var wasPlaying = false

    /** [jumped]: the time moved further than playback could have carried it, a seek. */
    data class Reading(val timeS: Double, val jumped: Boolean)

    /** Advances to frame time [nowMs] given the latest report. */
    fun sample(reportedS: Double, playing: Boolean, rate: Double, nowMs: Double): Reading {
        val speed = if (rate.isFinite() && rate > 0.0) rate else 1.0
        val last = lastFrameMs
        val primed = last != null
        val elapsedS = if (last != null) maxOf((nowMs - last) / 1000.0, 0.0) else 0.0
        lastFrameMs = nowMs

        val changed = reportedS != lastReport
        var jumped = false
        if (!playing || !wasPlaying) {
            jumped = primed && kotlin.math.abs(reportedS - smoothed) > JUMP_S
            smoothed = reportedS
        } else {
            val predicted = smoothed + elapsedS * speed
            if (changed) {
                val error = reportedS - predicted
                if (kotlin.math.abs(error) > JUMP_S) {
                    jumped = true
                    smoothed = reportedS
                } else {
                    smoothed = predicted + error * CORRECTION
                }
            } else {
                // No new report: keep running, but not unboundedly past the last one.
                val limit = lastReport + minOf((nowMs - lastReportMs) / 1000.0, MAX_CARRY_S) * speed + MAX_CARRY_S
                smoothed = minOf(predicted, limit)
            }
        }
        if (changed) {
            lastReport = reportedS
            lastReportMs = nowMs
        }
        wasPlaying = playing
        return Reading(smoothed, jumped)
    }

    fun reset() {
        smoothed = 0.0
        lastFrameMs = null
        lastReport = 0.0
        lastReportMs = 0.0
        wasPlaying = false
    }

    companion object {
        /** A disagreement larger than this is a seek, not drift. */
        const val JUMP_S = 0.5
        /** How much of the remaining error each new report removes. */
        const val CORRECTION = 0.15
        /** A stale report is carried forward at most this far. */
        const val MAX_CARRY_S = 0.25
    }
}
