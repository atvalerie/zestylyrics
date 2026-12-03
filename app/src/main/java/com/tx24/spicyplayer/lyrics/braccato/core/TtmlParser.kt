package com.tx24.spicyplayer.lyrics.braccato.core

import java.io.StringReader
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import kotlin.math.roundToLong

/** A TTML document read as [Lyric]s: lines, timed parts, agents, translations and instrumentals. */
data class ParsedTtml(val lyrics: List<Lyric>, val isWordSynced: Boolean, val language: String?)

/**
 * Reads TTML into [Lyric]s. Background spans keep their text as written, in brackets if the text
 * has none, and the text between spans becomes untimed parts, so spacing stays as the document has it.
 *
 * Agents: a person or character whose id ends in an odd number sings on the left, an even one on
 * the right; ids 1000 and 2000 and every other agent type are centred. A line with no agent that
 * says `spicy:oppositeAligned="true"` sings on the right.
 */
object TtmlParser {
    const val INSTRUMENTAL_GAP_MS = 5000.0

    fun parse(xml: String, songDurationMs: Double = 0.0, gapMs: Double = INSTRUMENTAL_GAP_MS): ParsedTtml {
        val tt = runCatching { readTree(xml) }.getOrNull()?.takeIf { it.name == "tt" }
            ?: return ParsedTtml(emptyList(), false, null)
        val body = tt.element("body")
        val language = tt["lang"] ?: body?.get("lang")
        if (body == null) return ParsedTtml(emptyList(), false, language)

        val metadata = tt.element("head")?.element("metadata")?.elements().orEmpty()
        val agents = agentSides(metadata)
        val paragraphs = body.elements("div").flatMap { it.elements("p") }
        if (paragraphs.isEmpty() || paragraphs[0].attrs.isEmpty()) return ParsedTtml(emptyList(), false, language)

        val lines = mutableListOf<Line>()
        val idsByKey = HashMap<String, MutableList<Int>>()
        var wordSynced = false
        for (p in paragraphs) {
            val begin = p["begin"]?.takeIf { it.isNotEmpty() } ?: continue
            val beginMs = parseTime(begin)
            val endMs = parseTime(p["end"])
            val read = readParts(p.children, beginMs)
            if (read.wordSynced) wordSynced = true
            val agent = p["agent"]?.let { raw -> agents[raw] ?: undeclaredSide(raw) }
                ?: RIGHT.takeIf { p["oppositeAligned"] == "true" }
            p["key"]?.let { key -> idsByKey.getOrPut(key) { mutableListOf() } += lines.size }
            lines += Line(beginMs, endMs - beginMs, read.text, read.parts, agent)
        }

        fun forKey(key: String, apply: (Line) -> Unit) = idsByKey[key]?.forEach { apply(lines[it]) }

        findInMetadata(metadata, "translations")?.let { translations ->
            val outerLang = translations["lang"]
            for (container in translations.elements("translation")) {
                val lang = container["lang"] ?: outerLang
                val containerFor = container["for"]
                for (item in container.elements("text")) {
                    val key = item["for"] ?: containerFor
                    val text = spanText(item.children)
                    if (lang == null || text.isEmpty() || key == null) continue
                    forKey(key) { line ->
                        line.translations[lang] = text
                        if (line.translation == null) line.translation = OldTranslation(text, lang)
                    }
                }
            }
        }

        findInMetadata(metadata, "transliterations")?.let { transliterations ->
            for (container in transliterations.elements("transliteration")) {
                for (item in container.elements("text")) {
                    val key = item["for"] ?: continue
                    forKey(key) { line ->
                        val read = readParts(item.children, line.startMs)
                        line.romanization = read.text
                        if (read.parts.isNotEmpty()) line.timedRomanization = read.parts
                    }
                }
            }
        }

        val duration = body["dur"]?.let(::parseTime) ?: songDurationMs
        val lyrics = lines.map { line ->
            Lyric(
                startTimeMs = line.startMs,
                words = line.text,
                durationMs = line.durationMs,
                parts = line.parts.takeIf { it.isNotEmpty() },
                agent = line.agent,
                translations = line.translations.takeIf { it.isNotEmpty() },
                translation = line.translation,
                romanization = line.romanization,
                timedRomanization = line.timedRomanization,
            )
        }
        return ParsedTtml(insertInstrumentalBreaks(lyrics, duration, gapMs), wordSynced, language)
    }

    /** The side an agent sings from, as the renderer's `v1` (left), `v2` (right) or `v1000` (centre). */
    fun sideOf(id: String, type: String?, order: Int? = null): String {
        if (type != "person" && type != "character") return CENTRE
        val number = trailingNumber.find(id)?.value?.toIntOrNull() ?: order ?: return CENTRE
        return when {
            number == 1000 || number == 2000 -> CENTRE
            number % 2 == 1 -> LEFT
            else -> RIGHT
        }
    }

    /** An agent the head doesn't declare is read as a singer, by its number. */
    fun undeclaredSide(id: String): String =
        if (trailingNumber.containsMatchIn(id)) sideOf(id, "person") else id

