package com.tx24.spicyplayer.playback

import kotlin.math.abs

/** Telling a seek made in the player's own controls apart from the app's and from a new song. */
object PlayerSeek {
    /** A fresh report at least this far from the clock moved the playback. */
    const val MIN_JUMP_MS = 1_500L
    /** A jump to the song's first moments is the player's "previous" restarting it. */
    const val RESTART_WITHIN_MS = 1_000L
    /** A new song's first reports settle its position, not seek it. */
    const val AFTER_TRACK_CHANGE_MS = 3_000L
    /** How long the player gets to finish seeking before the resync. */
    const val SETTLE_MS = 400L
    /** How long a resync waits for playback to carry on after a seek made while paused. */
    const val WAIT_FOR_PLAY_MS = 3_000L
    /** A resync's own seek isn't followed by another within this long. */
    const val COOLDOWN_MS = 2_000L
    /** Where a resync lands by default: a little before the clock, so the jump doesn't skip words. */
    const val DEFAULT_OFFSET_MS = -150

    /**
     * Whether a fresh report [driftMs] from the clock, at [positionMs] in the song, was a seek in the
     * player: no command of the app's was waiting on it ([appCommandPending]), and the song didn't
     * change within [AFTER_TRACK_CHANGE_MS] ([sinceTrackChangeMs]).
     */
    fun isSeek(driftMs: Long, positionMs: Long, appCommandPending: Boolean, sinceTrackChangeMs: Long): Boolean =
        !appCommandPending &&
            sinceTrackChangeMs >= AFTER_TRACK_CHANGE_MS &&
            abs(driftMs) >= MIN_JUMP_MS &&
            positionMs >= RESTART_WITHIN_MS
}
