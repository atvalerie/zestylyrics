package com.tx24.spicyplayer.lyrics.braccato.layout

import com.tx24.spicyplayer.lyrics.braccato.css.Rgba
import com.tx24.spicyplayer.lyrics.braccato.theme.Motion
import com.tx24.spicyplayer.lyrics.braccato.theme.TextShadow

data class Rect(val x: Float = 0f, val y: Float = 0f, val w: Float = 0f, val h: Float = 0f) {
    val right: Float get() = x + w
    val bottom: Float get() = y + h

    fun union(other: Rect): Rect {
        val nx = minOf(x, other.x)
        val ny = minOf(y, other.y)
        return Rect(nx, ny, maxOf(right, other.right) - nx, maxOf(bottom, other.bottom) - ny)
    }

    fun expand(dx: Float, dy: Float): Rect = Rect(x - dx, y - dy, w + 2f * dx, h + 2f * dy)
}

/** A font as the computed style resolves it, enough to build a paint from. */
data class FontSpec(
    /** The `font-family` list, in order, unquoted. */
    val families: List<String>,
    val weight: Int = 400,
    val italic: Boolean = false,
    val sizePx: Float,
)

/**
 * One text draw: [text] with its left edge at [x] and its baseline at [baseline], in line
 * coordinates. A run cut out of a longer word that must stay shaped together carries a clip.
 */
data class TextRun(
    val text: String,
    val font: FontSpec,
    val letterSpacingPx: Float,
    val lang: String,
    val rtl: Boolean,
    val x: Float,
    val baseline: Float,
    val clip: Rect? = null,
)

sealed interface Ink {
    data class Text(val runs: List<TextRun>) : Ink

    /** The instrumental note, drawn from its path. */
    data object Note : Ink

    /** Text in the note's place (`--blyrics-instrumental-icon: "♫"`), centred in the square, in [font]. */
    data class NoteText(val text: String, val font: FontSpec) : Ink

    /** Three dots in the note's place (`--blyrics-instrumental-icon: dots`), filling the rect. */
    data object Dots : Ink

    /** The note filled with an image (image highlights), in the image's own colours. */
    data class NoteImage(val url: String) : Ink

    /**
     * The romanization's rounded background: a solid fill in the colour a theme set, or else the
     * default's faint fill and border.
     */
    data class Pill(val radius: Float, val solid: Boolean) : Ink

    /**
     * The text-shadows of the runs, in their own colours, without the text: drawn under the text
     * slot that follows it, which has the same owner and rect, in the line states it is set for.
     */
    data class Shadow(val runs: List<TextRun>, val shadows: List<TextShadow>, val states: ShadowStates) : Ink
}

/**
 * The line states a shadow is drawn in, as bits: [REST] (neither sung nor hovered), [ACTIVE]
 * (sung), [HOVER] (hovered) and [ACTIVE_HOVER] (both). A line easing between states draws each of
 * its shadows at the share of the states it is set for.
 */
@JvmInline
value class ShadowStates(val bits: Int) {
    /** How much of the shadow shows with the line [active] sung and [hovered] hovered, 0 to 1. */
    fun share(active: Float, hovered: Float): Float {
        fun bit(b: Int, w: Float) = if (bits and b != 0) w else 0f
        return bit(REST, (1f - active) * (1f - hovered)) +
            bit(ACTIVE, active * (1f - hovered)) +
            bit(HOVER, (1f - active) * hovered) +
            bit(ACTIVE_HOVER, active * hovered)
    }

    operator fun plus(bit: Int) = ShadowStates(bits or bit)

    companion object {
        const val REST = 1
        const val ACTIVE = 2
        const val HOVER = 4
        const val ACTIVE_HOVER = 8
        val ALL = ShadowStates(15)
    }
}

/**
 * An element's shadows by state: [rest] always, [active] while sung and [hover] while hovered when
 * the theme sets them. Equal lists share one entry; empty ones are left out.
 */
