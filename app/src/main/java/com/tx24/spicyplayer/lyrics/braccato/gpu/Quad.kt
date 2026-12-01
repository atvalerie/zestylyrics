package com.tx24.spicyplayer.lyrics.braccato.gpu

import java.nio.FloatBuffer

/**
 * One instanced quad, 24 floats in the order the quad shader's attributes read them: [rect], [uv],
 * [unlit], [lit], [ramp], [wave].
 */
class Quad(
    rect: FloatArray? = null,
    uv: FloatArray? = null,
    unlit: FloatArray? = null,
    lit: FloatArray? = null,
    ramp: FloatArray? = null,
    wave: FloatArray? = null,
) {
    /** x, y, width, height in canvas CSS pixels (in atlas texels while drawn into the atlas). */
    val rect = FloatArray(4)
    /** u0, v0, u1, v1 in texels of the texture. */
    val uv = FloatArray(4)
    /** Premultiplied colour where the ramp is 0. */
    val unlit = FloatArray(4)
    /** Premultiplied colour where the ramp is 1. */
    val lit = FloatArray(4)
    /**
     * How lit each texel is: `clamp(u * ramp[0] + v * ramp[1] + ramp[2] + ramp[3] * sin(u * wave[0] + wave[1]), 0, 1)`
     * for texel (u, v).
     */
    val ramp = FloatArray(4)
    /**
     * `wave[0..2]` as in [ramp]. `wave[2]` is the kind of texel: [TEXT] or [COLOR] while painted, then
     * `layer * 4 + kind` once placed (see [LineTexture.place]), [BLURRED] or [BOX]. `wave[3]` is the
     * mip level read, 0 on the canvas.
     */
    val wave = FloatArray(4)

    init {
        rect?.copyInto(this.rect)
        uv?.copyInto(this.uv)
        unlit?.copyInto(this.unlit)
        lit?.copyInto(this.lit)
        ramp?.copyInto(this.ramp)
        wave?.copyInto(this.wave)
    }

    /** Copies every field of [other] into this one. */
    fun set(other: Quad): Quad {
        other.rect.copyInto(rect)
        other.uv.copyInto(uv)
        other.unlit.copyInto(unlit)
        other.lit.copyInto(lit)
        other.ramp.copyInto(ramp)
        other.wave.copyInto(wave)
        return this
    }

    /** Zeroes every field. */
    fun reset(): Quad {
        rect.fill(0f)
        uv.fill(0f)
        unlit.fill(0f)
        lit.fill(0f)
        ramp.fill(0f)
        wave.fill(0f)
        return this
    }

    fun copy(): Quad = Quad().set(this)

    internal fun writeTo(buffer: FloatBuffer) {
        buffer.put(rect).put(uv).put(unlit).put(lit).put(ramp).put(wave)
    }

    override fun equals(other: Any?): Boolean =
        other is Quad && rect.contentEquals(other.rect) && uv.contentEquals(other.uv) &&
            unlit.contentEquals(other.unlit) && lit.contentEquals(other.lit) &&
            ramp.contentEquals(other.ramp) && wave.contentEquals(other.wave)

    override fun hashCode(): Int {
        var h = rect.contentHashCode()
        for (a in arrayOf(uv, unlit, lit, ramp, wave)) h = h * 31 + a.contentHashCode()
        return h
    }

    override fun toString(): String =
        "Quad(rect=${rect.contentToString()}, uv=${uv.contentToString()}, unlit=${unlit.contentToString()}, " +
            "lit=${lit.contentToString()}, ramp=${ramp.contentToString()}, wave=${wave.contentToString()})"

    companion object {
        /** Coverage, tinted by the quad's colours. */
        const val TEXT = -1f
        /** Texels in their own colours (emoji), scaled by the colours' alpha. */
        const val COLOR = -2f
        /** Reads the blur atlas, in its own colours. */
        const val BLURRED = 3f
        /**
         * No texture: a rounded box filled with `unlit` and bordered inside its edge with `lit`, the
         * border already composited over the fill. Its `uv` runs over the box in device pixels, and
         * `ramp` is its half width, half height, corner radius and border width in those pixels.
         */
        const val BOX = 0f

        const val FLOATS = 24
    }
}

