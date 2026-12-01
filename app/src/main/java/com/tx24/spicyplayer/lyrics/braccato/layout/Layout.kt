package com.tx24.spicyplayer.lyrics.braccato.layout

import com.tx24.spicyplayer.lyrics.braccato.core.Align
import com.tx24.spicyplayer.lyrics.braccato.core.Line
import com.tx24.spicyplayer.lyrics.braccato.core.RowKind
import com.tx24.spicyplayer.lyrics.braccato.core.Song
import com.tx24.spicyplayer.lyrics.braccato.core.Strings
import com.tx24.spicyplayer.lyrics.braccato.core.SyncType
import com.tx24.spicyplayer.lyrics.braccato.core.TextDir
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.Rgba
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.css.TextNode
import com.tx24.spicyplayer.lyrics.braccato.css.Values
import com.tx24.spicyplayer.lyrics.braccato.theme.InstrumentalIcon
import com.tx24.spicyplayer.lyrics.braccato.theme.Motion
import com.tx24.spicyplayer.lyrics.braccato.theme.RomanizationBackground
import com.tx24.spicyplayer.lyrics.braccato.theme.TextShadow
import com.tx24.spicyplayer.lyrics.braccato.theme.Theme
import com.tx24.spicyplayer.lyrics.braccato.theme.cssString
import com.tx24.spicyplayer.lyrics.braccato.theme.fraction
import com.tx24.spicyplayer.lyrics.braccato.theme.lengthPx
import com.tx24.spicyplayer.lyrics.braccato.theme.parseTextShadows
import kotlin.math.abs
import kotlin.math.roundToInt

/** Handles on the elements a line is measured from. */
class LineDom(
    val element: Element,
    val words: List<Element>,
    val letters: List<List<Element>>,
    val groups: List<Element>,
    val translation: Element?,
    val romanization: Element?,
    val romanizationText: Element?,
    val note: Element?,
    val icon: Element?,
)

class LayoutDom(val container: Element, val lines: List<LineDom>, val credits: Element?)

/**
 * Builds a song into the layout container's DOM, which the theme's CSS cascades onto, then lays it
 * out and reads back where every word and letter landed, as each line's [LineLayout].
 */
object Layout {
    /** The attributes [fillLine] sets, which it takes off again before filling a line anew. */
    private val LINE_ATTRIBUTES =
        listOf("dir", "data-line-number", "lang", "data-agent", "data-direction", "data-instrumental", "data-blank")

    // ---- building ----

    /**
     * Builds the lines and credits into [container]. Everything already in it goes, unless
     * [keepHost]: then what is left stays after the new lines. [engine] reads the credits label
     * (`--blyrics-credits-label`); without one the label is "Written by". Call
     * [StyleEngine.invalidate] after building.
     */
    fun buildDom(container: Element, song: Song, theme: Theme, keepHost: Boolean, engine: StyleEngine? = null): LayoutDom {
        if (!keepHost) container.clearChildren()
        val firstHost = container.children.firstOrNull()
        markContainer(container, song)
        val lines = song.lines.mapIndexed { index, line ->
            val dom = fillLine(Element("div"), line, index, theme)
            container.insertBefore(dom.element, firstHost)
            dom
        }
        val credits = buildCredits(container, song, engine)
        credits?.let { container.insertBefore(it, firstHost) }
        return LayoutDom(container, lines, credits)
    }

    /** What the host put in the credits, besides the renderer's own text. */
    fun hostChildren(credits: Element): List<Element> =
        credits.elementChildren.filter { !it.hasClass("blyrics-credits__text") }

    /** The song-wide attributes on the container. */
    fun markContainer(container: Element, song: Song) {
        container.setAttr("data-sync", song.sync.asStr)
        if (song.noLyrics) container.setAttr("data-no-lyrics", "true") else container.removeAttr("data-no-lyrics")
    }

    /** The "Written by" paragraph after the last line, not yet placed in the container. */
    fun buildCredits(container: Element, song: Song, engine: StyleEngine?): Element? {
        val names = song.credits ?: return null
        val label = engine?.let {
            it.invalidate()
            val raw = Strings.trim(it.computed(container).get("--blyrics-credits-label"))
            cssString(raw) ?: raw.trim('"', '\'')
        }?.takeIf { it.isNotEmpty() } ?: "Written by"
        val p = Element("p").addClass("blyrics-credits")
        val span = p.child("span", "blyrics-credits__text")
        span.child("span", "brs-plain").appendText("$label ")
        val namesSpan = span.child("span", "blyrics-credits__names")
        namesSpan.setAttr("dir", "auto")
        namesSpan.appendText(names)
        return p
    }

