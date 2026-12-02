package com.tx24.spicyplayer.lyrics.braccato.core

import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import kotlin.math.abs

/** Options for [buildSong] from the app's lyrics metadata. */
fun lyricsOptions(
    songwriters: List<String>,
    language: String? = null,
    noLyrics: Boolean = false,
    songKey: String? = null,
): LyricsOptions = LyricsOptions(
    noLyrics = noLyrics,
    language = language,
    songwriters = songwriters.takeIf { it.isNotEmpty() },
    songKey = songKey,
)

/**
 * The app's lines as [Lyric]s, for lyrics that have no TTML. Word-synced lines get one part per
 * word; line-synced, untimed and static lines get only their text, so the song staggers their
 * words. Background lines join the lead line of their group in brackets, and interludes, like any
 * synced silence over five seconds (the outro measured against [durationMs]), become instrumental
 * lyrics.
 */
fun toBraccatoLyrics(
    lines: List<TimedLine>,
    type: LyricsType,
    romanize: Boolean,
    translationLanguage: String?,
    durationMs: Double = 0.0,
): List<Lyric> {
    val backgroundsOf = backgroundsByLead(lines)
    val folded = backgroundsOf.values.flatten().toSet()
    val language = translationLanguage.orEmpty()
    val lyrics = lines.withIndex().filter { it.value !in folded }.map { (index, line) ->
        when (line.role) {
            LineRole.INTERLUDE -> Lyric(
                startTimeMs = if (type == LyricsType.Static) 0.0 else line.startMs.toDouble(),
                words = joinWords(line.words) { it.text },
                durationMs = if (type == LyricsType.Static) 0.0 else (line.endMs - line.startMs).toDouble(),
                agent = agentOf(line),
                isInstrumental = true,
            )
            else -> convert(line, backgroundsOf[index].orEmpty(), type, romanize, language)
        }
    }
    return if (type == LyricsType.Static) lyrics else TtmlParser.insertInstrumentalBreaks(lyrics, durationMs)
}

/**
 * [parsed] (read from the TTML itself) with what the app worked out for its own [lines]: on-device
 * and human romanizations, and the translation chosen. Lines pair up in order, or by start time
 * when the two disagree on how many sung lines there are.
 */
fun withAppDecorations(
    parsed: List<Lyric>,
    lines: List<TimedLine>,
    type: LyricsType,
    romanize: Boolean,
    translationLanguage: String?,
): List<Lyric> {
    val backgroundsOf = backgroundsByLead(lines)
    val leads = lines.indices.filter { lines[it].role == LineRole.LEAD && !lines[it].untimed }
    val sungCount = parsed.count { !it.isInstrumental }
    val language = translationLanguage.orEmpty()
    var next = 0
    return parsed.map { lyric ->
        if (lyric.isInstrumental) return@map lyric
        val leadIndex = if (leads.size == sungCount) leads[next++] else leads
            .minByOrNull { abs(lines[it].startMs - lyric.startTimeMs) }
            ?.takeIf { abs(lines[it].startMs - lyric.startTimeMs) <= MATCH_MS }
        val undecorated = if (romanize) lyric else lyric.copy(romanization = null, timedRomanization = null)
        val lead = leadIndex?.let(lines::get) ?: return@map undecorated
        val backgrounds = backgroundsOf[leadIndex].orEmpty()
        val all = listOf(lead) + backgrounds
        val translation = lead.translation?.takeIf { it.isNotBlank() }?.let { OldTranslation(it, language) } ?: lyric.translation
        val romanized = romanize && all.any { line -> line.words.any { it.romanized != null } }
        when {
            !romanized -> undecorated.copy(translation = translation)
            lyric.parts != null && wordSynced(lead, type) -> {
                val roman = partsOf(lead, backgrounds, type, ::romanOf)
                lyric.copy(translation = translation, romanization = roman.joinToString("") { it.words }, timedRomanization = roman)
            }
            else -> lyric.copy(translation = translation, romanization = textOf(lead, backgrounds, ::romanOf), timedRomanization = null)
        }
    }
}

private const val MATCH_MS = 1500.0

/** Background lines by the index of their group's lead line. */
private fun backgroundsByLead(lines: List<TimedLine>): Map<Int, List<TimedLine>> {
    val leadOfGroup = HashMap<Int, Int>()
    for ((index, line) in lines.withIndex()) {
        val group = line.groupId ?: continue
        if (line.role == LineRole.LEAD && group !in leadOfGroup) leadOfGroup[group] = index
    }
    val backgroundsOf = HashMap<Int, MutableList<TimedLine>>()
    for (line in lines) {
        if (line.role != LineRole.BACKGROUND) continue
        val lead = line.groupId?.let(leadOfGroup::get) ?: continue
        backgroundsOf.getOrPut(lead) { mutableListOf() } += line
    }
    return backgroundsOf
}

private fun agentOf(line: TimedLine): String? = line.agent?.let(TtmlParser::undeclaredSide)

private fun wordSynced(line: TimedLine, type: LyricsType): Boolean =
    type == LyricsType.Syllable && !line.lineTimed && !line.untimed

