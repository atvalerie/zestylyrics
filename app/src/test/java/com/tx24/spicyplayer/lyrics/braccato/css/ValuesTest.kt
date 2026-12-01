package com.tx24.spicyplayer.lyrics.braccato.css

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.E
import kotlin.math.PI
import kotlin.math.ln

class ValuesTest {
    private val env = CssEnv(1000f, 500f)

    private fun len(text: String, em: Float = 16f, basis: Float? = null) = Values.length(text, em, 16f, env, basis)

    @Test
    fun times() {
        assertEquals(0.75f, Values.time("750ms")!!, 1e-6f)
        assertEquals(2f, Values.time("2s")!!, 1e-6f)
        assertEquals((0.75 + ln(3.0) * 0.08).toFloat(), Values.time("calc(750ms + log(3) * 80ms)")!!, 1e-6f)
        assertNull(Values.time("10px"))
        assertNull(Values.time("0"))
    }

    @Test
    fun lengths() {
        assertEquals(0f, len("0")!!, 0f)
        assertNull(len("5"))
        assertEquals(32f, len("2em")!!, 1e-4f)
        assertEquals(48f, len("3rem")!!, 1e-4f)
        assertEquals(100f, len("10vw")!!, 1e-4f)
        assertEquals(50f, len("10vh")!!, 1e-4f)
        assertEquals(50f, len("10vmin")!!, 1e-4f)
        assertEquals(96f, len("1in")!!, 1e-4f)
        assertEquals(20f, len("15pt")!!, 1e-4f)
        assertEquals(25f, len("50%", basis = 50f)!!, 1e-4f)
        assertNull(len("50%"))
    }

    @Test
    fun math() {
        assertEquals(30f, len("calc(10px + 20px)")!!, 1e-4f)
        assertEquals(26f, len("calc(1em + 10px)")!!, 1e-4f)
        assertEquals(10f, len("min(10px, 2em)")!!, 1e-4f)
        assertEquals(32f, len("max(10px, 2em)")!!, 1e-4f)
        assertEquals(20f, len("clamp(20px, 1px, 40px)")!!, 1e-4f)
        assertEquals(40f, len("clamp(20px, 50px, 40px)")!!, 1e-4f)
        assertEquals(15f, len("calc((10px + 20px) / 2)")!!, 1e-4f)
        assertEquals(60f, len("calc(50% + 10px)", basis = 100f)!!, 1e-4f)
        assertEquals(10f, len("round(12px, 5px)")!!, 1e-4f)
        assertEquals(15f, len("round(up, 12px, 5px)")!!, 1e-4f)
        assertEquals(2f, len("mod(12px, 5px)")!!, 1e-4f)
        assertEquals(-2f, len("rem(-12px, 5px)")!!, 1e-4f)
        assertEquals(5f, len("hypot(3px, 4px)")!!, 1e-4f)
        assertEquals(3f, len("abs(-3px)")!!, 1e-4f)
        assertEquals(ln(3.0).toFloat(), Values.number("log(3)")!!, 1e-6f)
        assertEquals(3f, Values.number("log(8, 2)")!!, 1e-6f)
        assertEquals(E.toFloat(), Values.number("exp(1)")!!, 1e-6f)
        assertEquals(8f, Values.number("pow(2, 3)")!!, 1e-6f)
        assertEquals(3f, Values.number("sqrt(9)")!!, 1e-6f)
        assertEquals(1f, Values.number("sin(90deg)")!!, 1e-6f)
        assertEquals(1f, Values.number("cos(0)")!!, 1e-6f)
        assertEquals(1f, Values.number("tan(45deg)")!!, 1e-6f)
        assertEquals(90f, Values.angle("asin(1)")!!, 1e-4f)
        assertEquals(PI.toFloat(), Values.number("calc(pi)")!!, 1e-6f)
        assertEquals(-1f, Values.number("sign(-4px)")!!, 0f)
        assertEquals(2f, Values.number("calc(10px / 5px)")!!, 1e-6f)
        assertEquals(0.5f, Values.number("calc(1 / 2)")!!, 1e-6f)
        assertEquals(50f, Values.percentage("calc(25% * 2)")!!, 1e-6f)
        assertEquals(0.5f, Values.fraction("50%")!!, 1e-6f)
        assertNull(len("calc(10px+20px)"))
        assertNull(len("calc(10px + 2)"))
        assertNull(Values.number("calc(1px * 1px)"))
    }

    private fun rgba(text: String, current: Rgba? = null, dark: Boolean = false): FloatArray {
        val c = Values.color(text, current, dark)
        assertNotNull("colour $text", c)
        return c!!
    }

    private fun assertColor(expected: List<Number>, text: String, tolerance: Float = 0.6f, current: Rgba? = null, dark: Boolean = false) {
        val c = rgba(text, current, dark)
        for (i in 0..2) assertEquals("$text channel $i", expected[i].toFloat(), c[i] * 255f, tolerance)
        assertEquals("$text alpha", if (expected.size > 3) expected[3].toFloat() else 1f, c[3], 0.002f)
    }

