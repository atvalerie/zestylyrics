package com.tx24.spicyplayer.lyrics.braccato

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.braccato.core.TtmlParser
import com.tx24.spicyplayer.lyrics.braccato.view.BraccatoLyricsView
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsCredit
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsFooter
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsProvenance
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType

/**
 * Debug builds only: sample word-synced lyrics on a looping clock through the Braccato view.
 * Extras: `theme` = "impatient" for the bundled test theme, `wave` = Theme/On/Long/Off,
 * `ttml` = a TTML file under assets/braccato to play instead, `t` = seconds to start from,
 * `paused` = true to hold there.
 */
class BraccatoPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val css = when (intent.getStringExtra("theme")) {
            "impatient" -> assets.open("braccato/impatient.css").bufferedReader().use { it.readText() }
            else -> ""
        }
        val wave = intent.getStringExtra("wave")?.let { name -> LetterWaveOverride.entries.firstOrNull { it.name == name } }
            ?: LetterWaveOverride.Theme
        val ttml = intent.getStringExtra("ttml")?.let { name ->
            assets.open("braccato/$name").bufferedReader().use { it.readText() }
        }
        val startMs = ((intent.getStringExtra("t")?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
        val paused = intent.getStringExtra("paused") == "true"
        val options = BraccatoOptions(themeCss = css, letterWave = wave)
        val lines = sampleLines()
        val loopMs = ttml?.let { text ->
            TtmlParser.parse(text).lyrics.maxOfOrNull { it.startTimeMs + it.durationMs }?.toLong()
        } ?: (lines.last().endMs + 3000L)
        val startedAt = SystemClock.uptimeMillis()
        setContent {
            var seekBase by remember { mutableLongStateOf(startMs) }
            var seekAt by remember { mutableLongStateOf(startedAt) }
            BraccatoLyricsView(
                lines = lines,
                ttml = ttml,
                durationMs = loopMs,
                lyricsType = LyricsType.Syllable,
                songwriters = listOf("Sample Writer"),
                translationLanguage = null,
                translations = null,
                options = options,
                currentTimeMs = {
                    if (paused) seekBase else (seekBase + SystemClock.uptimeMillis() - seekAt) % loopMs
                },
                isPlaying = !paused,
                onSeek = { ms ->
                    android.util.Log.d("BraccatoPreview", "seek to $ms")
                    seekBase = ms
                    seekAt = SystemClock.uptimeMillis()
                },
                romanize = false,
                fontSizeScale = 1f,
                visible = { true },
                focusLiftPx = 0f,
                activeLineTopPx = null,
                modifier = Modifier.fillMaxSize().background(Color(0xFF1B1530)),
                footer = SAMPLE_FOOTER,
            )
        }
    }
}

private val SAMPLE_FOOTER = LyricsFooter(
    provenance = LyricsProvenance("Unison"),
    uploader = LyricsCredit("runner_66", avatarUrl = "https://cdn.betterlyrics.org/avatars/sudo-apt-install-opsec.webp"),
)

private val SAMPLE = listOf(
    "Paper lanterns drifting over quiet water",
    "Every window on the hill is burning gold",
    "I kept a little light for you",
    "Oooooh, hold on",
    "Count the seconds while the river carries on",
    "We were never really waiting for the morning",
    "Sing it back to me, sing it slow",
    "Paper lanterns, carry us home",
)

private fun sampleLines(): List<TimedLine> {
    val out = ArrayList<TimedLine>()
    var t = 1500L
    for ((i, text) in SAMPLE.withIndex()) {
        val words = text.split(' ')
        val timed = ArrayList<TimedWord>()
        val lineStart = t
        for (word in words) {
            val length = if (word.length >= 5 && word.startsWith("O")) 1800L else 220L + word.length * 45L
            timed += TimedWord(word, t, t + length, attached = false)
            t += length + 40L
        }
        out += TimedLine(
            startMs = lineStart,
            endMs = t,
            words = timed,
            role = LineRole.LEAD,
            agent = if (i % 4 == 3) "v2" else "v1",
            oppositeAligned = i % 4 == 3,
        )
        t += 500L
    }
    return out
}
