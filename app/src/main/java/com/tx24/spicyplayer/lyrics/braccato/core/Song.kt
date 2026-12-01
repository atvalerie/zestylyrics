package com.tx24.spicyplayer.lyrics.braccato.core

import com.tx24.spicyplayer.lyrics.braccato.theme.CommentSettings
import com.tx24.spicyplayer.lyrics.braccato.theme.LetterWave
import java.util.Locale

/*
 * The song as the renderer thinks about it: lines made of rows, rows made of word groups, groups
 * made of timed parts, built from the Lyric list.
 */

enum class Align { Left, Right, Center }

sealed class RowKind {
    data object Main : RowKind()
    data class Background(val group: Int) : RowKind()
    /** A timed romanization, drawn in the romanization pill and animated like the lyric. */
    data object Romanization : RowKind()
}

/** A timed word: one whitespace-free piece of a provider part. */
data class Part(
    val text: String,
    val startS: Float,
    val durationS: Float,
    var row: Int,
    val group: Int,
    val background: Boolean,
    /** No duration of its own: it fades in rather than being swept. */
    val lineSynced: Boolean,
    /** Held past `blyrics-long-word-threshold`, in a word of at most `blyrics-long-word-max-letters` letters. */
    var longWord: Boolean,
    /** Split into letters for the letter wave. */
    var lettered: Boolean,
    val rtl: Boolean,
    val explicit: Boolean,
) {
    val endS: Float get() = startS + durationS
}

data class Group(
    var row: Int,
    val kind: RowKind,
    /** Indices into [Line.parts], in order. */
    val parts: MutableList<Int>,
    val background: Boolean,
    /** Longer than twice the wrap threshold: flows inline and may break between letters. */
    var long: Boolean,
    /** Preceded by a space in its row. */
    val spaced: Boolean,
)

data class Row(
    val kind: RowKind,
    /** Groups in order, each preceded by a space when [spacedBefore] says so. */
    val groups: MutableList<Int> = mutableListOf(),
    val spacedBefore: MutableList<Boolean> = mutableListOf(),
    var text: String = "",
    var rtl: Boolean = false,
    /** Holds a right-to-left character, so its words flow as ordinary bidi text. */
    var bidiSensitive: Boolean = false,
)

data class Line(
    val startS: Float,
    val durationS: Float,
    var agent: String?,
    var rtl: Boolean,
    val instrumental: Boolean,
    val blank: Boolean,
    val lang: String,
    val rows: MutableList<Row> = mutableListOf(),
    val groups: MutableList<Group> = mutableListOf(),
    val parts: MutableList<Part> = mutableListOf(),
    /** Text and language. */
    var translation: Pair<String, String>? = null,
    /** An untimed romanization, shown as plain text in the pill. */
    var romanization: String? = null,
    /** Text the theme puts above the no-lyrics message (`--blyrics-no-lyrics-icon`). */
    var icon: String? = null,
) {
    val endS: Float get() = startS + durationS
    fun hasText(): Boolean = !instrumental && !blank
}

data class Song(
    val sync: SyncType,
    val lines: List<Line>,
    val credits: String?,
    val noLyrics: Boolean,
)

/** What decorations the view shows from the lyrics' own fields, decided by the host. */
data class Decorations(val translations: Boolean = false, val romanizations: Boolean = false)

/**
 * Decorations a host hung on one line after the lyrics were given. They are shown whatever
 * [Decorations] says, take the place of the line's own, and belong to the line's lyric: a swap
 * keeps them on a line that is the same lyric and drops them from one whose words or own
 * decorations changed ([carryHung]).
 */
data class Hung(
    /** Text and language. */
    val translation: Pair<String, String>? = null,
    /** Text, and the timed parts that sweep it, if it has any. */
    val romanization: Pair<String, List<LyricPart>?>? = null,
)

fun buildSong(
    lyrics: List<Lyric>,
    hung: List<Hung>,
    options: LyricsOptions,
    settings: CommentSettings,
    decorations: Decorations,
): Song {
    val sync = detectSyncType(lyrics, settings.disableRichsync)
    val langs = resolveLanguages(lyrics, options.language)
    val none = Hung()
    val lines = lyrics.mapIndexed { index, lyric ->
        buildLine(lyric, hung.getOrNull(index) ?: none, langs[index], sync, settings, decorations)
    }
    inheritInstrumentalNeighbours(lyrics, lines)
    val credits = options.songwriters
        ?.takeIf { it.isNotEmpty() && !options.noLyrics && !settings.hideCredits }
        ?.let(::joinNames)
    return Song(sync, lines, credits, options.noLyrics)
}