    @Test
    fun colorSyntaxes() {
        assertColor(listOf(255, 0, 0), "red")
        assertColor(listOf(102, 51, 153), "RebeccaPurple")
        assertColor(listOf(0, 0, 0, 0), "transparent")
        assertColor(listOf(255, 0, 0), "#f00")
        assertColor(listOf(0, 255, 0, 0.5333), "#0f08")
        assertColor(listOf(18, 52, 86), "#123456")
        assertColor(listOf(18, 52, 86, 0.4706), "#12345678")
        assertColor(listOf(255, 128, 0), "rgb(255, 128, 0)")
        assertColor(listOf(255, 255, 255, 0.05), "rgba(255, 255, 255, 0.05)")
        assertColor(listOf(255, 0, 0, 0.5), "rgb(100% 0% 0% / 50%)")
        assertColor(listOf(255, 0, 0, 0.25), "rgba(255 0 0 / .25)")
        assertColor(listOf(0, 255, 0), "hsl(120 100% 50%)")
        assertColor(listOf(127.5, 0, 0), "hsl(0, 100%, 25%)")
        assertColor(listOf(0, 0, 255, 0.5), "hsla(240deg, 100%, 50%, 0.5)")
        assertColor(listOf(0, 0, 255), "hsl(0.6667turn 100% 50%)", tolerance = 1f)
        assertColor(listOf(255, 0, 0), "hwb(0 0% 0%)")
        assertColor(listOf(128, 128, 128), "hwb(0 50% 50%)", tolerance = 1f)
        assertColor(listOf(119, 119, 119), "lab(50% 0 0)", tolerance = 1f)
        assertColor(listOf(119, 119, 119), "lch(50 0 0)", tolerance = 1f)
        assertColor(listOf(255, 0, 0), "lab(54.29 80.82 69.89)", tolerance = 1.5f)
        assertColor(listOf(255, 0, 0), "lch(54.29 106.84 40.85)", tolerance = 1.5f)
        assertColor(listOf(255, 255, 255), "oklab(1 0 0)")
        assertColor(listOf(255, 0, 0), "oklab(0.628 0.2249 0.1258)", tolerance = 1.5f)
        assertColor(listOf(255, 0, 0), "oklch(62.8% 0.2577 29.23)", tolerance = 1.5f)
        assertColor(listOf(128, 128, 128), "color(srgb 0.5 0.5 0.5)", tolerance = 1f)
        assertColor(listOf(255, 255, 255), "color(display-p3 1 1 1)")
        assertColor(listOf(255, 0, 0), "color(display-p3 1 0 0)")
        assertColor(listOf(255, 255, 255), "color(rec2020 1 1 1)")
        assertColor(listOf(255, 255, 255), "color(a98-rgb 1 1 1)")
        assertColor(listOf(255, 255, 255), "color(prophoto-rgb 1 1 1)", tolerance = 1f)
        assertColor(listOf(255, 255, 255), "color(xyz-d65 0.9505 1 1.089)", tolerance = 1f)
        assertColor(listOf(255, 255, 255), "color(xyz-d50 0.9642 1 0.8249)", tolerance = 1f)
        assertColor(listOf(0, 0, 255, 0.5), "color(srgb-linear 0 0 1 / 0.5)")
    }

    @Test
    fun relativeAndMixedColors() {
        assertColor(listOf(255, 0, 0, 0.5), "rgb(from red r g b / 0.5)")
        assertColor(listOf(0, 255, 0), "hsl(from red calc(h + 120) s l)")
        assertColor(listOf(255, 0, 0, 0.3), "rgb(from rgb(255 0 0 / 60%) r g b / calc(alpha / 2))")
        assertColor(listOf(127.5, 0, 127.5), "color-mix(in srgb, red, blue)", tolerance = 1f)
        assertColor(listOf(191.25, 0, 63.75), "color-mix(in srgb, red 75%, blue)", tolerance = 1f)
        assertColor(listOf(255, 0, 0, 0.5), "color-mix(in srgb, red, transparent)")
        assertColor(listOf(255, 255, 255), "color-mix(in oklab, white, white)")
        assertColor(listOf(255, 0, 0), "currentcolor", current = floatArrayOf(1f, 0f, 0f, 1f))
        assertNull(Values.color("currentcolor"))
        assertColor(listOf(0, 0, 0), "light-dark(white, black)", dark = true)
        assertColor(listOf(255, 255, 255), "light-dark(white, black)", dark = false)
        assertNull(Values.color("rgb(1, 2)"))
        assertNull(Values.color("#12"))
        assertNull(Values.color("notacolor"))
    }

    @Test
    fun formatting() {
        assertEquals("0.837889", Values.format(0.8378889831))
        assertEquals("12", Values.format(12.0))
        assertEquals("0.05", Values.format(0.05f))
        assertEquals("rgba(255, 255, 255, 0.05)", Values.serializeColor(floatArrayOf(1f, 1f, 1f, 0.05f)))
        assertEquals("rgb(128, 0, 0)", Values.serializeColor(Values.color("hsl(0, 100%, 25%)")!!))
        assertEquals(listOf("a", "b(c, d)", "'e,f'"), Values.splitList("a, b(c, d) ,'e,f'"))
    }
}
