package com.tx24.spicyplayer.lyrics.braccato.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FontFacesTest {
    @Test
    fun `picks the truetype source and resolves protocol-relative urls`() {
        val css = """
            /* Satoshi */
            @font-face {
              font-family: 'Satoshi';
              src: url('//cdn.example.com/a.woff2') format('woff2'),
                   url('//cdn.example.com/a.woff') format('woff'),
                   url('//cdn.example.com/a.ttf') format('truetype');
              font-weight: 700;
              font-style: normal;
            }
        """.trimIndent()
        assertEquals(listOf(FontFace("satoshi", 700..700, false, "https://cdn.example.com/a.ttf")), FontFaces.parse(css))
    }

    @Test
    fun `skips faces with only web formats`() {
        val css = "@font-face { font-family: X; src: url(x.woff2) format('woff2'); }"
        assertTrue(FontFaces.parse(css, "https://fonts.example.com/css").isEmpty())
    }

    @Test
    fun `reads weight ranges, italics, bare ttf urls and relative urls`() {
        val css = "@font-face { font-family: \"My Font\"; src: local(My), url(fonts/my.TTF?v=2); font-weight: 100 900; font-style: italic }"
        val face = FontFaces.parse(css, "https://example.com/theme/style.css").single()
        assertEquals("my font", face.family)
        assertEquals(100..900, face.weights)
        assertTrue(face.italic)
        assertEquals("https://example.com/theme/fonts/my.TTF?v=2", face.url)
    }

    @Test
    fun `keeps base64 data urls whole`() {
        val css = "@font-face { font-family: Inline; src: url(data:font/ttf;base64,AAEAAA==) format('truetype'); font-weight: bold }"
        val face = FontFaces.parse(css).single()
        assertEquals("data:font/ttf;base64,AAEAAA==", face.url)
        assertEquals(700..700, face.weights)
    }

    @Test
    fun `lists absolute imports in order`() {
        val css = """
            @import url("https://fonts.googleapis.com/css2?family=Inter:wght@400;700&display=swap");
            @import '//api.fontshare.com/v2/css?f[]=satoshi@400';
            @import url("image-highlights.css");
        """.trimIndent()
        assertEquals(
            listOf(
                "https://fonts.googleapis.com/css2?family=Inter:wght@400;700&display=swap",
                "https://api.fontshare.com/v2/css?f[]=satoshi@400",
            ),
            FontFaces.imports(css),
        )
    }
}