    /** Lines for [songDurationMs] with an instrumental for every silence longer than [gapMs]. */
    fun insertInstrumentalBreaks(lyrics: List<Lyric>, songDurationMs: Double, gapMs: Double = INSTRUMENTAL_GAP_MS): List<Lyric> {
        if (lyrics.isEmpty()) return lyrics
        fun instrumental(start: Double, duration: Double) = Lyric(startTimeMs = start, durationMs = duration, parts = emptyList(), isInstrumental = true)
        val out = mutableListOf<Lyric>()
        if (lyrics[0].startTimeMs > gapMs) out += instrumental(0.0, lyrics[0].startTimeMs)
        for ((i, lyric) in lyrics.withIndex()) {
            out += lyric
            val next = lyrics.getOrNull(i + 1) ?: continue
            val end = lyric.startTimeMs + lyric.durationMs
            val gap = next.startTimeMs - end
            if (gap > gapMs) out += instrumental(end, gap)
        }
        val last = lyrics.last()
        val lastEnd = last.startTimeMs + last.durationMs
        if (songDurationMs - lastEnd > gapMs) out += instrumental(lastEnd, songDurationMs - lastEnd)
        return out
    }

    /** `hh:mm:ss.fff`, `mm:ss.fff`, `ss.fff`, or an offset such as `12.5s`, `3m`, `250ms`. */
    fun parseTime(value: String?): Double {
        if (value.isNullOrEmpty()) return 0.0
        offsetTime.matchEntire(value)?.let { match ->
            val n = match.groupValues[1].toDoubleOrNull() ?: return 0.0
            return when (match.groupValues[2]) {
                "h" -> (n * 3_600_000).roundToLong()
                "m" -> (n * 60_000).roundToLong()
                "s" -> (n * 1000).roundToLong()
                else -> n.roundToLong()
            }.toDouble()
        }
        val parts = value.split(":").map { it.replace(nonNumeric, "") }
        val ms = when (parts.size) {
            1 -> parts[0].toDoubleOrNull()?.times(1000)
            2 -> (parts[0].toLongOrNull() ?: return 0.0) * 60_000 + (parts[1].toDoubleOrNull() ?: return 0.0) * 1000
            3 -> (parts[0].toLongOrNull() ?: return 0.0) * 3_600_000 + (parts[1].toLongOrNull() ?: return 0.0) * 60_000 +
                (parts[2].toDoubleOrNull() ?: return 0.0) * 1000
            else -> 0.0
        } ?: return 0.0
        return ms.roundToLong().toDouble()
    }

    private val BOM = Char(0xFEFF)
    private val NBSP = Char(0xA0).toString()
    private const val LEFT = "v1"
    private const val RIGHT = "v2"
    private const val CENTRE = "v1000"
    private val trailingNumber = Regex("\\d+$")
    private val offsetTime = Regex("^([\\d.]+)(h|m|s|ms)$")
    private val nonNumeric = Regex("[^0-9.]")

    private class Line(
        val startMs: Double,
        val durationMs: Double,
        val text: String,
        val parts: List<LyricPart>,
        val agent: String?,
    ) {
        val translations = LinkedHashMap<String, String>()
        var translation: OldTranslation? = null
        var romanization: String? = null
        var timedRomanization: List<LyricPart>? = null
    }

    private fun agentSides(metadata: List<Element>): Map<String, String> {
        val sides = HashMap<String, String>()
        var voice = 0
        for (agent in metadata) {
            if (agent.name != "agent" || agent.attrs.isEmpty()) continue
            val id = agent["id"] ?: continue
            val type = agent["type"]
            if (type == "person" || type == "character") voice++
            sides[id] = sideOf(id, type, voice)
        }
        return sides
    }

    private class PartsRead(val parts: List<LyricPart>, val text: String, val wordSynced: Boolean)

    /** A span with a role other than background (a translation or romanization) is not sung text. */
    private fun isAside(node: Node): Boolean = node is Element && node["role"].let { it != null && it != "x-bg" }

    private fun isTimedText(node: Node): Boolean =
        node is Element && !isAside(node) && !node["begin"].isNullOrEmpty() && spanText(node.children).isNotEmpty()