/** "A", "A & B", "A, B & C". */
fun joinNames(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names[0]
    else -> names.dropLast(1).joinToString(", ") + " & " + names.last()
}

private fun buildLine(
    lyric: Lyric,
    hung: Hung,
    lang: String,
    sync: SyncType,
    settings: CommentSettings,
    decorations: Decorations,
): Line {
    val line = Line(
        startS = (lyric.startTimeMs / 1000.0).toFloat(),
        durationS = (lyric.durationMs / 1000.0).toFloat(),
        agent = lyric.agent?.takeIf { it.isNotEmpty() },
        rtl = TextDir.firstStrongDirection(lyric.words) == Direction.Rtl,
        instrumental = lyric.isInstrumental,
        blank = !lyric.isInstrumental && Strings.trim(lyric.words).isEmpty(),
        lang = lang,
    )
    if (lyric.isInstrumental) return line

    val timedParts = lyric.parts?.takeIf { it.isNotEmpty() && sync == SyncType.Richsync }
    val parts = timedParts ?: lineSyncedParts(lyric, settings.lineSyncedDelayMs)
    val builder = RowBuilder(settings)
    builder.addParts(line, parts, true)

    val hungRoman = hung.romanization
    val romanization: String?
    val timedRomanization: List<LyricPart>?
    when {
        hungRoman != null -> {
            romanization = hungRoman.first
            timedRomanization = hungRoman.second
        }
        decorations.romanizations -> {
            romanization = lyric.romanization
            timedRomanization = lyric.timedRomanization
        }
        else -> {
            romanization = null
            timedRomanization = null
        }
    }
    val timed = timedRomanization?.takeIf { it.isNotEmpty() && sync == SyncType.Richsync }
    if (timed != null) {
        builder.addRomanization(line, timed)
    } else {
        romanization?.takeIf { Strings.trim(it).isNotEmpty() && !sameText(it, lyric.words) }
            ?.let { line.romanization = it }
    }
    val translation = when {
        hung.translation != null -> hung.translation
        decorations.translations -> lyric.translation?.let { it.text to it.lang }
            ?: lyric.translations?.entries?.minByOrNull { it.key }?.let { it.value to it.key }
        else -> null
    }
    line.translation = translation?.takeIf { (text, _) -> Strings.trim(text).isNotEmpty() && !sameText(text, lyric.words) }
    return line
}

/**
 * Where each line of a new song came from in the one it replaces: the old line's index, or null
 * for a line with no counterpart. Lines equal in both, in the same order, are found first (a
 * longest common subsequence); between two of those, the lines that changed are paired off in
 * order, so a line edited in place keeps its place, and only what is left over is new or gone.
 */
fun <T> matchLines(old: List<T>, new: List<T>): List<Int?> {
    val n = old.size
    val m = new.size
    // common[i][j]: the longest common subsequence of old[i..] and new[j..].
    val common = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            common[i][j] = if (old[i] == new[j]) common[i + 1][j + 1] + 1 else maxOf(common[i + 1][j], common[i][j + 1])
        }
    }
    val origins = arrayOfNulls<Int>(m)
    var i = 0
    var j = 0
    // Unmatched runs since the last shared line, paired off when the next one is reached.
    val oldRun = ArrayList<Int>()
    val newRun = ArrayList<Int>()
    val pair = {
        for (k in 0 until minOf(oldRun.size, newRun.size)) origins[newRun[k]] = oldRun[k]
        oldRun.clear()
        newRun.clear()
    }
    while (i < n && j < m) {
        if (old[i] == new[j]) {
            pair()
            origins[j] = i
            i++
            j++
        } else if (common[i + 1][j] >= common[i][j + 1]) {
            oldRun += i
            i++
        } else {
            newRun += j
            j++
        }
    }
    oldRun.addAll(i until n)
    newRun.addAll(j until m)
    pair()
    return origins.toList()
}

/**
 * What the host hung on each line of a swap, given where each line came from ([matchLines]). A
 * line keeps what was hung on the one it came from only when it is the same lyric: its words and
 * its own decorations.
 */
