package com.tx24.spicyplayer.lyrics.braccato.layout

import java.net.URI
import java.util.Locale

/** One `@font-face` rule's face, with the one source Android can load (TrueType or OpenType). */
data class FontFace(val family: String, val weights: IntRange, val italic: Boolean, val url: String)

/** Reads the `@font-face` rules and `@import`s of a stylesheet. */
object FontFaces {
    /** Where the default lyrics font, Satoshi, is served from. */
    const val DEFAULT_CSS_URL = "https://api.fontshare.com/v2/css?f[]=satoshi@300,400,500,700,900&display=swap"

    private val FONT_FACE = Regex("@font-face\\s*\\{([^}]*)\\}", RegexOption.IGNORE_CASE)
    private val IMPORT = Regex(
        "@import\\s+(?:url\\(\\s*(?:\"([^\"]*)\"|'([^']*)'|([^)\\s]*))\\s*\\)|\"([^\"]*)\"|'([^']*)')",
        RegexOption.IGNORE_CASE,
    )
    private val COMMENT = Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL)
    private val LOADABLE_FORMATS = setOf("truetype", "opentype", "truetype-variations", "opentype-variations")

    /** A family name as stylesheets compare it: unquoted, trimmed and lower case. */
    fun familyKey(name: String): String = name.trim().trim('"', '\'').trim().lowercase(Locale.ROOT)

    fun parse(css: String, baseUrl: String? = null): List<FontFace> {
        val out = ArrayList<FontFace>()
        for (match in FONT_FACE.findAll(css.replace(COMMENT, ""))) {
            val decls = declarations(match.groupValues[1])
            val family = decls["font-family"]?.let(::familyKey)?.takeIf { it.isNotEmpty() } ?: continue
            val url = decls["src"]?.let { loadableSource(it, baseUrl) } ?: continue
            val italic = decls["font-style"]?.lowercase(Locale.ROOT)?.let { it.startsWith("italic") || it.startsWith("oblique") } ?: false
            out += FontFace(family, weights(decls["font-weight"]), italic, url)
        }
        return out
    }

    /** The stylesheets [css] imports, as absolute urls. */
    fun imports(css: String, baseUrl: String? = null): List<String> =
        IMPORT.findAll(css.replace(COMMENT, "")).mapNotNull { match ->
            match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.let { resolve(it, baseUrl) }
        }.toList()

    /** [url] made absolute: protocol-relative ones over https, relative ones against [baseUrl]. Null when it can't be fetched. */
    fun resolve(url: String, baseUrl: String?): String? {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("data:", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            baseUrl != null -> runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrNull()
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
            else -> null
        }
    }

    private fun declarations(block: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (decl in splitTopLevel(block, ';')) {
            val colon = decl.indexOf(':')
            if (colon <= 0) continue
            out[decl.substring(0, colon).trim().lowercase(Locale.ROOT)] = decl.substring(colon + 1).trim()
        }
        return out
    }

    private fun weights(value: String?): IntRange {
        val parts = value?.trim()?.lowercase(Locale.ROOT)?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }.orEmpty()
        fun one(text: String): Int? = when (text) {
            "normal" -> 400
            "bold" -> 700
            else -> text.toFloatOrNull()?.toInt()?.coerceIn(1, 1000)
        }
        val from = parts.getOrNull(0)?.let(::one) ?: return 400..400
        val to = parts.getOrNull(1)?.let(::one) ?: from
        return minOf(from, to)..maxOf(from, to)
    }

    private val URL_FN = Regex("url\\(\\s*(['\"]?)(.*?)\\1\\s*\\)", RegexOption.IGNORE_CASE)
    private val FORMAT_FN = Regex("format\\(\\s*['\"]?([^'\")]+)['\"]?\\s*\\)", RegexOption.IGNORE_CASE)

    private fun loadableSource(src: String, baseUrl: String?): String? {
        for (item in splitTopLevel(src, ',')) {
            val url = URL_FN.find(item)?.groupValues?.get(2)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val format = FORMAT_FN.find(item)?.groupValues?.get(1)?.trim()?.lowercase(Locale.ROOT)
            val loadable = when {
                format != null -> format in LOADABLE_FORMATS
                url.startsWith("data:", ignoreCase = true) ->
                    url.substringBefore(',').lowercase(Locale.ROOT).let { "ttf" in it || "otf" in it || "truetype" in it || "opentype" in it || "sfnt" in it }
                else -> url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT).let { it.endsWith(".ttf") || it.endsWith(".otf") }
            }
            if (loadable) return resolve(url, baseUrl) ?: continue
        }
        return null
    }

    /** Splits [text] at [separator]s outside quotes and parentheses. */
    private fun splitTopLevel(text: String, separator: Char): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        var quote: Char? = null
        var start = 0
        for ((i, c) in text.withIndex()) {
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '(' -> depth++
                c == ')' -> depth = maxOf(depth - 1, 0)
                c == separator && depth == 0 -> {
                    out += text.substring(start, i)
                    start = i + 1
                }
            }
        }
        out += text.substring(start)
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }
}