    /**
     * Builds [line] into [el], a fresh element or one a previous build of the line left, which is
     * emptied first, so a line rebuilt in place stays the same element. The caller places it.
     */
    fun fillLine(el: Element, line: Line, index: Int, theme: Theme): LineDom {
        el.clearChildren()
        for (name in LINE_ATTRIBUTES) el.removeAttr(name)
        el.setAttr("class", "blyrics--line")
        el.setAttr("dir", "auto")
        el.setAttr("data-line-number", index.toString())
        if (line.lang.isNotEmpty()) el.setAttr("lang", line.lang)
        line.agent?.let { el.setAttr("data-agent", it) }
        if (line.rtl) {
            el.addClass("blyrics-rtl")
            el.setAttr("data-direction", "rtl")
        }
        if (line.instrumental) {
            el.addClass("blyrics--instrumental")
            el.setAttr("data-instrumental", "true")
            // The icon class too, so a theme's rule sizes the note as it sized the icon.
            val note = el.child("span", "brs-note blyrics--instrumental-icon")
            return LineDom(el, emptyList(), emptyList(), emptyList(), null, null, null, note, null)
        }
        if (line.blank) el.setAttr("data-blank", "true")
        val icon = line.icon?.let { text ->
            el.child("span", "blyrics-no-lyrics-icon").also { it.appendText(text) }
        }

        // Word spans first, indexed like the parts, then placed into their rows.
        val words = ArrayList<Element>()
        val letters = ArrayList<List<Element>>()
        for (part in line.parts) {
            val word = Element("span").addClass("blyrics--word", "blyrics-word-highlight")
            word.setAttr("dir", "auto")
            if (part.rtl) word.addClass("blyrics-rtl")
            if (part.longWord) word.setAttr("data-long-word", "true")
            if (part.explicit) word.addClass("blyrics-explicit")
            val own = ArrayList<Element>()
            if (part.lettered) {
                word.addClass("blyrics-word--lettered")
                for ((start, end) in TextDir.graphemeRanges(part.text)) {
                    val letter = word.child("span", "blyrics--letter")
                    letter.appendText(part.text.substring(start, end))
                    own.add(letter)
                }
            } else {
                fillWithBreaks(word, part.text, theme.settings.longWordWrapThreshold, TextDir.hasJoiningScript(part.text))
            }
            words.add(word)
            letters.add(own)
        }
        val groups = line.groups.map { group ->
            val span = Element("span").addClass(if (group.long) "blyrics-word-group blyrics-word-group-long" else "blyrics-word-group")
            span.setAttr("dir", "auto")
            for (part in group.parts) span.append(words[part])
            span
        }

        var romanizationRow: Element? = null
        for (row in line.rows) {
            val background = row.kind is RowKind.Background
            val rowEl = Element("div").addClass(if (background) "blyrics-background-line" else "blyrics-line-main")
            rowEl.setAttr("dir", "auto")
            if (row.bidiSensitive) rowEl.addClass("blyrics-bidi-sensitive")
            if (row.rtl) {
                rowEl.addClass("blyrics-rtl")
                rowEl.setAttr("data-direction", "rtl")
            }
            val run = rowEl.child("span", "blyrics-bidi-run")
            run.setAttr("dir", "auto")
            // The run needs the direction too: `dir=auto` alone skips the isolated words in it.
            if (row.rtl) {
                run.addClass("blyrics-rtl")
                run.setAttr("data-direction", "rtl")
            }
            for ((i, group) in row.groups.withIndex()) {
                if (row.spacedBefore[i]) {
                    if (background) {
                        run.child("span", "blyrics-background-lyric blyrics-run-background").appendText(" ")
                    } else {
                        run.appendText(" ")
                    }
                }
                val groupEl = groups[group]
                // Background vocals keep their class wherever they are, so a theme can colour them;
                // only in their own row are they also set smaller.
                if (line.groups[group].background) {
                    groupEl.addClass("blyrics-background-lyric")
                    for (part in line.groups[group].parts) words[part].addClass("blyrics-background-lyric")
                }
                if (background) groupEl.addClass("blyrics-run-background")
                run.append(groupEl)
            }
            if (row.kind == RowKind.Romanization) romanizationRow = rowEl else el.append(rowEl)
        }

        var romanization: Element? = null
        var romanizationText: Element? = null
        if (romanizationRow != null || line.romanization != null) {
            val pill = el.child("div", "blyrics--romanized blyrics-content-line")
            pill.setAttr("dir", "auto")
            val lang = line.lang.split('-').firstOrNull()?.takeIf { it.isNotEmpty() } ?: "und"
            pill.setAttr("lang", "$lang-Latn")
            if (romanizationRow != null) {
                pill.append(romanizationRow)
            } else {
                romanizationText = pill.child("span", "brs-plain").also { it.appendText(line.romanization!!) }
            }
            romanization = pill
        }
        val translation = line.translation?.let { (text, lang) ->
            val div = el.child("div", "blyrics--translated blyrics-content-line")
            div.setAttr("dir", "auto")
            if (lang.isNotEmpty()) div.setAttr("lang", lang)
            // In a span of its own: an inline box to read the baseline off.
            div.child("span", "brs-plain").appendText(text)
            div
        }
        return LineDom(el, words, letters, groups, translation, romanization, romanizationText, null, icon)
    }

