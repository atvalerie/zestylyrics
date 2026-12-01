package com.tx24.spicyplayer.ui.settings

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.lyrics.braccato.rics.Rics
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.ToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A theme stylesheet read from a file or the clipboard. */
object BraccatoThemeFile {
    /** Themes are text; anything bigger than this is not one. */
    private const val MAX_BYTES = 1 shl 20

    class Imported(val css: String, val name: String)

    suspend fun read(context: Context, uri: Uri): Imported? = withContext(Dispatchers.IO) {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull() ?: "Custom theme"
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_BYTES + 1) }
        }.getOrNull() ?: return@withContext null
        if (bytes.size > MAX_BYTES) return@withContext null
        val css = bytes.toString(Charsets.UTF_8)
        if (!looksLikeTheme(css)) return@withContext null
        Imported(css, name.substringBeforeLast('.').ifBlank { name })
    }

    fun fromClipboard(context: Context): Imported? {
        val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        val css = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
        if (css.length > MAX_BYTES || !looksLikeTheme(css)) return null
        return Imported(css, nameOf(css) ?: "Pasted theme")
    }

    /** A stylesheet with a rule or a settings comment in it. */
    fun looksLikeTheme(css: String): Boolean = css.contains('{') || css.contains("blyrics-")

    /** The first line of the stylesheet's opening comment, when it reads like a title. */
    private fun nameOf(css: String): String? {
        val comment = css.trimStart().takeIf { it.startsWith("/*") }?.substringAfter("/*")?.substringBefore("*/") ?: return null
        return comment.lineSequence().map { it.trim().trimStart('*').trim() }.firstOrNull { it.isNotEmpty() }
            ?.substringBefore(" for ")?.take(40)
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}

@Composable
internal fun BraccatoContent(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val apply = { imported: BraccatoThemeFile.Imported ->
        settings.braccatoTheme = imported.css
        settings.braccatoThemeName = imported.name
        problem = null
        scope.launch {
            val errors = withContext(Dispatchers.Default) { Rics.compile(imported.css).errors }
            val first = errors.firstOrNull()
            if (first != null) {
                val at = first.start?.let { " (line ${it.line})" }.orEmpty()
                problem = "The theme didn't compile$at: ${first.message.trimEnd('.')}. It's used as plain CSS."
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val imported = BraccatoThemeFile.read(context, uri)
            if (imported == null) problem = "That file isn't a theme. Pick a .rics or .css file." else apply(imported)
        }
    }
    val hasTheme = settings.braccatoTheme.isNotBlank()
    if (settings.rendererStyle != RendererStyle.Braccato) {
        SettingRow(
            label = "Use Braccato",
            description = "These settings apply while the lyrics style is Braccato.",
            icon = Icons.Rounded.Palette,
        ) {
            SpicyButton("Use", onClick = { settings.rendererStyle = RendererStyle.Braccato })
        }
    }
    SettingRow(
        label = "Theme",
        description = problem ?: if (hasTheme) "Using ${settings.braccatoThemeName.ifBlank { "a custom theme" }}." else "The default look. Import a Better Lyrics theme as a file, or copy one and paste it.",
        icon = Icons.Rounded.Palette,
        searchDescription = "Better Lyrics theme, RICS, custom CSS, stylesheet, import.",
        stacked = true,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpicyButton("Import file", onClick = { picker.launch(arrayOf("text/css", "text/*", "application/octet-stream")) })
            SpicyButton("Paste", onClick = {
                val pasted = BraccatoThemeFile.fromClipboard(context)
                if (pasted == null) problem = "The clipboard doesn't hold a theme." else apply(pasted)
            })
            if (hasTheme) {
                SpicyButton("Remove", onClick = {
                    settings.braccatoTheme = ""
                    settings.braccatoThemeName = ""
                    problem = null
                })
            }
        }
    }
    SettingsSection("Effects") {
        SettingRow(
            label = "Letter wave",
            description = "Letters of a word rise one after another as it is sung.",
            icon = Icons.Rounded.Waves,
        ) {
            SpicySelect(
                value = settings.braccatoLetterWave.name,
                options = BraccatoLetterWave.entries.map { it.name },
                labels = BraccatoLetterWave.entries.map { it.label },
                onChange = { settings.braccatoLetterWave = BraccatoLetterWave.valueOf(it) },
            )
        }
        ToggleRow(
            label = "Glow",
            checked = settings.braccatoGlow,
            onCheckedChange = { settings.braccatoGlow = it },
            description = "Sung words glow as they light up.",
            icon = Icons.Rounded.AutoAwesome,
        )
        ToggleRow(
            label = "Word wobble",
            checked = settings.braccatoWobble,
            onCheckedChange = { settings.braccatoWobble = it },
            description = "Words bounce as they are sung.",
            icon = Icons.Rounded.Gesture,
        )
        ToggleRow(
            label = "Line scale",
            checked = settings.braccatoLineScale,
            onCheckedChange = { settings.braccatoLineScale = it },
            description = "The line being sung grows a little.",
            icon = Icons.Rounded.ZoomIn,
        )
        ToggleRow(
            label = "Sweep",
            checked = settings.braccatoSwipe,
            onCheckedChange = { settings.braccatoSwipe = it },
            description = "Words fill from one side as they are sung, rather than lighting all at once.",
            icon = Icons.Rounded.Gradient,
        )
        ToggleRow(
            label = "Fade",
            checked = settings.braccatoFade,
            onCheckedChange = { settings.braccatoFade = it },
            description = "Words fade in and out rather than switching.",
            icon = Icons.Rounded.Opacity,
        )
    }
}
