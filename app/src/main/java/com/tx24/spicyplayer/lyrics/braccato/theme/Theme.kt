package com.tx24.spicyplayer.lyrics.braccato.theme

import com.tx24.spicyplayer.lyrics.braccato.BraccatoOptions
import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.core.LineScrollTimings
import com.tx24.spicyplayer.lyrics.braccato.core.Strings
import com.tx24.spicyplayer.lyrics.braccato.css.ComputedStyle
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.Rgba
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.css.Values

/** What an instrumental line shows. */
sealed interface InstrumentalIcon {
    /** The music note, filling from the bottom. */
    data object Note : InstrumentalIcon

    /** Three dots, lighting one after another in reading order. */
    data object Dots : InstrumentalIcon

    /** Text, such as "♫", filling from the bottom like the note. */
    data class Text(val text: String) : InstrumentalIcon

    companion object {
        fun parse(value: String): InstrumentalIcon {
            val text = cssString(value)
            return when {
                text != null && !Strings.isAllWhitespace(text) -> Text(text)
                text != null -> Note
                Strings.trim(value) == "dots" -> Dots
                else -> Note
            }
        }
    }
}

/** What a theme's stylesheet does to the romanization's box, when it sets no `--blyrics-romanized-bg-color`. */
sealed interface RomanizationBackground {
    /** Leaves the default faint box alone. */
    data object Default : RomanizationBackground

    /** Takes it away (`background: none`). */
    data object None : RomanizationBackground

    /** Fills it with a colour, as the computed style writes it. */
    data class Color(val css: String) : RomanizationBackground
}

/** The built-in romanization background, which an untouched probe reads as the default. */
const val DEFAULT_ROMANIZATION_BACKGROUND = "rgba(255, 255, 255, 0.05)"

/**
 * What the stylesheet paints behind romanizations, read from a probe line in [container] that keeps
 * the page's paint, and taken out again.
 */
private fun readRomanizationBackground(container: Element, engine: StyleEngine): RomanizationBackground {
    val line = Element("div").addClass("blyrics--line", "brs-probe")
    line.setStyle("position", "absolute")
    line.setStyle("visibility", "hidden")
    val pill = line.child("span", "blyrics--romanized")
    container.append(line)
    engine.invalidate()
    val style = engine.computed(pill)
    val color = Strings.trim(style.get("background-color"))
    val image = Strings.trim(style.get("background-image"))
    line.remove()
    engine.invalidate()
    val parsed = Values.color(color, dark = engine.env.darkScheme)
    val clear = parsed == null || parsed[3] <= 0f
    return when {
        color == DEFAULT_ROMANIZATION_BACKGROUND || (clear && image != "none" && image.isNotEmpty()) -> RomanizationBackground.Default
        clear -> RomanizationBackground.None
        else -> RomanizationBackground.Color(color)
    }
}