fun carryHung(old: List<Lyric>, hung: List<Hung>, new: List<Lyric>, origins: List<Int?>): List<Hung> {
    fun sameLyric(a: Lyric, b: Lyric) = a.words == b.words &&
        a.translation == b.translation &&
        a.translations == b.translations &&
        a.romanization == b.romanization &&
        a.timedRomanization == b.timedRomanization
    return new.zip(origins).map { (lyric, origin) ->
        origin
            ?.takeIf { o -> old.getOrNull(o)?.let { sameLyric(it, lyric) } == true }
            ?.let { hung.getOrNull(it) }
            ?: Hung()
    }
}

/** Decorations equal to the lyric (ignoring case, punctuation and edges) are not shown. */
private fun sameText(a: String, b: String): Boolean {
    fun normal(s: String): String {
        val lower = s.lowercase(Locale.ROOT)
        val kept = StringBuilder(lower.length)
        var i = 0
        while (i < lower.length) {
            val code = lower.codePointAt(i)
            val asciiPunctuation = code < 0x80 && code.toChar().let { it in "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~" }
            if (!asciiPunctuation && !isUnicodePunctuation(code)) kept.appendCodePoint(code)
            i += Character.charCount(code)
        }
        return Strings.trim(kept.toString())
    }
    return normal(a) == normal(b)
}

private fun isUnicodePunctuation(c: Int): Boolean =
    c in 0x2010..0x2027 || c in 0x3000..0x303F || c in 0xFF01..0xFF0F || c == 0x00A1 || c == 0x00BF ||
        c == 0x060C || c == 0x061F

/** A lyric with no timed parts becomes one zero-duration part per word, a fixed delay apart. */
private fun lineSyncedParts(lyric: Lyric, delayMs: Float): List<LyricPart> {
    var wordIndex = 0
    return splitWhitespaceTokens(lyric.words).map { token ->
        val space = Strings.isAllWhitespace(token)
        val part = LyricPart(
            startTimeMs = lyric.startTimeMs + wordIndex.toDouble() * delayMs.toDouble(),
            words = token,
            durationMs = 0.0,
        )
        if (!space) wordIndex++
        part
    }
}

/** `/\s+|\S+/gu`: alternating runs of whitespace and non-whitespace. */
fun splitWhitespaceTokens(text: String): List<String> {
    val tokens = ArrayList<String>()
    var start = 0
    var currentSpace: Boolean? = null
    for (index in text.indices) {
        val space = Strings.isWhitespace(text[index])
        if (currentSpace != null && currentSpace != space) {
            tokens += text.substring(start, index)
            start = index
        }
        currentSpace = space
    }
    if (start < text.length) tokens += text.substring(start)
    return tokens
}

/** A whitespace-free piece of a part, timed pro rata to its share of the part's characters. */
private class Token(
    val text: String,
    val space: Boolean,
    val startMs: Double,
    val durationMs: Double,
    val background: Boolean,
    val explicit: Boolean,
    val backgroundGroup: Int,
    val zeroDuration: Boolean,
)

private fun tokensOf(part: LyricPart): List<Token> {
    val pieces = splitWhitespaceTokens(part.words)
    val spaces = pieces.filter(Strings::isAllWhitespace).sumOf { it.length.toDouble() }
    val nonSpace = maxOf(part.words.length.toDouble() - spaces, 1.0)
    var cursor = 0.0
    return pieces.map { piece ->
        val space = Strings.isAllWhitespace(piece)
        val startMs: Double
        val durationMs: Double
        if (space) {
            startMs = part.startTimeMs
            durationMs = 0.0
        } else {
            val start = Strings.round(part.durationMs * cursor / nonSpace)
            cursor += piece.length.toDouble()
            val end = Strings.round(part.durationMs * cursor / nonSpace)
            startMs = part.startTimeMs + start
            durationMs = end - start
        }
        Token(
            text = piece,
            space = space,
            startMs = startMs,
            durationMs = durationMs,
            background = part.isBackground,
            explicit = part.explicit,
            backgroundGroup = part.backgroundGroup ?: 0,
            zeroDuration = part.durationMs == 0.0,
        )
    }
}

private class RowBuilder(private val settings: CommentSettings) {

