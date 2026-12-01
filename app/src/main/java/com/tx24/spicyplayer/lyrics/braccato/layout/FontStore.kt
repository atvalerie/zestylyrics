package com.tx24.spicyplayer.lyrics.braccato.layout

import android.content.Context
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A font file on disk and the faces of a family it stands for. */
data class LoadedFont(val family: String, val weights: IntRange, val italic: Boolean, val file: File)

/**
 * Fetches the fonts a stylesheet names (Satoshi, the default, and any the theme declares or
 * imports) and keeps them on disk, so each is downloaded once and works offline after.
 */
class FontStore private constructor(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "braccato/fonts")
    private val lock = Mutex()
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** The fonts for [themeCss], fetching what isn't on disk yet. Faces that can't be had are left out. */
    suspend fun load(themeCss: String): List<LoadedFont> = withContext(Dispatchers.IO) {
        lock.withLock {
            dir.mkdirs()
            val faces = ArrayList<FontFace>()
            stylesheet(FontFaces.DEFAULT_CSS_URL)?.let { faces += FontFaces.parse(it, FontFaces.DEFAULT_CSS_URL) }
            faces += FontFaces.parse(themeCss)
            val seen = HashSet<String>()
            val pending = FontFaces.imports(themeCss).map { it to 0 }.toMutableList()
            while (pending.isNotEmpty()) {
                val (url, depth) = pending.removeAt(0)
                if (!seen.add(url) || seen.size > MAX_IMPORTS) continue
                val css = stylesheet(url) ?: continue
                faces += FontFaces.parse(css, url)
                if (depth < MAX_IMPORT_DEPTH) pending += FontFaces.imports(css, url).map { it to depth + 1 }
            }
            faces.distinctBy { it.url }.take(MAX_FACES).mapNotNull { face ->
                fontFile(face.url)?.let { LoadedFont(face.family, face.weights, face.italic, it) }
            }
        }
    }

    private fun stylesheet(url: String): String? {
        val file = File(dir, "${hash(url)}.css")
        if (file.isFile) return runCatching { file.readText() }.getOrNull()
        val bytes = fetch(url, MAX_CSS_BYTES) ?: return null
        val text = bytes.toString(Charsets.UTF_8)
        if (!text.contains("@font-face", ignoreCase = true) && !text.contains("@import", ignoreCase = true)) return null
        write(file, bytes)
        return text
    }

    private fun fontFile(url: String): File? {
        val file = File(dir, "${hash(url)}.font")
        if (file.isFile && file.length() > 0) return file
        val bytes = if (url.startsWith("data:", ignoreCase = true)) decodeData(url) else fetch(url, MAX_FONT_BYTES)
        if (bytes == null || bytes.size < 12) return null
        write(file, bytes)
        return file
    }

    private fun decodeData(url: String): ByteArray? {
        val comma = url.indexOf(',')
        if (comma < 0 || !url.substring(0, comma).contains(";base64", ignoreCase = true)) return null
        return runCatching { Base64.decode(url.substring(comma + 1), Base64.DEFAULT) }.getOrNull()
            ?.takeIf { it.size <= MAX_FONT_BYTES }
    }

    private fun fetch(url: String, limit: Int): ByteArray? = try {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            val body = response.body
            if (!response.isSuccessful || body == null) return null
            if (body.contentLength() > limit) return null
            body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > limit) return null
                }
                out.toByteArray()
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't fetch $url: ${e.message}")
        null
    }

    private fun write(file: File, bytes: ByteArray) {
        val temp = File(file.parentFile, "${file.name}.part")
        runCatching {
            temp.writeBytes(bytes)
            if (!temp.renameTo(file)) temp.delete()
        }
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    companion object {
        private const val TAG = "BraccatoFonts"
        private const val MAX_FACES = 48
        private const val MAX_IMPORTS = 16
        private const val MAX_IMPORT_DEPTH = 2
        private const val MAX_CSS_BYTES = 512 * 1024
        private const val MAX_FONT_BYTES = 8 * 1024 * 1024

        @Volatile private var instance: FontStore? = null

        fun get(context: Context): FontStore =
            instance ?: synchronized(this) { instance ?: FontStore(context).also { instance = it } }
    }
}
