package com.tx24.spicyplayer.lyrics.braccato.theme

import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.core.LineScrollTimings
import com.tx24.spicyplayer.lyrics.braccato.core.Side
import com.tx24.spicyplayer.lyrics.braccato.core.Strings
import com.tx24.spicyplayer.lyrics.braccato.core.TIMED_DISTANCE
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine

/** Which words split into letters for the letter wave (`blyrics-letter-wave = true;`, `false` or `long`). */
enum class LetterWave {
    Off,
    All,
    /** Only held words, sung past `blyrics-long-word-threshold`. */
    Long,
}

/** The `blyrics-key = value;` settings in a theme's comments. */
data class CommentSettings(
    var targetScrollRatio: Float = 0.37f,
    var earlyScrollConsiderS: Float = 0.54f,
    var lyricEndingThresholdS: Float = 0.5f,
    var longWordThresholdMs: Float = 1500f,
    var longWordWrapThreshold: Int = 10,
    /** Words longer than this many letters are never held words; 0 for no limit. */
    var longWordMaxLetters: Int = 0,
    var letterWave: LetterWave = LetterWave.All,
    var disableRichsync: Boolean = false,
    var lineSyncedDelayMs: Float = 50f,
    var hideCredits: Boolean = false,
    /** The instrumental note fills with the theme's `--blyrics-highlight-image`. */
    var imageHighlights: Boolean = false,
    var swipeLeadRatio: Float = 0.1f,
    var swipeDurationRatio: Float = 1.6f,
    var passiveScrollEnabled: Boolean = true,
    var passiveSecondsPerLine: Float = 3.5f,
    var passiveBottomPauseS: Float = 1.5f,
    var passiveResetS: Float = 0.6f,
    var passiveTopPauseS: Float = 0.8f,
    /** The `blyrics-line-scroll-*` settings the theme sets, as written (see [LINE_SCROLL_SETTINGS]). */
    var lineScroll: List<Pair<String, String>> = emptyList(),
) {
    /** The value the theme wrote for the line-scroll setting [name], or null. */
    fun lineScrollValue(name: String): String? = lineScroll.firstOrNull { it.first == name }?.second

    private fun apply(key: String, value: String) {
        val float = { fallback: Float -> Strings.parseFloat(value)?.takeIf { it.isFinite() } ?: fallback }
        val flag = value.equals("true", ignoreCase = true)
        when (key) {
            "blyrics-target-scroll-pos-ratio" -> targetScrollRatio = float(0.37f).coerceIn(0f, 1f)
            "blyrics-early-scroll-consider-s" -> earlyScrollConsiderS = float(0.54f)
            "blyrics-lyric-ending-threshold-s" -> lyricEndingThresholdS = float(0.5f)
            "blyrics-long-word-threshold" -> longWordThresholdMs = float(1500f)
            "blyrics-long-word-wrap-threshold" -> longWordWrapThreshold = maxOf(float(10f), 1f).toInt()
            "blyrics-long-word-max-letters" -> longWordMaxLetters = maxOf(float(0f), 0f).toInt()
            "blyrics-letter-wave" -> letterWave = when {
                value.equals("long", ignoreCase = true) -> LetterWave.Long
                flag -> LetterWave.All
                else -> LetterWave.Off
            }
            "blyrics-disable-richsync" -> disableRichsync = flag
            "blyrics-line-synced-animation-delay" -> lineSyncedDelayMs = float(50f)
            "blyrics-hide-credits" -> hideCredits = flag
            "blyrics-image-highlights" -> imageHighlights = flag
            "blyrics-swipe-lead-ratio" -> swipeLeadRatio = float(0.1f)
            "blyrics-swipe-duration-ratio" -> swipeDurationRatio = float(1.6f)
            "blyrics-passive-scroll-enabled" -> passiveScrollEnabled = flag
            "blyrics-passive-scroll-seconds-per-line" -> passiveSecondsPerLine = float(3.5f)
            "blyrics-passive-scroll-bottom-pause-s" -> passiveBottomPauseS = float(1.5f)
            "blyrics-passive-scroll-reset-duration-s" -> passiveResetS = float(0.6f)
            "blyrics-passive-scroll-top-pause-s" -> passiveTopPauseS = float(0.8f)
            else -> if (LINE_SCROLL_SETTINGS.any { it.first == key }) {
                lineScroll = lineScroll.filter { it.first != key } + (key to value)
            }
        }
    }

    companion object {
        /** Reads every `/* ... */` comment of [css] as `key = value;` statements; the last of a key wins. */
        fun parse(css: String): CommentSettings {
            val settings = CommentSettings()
            var from = 0
            while (true) {
                val start = css.indexOf("/*", from)
                if (start < 0) break
                val end = css.indexOf("*/", start)
                if (end < 0) break
                val comment = css.substring(minOf(start + 2, end), end)
                from = end + 2
                for (statement in comment.split(';')) {
                    val eq = statement.indexOf('=')
                    if (eq < 0) continue
                    settings.apply(Strings.trim(statement.substring(0, eq)), Strings.trim(statement.substring(eq + 1)))
                }
            }
            return settings
        }
    }
}

private const val TRAILING_DURATION =
    "calc(750ms + log(var(--blyrics-line-scroll-abs-relative-index) + 2, 2.71828) * 80ms + " +
        "(var(--blyrics-line-scroll-abs-relative-index) + 1) * 20ms)"

/**
 * The settings a line's glide duration and easing come from, with the value each holds when the
 * theme's comments leave it out. The defaults are formulas over the line's distance from the lead
 * line. An empty one is left to the stylesheet, where a custom property of that name can set it.
 */
val LINE_SCROLL_SETTINGS: List<Pair<String, String>> = listOf(
    "blyrics-line-scroll-duration" to TRAILING_DURATION,
    "blyrics-line-scroll-above-duration" to
        "calc(750ms + min(var(--blyrics-line-scroll-abs-relative-index), 6) * 20ms)",
    "blyrics-line-scroll-active-duration" to "",
    "blyrics-line-scroll-below-duration" to TRAILING_DURATION,
    "blyrics-line-scroll-timing-function" to "var(--blyrics-lyric-scroll-timing-function)",
    "blyrics-line-scroll-start-easing" to "var(--blyrics-line-scroll-timing-function)",
    "blyrics-line-scroll-above-start-easing" to "",
    "blyrics-line-scroll-active-start-easing" to "",
    "blyrics-line-scroll-below-start-easing" to "",
)

/**
 * Each side's glide timings, resolved on probe elements in [container] that carry the settings and
 * the line's side and distance as custom properties, read back as their computed
 * `transition-duration` and `transition-timing-function`. A side's own setting wins over the shared
 * one only with [differential] (no reduced motion).
 */
internal fun readLineScroll(
    container: Element,
    engine: StyleEngine,
    settings: CommentSettings,
    differential: Boolean,
    lyricEasing: String,
    fallback: Easing,
): LineScrollTimings {
    val probes = Element("div").addClass("brs-scroll-probe")
    probes.setStyle("display", "none")
    val cells = ArrayList<Pair<Pair<Side, Int>, Element>>()
    for (side in Side.ALL) {
        val distances = if (side == Side.Active) 0..0 else 1..TIMED_DISTANCE
        for (distance in distances) {
            val cell = Element("div")
            for ((name, default) in LINE_SCROLL_SETTINGS) {
                val value = settings.lineScrollValue(name) ?: default
                if (value.isNotEmpty()) cell.setStyle("--$name", value)
            }
            val signed = if (side == Side.Above) -distance else distance
            cell.setStyle("--blyrics-line-scroll-side", side.cssName)
            cell.setStyle("--blyrics-line-scroll-relative-index", signed.toString())
            cell.setStyle("--blyrics-line-scroll-abs-relative-index", distance.toString())
            fun own(what: String, shared: String) =
                if (differential) "var(--blyrics-line-scroll-${side.cssName}-$what, $shared)" else shared
            cell.setStyle("transition-duration", own("duration", "var(--blyrics-line-scroll-duration, 750ms)"))
            cell.setStyle(
                "transition-timing-function",
                own(
                    "start-easing",
                    "var(--blyrics-line-scroll-start-easing, var(--blyrics-line-scroll-timing-function, $lyricEasing))",
                ),
            )
            probes.append(cell)
            cells += Pair(side, distance) to cell
        }
    }
    container.append(probes)
    engine.invalidate()
    val read = HashMap<Pair<Side, Int>, Pair<Double, Easing>>()
    for ((key, cell) in cells) {
        val style = engine.computed(cell)
        fun first(property: String) = splitTopLevel(style.get(property), ',').firstOrNull() ?: ""
        // A missing, invalid or nonpositive duration is 750ms.
        val ms = parseSeconds(first("transition-duration"))?.let { it.toDouble() * 1000.0 }?.takeIf { it > 0.0 }
        val easing = first("transition-timing-function")
        read[key] = (ms ?: 750.0) to (if (easing.isEmpty()) fallback else Easing.parse(easing))
    }
    probes.remove()
    engine.invalidate()
    return LineScrollTimings.fromFn { side, distance -> read[Pair(side, distance)] ?: (750.0 to fallback) }
}