    /** Long unsplit words get a break opportunity every [every] clusters. */
    private fun fillWithBreaks(word: Element, text: String, every: Int, joining: Boolean) {
        val clusters = TextDir.graphemeRanges(text)
        if (joining || text.length <= every || clusters.size <= every) {
            word.appendText(text)
            return
        }
        for ((index, chunk) in clusters.chunked(every).withIndex()) {
            if (index > 0) word.child("wbr")
            word.appendText(text.substring(chunk.first().first, chunk.last().second))
        }
    }

    // ---- colours ----

    /** Any CSS colour as straight sRGB; transparent black when it is not one. */
    fun parseColor(css: String): Rgba = readColor(css) ?: FloatArray(4)

    /** [css] as a colour, null when it is not one (a typo, an empty value). */
    fun readColor(css: String, currentColor: Rgba? = null, dark: Boolean = false): Rgba? =
        Values.color(Strings.trim(css), currentColor, dark)

    /** The element's own `opacity`, which the renderer draws for the text it holds. */
    fun ownOpacity(el: Element, engine: StyleEngine): Float =
        engine.computed(el).get("opacity").toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f

    // ---- measuring ----

    /**
     * Lays the container out [containerWidthPx] wide and measures every line. Line tops and lefts
     * are relative to the container's content box; [Measured.contentHeight] is that box's height.
     */
    fun measure(
        dom: LayoutDom, song: Song, theme: Theme, rootPx: Float, engine: StyleEngine, fonts: Fonts,
        containerWidthPx: Float,
    ): Measured {
        val (geo, height) = BoxLayout(engine, fonts, rootPx).layout(dom.container, containerWidthPx)
        val cst = engine.computed(dom.container)
        fun side(name: String) = cst.length(name, containerWidthPx)?.coerceAtLeast(0f) ?: 0f
        fun border(name: String) = cst.px(name).takeIf { !it.isNaN() } ?: 0f
        val left = side("padding-left") + border("border-left-width")
        val top = side("padding-top") + border("border-top-width")
        val bottom = side("padding-bottom") + border("border-bottom-width")
        val m = Measurer(geo, engine, fonts, rootPx, left, top)
        val containerStyle = m.elementStyle(dom.container)
        val lines = song.lines.zip(dom.lines).map { (line, lineDom) -> m.measureLine(line, lineDom, containerStyle, song, theme) }
        val credits = dom.credits?.let { m.measureCredits(it) }
        return Measured(lines, credits, height - top - bottom, lines.any { it.hoverShadows })
    }

    /** [text] with each run of collapsible white space made one space, and none at either end. */
    internal fun collapseSpaces(text: String): String =
        text.split(' ', '\t', '\n', '\r', '\u000c').filter { it.isNotEmpty() }.joinToString(" ")