/** The animation knobs, read from custom properties on the layout container. */
data class Theme(
    /**
     * The image the instrumental note fills with, when the theme has image highlights on and the
     * page is not in forced colours, and whether it has loaded (set by the view, which loads it).
     */
    val highlightImage: String?,
    var highlightImageReady: Boolean,
    val settings: CommentSettings,
    /** Per-view override of the target scroll ratio. */
    var targetScrollRatio: Float,

    val animateLineScale: Boolean,
    val animateWobble: Boolean,
    val animateSwipe: Boolean,
    val animateGlow: Boolean,
    val animateFade: Boolean,
    val animateScroll: Boolean,
    val animateInstrumental: Boolean,
    val animateDecorationEntry: Boolean,
    val reducedMotion: Boolean,

    val restScale: Float,
    val activeScale: Float,
    val scaleDurationS: Float,
    val enterEasing: Easing,
    val exitEasing: Easing,

    val fadeInS: Float,
    val fadeInEasing: Easing,
    val fadeOutS: Float,
    val fadeOutEasing: Easing,

    val swipeStartFrom: Float,
    val swipeStartTo: Float,
    val swipeEndFrom: Float,
    val swipeEndTo: Float,
    val swipeEasing: Easing,

    /** Glow radius at the start of a word, in CSS px. */
    val glowRadiusPx: Float,
    /** Whether the glow is gone once it has shrunk (`--blyrics-highlight-glow-radius-to` is 0). */
    val glowRestsInvisible: Boolean,
    val glowDurationRatio: Float,
    val glowMinS: Float,
    val glowEasing: Easing,

    val wobbleS: Float,
    val wobbleFrom: Motion,
    val wobblePeak: Motion,
    val wobbleSettle: Motion,
    val wobbleTo: Motion,
    val wobblePeakOffset: Float,
    val wobbleSettleOffset: Float,
    val wobbleEasing: Easing,
    val wobblePeakEasing: Easing,
    /** Each syllable wobbles on its own (`--blyrics-word-wobble-scope: syllable`) rather than the whole word once. */
    val wobblePerSyllable: Boolean,
    /** How many times the syllable's (or word's) own duration the wobble lasts (`--blyrics-word-wobble-duration-ratio`). */
    val wobbleDurationRatio: Float,

    val waveCrest: Motion,
    val waveSettle: Motion,
    val waveEmphasisScale: Float,
    val waveS: Float,
    val waveRiseEasing: Easing,
    val waveFallEasing: Easing,
    /** How far a held word's outermost letters move out from its centre at their crest. */
    val waveSpread: Motion,
    /** How much brighter a held word's letter glows at its crest. */
    val waveGlow: Float,

    val instrumentalFillFadeS: Float,
    val instrumentalFillFadeEasing: Easing,
    val instrumentalOscillationS: Float,

    val richsyncOffsetS: Float,
    val lineOffsetS: Float,
    val scrollOffsetS: Float,
    val scrollEasing: Easing,
    /** How long each line's autoscroll glide takes, and its easing. */
    val lineScroll: LineScrollTimings,
    /** What the stylesheet paints behind romanizations. */
    val romanizationBackground: RomanizationBackground,

    val creditsOpacity: Float,
    val creditsFocusedOpacity: Float,

    /** The distance curves; empty when the theme sets none. */
    val lineEffects: LineEffects,

    /** What the line under the pointer eases to. */
    val lineHover: LineHover,
    /**
     * The opacity lines other than the sung and hovered ones ease to while the pointer is over the
     * lyrics or a reader scrolls (`--blyrics-line-opacity-browsing`), over the hover's duration.
     */
    val lineOpacityBrowsing: Float?,

    /** How much longer than its own duration a word takes to rise from its rest pose, and the rise's easing. */
    val wordRiseExtraS: Float,
    val wordRiseEasing: Easing,

    /** What the instrumental lines show, and the pulse it beats with: the scale it swells to (1 for none) and its period. */
    val instrumentalIcon: InstrumentalIcon,
    val instrumentalPulseScale: Float,
    /** The note's opacity at the pulse's swell, 1 for none. */
    val instrumentalPulseOpacity: Float,
    val instrumentalPulseS: Float,
    /** The note's opacity while its break is not playing, easing to 1 as it starts. */
    val instrumentalIdleOpacity: Float,

    /** The message shown when there are no lyrics (`--blyrics-no-lyrics-text`), and text drawn above it (`--blyrics-no-lyrics-icon`). */
    val noLyricsText: String?,
    val noLyricsIcon: String?,
) {
    /** Whether the line under the pointer matters: it has a hover look, or browsing opacity leaves it alone. */
    fun tracksHover(): Boolean = lineHover.isSet() || lineOpacityBrowsing != null

    /** The soft edge of the sweep, in word widths. */
    fun swipeFade(): Float = maxOf(swipeEndTo - swipeStartTo, 1e-3f)

    /** This theme with the effects the user switched off turned off. */
    fun withOptions(options: BraccatoOptions): Theme = copy(
        animateGlow = animateGlow && options.glow,
        animateWobble = animateWobble && options.wobble,
        animateLineScale = animateLineScale && options.lineScale,
        animateSwipe = animateSwipe && options.swipe,
        animateFade = animateFade && options.fade,
        lineEffects = if (options.lineBlur) lineEffects else lineEffects.copy(blurBefore = emptyList(), blurAfter = emptyList()),
    )

    companion object {
        /** The root element's font size in px, 16 when it has none. */
        fun rootFontPx(engine: StyleEngine, root: Element): Float =
            engine.computed(root.root).fontPx.takeIf { it > 0f } ?: 16f

        /** Reads every knob off [container]'s computed style. */
        fun read(container: Element, engine: StyleEngine, settings: CommentSettings, rootFontPx: Float): Theme {
            val style = engine.computed(container)
            return Reader(container, engine, style, settings, rootFontPx).theme()
        }
    }
}