fun shadowStates(
    rest: List<TextShadow>,
    active: List<TextShadow>?,
    hover: List<TextShadow>?,
): List<Pair<List<TextShadow>, ShadowStates>> {
    val act = active ?: rest
    val byState = listOf(
        ShadowStates.REST to rest,
        ShadowStates.ACTIVE to act,
        ShadowStates.HOVER to (hover ?: rest),
        ShadowStates.ACTIVE_HOVER to (hover ?: act),
    )
    val out = ArrayList<Pair<List<TextShadow>, ShadowStates>>()
    for ((bit, shadows) in byState) {
        if (shadows.isEmpty()) continue
        val i = out.indexOfFirst { it.first == shadows }
        if (i >= 0) out[i] = out[i].first to (out[i].second + bit) else out += shadows to ShadowStates(bit)
    }
    return out
}

sealed interface Owner {
    /** A timed word, by index into the line's parts. */
    data class Part(val index: Int) : Owner
    data object Translation : Owner
    data object Romanization : Owner
    data object Pill : Owner
    data object Credits : Owner

    /** The theme's text above the no-lyrics message. */
    data object Icon : Owner
    data object Note : Owner

    /** The note's image fill, drawn with the note. */
    data object NoteImage : Owner
}

/**
 * How the sweep crosses a quad: the quad's left and right edges (line coordinates) map onto [a]
 * to `a + w` in word widths, read from the right for right-to-left words.
 */
data class SweepMap(
    val x0: Float = 0f,
    val x1: Float = 0f,
    val a: Float = 0f,
    val w: Float = 0f,
    val rtl: Boolean = false,
) {
    /** The word-width position of line x. */
    fun at(x: Float): Float {
        val width = maxOf(x1 - x0, 1e-3f)
        val along = if (rtl) (x1 - x) / width else (x - x0) / width
        return a + w * along
    }
}

data class Glyph(
    val rect: Rect,
    /** Which letter of its word this is, for the letter wave. */
    val letter: Int?,
    val sweep: SweepMap,
)

/** Where a slot's pixels live in its line's texture. Filled in by the rasterizer. */
data class Placement(
    /** Texture pixel that holds the slot's origin. */
    val texX: Float = 0f,
    val texY: Float = 0f,
    /** The slot's origin in line device pixels, a whole number so texels land on device pixels. */
    val originX: Float = 0f,
    val originY: Float = 0f,
)

class Slot(
    val ink: Ink,
    val owner: Owner,
    /** The union of the slot's glyphs, in line coordinates. */
    val rect: Rect,
    /** Room kept around [rect] in the texture for overhanging glyphs and the glow. */
    val margin: Float,
    val halo: Boolean,
    val glyphs: MutableList<Glyph> = ArrayList(),
    var placement: Placement = Placement(),
    /** Drawn in its own colours (emoji), sampled as colour rather than as coverage to tint. */
    val color: Boolean = false,
) {
    /** Whether the two would draw the same pixels into a line texture, wherever it was packed. */
    fun sameInk(other: Slot): Boolean =
        ink == other.ink && owner == other.owner && rect == other.rect &&
            margin == other.margin && halo == other.halo && color == other.color
}

class PartStyle(
    val inactive: Rgba,
    val active: Rgba,
    val glow: Rgba,
    /** The word's font size, which the em lengths of the wobble and wave resolve against. */
    val em: Float,
    val letters: Int,
    /** Whether the word is its own box (swept as one) rather than flowing inline. */
    val atomic: Boolean,
    /** The opacity the word eases to once it has been sung (`--blyrics-word-past-opacity`). */
    val pastOpacity: Float,
    /** The pose the word waits in until it is sung (`--blyrics-word-rest-transform`). */
    val rest: Motion,
)

/**
 * The box behind a line, over its whole border box: its fill (`--blyrics-line-bg-color`), a border
 * inside its edge (`--blyrics-line-border-color` and `-width`) and its corner radius. Transparent
 * when the theme sets none.
 */
