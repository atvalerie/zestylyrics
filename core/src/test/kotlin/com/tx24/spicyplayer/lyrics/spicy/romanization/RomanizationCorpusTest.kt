package com.tx24.spicyplayer.lyrics.spicy.romanization

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Golden test over `romanization-corpus.json`, a corpus shared with the other romanizers of
 * these lyrics, so a line romanized here reads the same everywhere. The corpus is copied in from
 * its own repository; change it there first.
 *
 * Each case is one line split into syllables, a trailing space marking a word gap, with the
 * romanization every syllable should show. A case's `known.android` entry holds this app's
 * output where it still misses the target; the test expects that instead, and fails once the
 * target is reached (then delete the entry).
 */
@RunWith(Parameterized::class)
class RomanizationCorpusTest(private val id: String, private val syllables: List<String>, private val expected: List<String>) {

    @Test fun romanizesAsTheCorpusSays() {
        assertEquals(id, expected, shown(syllables))
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> {
            val json = RomanizationCorpusTest::class.java.classLoader!!.getResourceAsStream("romanization-corpus.json")!!
                .bufferedReader(Charsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject }
            return json.getAsJsonArray("cases").map { element ->
                val case = element.asJsonObject
                fun strings(name: String) = case.getAsJsonArray(name).map { it.asString }
                val known = case.getAsJsonObject("known")?.getAsJsonArray("android")?.map { it.asString }
                arrayOf(case.get("id").asString, strings("syllables"), known ?: strings("expected"))
            }
        }

        /**
         * What the romanized line shows per syllable, in the corpus's form: a syllable without a
         * romanization shows its own text, and a word gap (a trailing space in the lyrics, or a
         * romanization starting with a space) is a trailing space on the syllable before it.
         */
        fun shown(syllables: List<String>): List<String> {
            val texts = syllables.map { it.trimEnd() }
            val attached = syllables.indices.map { i -> i > 0 && !syllables[i - 1].endsWith(" ") }
            val romanized = RomanizationService.romanize(listOf(texts), listOf(attached)).single()
            val shown = romanized.mapIndexed { i, r -> r ?: texts[i] }
            val gaps = BooleanArray(shown.size) { i ->
                i < shown.lastIndex && (syllables[i].endsWith(" ") || shown[i + 1].startsWith(" "))
            }
            // A gap after a syllable that shows nothing (a っ said as a stop) is the gap after the
            // last syllable before it that shows something.
            for (i in shown.indices) {
                if (!gaps[i] || shown[i].isNotBlank()) continue
                gaps[i] = false
                (i - 1 downTo 0).firstOrNull { shown[it].isNotBlank() }?.let { gaps[it] = true }
            }
            return shown.mapIndexed { i, text -> text.trim() + if (gaps[i]) " " else "" }
        }
    }
}
