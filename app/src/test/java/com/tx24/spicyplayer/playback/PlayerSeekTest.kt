package com.tx24.spicyplayer.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSeekTest {
    private fun seek(drift: Long, position: Long = 60_000L, pending: Boolean = false, sinceTrack: Long = 10_000L) =
        PlayerSeek.isSeek(drift, position, pending, sinceTrack)

    @Test
    fun `a jump either way in the player counts`() {
        assertTrue(seek(drift = 20_000L))
        assertTrue(seek(drift = -20_000L))
    }

    @Test
    fun `small drift, our own commands, a new track and a restart do not`() {
        assertFalse(seek(drift = 900L))
        assertFalse(seek(drift = 20_000L, pending = true))
        assertFalse(seek(drift = 20_000L, sinceTrack = 1_000L))
        assertFalse(seek(drift = -59_500L, position = 500L))
    }
}
