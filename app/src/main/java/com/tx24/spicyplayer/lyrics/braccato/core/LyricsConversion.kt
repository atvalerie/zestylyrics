package com.tx24.spicyplayer.lyrics.braccato.core

import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType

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
 * The app's lines as [Lyric]s. Word-synced lines get one part per word; line-synced, untimed and
 * static lines get only their text, so the song staggers their words. Background lines join the
 * lead line of their group as background parts, and interludes become instrumental lyrics.
 */
fun toBraccatoLyrics(
    lines: List<TimedLine>,
    type: LyricsType,
    romanize: Boolean,
    translationLanguage: String?,
): List<Lyric> {
    val leadOfGroup = HashMap<Int, Int>()
    for ((index, line) in lines.withIndex()) {
        val group = line.groupId ?: continue
        if (line.role == LineRole.LEAD && group !in leadOfGroup) leadOfGroup[group] = index
    }
    val backgroundsOf = HashMap<Int, MutableList<TimedLine>>()
    val folded = HashSet<Int>()
    for ((index, line) in lines.withIndex()) {
        if (line.role != LineRole.BACKGROUND) continue
        val lead = line.groupId?.let(leadOfGroup::get) ?: continue
        backgroundsOf.getOrPut(lead) { mutableListOf() } += line
        folded += index
    }
    val language = translationLanguage.orEmpty()
    return lines.withIndex().filter { it.index !in folded }.map { (index, line) ->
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
}

private fun agentOf(line: TimedLine): String? {
    val agent = line.agent
    return if (line.oppositeAligned && agent != "v2" && agent != "v3") "v2" else agent
}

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
    val leadIsBackground = lead.role == LineRole.BACKGROUND

    if (static || !wordSynced(lead, type)) {
        // Text only: background lines follow the lead's text in brackets.
        fun text(of: (TimedWord) -> String?): String {
            val pieces = mutableListOf(joinWords(lead.words, of))
            for (background in backgrounds) {
                val words = joinWords(background.words, of)
                if (words.isNotEmpty()) pieces += "($words)"
            }
            return pieces.filter { it.isNotEmpty() }.joinToString(" ")
        }
        return Lyric(
            startTimeMs = startMs.toDouble(),
            words = text { it.text },
            durationMs = (endMs - startMs).toDouble(),
            agent = agentOf(lead),
            translation = translation,
            romanization = if (romanized) text(::romanOf) else null,
        )
    }

    fun parts(of: (TimedWord) -> String?): List<LyricPart> {
        var out = wordParts(lead.words, leadIsBackground, if (leadIsBackground) 0 else null, true, lead.startMs, of)
        for ((k, background) in backgrounds.withIndex()) {
            val next = wordParts(background.words, true, k, wordSynced(background, type), background.startMs, of)
            if (next.isEmpty()) continue
            out = spacedAfter(out) + next
        }
        return out
    }
    val parts = parts { it.text }
    val romanParts = if (romanized) parts(::romanOf) else null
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
