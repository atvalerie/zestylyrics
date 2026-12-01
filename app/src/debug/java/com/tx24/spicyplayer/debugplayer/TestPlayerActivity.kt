package com.tx24.spicyplayer.debugplayer

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.RendererStyle
import kotlinx.coroutines.delay

/** Debug builds only: drives the test player and sets up the Braccato style for trying it. */
class TestPlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TestPlayer.start(this)
        val settings = AppSettings(getSharedPreferences("ui", Context.MODE_PRIVATE))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    PlayerScreen(settings)
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun PlayerScreen(settings: AppSettings) {
        var revision by remember { mutableIntStateOf(0) }
        var position by remember { mutableLongStateOf(TestPlayer.positionMs()) }
        var status by remember { mutableStateOf("") }
        DisposableEffect(Unit) {
            val stop = TestPlayer.observe { revision++ }
            onDispose { stop() }
        }
        LaunchedEffect(Unit) {
            while (true) {
                position = TestPlayer.positionMs()
                delay(250)
            }
        }
        val song = remember(revision) { TestPlayer.song }
        val playing = remember(revision) { TestPlayer.playing }
        val current = remember(revision) { TestPlayer.index }
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Test player", style = MaterialTheme.typography.headlineSmall)
            Text("${song.title} · ${song.artist}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Slider(
                value = position.toFloat(),
                valueRange = 0f..song.durationMs.toFloat(),
                onValueChange = { position = it.toLong() },
                onValueChangeFinished = { TestPlayer.seek(position) },
            )
            Text("${clock(position)} / ${clock(song.durationMs)}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { TestPlayer.skip(-1) }) { Text("Prev") }
                Button(onClick = { if (playing) TestPlayer.pause() else TestPlayer.play() }) {
                    Text(if (playing) "Pause" else "Play")
                }
                OutlinedButton(onClick = { TestPlayer.skip(1) }) { Text("Next") }
            }
            Button(onClick = {
                startActivity(Intent().setClassName(packageName, "com.tx24.spicyplayer.LyricsActivity"))
            }, Modifier.fillMaxWidth()) { Text("Open lyrics") }

            Text("Songs", style = MaterialTheme.typography.titleSmall)
            TEST_SONGS.forEachIndexed { i, s ->
                Text(
                    (if (i == current) "▶ " else "   ") + "${s.title} · ${s.artist}",
                    Modifier.fillMaxWidth().clickable { TestPlayer.select(i) }.padding(vertical = 6.dp),
                )
            }

            Text("Braccato", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    settings.rendererStyle = RendererStyle.Braccato
                    status = "Lyrics style set to Braccato."
                }) { Text("Use Braccato") }
                OutlinedButton(onClick = {
                    settings.braccatoTheme = assets.open("braccato/impatient.css").bufferedReader().use { it.readText() }
                    settings.braccatoThemeName = "Impatient"
                    status = "Impatient theme loaded."
                }) { Text("Load Impatient") }
            }
            OutlinedButton(onClick = {
                settings.braccatoTheme = ""
                settings.braccatoThemeName = ""
                status = "Back to the default theme."
            }) { Text("Default theme") }
            if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