/** Words with text, joined with a space before each word that does not continue the one before it. */
private fun joinWords(words: List<TimedWord>, text: (TimedWord) -> String?): String {
    val shown = words.mapNotNull { word -> text(word)?.takeIf { it.isNotEmpty() }?.let { word to it } }
    val out = StringBuilder()
    for ((i, entry) in shown.withIndex()) {
        if (i > 0 && !entry.first.attached) out.append(' ')
        out.append(entry.second)
    }
    return out.toString()
}

/** One part per word with text, each followed by a space unless the next word continues it. */
private fun wordParts(
    words: List<TimedWord>,
    background: Boolean,
    backgroundGroup: Int?,
    timed: Boolean,
    lineStartMs: Long,
    text: (TimedWord) -> String?,
): List<LyricPart> {
    val shown = words.mapNotNull { word -> text(word)?.takeIf { it.isNotEmpty() }?.let { word to it } }
    return shown.mapIndexed { i, (word, piece) ->
        val next = shown.getOrNull(i + 1)?.first
        LyricPart(
            startTimeMs = (if (timed) word.startMs else lineStartMs).toDouble(),
            words = if (next != null && !next.attached) "$piece " else piece,
            durationMs = if (timed) (word.endMs - word.startMs).coerceAtLeast(0L).toDouble() else 0.0,
            isBackground = background,
            backgroundGroup = backgroundGroup,
        )
    }
}

private fun romanOf(word: TimedWord): String = word.romanized ?: word.text

/** [parts] with a space after the last one, so the parts that follow start a new word. */
private fun spacedAfter(parts: List<LyricPart>): List<LyricPart> {
    val last = parts.lastOrNull() ?: return parts
    if (last.words.isNotEmpty() && Strings.isWhitespace(last.words.last())) return parts
    return parts.dropLast(1) + last.copy(words = last.words + " ")
}

private fun bracketed(text: String): String =
    if (text.startsWith("(") && text.endsWith(")")) text else "($text)"

/** Background parts in brackets, unless their text already is. */
private fun bracketed(parts: List<LyricPart>): List<LyricPart> {
    if (parts.isEmpty()) return parts
    val text = parts.joinToString("") { it.words }.trimEnd()
    if (text.startsWith("(") && text.endsWith(")")) return parts
    val first = parts.first().let { it.copy(words = "(" + it.words) }
    val out = (listOf(first) + parts.drop(1)).toMutableList()
    val last = out.last()
    val trimmed = last.words.trimEnd()
    out[out.lastIndex] = last.copy(words = trimmed + ")" + last.words.substring(trimmed.length))
    return out
}

/** The lead's text, each background line after it in brackets. */
private fun textOf(lead: TimedLine, backgrounds: List<TimedLine>, of: (TimedWord) -> String?): String {
    val pieces = mutableListOf(joinWords(lead.words, of))
    for (background in backgrounds) {
        val words = joinWords(background.words, of)
        if (words.isNotEmpty()) pieces += bracketed(words)
    }
    return pieces.filter { it.isNotEmpty() }.joinToString(" ")
}

private fun partsOf(lead: TimedLine, backgrounds: List<TimedLine>, type: LyricsType, of: (TimedWord) -> String?): List<LyricPart> {
    val leadIsBackground = lead.role == LineRole.BACKGROUND
    var out = wordParts(lead.words, leadIsBackground, if (leadIsBackground) 0 else null, true, lead.startMs, of)
    for ((k, background) in backgrounds.withIndex()) {
        val next = wordParts(background.words, true, k, wordSynced(background, type), background.startMs, of)
        if (next.isEmpty()) continue
        out = spacedAfter(out) + bracketed(next)
    }
    return out
}

private fun convert(
    lead: TimedLine,
    backgrounds: List<TimedLine>,
    type: LyricsType,
    romanize: Boolean,
    language: String,
): Lyric {
    val static = type == LyricsType.Static
    val all = listOf(lead) + backgrounds
    val startMs = if (static) 0L else all.minOf { it.startMs }
    val endMs = if (static) 0L else all.maxOf { it.endMs }
    val romanized = romanize && all.any { line -> line.words.any { it.romanized != null } }
    val translation = lead.translation?.takeIf { it.isNotBlank() }?.let { OldTranslation(it, language) }

    if (static || !wordSynced(lead, type)) {
        return Lyric(
            startTimeMs = startMs.toDouble(),
            words = textOf(lead, backgrounds) { it.text },
            durationMs = (endMs - startMs).toDouble(),
            agent = agentOf(lead),
            translation = translation,
            romanization = if (romanized) textOf(lead, backgrounds, ::romanOf) else null,
        )
    }

    val parts = partsOf(lead, backgrounds, type) { it.text }
    val romanParts = if (romanized) partsOf(lead, backgrounds, type, ::romanOf) else null
    return Lyric(
        startTimeMs = startMs.toDouble(),
        words = parts.joinToString("") { it.words },
        durationMs = (endMs - startMs).toDouble(),
        parts = parts,
        agent = agentOf(lead),
        translation = translation,
        romanization = romanParts?.joinToString("") { it.words },
        timedRomanization = romanParts,
    )
}
