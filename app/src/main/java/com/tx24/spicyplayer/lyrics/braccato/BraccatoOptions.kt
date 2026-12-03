package com.tx24.spicyplayer.lyrics.braccato

/** How the user's choices override a theme's letter wave. */
enum class LetterWaveOverride { Theme, On, Long, Off }

/** A font picked over the theme's: the phone's own, or a font file at [File.path]. */
sealed interface BraccatoFont {
    data object System : BraccatoFont
    data class File(val path: String) : BraccatoFont
}

/** The Braccato style's theme and the effects the user switched off on top of it. */
data class BraccatoOptions(
    val themeCss: String = "",
    val letterWave: LetterWaveOverride = LetterWaveOverride.Theme,
    val glow: Boolean = true,
    val wobble: Boolean = true,
    val lineScale: Boolean = true,
    val swipe: Boolean = true,
    val fade: Boolean = true,
    /** Blur on lines away from the one being sung, where the theme has it. */
    val lineBlur: Boolean = true,
    /** Null draws in the theme's fonts, Satoshi unless it names others. */
    val font: BraccatoFont? = null,
) {
    /**
     * The theme with the letter wave choice added as a comment setting: after the theme to win
     * over it, or before it as a default the theme may change.
     */
    fun stylesheet(): String = when (letterWave) {
        LetterWaveOverride.Theme -> "/* blyrics-letter-wave = false; */\n$themeCss"
        LetterWaveOverride.On -> "$themeCss\n/* blyrics-letter-wave = true; */"
        LetterWaveOverride.Long -> "$themeCss\n/* blyrics-letter-wave = long; */"
        LetterWaveOverride.Off -> "$themeCss\n/* blyrics-letter-wave = false; */"
    }
}
