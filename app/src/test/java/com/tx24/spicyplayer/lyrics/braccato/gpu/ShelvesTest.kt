package com.tx24.spicyplayer.lyrics.braccato.gpu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class ShelvesTest {
    @Test
    fun `shelves pack lines and take back what is freed`() {
        val shelves = Shelves(1024, 256, 1)
        // Two lines of a height share a shelf; a much shorter one starts its own.
        assertEquals(ShelfSlot(0, 0, 0), shelves.allocate(400, 96))
        assertEquals(ShelfSlot(0, 400, 0), shelves.allocate(400, 96))
        assertEquals(ShelfSlot(0, 0, 96), shelves.allocate(200, 48))
        // No room in the layer for another shelf of 128.
        assertNull(shelves.allocate(100, 128))
        // Freeing the shorter line, the top shelf, gives its rows back.
        shelves.free(0, 0, 96, 200)
        assertEquals(96, shelves.layers[0].top)
        assertEquals(ShelfSlot(0, 0, 96), shelves.allocate(100, 128))
        // Freed spans merge, so a wider line fits where two were.
        shelves.free(0, 0, 0, 400)
        shelves.free(0, 400, 0, 400)
        assertEquals(listOf(Span(0, 1024)), shelves.layers[0].shelves[0].free)
        assertEquals(ShelfSlot(0, 0, 0), shelves.allocate(900, 96))
        // A second layer takes what the first cannot.
        shelves.addLayers(1)
        assertEquals(ShelfSlot(1, 0, 0), shelves.allocate(1024, 160))
    }

    @Test
    fun `a full-width line leaves no free span and gives its shelf back`() {
        val shelves = Shelves(512, 256, 1)
        assertEquals(ShelfSlot(0, 0, 0), shelves.allocate(512, 64))
        assertTrue(shelves.layers[0].shelves[0].free.isEmpty())
        shelves.free(0, 0, 0, 512)
        assertTrue(shelves.layers[0].shelves.isEmpty())
        assertEquals(0, shelves.layers[0].top)
    }

    @Test
    fun `freeing merges with both neighbours`() {
        val shelves = Shelves(1024, 256, 1)
        // Keeps the shelf from emptying.
        shelves.allocate(100, 64)
        shelves.allocate(100, 64)
        shelves.allocate(100, 64)
        shelves.allocate(100, 64)
        shelves.free(0, 100, 0, 100)
        shelves.free(0, 300, 0, 100)
        assertEquals(listOf(Span(100, 100), Span(300, 724)), shelves.layers[0].shelves[0].free)
        shelves.free(0, 200, 0, 100)
        assertEquals(listOf(Span(100, 924)), shelves.layers[0].shelves[0].free)
    }

    @Test
    fun `freeing an unknown place does nothing`() {
        val shelves = Shelves(1024, 256, 1)
        shelves.allocate(100, 64)
        shelves.free(3, 0, 0, 100)
        shelves.free(0, 0, 32, 100)
        assertEquals(listOf(Span(100, 924)), shelves.layers[0].shelves[0].free)
    }

    @Test
    fun `align rounds up to the page alignment`() {
        assertEquals(0, align(0))
        assertEquals(16, align(1))
        assertEquals(16, align(16))
        assertEquals(32, align(17))
    }

    @Test
    fun `placing a quad keeps its ramp and wave on the same texels`() {
        val texture = LineTexture(2, 320, 48, 0, 0, 0, 0, 0)
        val quad = Quad(
            uv = floatArrayOf(10f, 5f, 30f, 25f),
            ramp = floatArrayOf(0.25f, -0.5f, 2f, 0.3f),
            wave = floatArrayOf(0.1f, 1f, Quad.TEXT, 0f),
        )
        val placed = QuadList()
        placed.add(quad)
        texture.place(placed)
        fun lit(q: Quad, u: Float, v: Float) =
            u * q.ramp[0] + v * q.ramp[1] + q.ramp[2] + q.ramp[3] * sin(u * q.wave[0] + q.wave[1])
        val u = 17f
        val v = 9f
        assertTrue(abs(lit(quad, u, v) - lit(placed[0], u + 320f, v + 48f)) < 1e-4f)
        assertArrayEquals(floatArrayOf(330f, 53f, 350f, 73f), placed[0].uv, 0f)
        assertEquals(2f * 4f + 1f, placed[0].wave[2])
    }

    @Test
    fun `placing leaves boxes alone and marks colour glyphs`() {
        val texture = LineTexture(1, 64, 32, 0, 0, 0, 0, 0)
        val box = Quad(uv = floatArrayOf(0f, 0f, 10f, 10f), wave = floatArrayOf(0f, 0f, Quad.BOX, 0f))
        val emoji = Quad(uv = floatArrayOf(0f, 0f, 10f, 10f), wave = floatArrayOf(0f, 0f, Quad.COLOR, 0f))
        val boxCopy = box.copy()
        texture.place(box)
        texture.place(emoji)
        assertEquals(boxCopy, box)
        assertEquals(1f * 4f + 2f, emoji.wave[2])
        assertArrayEquals(floatArrayOf(64f, 32f, 74f, 42f), emoji.uv, 0f)
    }

    @Test
    fun `quad lists reuse their slots`() {
        val list = QuadList(2)
        val first = list.add()
        first.rect[0] = 5f
        list.add(Quad(rect = floatArrayOf(1f, 2f, 3f, 4f)))
        assertEquals(2, list.size)
        list.clear()
        val again = list.add()
        assertTrue(again === first)
        assertEquals(0f, again.rect[0])
        assertEquals(1, list.size)
    }

    @Test
    fun `atlas sizes pack both sides`() {
        val (w, h) = AtlasSize(2048, 512)
        assertEquals(2048, w)
        assertEquals(512, h)
    }
}