class LineBox(
    val fill: Rgba = FloatArray(4),
    val border: Rgba = FloatArray(4),
    /** What the fill and border ease to while the line is sung, when the theme sets them. */
    val activeFill: Rgba? = null,
    val activeBorder: Rgba? = null,
    val borderPx: Float = 0f,
    val radius: Float = 0f,
) {
    override fun equals(other: Any?): Boolean = other is LineBox &&
        fill.contentEquals(other.fill) && border.contentEquals(other.border) &&
        activeFill.contentEquals(other.activeFill) && activeBorder.contentEquals(other.activeBorder) &&
        borderPx == other.borderPx && radius == other.radius

    override fun hashCode(): Int {
        var h = fill.contentHashCode()
        h = 31 * h + border.contentHashCode()
        h = 31 * h + activeFill.contentHashCode()
        h = 31 * h + activeBorder.contentHashCode()
        h = 31 * h + borderPx.hashCode()
        return 31 * h + radius.hashCode()
    }
}

class LineLayout(
    /** Top and height of the line box in container coordinates. */
    var top: Float = 0f,
    var height: Float = 0f,
    /**
     * The height autoscroll centres the line by: its scroll height, which the sweep cells' 2rem
     * clip margin stretches below the last row of words.
     */
    var scrollHeight: Float = 0f,
    var left: Float = 0f,
    var width: Float = 0f,
    /** The scale origin's x, in line coordinates. */
    var originX: Float = 0f,
    val slots: MutableList<Slot> = ArrayList(),
    val parts: MutableList<PartStyle> = ArrayList(),
    /** Each word group's box, which its wobble scales about. */
    val groups: MutableList<Rect> = ArrayList(),
    var inactive: Rgba = FloatArray(4),
    var active: Rgba = FloatArray(4),
    /** The colour of the line's untimed text: its translation, or the credits or the no-lyrics icon. */
    var staticColor: Rgba = FloatArray(4),
    /** The colour of a plain romanization, which can differ from the translation's. */
    var romanizationColor: Rgba = FloatArray(4),
    /**
     * What the translation's and the romanization's colours ease to while the line is sung
     * (`--blyrics-translated-active-color`, and `--blyrics-romanized-active-color`, which falls back
     * to it), when the theme sets them.
     */
    var staticActive: Rgba? = null,
    var romanizationActive: Rgba? = null,
    var pillColor: Rgba = FloatArray(4),
    var fontPx: Float = 0f,
    /** Font size of the line's decorations, which their entry slide is measured in. */
    var staticEm: Float = 0f,
    /** The box drawn behind the line. */
    var lineBox: LineBox = LineBox(),
    /** Whether any of the line's text has a shadow of its own for when the line is hovered. */
    var hoverShadows: Boolean = false,
    /** Whether any of the line's shadows is drawn in some of its states only. */
    var stateShadows: Boolean = false,
) {
    /**
     * Whether a texture drawn for [other] is a texture of this line too, so a re-measure that moved
     * a line but did not change it keeps the texture rather than drawing it again.
     */
    fun sameInk(other: LineLayout): Boolean =
        pillColor.contentEquals(other.pillColor) &&
            slots.size == other.slots.size &&
            slots.indices.all { slots[it].sameInk(other.slots[it]) }

    /** Takes over where [other]'s slots were packed in its texture, which [sameInk] said is this one's. */
    fun adoptPlacements(other: LineLayout) {
        for (i in 0 until minOf(slots.size, other.slots.size)) slots[i].placement = other.slots[i].placement
    }
}

/**
 * The clear space around a slot that is drawn blurred (a glow, the note's fill), in CSS pixels: the
 * coarsest mip level the blur reads is 8 texels, at most 8 CSS pixels at a pixel ratio of 1.
 */
const val HALO_MARGIN: Float = 8f

class Measured(
    val lines: List<LineLayout>,
    val credits: LineLayout?,
    val contentHeight: Float,
    /** Whether a line has a shadow for when it is hovered, which makes hover matter. */
    val hoverShadows: Boolean,
)