    private class ElementStyle(
        val font: FontSpec,
        val letterSpacing: Float,
        val fontPx: Float,
        val color: Rgba,
        val active: Rgba,
        val glow: Rgba,
        val rtl: Boolean,
        val textShadow: String,
        val activeTextShadow: String,
        val hoverTextShadow: String,
        val pastOpacity: Float,
        val rest: Motion,
    ) {
        /** The element's shadows, by the line states they are drawn in. */
        fun shadows(rootPx: Float): List<Pair<List<TextShadow>, ShadowStates>> {
            // A shadow without a colour, or with currentColor, takes the text's own.
            val f = Values::format
            val current = "rgb(${f(color[0] * 255.0)} ${f(color[1] * 255.0)} ${f(color[2] * 255.0)} / ${f(color[3].toDouble())})"
            fun parse(v: String) = parseTextShadows(v, fontPx, rootPx, current)
            fun set(v: String) = if (v.isNotEmpty()) parse(v) else null
            return shadowStates(parse(textShadow), set(activeTextShadow), set(hoverTextShadow))
        }

        val hoverShadow: Boolean get() = hoverTextShadow.isNotEmpty()
    }

    private class Piece(val rect: Rect, val text: String, val baseline: Float, val letter: Int? = null)

    private class Measurer(
        val geo: Geometry,
        val engine: StyleEngine,
        val fonts: Fonts,
        val rootPx: Float,
        /** The container's content box, in the coordinates the layout ran in. */
        val contentLeft: Float,
        val contentTop: Float,
    ) {
        private val dark = engine.env.darkScheme

        fun elementStyle(el: Element): ElementStyle {
            val st = engine.computed(el)
            val font = fontSpec(st)
            fun color(name: String) = st.color(name) ?: FloatArray(4)
            return ElementStyle(
                font = font,
                letterSpacing = st.px("letter-spacing").takeIf { !it.isNaN() } ?: 0f,
                fontPx = font.sizePx,
                color = color("color"),
                active = color("text-decoration-color"),
                glow = color("caret-color"),
                rtl = st.get("direction") == "rtl",
                textShadow = Strings.trim(st.get("--blyrics-text-shadow")),
                activeTextShadow = Strings.trim(st.get("--blyrics-active-text-shadow")),
                hoverTextShadow = Strings.trim(st.get("--blyrics-line-hover-text-shadow")),
                pastOpacity = fraction(st.get("--blyrics-word-past-opacity")) ?: 1f,
                rest = Motion.parse(st.get("--blyrics-word-rest-transform")),
            )
        }

        private fun color(el: Element, name: String): Rgba? =
            readColor(engine.computed(el).get(name), engine.computed(el).color("color"), dark)

        /** A glow colour a theme set on the word's `::after`, when it is not just the word's own. */
        private fun afterGlow(word: Element): Rgba? {
            val value = Strings.trim(engine.computed(word, "after").get("--blyrics-glow-color"))
            val own = Strings.trim(engine.computed(word).get("--blyrics-glow-color"))
            if (value.isEmpty() || value == own) return null
            return readColor(value, engine.computed(word).color("color"), dark)
        }

        private fun bounds(el: Element, ox: Float, oy: Float): Rect =
            (geo.bounds(el) ?: Rect()).moved(-ox, -oy)

        private fun textNodes(el: Element): List<TextNode> {
            val out = ArrayList<TextNode>()
            fun walk(e: Element) {
                for (c in e.children) {
                    when (c) {
                        is TextNode -> out.add(c)
                        is Element -> walk(c)
                    }
                }
            }
            walk(el)
            return out
        }

        /** What a range over the element's contents reports: its child elements' boxes and every text box. */
        private fun rangeRects(el: Element): List<Rect> {
            val out = ArrayList<Rect>()
            for (c in el.elementChildren) out.addAll(geo.clientRects(c))
            for (t in textNodes(el)) for (f in geo.fragments(t)) out.add(f.rect)
            return out
        }

        private fun contentRects(el: Element, ox: Float, oy: Float): List<Rect> =
            rangeRects(el).filter { it.w > 0.01f && it.h > 0.01f }.map { it.moved(-ox, -oy) }

        private fun contentRect(el: Element, ox: Float, oy: Float): Rect {
            val all = rangeRects(el)
            if (all.isEmpty()) return Rect(-ox, -oy, 0f, 0f)
            val sized = all.filter { it.w != 0f && it.h != 0f }
            val r = if (sized.isEmpty()) all[0] else sized.reduce { a, b -> a.union(b) }
            return r.moved(-ox, -oy)
        }

        private fun graphemes(el: Element): List<Pair<GraphemeBox, TextFrag>> =
            textNodes(el).flatMap { t -> geo.fragments(t).flatMap { f -> f.graphemes.map { it to f } }.sortedBy { it.first.start } }

        private fun renderedText(el: Element): String {
            val gs = graphemes(el)
            return if (gs.isEmpty()) el.textContent() else gs.joinToString("") { it.first.text }
        }

        private fun firstBaseline(el: Element, rect: Rect, font: FontSpec, oy: Float): Float =
            graphemes(el).firstOrNull()?.second?.baseline?.minus(oy)
                ?: (rect.y + fonts.metrics(font).ascent.roundToInt())

        /** The element's text cut into visually contiguous pieces, each with its box. */
        private fun textPieces(el: Element, font: FontSpec, ox: Float, oy: Float): List<Piece> {
            val rects = contentRects(el, ox, oy)
            if (rects.size <= 1) {
                var full = renderedText(el)
                val collapse = engine.computed(el).get("white-space-collapse")
                if (collapse == "" || collapse == "collapse" || collapse == "preserve-breaks") full = collapseSpaces(full)
                return rects.map { Piece(it, full, firstBaseline(el, it, font, oy)) }
            }
            val pieces = ArrayList<Piece>()
            var rect = Rect()
            var text = StringBuilder()
            var baseline = 0f
            var open = false
            for ((g, frag) in graphemes(el)) {
                val r = g.rect.moved(-ox, -oy)
                if (!(r.w > 0.01f || !Strings.isAllWhitespace(g.text))) continue
                if (open) {
                    val sameRow = abs(rect.y - r.y) < 1f
                    val touches = r.x <= rect.right + 1f && r.right >= rect.x - 1f
                    if (sameRow && touches) {
                        rect = rect.union(r)
                        text.append(g.text)
                        continue
                    }
                    pieces.add(Piece(rect, text.toString(), baseline))
                }
                rect = r
                text = StringBuilder(g.text)
                baseline = frag.baseline - oy
                open = true
            }
            if (open) pieces.add(Piece(rect, text.toString(), baseline))
            return pieces.filter { it.rect.w > 0.01f && Strings.trim(it.text).isNotEmpty() }
        }

        /** Which way the line's `text-align` puts its text. */
        private fun computedAlign(el: Element, lineRtl: Boolean): Align {
            val st = engine.computed(el)
            val rtl = lineRtl || st.get("direction") == "rtl"
            val (start, end) = if (rtl) Align.Right to Align.Left else Align.Left to Align.Right
            return when (Strings.trim(st.get("text-align"))) {
                "center", "-webkit-center" -> Align.Center
                "right", "-webkit-right" -> Align.Right
                "left", "-webkit-left" -> Align.Left
                "end" -> end
                else -> start
            }
        }

        /** The box a theme draws behind a line. */
        private fun lineBoxStyle(line: Element, emPx: Float): LineBox {
            val st = engine.computed(line)
            val width = st.get("--blyrics-line-border-width")
            return LineBox(
                fill = color(line, "--blyrics-line-bg-color") ?: FloatArray(4),
                border = color(line, "--blyrics-line-border-color") ?: FloatArray(4),
                activeFill = color(line, "--blyrics-line-active-bg-color"),
                activeBorder = color(line, "--blyrics-line-active-border-color"),
                borderPx = if (Strings.trim(width).isEmpty()) 1f else maxOf(lengthPx(width, emPx, rootPx), 0f),
                radius = st.px("border-top-left-radius").takeIf { !it.isNaN() } ?: 0f,
            )
        }

        fun measureLine(line: Line, dom: LineDom, containerStyle: ElementStyle, song: Song, theme: Theme): LineLayout {
            val bounds = geo.bounds(dom.element) ?: Rect()
            val ox = bounds.x
            val oy = bounds.y
            val lineStyle = elementStyle(dom.element)
            val align = computedAlign(dom.element, line.rtl)
            val layout = LineLayout(
                top = bounds.y - contentTop,
                height = bounds.h,
                scrollHeight = bounds.h,
                left = bounds.x - contentLeft,
                width = bounds.w,
                originX = when (align) {
                    Align.Left -> 0f
                    Align.Right -> bounds.w
                    Align.Center -> bounds.w / 2f
                },
                inactive = lineStyle.color,
                active = lineStyle.active,
                staticColor = containerStyle.color,
                romanizationColor = containerStyle.color,
                pillColor = floatArrayOf(1f, 1f, 1f, 0.145f),
                fontPx = lineStyle.fontPx,
                staticEm = lineStyle.fontPx,
                lineBox = lineBoxStyle(dom.element, lineStyle.fontPx),
            )

            dom.note?.let { note ->
                val rect = bounds(note, ox, oy)
                // The 24-unit view box is fitted to the box's height and centred across its width.
                val side = rect.h
                val square = Rect(rect.x + (rect.w - side) / 2f, rect.y, side, side)
                val (ink, inkRect) = when (val icon = theme.instrumentalIcon) {
                    InstrumentalIcon.Note -> Ink.Note to square
                    is InstrumentalIcon.Text -> {
                        val font = fontSpec(engine.computed(note)).copy(sizePx = side)
                        Ink.NoteText(icon.text, font) to square
                    }
                    InstrumentalIcon.Dots -> {
                        // Three dots 0.36em across and 0.32em apart, starting where the text would.
                        val dot = 0.36f * side
                        val gap = 0.32f * side
                        val w = 3f * dot + 2f * gap
                        val x = when (align) {
                            Align.Left -> rect.x + side / 3f
                            Align.Right -> rect.right - side / 3f - w
                            Align.Center -> square.x + (side - w) / 2f
                        }
                        Ink.Dots to Rect(x, square.y + (side - dot) / 2f, w, dot)
                    }
                }
                layout.slots.add(
                    Slot(ink, Owner.Note, inkRect, HALO_MARGIN, true, mutableListOf(Glyph(inkRect, null, SweepMap()))),
                )
                val url = theme.highlightImage
                if (url != null && theme.highlightImageReady && ink == Ink.Note) {
                    layout.slots.add(
                        Slot(
                            Ink.NoteImage(url), Owner.NoteImage, square, HALO_MARGIN, false,
                            mutableListOf(Glyph(square, null, SweepMap())), color = true,
                        ),
                    )
                }
                return layout
            }

            val glows = theme.animateGlow && song.sync != SyncType.None
            val groupRects = dom.groups.map { contentRect(it, ox, oy) }

            for ((index, part) in line.parts.withIndex()) {
                val word = dom.words[index]
                val style = elementStyle(word)
                val group = line.groups[part.group]
                val row = line.rows[part.row]
                val atomic = !row.bidiSensitive && !group.long
                val letters = dom.letters[index]
                val glow = afterGlow(word) ?: style.glow
                val halo = glows && glow[3] >= 0.5f / 255f
                layout.parts.add(
                    PartStyle(style.color, style.active, glow, style.fontPx, maxOf(letters.size, 1), atomic, style.pastOpacity, style.rest),
                )
                val shadows = style.shadows(rootPx)
                val shadowReach = reach(shadows)
                layout.hoverShadows = layout.hoverShadows || style.hoverShadow

                // The pieces of the word as drawn: its letters, or its text cut where it wraps or reorders.
                val pieces: List<Piece> = if (part.lettered && letters.isNotEmpty()) {
                    letters.mapIndexed { i, letter ->
                        val r = contentRect(letter, ox, oy)
                        Piece(r, renderedText(letter), firstBaseline(letter, r, style.font, oy), i)
                    }
                } else {
                    textPieces(word, style.font, ox, oy)
                }
                if (pieces.isEmpty()) continue

                // The sweep: across the whole word when it is its own box, letter by letter when its
                // letters flow, otherwise piece by piece in proportion to their widths.
                val whole = pieces.drop(1).fold(pieces[0].rect) { acc, p -> acc.union(p.rect) }
                val totalWidth = maxOf(pieces.sumOf { it.rect.w.toDouble() }.toFloat(), 1e-3f)
                val count = pieces.size.toFloat()
                var before = 0f
                val maps = pieces.mapIndexed { i, p ->
                    val map = when {
                        atomic -> SweepMap(whole.x, whole.right, 0f, 1f, part.rtl)
                        p.letter != null -> SweepMap(p.rect.x, p.rect.right, i / count, 1f / count, part.rtl)
                        else -> SweepMap(p.rect.x, p.rect.right, before / totalWidth, p.rect.w / totalWidth, part.rtl)
                    }
                    before += p.rect.w
                    map
                }

                // Words in a joining script keep their whole group shaped together, clipped to this word.
                val joined = TextDir.hasJoiningScript(part.text) && group.parts.size > 1
                val groupRect = groupRects[part.group]
                val groupText = group.parts.joinToString("") { line.parts[it].text }
                fun runFor(p: Piece): TextRun {
                    val oneRow = abs(groupRect.h - p.rect.h) < p.rect.h * 0.5f
                    return if (joined && oneRow) {
                        TextRun(groupText, style.font, style.letterSpacing, line.lang, style.rtl || part.rtl, groupRect.x, p.baseline, p.rect)
                    } else {
                        TextRun(p.text, style.font, style.letterSpacing, line.lang, style.rtl || part.rtl, p.rect.x, p.baseline)
                    }
                }

                // One slot per row the word occupies, so each piece can be lifted, scaled and glow alone.
                val overhang = style.fontPx * 0.3f
                var rowStart = 0
                while (rowStart < pieces.size) {
                    var rowEnd = rowStart + 1
                    while (rowEnd < pieces.size && abs(pieces[rowEnd].rect.y - pieces[rowStart].rect.y) < 1f) rowEnd++
                    val rowPieces = pieces.subList(rowStart, rowEnd)
                    val rect = rowPieces.drop(1).fold(rowPieces[0].rect) { acc, p -> acc.union(p.rect) }
                    val leftMost = rowPieces.minOf { it.rect.x }
                    val rightMost = rowPieces.maxOf { it.rect.right }
                    val glyphs = rowPieces.mapIndexedTo(ArrayList()) { k, p ->
                        // Room above and below for tall glyphs, and at the outer ends for overhangs.
                        var g = p.rect.expand(0f, overhang)
                        if (abs(p.rect.x - leftMost) < 0.5f) g = Rect(g.x - overhang * 0.5f, g.y, g.w + overhang * 0.5f, g.h)
                        if (abs(p.rect.right - rightMost) < 0.5f) g = Rect(g.x, g.y, g.w + overhang * 0.5f, g.h)
                        Glyph(g, p.letter, maps[rowStart + k])
                    }
                    val runs = rowPieces.map { runFor(it) }
                    val color = runs.any { TextDir.hasColorGlyphs(it.text) }
                    for (set in shadows) {
                        layout.stateShadows = layout.stateShadows || set.second != ShadowStates.ALL
                        layout.slots.add(shadowSlot(runs, set, Owner.Part(index), rect, overhang + shadowReach))
                    }
                    layout.slots.add(
                        Slot(
                            Ink.Text(runs), Owner.Part(index), rect,
                            if (halo && !color) maxOf(HALO_MARGIN, overhang) else overhang,
                            halo && !color, glyphs, color = color,
                        ),
                    )
                    rowStart = rowEnd
                }
            }
            layout.groups.addAll(groupRects)
            // Words that are their own box, and lettered words, stretch the scroll height by a 2rem
            // clip margin below them.
            var wordsBottom = Float.NEGATIVE_INFINITY
            for ((i, w) in dom.words.withIndex()) {
                val style = layout.parts.getOrNull(i) ?: continue
                if (style.atomic || line.parts[i].lettered) wordsBottom = maxOf(wordsBottom, bounds(w, ox, oy).bottom)
            }
            if (wordsBottom.isFinite()) layout.scrollHeight = maxOf(layout.height, wordsBottom + 2f * rootPx)

            // The theme's pill colour, filled solid: `--blyrics-romanized-bg-color`, or else the
            // background its stylesheet gives romanizations. The default is the translucent pill.
            dom.romanization?.let { pill ->
                val (c, solid) = color(pill, "--blyrics-romanized-bg-color")?.let { it to true }
                    ?: when (val bg = theme.romanizationBackground) {
                        RomanizationBackground.Default -> parseColor("rgb(255 255 255 / 0.145)") to false
                        RomanizationBackground.None -> FloatArray(4) to true
                        is RomanizationBackground.Color -> parseColor(bg.css) to true
                    }
                // The box fades with the romanization.
                val faded = floatArrayOf(c[0], c[1], c[2], c[3] * ownOpacity(pill, engine))
                // A transparent pill is not drawn at all.
                if (faded[3] > 0f) {
                    val rect = bounds(pill, ox, oy)
                    layout.pillColor = faded
                    val radius = engine.computed(pill).px("border-top-left-radius").takeIf { !it.isNaN() } ?: 0f
                    layout.slots.add(
                        Slot(Ink.Pill(radius, solid), Owner.Pill, rect, 1f, false, mutableListOf(Glyph(rect, null, SweepMap()))),
                    )
                }
            }
            if (dom.romanization != null) dom.romanizationText?.let { pushStaticText(layout, it, ox, oy, Owner.Romanization) }
            dom.translation?.let { pushStaticText(layout, it, ox, oy, Owner.Translation) }
            dom.icon?.let { pushStaticText(layout, it, ox, oy, Owner.Icon) }
            return layout
        }

        /** Untimed text (translations, plain romanizations, credits): one slot per visual piece. */
        private fun pushStaticText(layout: LineLayout, el: Element, ox: Float, oy: Float, owner: Owner) {
            val style = elementStyle(el)
            // The credits are drawn flat, without shadows.
            val shadows = if (owner == Owner.Credits) emptyList() else style.shadows(rootPx)
            val shadowReach = reach(shadows)
            layout.hoverShadows = layout.hoverShadows || (owner != Owner.Credits && style.hoverShadow)
            val opacity = ownOpacity(el, engine)
            fun faded(c: Rgba) = floatArrayOf(c[0], c[1], c[2], c[3] * opacity)
            val color = faded(style.color)
            fun active(name: String) = color(el, name)?.let { faded(it) }
            when (owner) {
                Owner.Romanization -> {
                    layout.romanizationColor = color
                    layout.romanizationActive = active("--blyrics-romanized-active-color") ?: active("--blyrics-translated-active-color")
                }
                Owner.Translation -> {
                    layout.staticColor = color
                    layout.staticActive = active("--blyrics-translated-active-color")
                }
                else -> layout.staticColor = color
            }
            layout.staticEm = style.fontPx
            val overhang = style.fontPx * 0.3f
            val lang = el.closest("[lang]")?.attr("lang") ?: ""
            for (p in textPieces(el, style.font, ox, oy)) {
                val run = TextRun(p.text, style.font, style.letterSpacing, lang, style.rtl, p.rect.x, p.baseline)
                val glyphRect = p.rect.expand(overhang * 0.5f, overhang)
                val colorGlyphs = TextDir.hasColorGlyphs(run.text)
                for (set in shadows) {
                    layout.stateShadows = layout.stateShadows || set.second != ShadowStates.ALL
                    layout.slots.add(shadowSlot(listOf(run), set, owner, p.rect, overhang + shadowReach))
                }
                layout.slots.add(
                    Slot(
                        Ink.Text(listOf(run)), owner, p.rect, overhang, false,
                        mutableListOf(Glyph(glyphRect, null, SweepMap())), color = colorGlyphs,
                    ),
                )
            }
        }

        fun measureCredits(p: Element): LineLayout {
            val bounds = geo.bounds(p) ?: Rect()
            val style = elementStyle(p)
            val layout = LineLayout(
                top = bounds.y - contentTop,
                height = bounds.h,
                scrollHeight = bounds.h,
                left = bounds.x - contentLeft,
                width = bounds.w,
                inactive = style.color,
                active = style.color,
                staticColor = style.color,
                romanizationColor = style.color,
                fontPx = style.fontPx,
                staticEm = style.fontPx,
            )
            p.elementChildren.firstOrNull()?.let { pushStaticText(layout, it, bounds.x, bounds.y, Owner.Credits) }
            return layout
        }
    }

    /** How far past the text the furthest of these shadows reaches, CSS pixels. */
    private fun reach(shadows: List<Pair<List<TextShadow>, ShadowStates>>): Float =
        shadows.flatMap { it.first }.maxOfOrNull { it.reach() }?.coerceAtLeast(0f) ?: 0f

    /** The slot [Ink.Shadow] draws into: the text's rect, with room for the shadows to spread. */
    private fun shadowSlot(
        runs: List<TextRun>, set: Pair<List<TextShadow>, ShadowStates>, owner: Owner, rect: Rect, margin: Float,
    ) = Slot(Ink.Shadow(runs, set.first, set.second), owner, rect, margin, false, ArrayList(), color = true)
}