/**
 * A growable list of [Quad]s that keeps its slots: [clear] then [add] reuses the same objects, so a
 * list filled every frame allocates only while it grows.
 */
class QuadList(initialCapacity: Int = 64) {
    private val slots = ArrayList<Quad>(initialCapacity)

    var size = 0
        private set

    val lastIndex: Int get() = size - 1
    val indices: IntRange get() = 0 until size

    fun isEmpty() = size == 0
    fun isNotEmpty() = size != 0

    operator fun get(index: Int): Quad {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("$index of $size")
        return slots[index]
    }

    /** Copies [quad] into the slot at [index]. */
    operator fun set(index: Int, quad: Quad) {
        get(index).set(quad)
    }

    /** The next slot, zeroed. */
    fun add(): Quad {
        if (size == slots.size) slots.add(Quad())
        return slots[size++].reset()
    }

    /** Appends a copy of [quad]; returns the slot it went into. */
    fun add(quad: Quad): Quad {
        if (size == slots.size) slots.add(Quad())
        return slots[size++].set(quad)
    }

    /** A zeroed slot at [index], the quads from there on moved up by one. */
    fun insert(index: Int): Quad {
        if (index < 0 || index > size) throw IndexOutOfBoundsException("$index of $size")
        if (size == slots.size) slots.add(Quad())
        val spare = slots.removeAt(size)
        slots.add(index, spare)
        size++
        return spare.reset()
    }

    /** Appends copies of [other]'s quads in `from until to`. */
    fun addAll(other: QuadList, from: Int = 0, to: Int = other.size) {
        for (i in from until to) add(other[i])
    }

    fun addAll(quads: Iterable<Quad>) {
        for (q in quads) add(q)
    }

    /** Makes this a copy of [other]. */
    fun copyFrom(other: QuadList) {
        clear()
        addAll(other)
    }

    /** Drops the quads from [newSize] on, keeping their slots. */
    fun truncate(newSize: Int) {
        require(newSize in 0..size)
        size = newSize
    }

    fun clear() {
        size = 0
    }

    inline fun forEach(action: (Quad) -> Unit) {
        for (i in 0 until size) action(this[i])
    }

    fun toList(): List<Quad> = List(size) { slots[it].copy() }

    internal fun writeTo(buffer: FloatBuffer) {
        for (i in 0 until size) slots[i].writeTo(buffer)
    }
}

/** One region of the atlas to blur in one direction. */
class BlurRegion(rect: FloatArray? = null, params: FloatArray? = null) {
    /** x, y, width, height in atlas texels, rows counted from the bottom as the framebuffer has them. */
    val rect = FloatArray(4)
    /** Standard deviation in texels, then the direction (filled in per pass), then padding. */
    val params = FloatArray(4)

    init {
        rect?.copyInto(this.rect)
        params?.copyInto(this.params)
    }

    fun set(other: BlurRegion): BlurRegion {
        other.rect.copyInto(rect)
        other.params.copyInto(params)
        return this
    }

    fun reset(): BlurRegion {
        rect.fill(0f)
        params.fill(0f)
        return this
    }

    internal fun writeTo(buffer: FloatBuffer) {
        buffer.put(rect).put(params)
    }

    companion object {
        const val FLOATS = 8
    }
}

/** A growable list of [BlurRegion]s that keeps its slots, like [QuadList]. */
class BlurRegionList(initialCapacity: Int = 16) {
    private val slots = ArrayList<BlurRegion>(initialCapacity)

    var size = 0
        private set

    val indices: IntRange get() = 0 until size

    fun isEmpty() = size == 0

    operator fun get(index: Int): BlurRegion {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("$index of $size")
        return slots[index]
    }

    /** The next slot, zeroed. */
    fun add(): BlurRegion {
        if (size == slots.size) slots.add(BlurRegion())
        return slots[size++].reset()
    }

    fun add(region: BlurRegion): BlurRegion = add().set(region)

    fun clear() {
        size = 0
    }

    inline fun forEach(action: (BlurRegion) -> Unit) {
        for (i in 0 until size) action(this[i])
    }

    internal fun writeTo(buffer: FloatBuffer) {
        for (i in 0 until size) slots[i].writeTo(buffer)
    }
}