    /** Adds a lyric's parts. With [splitBackground], background parts go to their own rows, one per group, after the main row. */
    fun addParts(line: Line, parts: List<LyricPart>, splitBackground: Boolean) {
        rowFor(line, RowKind.Main)
        fillRows(line, parts) { token ->
            if (splitBackground && token.background) RowKind.Background(token.backgroundGroup) else RowKind.Main
        }
        // Main first, then background rows by group number.
        line.rows.sortBy { row ->
            when (val kind = row.kind) {
                RowKind.Main -> 0L
                is RowKind.Background -> 1L + kind.group.toLong()
                RowKind.Romanization -> Long.MAX_VALUE
            }
        }
        for (group in line.groups) {
            group.row = line.rows.indexOfFirst { it.kind == group.kind }.takeIf { it >= 0 } ?: 0
        }
        for (row in line.rows) {
            row.groups.clear()
            row.spacedBefore.clear()
        }
        // Rebuild each row's group list from the groups, which kept their order and spacing.
        for ((index, group) in line.groups.withIndex()) {
            val row = line.rows[group.row]
            row.groups += index
            row.spacedBefore += group.spaced
        }
        for (part in line.parts) part.row = line.groups[part.group].row
        finishRows(line)
    }

    fun addRomanization(line: Line, parts: List<LyricPart>) {
        val firstGroup = line.groups.size
        val row = rowFor(line, RowKind.Romanization)
        fillRows(line, parts) { RowKind.Romanization }
        for (g in firstGroup until line.groups.size) line.groups[g].row = row
        finishRows(line)
    }

    private class OpenGroup(val group: Int, val kind: RowKind, val background: Boolean, val backgroundGroup: Int)

    private fun fillRows(line: Line, parts: List<LyricPart>, kindOf: (Token) -> RowKind) {
        // A space is pending separately for every row, and only lands before a group in a row that
        // already holds something, so leading and trailing whitespace is dropped.
        val pendingSpace = ArrayList<Pair<RowKind, Boolean>>()
        var openGroup: OpenGroup? = null
        for (part in parts) {
            for (token in tokensOf(part)) {
                if (token.space) {
                    openGroup = null
                    for (kind in listOf(RowKind.Main, RowKind.Romanization, RowKind.Background(token.backgroundGroup))) {
                        setPending(pendingSpace, kind, true)
                    }
                    for (row in line.rows) setPending(pendingSpace, row.kind, true)
                    continue
                }
                val kind = kindOf(token)
                val row = rowFor(line, kind)
                val open = openGroup
                val continues = open != null && open.kind == kind && open.background == token.background &&
                    open.backgroundGroup == token.backgroundGroup
                val group = if (continues) {
                    open.group
                } else {
                    val spaced = takePending(pendingSpace, kind) && line.rows[row].groups.isNotEmpty()
                    line.groups += Group(
                        row = row,
                        kind = kind,
                        parts = mutableListOf(),
                        background = token.background,
                        long = false,
                        spaced = spaced,
                    )
                    val index = line.groups.size - 1
                    line.rows[row].groups += index
                    line.rows[row].spacedBefore += spaced
                    openGroup = OpenGroup(index, kind, token.background, token.backgroundGroup)
                    index
                }
                line.parts += Part(
                    text = token.text,
                    startS = (token.startMs / 1000.0).toFloat(),
                    durationS = (token.durationMs / 1000.0).toFloat(),
                    row = row,
                    group = group,
                    background = token.background,
                    lineSynced = token.zeroDuration,
                    longWord = token.durationMs > settings.longWordThresholdMs.toDouble(),
                    lettered = false,
                    explicit = token.explicit,
                    rtl = TextDir.firstStrongDirection(token.text) == Direction.Rtl || TextDir.hasRtl(token.text),
                )
                line.groups[group].parts += line.parts.size - 1
            }
        }
    }

