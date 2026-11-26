package com.tx24.spicyplayer.lyrics.spicy.romanization

import java.text.Normalizer

/**
 * Greek in the scholarly spelling of the `greek-transliteration` package (MIT), SBL style: η is
 * ē, ω is ō, θ/φ/χ/ψ are th/ph/ch/ps, γ before γ/κ/ξ/χ is n, αυ/ευ/ηυ/ου keep u, ρρ is rrh and a
 * rough breathing is h. Accents go, and a capital written as two letters is capitalized once
 * (Θεσσαλονίκη → Thessalonikē).
 *
 * Within a word each context rule applies to its first match only, as the package does, so the
 * output stays the same as the package's (ουρανός → ouranos, but a second ου in a word reads oy).
 */
object GreekRomanizer : Romanizer {
    override val script = Script.GREEK

    private val LETTERS: Map<Char, String> = mapOf(
        'Α' to "A", 'Β' to "B", 'Γ' to "G", 'Δ' to "D", 'Ε' to "E", 'Ζ' to "Z", 'Η' to "Ē",
        'Θ' to "TH", 'Ι' to "I", 'Κ' to "K", 'Λ' to "L", 'Μ' to "M", 'Ν' to "N", 'Ξ' to "X",
        'Ο' to "O", 'Π' to "P", 'Ρ' to "R", 'Σ' to "S", 'Τ' to "T", 'Υ' to "Y", 'Φ' to "PH",
        'Χ' to "CH", 'Ψ' to "PS", 'Ω' to "Ō",
        'α' to "a", 'β' to "b", 'γ' to "g", 'δ' to "d", 'ε' to "e", 'ζ' to "z", 'η' to "ē",
        'θ' to "th", 'ι' to "i", 'κ' to "k", 'λ' to "l", 'μ' to "m", 'ν' to "n", 'ξ' to "x",
        'ο' to "o", 'π' to "p", 'ρ' to "r", 'ς' to "s", 'σ' to "s", 'τ' to "t", 'υ' to "y",
        'φ' to "ph", 'χ' to "ch", 'ψ' to "ps", 'ω' to "ō",
    )

    private const val DIAERESIS = '̈'
    private const val ROUGH = '̔'

    /** What NFKD leaves that is dropped: accents, smooth breathing, iota subscript, ano teleia. */
    private val DROPPED = Regex("[·̀́̄̆̓͂ͅ]")
    private val SPLIT_CAPITAL = Regex("(TH|CH|PS)(?=\\p{Ll})")

    // Context rules, in the order they run.
    private val NASALS = listOf("γγ" to "ng", "γκ" to "nk", "γξ" to "nx", "γχ" to "nch")
    private val CAPITAL_NASALS = listOf("ΓΓ" to "NG", "ΓΚ" to "NK", "ΓΞ" to "NX", "ΓΧ" to "NCH")
    private val DIPHTHONGS = listOf("αυ" to "au", "ευ" to "eu", "ηυ" to "ēu", "ου" to "ou", "υι" to "ui")
    private val CAPITAL_DIPHTHONGS = listOf("ΑΥ" to "AU", "ΕΥ" to "EU", "ΗΥ" to "ĒU", "ΟΥ" to "OU", "ΥΙ" to "UI")

    override fun romanize(text: String): String {
        val sanitized = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(DROPPED, "")
        return sanitized.split(' ').joinToString(" ", transform = ::word)
            .replace(SPLIT_CAPITAL) { it.value[0] + it.value[1].lowercase() }
    }

    private fun word(input: String): String {
        var word = input
        if (word.any { it == 'γ' || it == 'Γ' }) {
            for ((from, to) in NASALS) word = word.replaceFirst(from, to)
            for ((from, to) in CAPITAL_NASALS) word = word.replaceFirst(from, to)
        }
        if (word.any { it == 'ρ' || it == 'Ρ' }) {
            word = word.replaceFirst("ρ$ROUGH", "rh").replaceFirst("ρρ", "rrh").replaceFirst("Ρ$ROUGH", "Rh")
            // The package turns the first Ρ of a word with ΡΡ into RRH and keeps the other (RRHR).
            if ("ΡΡ" in word) word = word.replaceFirst("Ρ", "RRH")
        }
        // A diaeresis moves in front of the vowel it marks, so that vowel can't join a diphthong.
        val hasDiaeresis = DIAERESIS in word
        if (hasDiaeresis) {
            val at = word.indexOf(DIAERESIS)
            val before = maxOf(0, at - 1)
            word = word.substring(0, before) + DIAERESIS + word.substring(before, at) + word.substring(at + 1)
        }
        if (ROUGH in word) word = "h" + word.replace(ROUGH.toString(), "")
        if (word.any { it == 'υ' || it == 'Υ' }) {
            for ((from, to) in DIPHTHONGS) word = word.replaceFirst(from, to)
            for ((from, to) in CAPITAL_DIPHTHONGS) word = word.replaceFirst(from, to)
        }
        if (hasDiaeresis) word = word.replaceFirst(DIAERESIS.toString(), "")
        return word.map { LETTERS[it] ?: it.toString() }.joinToString("")
    }
}
