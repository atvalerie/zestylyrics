package com.tx24.spicyplayer.lyrics.braccato.core

/** One timed piece of a lyric. [explicit] marks it explicit in the source, which themes can style. */
data class LyricPart(
    val startTimeMs: Double = 0.0,
    val words: String = "",
    val durationMs: Double = 0.0,
    val isBackground: Boolean = false,
    val backgroundGroup: Int? = null,
    val explicit: Boolean = false,
)

data class OldTranslation(val text: String, val lang: String = "")

data class Lyric(
    val startTimeMs: Double = 0.0,
    val words: String = "",
    val durationMs: Double = 0.0,
    val parts: List<LyricPart>? = null,
    val agent: String? = null,
    /** Translations by language; the first language in sort order is the one shown. */
    val translations: Map<String, String>? = null,
    val translation: OldTranslation? = null,
    val romanization: String? = null,
    val timedRomanization: List<LyricPart>? = null,
    val isInstrumental: Boolean = false,
)

/** How a song is timed, which decides how its lines light up. */
enum class SyncType(val asStr: String) {
    /** Every word or syllable carries its own time. */
    Richsync("richsync"),
    /** Lines carry times, words do not. */
    Synced("synced"),
    /** Nothing is timed. */
    None("none"),
}

/** [songKey] says which song these lyrics are for; lyrics for the song on screen swap into it. */
data class LyricsOptions(
    val noLyrics: Boolean = false,
    val language: String? = null,
    val songwriters: List<String>? = null,
    val songKey: String? = null,
)

/**
 * Richsync when any sung line has a part with a duration, none when every line starts at zero,
 * synced otherwise.
 */
fun detectSyncType(lyrics: List<Lyric>, richsyncDisabled: Boolean): SyncType {
    val rich = !richsyncDisabled && lyrics.any { line ->
        !line.isInstrumental && line.parts?.any { it.durationMs != 0.0 } == true
    }
    return when {
        rich -> SyncType.Richsync
        lyrics.all { it.startTimeMs == 0.0 } -> SyncType.None
        else -> SyncType.Synced
    }
}