    /** Settles direction, bidi sensitivity, long groups and which parts split into letters. */
    private fun finishRows(line: Line) {
        for (row in line.rows) {
            val text = StringBuilder()
            for ((i, group) in row.groups.withIndex()) {
                if (row.spacedBefore[i]) text.append(' ')
                for (part in line.groups[group].parts) text.append(line.parts[part].text)
            }
            val rowText = text.toString()
            row.rtl = TextDir.firstStrongDirection(rowText) == Direction.Rtl
            row.bidiSensitive = TextDir.hasRtl(rowText)
            row.text = rowText
        }
        val threshold = maxOf(settings.longWordWrapThreshold, 1)
        for (group in line.groups) {
            val text = group.parts.joinToString("") { line.parts[it].text }
            val units = text.length
            group.long = units > 2 * threshold && TextDir.graphemeCount(text) > 2 * threshold
            val joining = TextDir.hasJoiningScript(text)
            val mixed = TextDir.isMixedDirection(text)
            val maxLetters = settings.longWordMaxLetters
            val capped = maxLetters > 0 && TextDir.graphemeCount(Strings.trim(text)) > maxLetters
            val lettered = settings.letterWave != LetterWave.Off && !joining && !mixed
            for (p in group.parts) {
                val part = line.parts[p]
                part.longWord = part.longWord && !capped
                part.lettered = lettered && (settings.letterWave == LetterWave.All || part.longWord)
            }
        }
    }

    companion object {
        fun rowFor(line: Line, kind: RowKind): Int {
            val index = line.rows.indexOfFirst { it.kind == kind }
            if (index >= 0) return index
            line.rows += Row(kind)
            return line.rows.size - 1
        }
    }
}

private fun setPending(pending: MutableList<Pair<RowKind, Boolean>>, kind: RowKind, value: Boolean) {
    val index = pending.indexOfFirst { it.first == kind }
    if (index >= 0) pending[index] = kind to value else pending += kind to value
}

private fun takePending(pending: MutableList<Pair<RowKind, Boolean>>, kind: RowKind): Boolean {
    val index = pending.indexOfFirst { it.first == kind }
    if (index < 0) return false
    val value = pending[index].second
    pending[index] = kind to false
    return value
}

/** Instrumental lines take the agent and direction of the nearest sung line, looking forward first. */
private fun inheritInstrumentalNeighbours(lyrics: List<Lyric>, lines: List<Line>) {
    for ((index, line) in lines.withIndex()) {
        if (!line.instrumental) continue
        fun nearest(want: (Int) -> Boolean): Int? =
            (index + 1 until lyrics.size).firstOrNull(want) ?: (index - 1 downTo 0).firstOrNull(want)
        val agentSource = nearest { i -> !lyrics[i].isInstrumental && !lyrics[i].agent.isNullOrEmpty() }
        val textSource = nearest { i -> !lyrics[i].isInstrumental && Strings.trim(lyrics[i].words).isNotEmpty() }
        line.agent = agentSource?.let { lyrics[it].agent }
        line.rtl = textSource != null && TextDir.firstStrongDirection(lyrics[textSource].words) == Direction.Rtl
    }
}

/** The `lang` of every line: the source language, unless a line's own script says otherwise. */
private fun resolveLanguages(lyrics: List<Lyric>, source: String?): List<String> {
    val language = when (val trimmed = source?.let(Strings::trim)) {
        null, "", "auto", "und" -> ""
        else -> trimmed
    }
    fun anyCode(text: String, test: (Int) -> Boolean): Boolean {
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            if (test(code)) return true
            i += Character.charCount(code)
        }
        return false
    }
    val hints = lyrics.map { lyric ->
        if (lyric.isInstrumental) return@map null
        val kana = anyCode(lyric.words) { it in 0x3040..0x30FF || it in 0x31F0..0x31FF }
        val hangul = anyCode(lyric.words) { it in 0xAC00..0xD7AF || it in 0x1100..0x11FF || it in 0x3130..0x318F }
        when {
            kana -> "ja"
            hangul -> "ko"
            else -> null
        }
    }
    val distinct = hints.filterNotNull().distinct().sorted()
    val songHint = if (distinct.size == 1) distinct[0] else ""
    fun isCjk(lang: String): Boolean {
        val primary = lang.substringBefore('-')
        return primary in setOf("ja", "ko", "zh", "yue") || lang.contains("-Hans") || lang.contains("-Hant")
    }
    val fallback = when {
        isCjk(language) -> language
        songHint.isNotEmpty() -> songHint
        else -> language
    }
    return lyrics.zip(hints).map { (lyric, hint) ->
        val hasHan = anyCode(lyric.words) { it in 0x4E00..0x9FFF || it in 0x3400..0x4DBF }
        when {
            lyric.isInstrumental -> ""
            hint != null && fallback.substringBefore('-') != hint -> hint
            hasHan && !isCjk(fallback) -> ""
            else -> fallback
        }
    }
}
