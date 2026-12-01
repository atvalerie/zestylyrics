package com.tx24.spicyplayer.lyrics.braccato.gpu

/**
 * Lines are placed on multiples of this many texels and keep at least this much empty margin to
 * their neighbours, so a mip level up to `PAGE_LEVELS - 1` (16 texels a texel) reads only the
 * line's own texels.
 */
internal const val PAGE_ALIGN = 16

internal fun align(value: Int): Int = (value + PAGE_ALIGN - 1) / PAGE_ALIGN * PAGE_ALIGN

/** Where a rasterized line sits in the line pages. */
class LineTexture internal constructor(
    internal val layer: Int,
    internal val x: Int,
    internal val y: Int,
    /** The space it holds, margin included. */
    internal val heldWidth: Int,
    internal val heldHeight: Int,
    /** The pages it was placed in; a reset makes new ones. */
    internal val generation: Int,
    val width: Int,
    val height: Int,
) {
    /**
     * Moves quads painted in the line's own texel coordinates onto its place in the pages, and
     * marks which layer and kind of texel they read.
     */
    fun place(quads: QuadList, from: Int = 0, to: Int = quads.size) {
        for (i in from until to) place(quads[i])
    }

    fun place(q: Quad) {
        if (q.wave[2] == Quad.BOX) return
        val x = x.toFloat()
        val y = y.toFloat()
        q.uv[0] += x
        q.uv[2] += x
        q.uv[1] += y
        q.uv[3] += y
        // The ramp and the wave are in the line's texels; they move with it.
        q.ramp[2] -= x * q.ramp[0] + y * q.ramp[1]
        q.wave[1] -= x * q.wave[0]
        val kind = if (q.wave[2] == Quad.COLOR) 2f else 1f
        q.wave[2] = layer.toFloat() * 4f + kind
    }
}

/** A span of a shelf: x and width. */
internal data class Span(var x: Int, var width: Int)

/** Where [Shelves.allocate] put something. */
internal data class ShelfSlot(val layer: Int, val x: Int, val y: Int)

/** A row of a layer, holding lines of about its height, with the spans still free on it. */
internal class Shelf(val y: Int, val height: Int, val free: MutableList<Span>)

internal class ShelfLayer {
    val shelves = ArrayList<Shelf>()
    /** Where the next shelf would start. */
    var top = 0
}

/**
 * Where lines go in the pages' layers: shelves of rows, lines side by side on them. Only
 * bookkeeping; the GPU side holds the texture.
 */
internal class Shelves(val width: Int, val height: Int, layers: Int) {
    val layers = ArrayList<ShelfLayer>()

    init {
        addLayers(layers)
    }

    fun addLayers(count: Int) {
        repeat(count) { layers.add(ShelfLayer()) }
    }

    /** Finds space [w] x [h], margin included, on the first shelf that suits it or a new one. */
    fun allocate(w: Int, h: Int): ShelfSlot? {
        for ((index, layer) in layers.withIndex()) {
            for (shelf in layer.shelves) {
                // A shelf much taller than the line would waste most of what it takes.
                if (shelf.height < h || shelf.height > h + h / 2) continue
                val span = shelf.free.firstOrNull { it.width >= w } ?: continue
                val x = span.x
                span.x += w
                span.width -= w
                shelf.free.removeAll { it.width <= 0 }
                return ShelfSlot(index, x, shelf.y)
            }
        }
        for ((index, layer) in layers.withIndex()) {
            if (layer.top + h <= height) {
                val y = layer.top
                layer.top += h
                val free = if (w < width) mutableListOf(Span(w, width - w)) else mutableListOf()
                layer.shelves.add(Shelf(y, h, free))
                return ShelfSlot(index, 0, y)
            }
        }
        return null
    }

    /** Gives back the space at ([layer], [x], [y]), [w] wide. */
    fun free(layer: Int, x: Int, y: Int, w: Int) {
        val l = layers.getOrNull(layer) ?: return
        val shelf = l.shelves.firstOrNull { it.y == y } ?: return
        val free = shelf.free
        var at = 0
        while (at < free.size && free[at].x < x) at++
        free.add(at, Span(x, w))
        // Merge with the spans either side.
        if (at + 1 < free.size && free[at].x + free[at].width == free[at + 1].x) {
            free[at].width += free[at + 1].width
            free.removeAt(at + 1)
        }
        if (at > 0 && free[at - 1].x + free[at - 1].width == free[at].x) {
            free[at - 1].width += free[at].width
            free.removeAt(at)
        }
        // Empty shelves at the top of the layer give their rows back.
        while (true) {
            val last = l.shelves.lastOrNull() ?: break
            if (last.free.size != 1 || last.free[0].x != 0 || last.free[0].width != width) break
            l.shelves.removeAt(l.shelves.lastIndex)
            l.top = last.y
        }
    }
}
