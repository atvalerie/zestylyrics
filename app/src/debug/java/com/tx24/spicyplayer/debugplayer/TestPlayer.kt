package com.tx24.spicyplayer.debugplayer

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** A song the test player pretends to play: enough for the lyric sources to find it. */
data class TestSong(val title: String, val artist: String, val album: String, val durationMs: Long)

val TEST_SONGS = listOf(
    TestSong("Blinding Lights", "The Weeknd", "After Hours", 200_040),
    TestSong("Bohemian Rhapsody", "Queen", "A Night at the Opera", 354_320),
    TestSong("bad guy", "Billie Eilish", "WHEN WE ALL FALL ASLEEP, WHERE DO WE GO?", 194_088),
    TestSong("Levitating", "Dua Lipa", "Future Nostalgia", 203_064),
    TestSong("Anti-Hero", "Taylor Swift", "Midnights", 200_690),
    TestSong("Shape of You", "Ed Sheeran", "÷ (Divide)", 233_712),
)

/**
 * A silent player with a real media session, so the lyrics screen follows it like any other app.
 * It lives as long as the process, so the lyrics screen can be opened over it.
 */
object TestPlayer {
    private var session: MediaSession? = null
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()
    private val atEnd = Runnable { skip(1) }

    var index = 0
        private set
    var playing = false
        private set
    private var basePositionMs = 0L
    private var baseAt = SystemClock.elapsedRealtime()

    val song: TestSong get() = TEST_SONGS[index]

    fun positionMs(): Long {
        val elapsed = if (playing) SystemClock.elapsedRealtime() - baseAt else 0L
        return (basePositionMs + elapsed).coerceIn(0L, song.durationMs)
    }

    fun start(context: Context) {
        if (session != null) return
        session = MediaSession(context.applicationContext, "TestPlayer").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = play()
                override fun onPause() = pause()
                override fun onSeekTo(pos: Long) = seek(pos)
                override fun onSkipToNext() = skip(1)
                override fun onSkipToPrevious() = if (positionMs() > 3000) seek(0) else skip(-1)
            })
            isActive = true
        }
        publishMetadata()
        publishState()
    }

    fun observe(listener: () -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    fun play() {
        if (playing) return
        baseAt = SystemClock.elapsedRealtime()
        playing = true
        publishState()
    }

    fun pause() {
        if (!playing) return
        basePositionMs = positionMs()
        playing = false
        publishState()
    }

    fun seek(ms: Long) {
        basePositionMs = ms.coerceIn(0L, song.durationMs)
        baseAt = SystemClock.elapsedRealtime()
        publishState()
    }

    fun skip(by: Int) = select(Math.floorMod(index + by, TEST_SONGS.size))

    fun select(i: Int) {
        index = i
        basePositionMs = 0L
        baseAt = SystemClock.elapsedRealtime()
        publishMetadata()
        publishState()
    }

    private fun publishMetadata() {
        val s = song
        session?.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, s.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, s.durationMs)
                .build(),
        )
    }

    private fun publishState() {
        val position = positionMs()
        basePositionMs = position
        baseAt = SystemClock.elapsedRealtime()
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, position, if (playing) 1f else 0f, baseAt)
                .build(),
        )
        main.removeCallbacks(atEnd)
        if (playing) main.postDelayed(atEnd, song.durationMs - position + 300)
        listeners.toList().forEach { it() }
    }
}