    private fun readParts(paragraph: List<Node>, beginMs: Double): PartsRead {
        val text = StringBuilder()
        val parts = mutableListOf<LyricPart>()
        var wordSynced = false
        var backgroundGroups = 0
        val lineHasTimedSpans = paragraph.any { node ->
            if (node is Element && node["role"] == "x-bg") node.children.any(::isTimedText) else isTimedText(node)
        }
        for (node in paragraph) {
            if (isAside(node)) continue
            var background = false
            var local = listOf(node)
            if (node is Element && node["role"] == "x-bg") {
                background = true
                local = node.children
                val timedInside = local.any { it is Element && !it["begin"].isNullOrEmpty() }
                val timedItself = !node["begin"].isNullOrEmpty() && !node["end"].isNullOrEmpty()
                if (lineHasTimedSpans && timedItself && !timedInside) local = listOf(node)
            }
            val group = if (background) backgroundGroups else null
            val before = parts.size
            val textBefore = text.length
            for (sub in local) {
                when {
                    sub is Text && sub.value.isNotEmpty() -> {
                        text.append(sub.value)
                        val last = parts.lastOrNull()
                        parts += LyricPart(
                            startTimeMs = last?.let { it.startTimeMs + it.durationMs } ?: beginMs,
                            words = sub.value,
                            durationMs = 0.0,
                            isBackground = background,
                            backgroundGroup = group,
                        )
                    }
                    sub is Element && sub.name == "span" && !isAside(sub) -> {
                        val spanText = spanText(sub.children)
                        if (spanText.isEmpty()) continue
                        val start = parseTime(sub["begin"])
                        val end = parseTime(sub["end"])
                        parts += LyricPart(
                            startTimeMs = start,
                            words = spanText,
                            durationMs = end - start,
                            isBackground = background,
                            backgroundGroup = group,
                            explicit = sub["explicit"] == "true" || sub["obscene"] == "true",
                        )
                        text.append(spanText)
                        wordSynced = true
                    }
                }
            }
            if (background && parts.size > before) {
                bracket(text, textBefore, parts, before)
                backgroundGroups++
            }
        }
        return PartsRead(if (wordSynced) parts else emptyList(), text.toString(), wordSynced)
    }

    /**
     * Wraps the background group that starts at [textFrom] in [text] and [partsFrom] in [parts] in
     * brackets, unless it already is.
     */
    private fun bracket(text: StringBuilder, textFrom: Int, parts: MutableList<LyricPart>, partsFrom: Int) {
        val group = text.substring(textFrom)
        val trimmed = group.trim()
        if (trimmed.isEmpty() || (trimmed.startsWith("(") && trimmed.endsWith(")"))) return
        val open = textFrom + group.indexOfFirst { !it.isWhitespace() }
        val close = textFrom + group.indexOfLast { !it.isWhitespace() } + 1
        text.insert(close, ')')
        text.insert(open, '(')
        val first = (partsFrom until parts.size).first { parts[it].words.isNotBlank() }
        val last = (partsFrom until parts.size).last { parts[it].words.isNotBlank() }
        fun edit(index: Int, change: (String) -> String) { parts[index] = parts[index].copy(words = change(parts[index].words)) }
        edit(first) { words ->
            val at = words.indexOfFirst { !it.isWhitespace() }
            words.substring(0, at) + "(" + words.substring(at)
        }
        edit(last) { words ->
            val at = words.indexOfLast { !it.isWhitespace() } + 1
            words.substring(0, at) + ")" + words.substring(at)
        }
    }

    /** A span's whole text, including spans nested inside it. */
    private fun spanText(children: List<Node>): String {
        val out = StringBuilder()
        for (child in children) when (child) {
            is Text -> out.append(child.value)
            is Element -> if (child.name == "span" && !isAside(child)) out.append(spanText(child.children))
        }
        return out.toString()
    }

    /** The metadata child named [name], or one nested a container deep. */
    private fun findInMetadata(metadata: List<Element>, name: String): Element? =
        metadata.firstOrNull { it.name == name }
            ?: metadata.firstNotNullOfOrNull { container -> container.elements().firstOrNull { it.name == name } }

    private sealed interface Node
    private class Text(val value: String) : Node
    private class Element(val name: String, val attrs: Map<String, String>) : Node {
        val children = mutableListOf<Node>()
        fun elements(): List<Element> = children.filterIsInstance<Element>()
        fun elements(name: String) = elements().filter { it.name == name }
        fun element(name: String) = elements().firstOrNull { it.name == name }
        operator fun get(attr: String): String? = attrs[attr]
    }

    /** Element and attribute names lose their namespace prefix (`ttm:agent` reads as `agent`). */
    private fun readTree(xml: String): Element? {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        // A document carried in a JSON string keeps its escaped quotes.
        val text = xml.replace("\\\"", "\"").trimStart { it == BOM || it.isWhitespace() }
        parser.setInput(StringReader(text))
        runCatching { parser.defineEntityReplacementText("nbsp", NBSP) }
        val stack = ArrayDeque<Element>()
        var root: Element? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val attrs = HashMap<String, String>()
                    for (i in 0 until parser.attributeCount) {
                        val name = parser.getAttributeName(i)
                        if (name == "xmlns" || name.startsWith("xmlns:")) continue
                        attrs[name.substringAfter(':')] = parser.getAttributeValue(i)
                    }
                    val element = Element(parser.name.substringAfter(':'), attrs)
                    stack.lastOrNull()?.children?.add(element) ?: run { root = element }
                    stack.addLast(element)
                }
                XmlPullParser.END_TAG -> stack.removeLastOrNull()
                XmlPullParser.TEXT -> stack.lastOrNull()?.children?.add(Text(parser.text))
            }
            event = parser.next()
        }
        return root
    }
}