private class Reader(
    val container: Element,
    val engine: StyleEngine,
    val style: ComputedStyle,
    val settings: CommentSettings,
    val rootFontPx: Float,
) {
    fun raw(name: String): String = Strings.trim(style.get(name))

    fun flag(name: String): Boolean = when (val value = raw(name)) {
        "" -> true
        "0", "false", "off", "none" -> false
        else -> Strings.parseFloat(value)?.let { it > 0f } ?: true
    }

    fun num(name: String, fallback: Float): Float = Strings.parseFloat(raw(name))?.takeIf { it.isFinite() } ?: fallback

    fun secs(name: String, fallback: Float): Float = parseSeconds(raw(name))?.let { atLeast(it, 0.001f) } ?: fallback

    /** The larger of the two, [floor] when [v] is NaN. */
    fun atLeast(v: Float, floor: Float): Float = if (v.isNaN() || v < floor) floor else v

    fun ease(name: String, fallback: Easing): Easing = raw(name).let { if (it.isEmpty()) fallback else Easing.parse(it) }

    fun motion(name: String, fallback: String): Motion = Motion.parse(raw(name).ifEmpty { fallback })

    fun lengthPx(name: String, fallback: Float): Float {
        val value = raw(name)
        if (value.endsWith("rem")) return Strings.parseFloat(value.dropLast(3))?.let { it * rootFontPx } ?: fallback
        if (value.endsWith("px")) return Strings.parseFloat(value.dropLast(2)) ?: fallback
        return Strings.parseFloat(value) ?: fallback
    }

    fun color(name: String): Rgba? {
        val value = raw(name)
        if (value.isEmpty()) return null
        return Values.color(value, style.color("color"), engine.env.darkScheme)
    }

    fun list(name: String): List<Float> = parseList(raw(name), rootFontPx)

    /** `--blyrics-line-<what>` holds for both sides; a `-before` or `-after` variant replaces one side. */
    fun side(both: String, one: String): List<Float> = list(one).ifEmpty { list(both) }

    fun theme(): Theme {
        val reducedMotion = engine.matchMedia("(prefers-reduced-motion: reduce)")
        val scrollEasing = ease("--blyrics-lyric-scroll-timing-function", Easing.Bezier(0.86f, 0f, 0.2f, 1f))
        val targetOverride = Strings.parseFloat(raw("--blyrics-target-scroll-pos-ratio"))?.takeIf { it.isFinite() }
        val glowTo = raw("--blyrics-highlight-glow-radius-to")
        val glowRestsInvisible = glowTo.isEmpty() || lengthPx("--blyrics-highlight-glow-radius-to", 0f) == 0f
        val forcedColors = engine.matchMedia("(forced-colors: active)")
        val highlightImage = if (settings.imageHighlights && !forcedColors) cssUrl(raw("--blyrics-highlight-image")) else null

        val lineScroll = if (
            settings.lineScroll.isEmpty() &&
            LINE_SCROLL_SETTINGS.all { (name, default) -> default.isNotEmpty() || raw("--$name").isEmpty() }
        ) {
            LineScrollTimings.defaults(scrollEasing, !reducedMotion)
        } else {
            val lyricEasing = raw("--blyrics-lyric-scroll-timing-function").ifEmpty { "cubic-bezier(0.86, 0, 0.2, 1)" }
            readLineScroll(container, engine, settings, !reducedMotion, lyricEasing, scrollEasing)
        }
        val spread = raw("--blyrics-letter-wave-spread").ifEmpty { "0" }

        return Theme(
            highlightImage = highlightImage,
            highlightImageReady = false,
            settings = settings,
            targetScrollRatio = targetOverride?.coerceIn(0f, 1f) ?: settings.targetScrollRatio,
            animateLineScale = flag("--blyrics-animate-line-scale"),
            animateWobble = flag("--blyrics-animate-word-wobble"),
            animateSwipe = flag("--blyrics-animate-highlight-swipe"),
            animateGlow = flag("--blyrics-animate-highlight-glow"),
            animateFade = flag("--blyrics-animate-highlight-fade"),
            animateScroll = flag("--blyrics-animate-scroll"),
            animateInstrumental = flag("--blyrics-animate-instrumental"),
            animateDecorationEntry = raw("--blyrics-animate-decoration-entry") != "0",
            reducedMotion = reducedMotion,

            restScale = num("--blyrics-scale", 0.95f),
            activeScale = num("--blyrics-active-scale", 1f),
            scaleDurationS = secs("--blyrics-scale-transition-duration", 0.166f),
            enterEasing = ease("--blyrics-line-enter-easing", Easing.EASE),
            exitEasing = ease("--blyrics-line-exit-easing", Easing.EASE),

            fadeInS = secs("--blyrics-lyric-highlight-fade-in-duration", 0.33f),
            fadeInEasing = ease("--blyrics-lyric-highlight-fade-in-easing", Easing.EASE),
            fadeOutS = secs("--blyrics-lyric-highlight-fade-out-duration", 0.5f),
            fadeOutEasing = ease("--blyrics-lyric-highlight-fade-out-easing", Easing.EASE),

            swipeStartFrom = num("--blyrics-highlight-swipe-start-from", -0.2f),
            swipeStartTo = num("--blyrics-highlight-swipe-start-to", 1.4f),
            swipeEndFrom = num("--blyrics-highlight-swipe-end-from", -0.1f),
            swipeEndTo = num("--blyrics-highlight-swipe-end-to", 1.5f),
            swipeEasing = ease("--blyrics-highlight-swipe-easing", Easing.Linear),

            glowRadiusPx = lengthPx("--blyrics-highlight-glow-radius-from", 0.8f * rootFontPx),
            glowRestsInvisible = glowRestsInvisible,
            glowDurationRatio = num("--blyrics-highlight-glow-duration-ratio", 1.2f),
            glowMinS = secs("--blyrics-highlight-glow-min-duration", 1.2f),
            glowEasing = ease("--blyrics-highlight-glow-easing", Easing.EASE),

            wobbleS = secs("--blyrics-wobble-duration", 1f),
            wobbleFrom = motion("--blyrics-word-wobble-transform-from", "scaleX(1)"),
            wobblePeak = motion("--blyrics-word-wobble-transform-peak", "translateX(0.05em) scaleX(1.025)"),
            wobbleSettle = motion("--blyrics-word-wobble-transform-settle", "translateX(0) scaleX(1)"),
            wobbleTo = motion("--blyrics-word-wobble-transform-to", "scaleX(1)"),
            wobblePeakOffset = num("--blyrics-word-wobble-peak-offset", 0.125f).coerceIn(0f, 1f),
            wobbleSettleOffset = num("--blyrics-word-wobble-settle-offset", 0.75f).coerceIn(0f, 1f),
            wobbleEasing = ease("--blyrics-word-wobble-easing", Easing.EASE),
            wobblePeakEasing = ease("--blyrics-word-wobble-peak-easing", Easing.EASE_IN_OUT),
            wobblePerSyllable = raw("--blyrics-word-wobble-scope") == "syllable",
            wobbleDurationRatio = maxOf(num("--blyrics-word-wobble-duration-ratio", 0f), 0f),

            waveCrest = motion("--blyrics-letter-wave-transform", "translateY(-0.05em)"),
            waveSettle = motion("--blyrics-letter-wave-settle", "translateY(-0.02em)"),
            waveEmphasisScale = num("--blyrics-letter-wave-emphasis-scale", 1.11f),
            waveS = secs("--blyrics-letter-wave-duration", 0.9f),
            waveRiseEasing = ease("--blyrics-letter-wave-rise-easing", Easing.EASE_IN_OUT),
            waveFallEasing = ease("--blyrics-letter-wave-fall-easing", Easing.EASE_OUT),
            waveSpread = Motion.parse("translateX($spread)"),
            waveGlow = maxOf(num("--blyrics-letter-wave-glow", 0f), 0f),

            instrumentalFillFadeS = secs("--blyrics-instrumental-fill-fade-duration", 0.15f),
            instrumentalFillFadeEasing = ease("--blyrics-instrumental-fill-fade-easing", Easing.EASE),
            instrumentalOscillationS = secs("--blyrics-instrumental-wave-oscillation-duration", 1.25f),

            richsyncOffsetS = parseSeconds(raw("--blyrics-richsync-timing-offset")) ?: 0.150f,
            lineOffsetS = parseSeconds(raw("--blyrics-timing-offset")) ?: 0.115f,
            scrollOffsetS = parseSeconds(raw("--blyrics-scroll-timing-offset")) ?: 0.5f,
            scrollEasing = scrollEasing,
            lineScroll = lineScroll,
            romanizationBackground = readRomanizationBackground(container, engine),

            creditsOpacity = num("--blyrics-credits-opacity", 0.2f),
            creditsFocusedOpacity = num("--blyrics-credits-focused-opacity", 0.85f),
            lineEffects = LineEffects(
                opacityBefore = side("--blyrics-line-opacity", "--blyrics-line-opacity-before"),
                opacityAfter = side("--blyrics-line-opacity", "--blyrics-line-opacity-after"),
                blurBefore = side("--blyrics-line-blur", "--blyrics-line-blur-before"),
                blurAfter = side("--blyrics-line-blur", "--blyrics-line-blur-after"),
                saturateBefore = side("--blyrics-line-saturate", "--blyrics-line-saturate-before"),
                saturateAfter = side("--blyrics-line-saturate", "--blyrics-line-saturate-after"),
                brightnessBefore = side("--blyrics-line-brightness", "--blyrics-line-brightness-before"),
                brightnessAfter = side("--blyrics-line-brightness", "--blyrics-line-brightness-after"),
            ),
            lineHover = LineHover.parse(
                raw("--blyrics-line-hover-opacity"),
                raw("--blyrics-line-hover-blur"),
                raw("--blyrics-line-hover-scale"),
                secs("--blyrics-line-hover-duration", 0.2f),
                ease("--blyrics-line-hover-easing", Easing.EASE),
                rootFontPx,
            ).copy(
                color = color("--blyrics-line-hover-color"),
                bg = color("--blyrics-line-hover-bg-color"),
                border = color("--blyrics-line-hover-border-color"),
            ),
            lineOpacityBrowsing = fraction(raw("--blyrics-line-opacity-browsing")),
            wordRiseExtraS = atLeast(parseSeconds(raw("--blyrics-word-rise-extra-duration")) ?: 0.2f, 0f),
            wordRiseEasing = ease("--blyrics-word-rise-easing", Easing.EASE),
            instrumentalIcon = InstrumentalIcon.parse(raw("--blyrics-instrumental-icon")),
            instrumentalPulseScale = maxOf(num("--blyrics-instrumental-pulse-scale", 1f), 0f),
            instrumentalPulseOpacity = num("--blyrics-instrumental-pulse-opacity", 1f).coerceIn(0f, 1f),
            instrumentalPulseS = secs("--blyrics-instrumental-pulse-duration", 1.5f),
            instrumentalIdleOpacity = num("--blyrics-instrumental-idle-opacity", 1f).coerceIn(0f, 1f),
            noLyricsText = cssString(raw("--blyrics-no-lyrics-text")),
            noLyricsIcon = cssString(raw("--blyrics-no-lyrics-icon"))?.takeIf { !Strings.isAllWhitespace(it) },
        )
    }
}
