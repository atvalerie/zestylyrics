package com.tx24.spicyplayer.lyrics.braccato.gpu

import android.graphics.Bitmap
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

/** The texture units: the line pages, and the blur atlas. */
private const val PAGES_UNIT = 0
private const val BLUR_UNIT = 1

/**
 * Mip levels kept for the line pages: a blur job reads level log2 of how much it shrinks the line,
 * and coarser than 16 times it reads level 4, which the blur hides.
 */
private const val PAGE_LEVELS = 5
/**
 * The most layers the pages grow to. Past that a line that does not fit is not drawn until others
 * scroll far enough away to be released.
 */
private const val MAX_LAYERS = 16
private const val MIN_PAGE_SIDE = 1024

/** `Globals` in the shaders: the target's size, padded to std140's 16 bytes. */
private const val GLOBALS_FLOATS = 4

private const val TIME_ELAPSED_EXT = 0x88BF
private const val GPU_DISJOINT_EXT = 0x8FBB

/** The largest the atlas grows to, on each side. Regions that do not fit are drawn unblurred. */
const val MAX_ATLAS = 2048

/** A width and height packed in one value, so asking for a size allocates nothing. */
@JvmInline
value class AtlasSize(private val packed: Long) {
    constructor(width: Int, height: Int) : this((width.toLong() shl 32) or (height.toLong() and 0xFFFFFFFFL))

    val width: Int get() = (packed ushr 32).toInt()
    val height: Int get() = packed.toInt()

    operator fun component1() = width
    operator fun component2() = height

    override fun toString() = "AtlasSize(${width}x$height)"
}

/** Pages generations are unique across every [Gpu], so a texture from a lost context frees nothing. */
private val pagesGenerations = AtomicInteger()

private fun nextPowerOfTwo(value: Int): Int =
    if (value <= 1) 1 else Integer.highestOneBit(value - 1) shl 1

/**
 * The GPU side of the lyrics: two shader programs, the line pages rasterized lines live in, and an
 * atlas that blurs are drawn and blurred in.
 *
 * A frame is at most four draws: the blur jobs into the atlas, the two blur passes, and the canvas.
 * Each instance is an axis-aligned quad cut out of a texture: a line in the line pages, whose red
 * channel holds the text's coverage, or a region of the blur atlas.
 *
 * The line pages are one mipmapped array texture. Each line is packed onto a shelf of a layer, with
 * a margin around it so the mip levels the blur jobs read do not bleed in from its neighbours. Quads
 * are painted in the line's own texel coordinates and moved onto its place by [LineTexture.place].
 *
 * Blurs are made each frame: what is to be blurred is drawn into a region of the atlas, scaled down
 * so its standard deviation spans 1.5 to 3 texels (reading the pages' matching mip level); every
 * region is blurred across, then down; and each region is drawn onto the canvas as one quad, scaled
 * back up with bilinear filtering.
 *
 * Created, used and destroyed on one thread with a current GLES 3.0 context. Texture unit 0 holds the
 * line pages and unit 1 the blur atlas. Throws [IllegalStateException] when a shader fails to build.
 */
class Gpu {
    private class Pages(var texture: Int, val shelves: Shelves, val framebuffer: Int, val generation: Int)

    /** Two textures the size of the atlas, blurred from one into the other and back. */
    private class Atlas(val textures: IntArray, val framebuffers: IntArray, val width: Int, val height: Int)

    /** A uniform buffer holding one target's `Globals`, and the size it was last written with. */
    private class Globals(val buffer: Int) {
        var width = 0f
        var height = 0f
    }

    /** An instance buffer with a vertex array pointing the quad attributes at it, once. */
    private class InstanceStream(val vao: Int, val buffer: Int) {
        var capacity = 0
    }

    /** GPU time per frame, when profiling. Results arrive a few frames late, so queries are kept in flight. */
    private class Timer {
        val pending = ArrayDeque<Int>()
        var active = 0
        /** Exponential average of GPU milliseconds per frame. */
        var averageMs = 0.0
        /** Each frame's GPU milliseconds, until taken. */
        var samples = FloatArray(64)
        var sampleCount = 0
    }

    private val ids = IntArray(1)
    /** Reused for every upload of quads and regions; grown when a frame needs more. */
    private var floats: FloatBuffer = directFloats(256 * Quad.FLOATS)
    private val globalsData: FloatBuffer = directFloats(GLOBALS_FLOATS)
    /** Reused for every line's pixels. */
    private var pixels: ByteBuffer? = null

    private val program: Int
    private val fadeProgram: Int
    private val fadeStops: Int
    private val fadeHeight: Int
    /** The edge fade's stops as fractions of the height from the top, or null for none. */
    private var edgeFade: FloatArray? = null
    private val jobs: InstanceStream
    private val canvas: InstanceStream
    private val blurProgram: Int
    private val corners: Int
    private val blurVao: Int
    private val blurInstances: Int
    private var blurCapacity = 0
    private val canvasGlobals: Globals
    private val atlasGlobals: Globals
    /** The canvas's size in device pixels, for the viewport. */
    private var canvasWidthPx = 1
    private var canvasHeightPx = 1
    private var pages: Pages? = null
    /**
     * The size a line needed that the pages could not hold: the renderer resets them before the
     * next frame, at least this large.
     */
    private var pagesWanted: IntArray? = null
    private var atlas: Atlas? = null
    /** Bound to the blur unit while there is no atlas, so the unit is never empty. */
    private val empty: Int
    /** Whether the atlas can be half floats, so faint glows do not band. */
    private var halfFloat: Boolean
    private val maxTextureSize: Int
    private val extensions: Set<String>
    private var timer: Timer? = null

    init {
        program = link(Shaders.QUAD_VERTEX, Shaders.QUAD_FRAGMENT)
        bindResources(program, arrayOf(Shaders.LINE_PAGES to PAGES_UNIT, Shaders.BLUR_ATLAS to BLUR_UNIT))
        blurProgram = link(Shaders.BLUR_VERTEX, Shaders.BLUR_FRAGMENT)
        bindResources(blurProgram, arrayOf(Shaders.BLUR_SOURCE to BLUR_UNIT))
        fadeProgram = link(Shaders.FADE_VERTEX, Shaders.FADE_FRAGMENT)
        fadeStops = GLES30.glGetUniformLocation(fadeProgram, "uStops")
        fadeHeight = GLES30.glGetUniformLocation(fadeProgram, "uHeight")
        canvasGlobals = Globals(uniformBuffer())
        atlasGlobals = Globals(uniformBuffer())

        corners = genBuffer()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, corners)
        val cornerData = directFloats(8).apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 8 * 4, cornerData, GLES30.GL_STATIC_DRAW)
        jobs = instanceStream()
        canvas = instanceStream()
        blurInstances = genBuffer()
        blurVao = vertexArray(blurInstances)
        instanceAttributes(BlurRegion.FLOATS, 2)
        GLES30.glBindVertexArray(0)

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        extensions = (GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: "").split(' ').filter { it.isNotEmpty() }.toSet()
        halfFloat = "GL_EXT_color_buffer_float" in extensions
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, ids, 0)
        maxTextureSize = if (ids[0] > 0) ids[0] else 4096

        empty = genTexture()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + BLUR_UNIT)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, empty)
        val clear = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, clear,
        )
    }

    /** Sets the canvas's size: [cssWidth] x [cssHeight] CSS pixels at [dpr] device pixels each. */
    fun resize(cssWidth: Float, cssHeight: Float, dpr: Float) {
        canvasWidthPx = Math.round(cssWidth * dpr).coerceAtLeast(1)
        canvasHeightPx = Math.round(cssHeight * dpr).coerceAtLeast(1)
        writeGlobals(canvasGlobals, cssWidth.coerceAtLeast(1f), cssHeight.coerceAtLeast(1f))
    }

    /**
     * Copies a rasterized line (ARGB_8888, premultiplied, top row first) into the pages. Null when
     * it does not fit: too large for the pages, which [needsPageReset] then reports, or no room left.
     */
    fun uploadLine(source: Bitmap): LineTexture? {
        val width = source.width
        val height = source.height
        val heldWidth = align(width + PAGE_ALIGN)
        val heldHeight = align(height + PAGE_ALIGN)
        if (pages == null) {
            // Wide enough for any line of this canvas, and a few lines tall.
            val wanted = pagesWanted ?: IntArray(2)
            pagesWanted = null
            val pageWidth = pageSide(maxOf(heldWidth, wanted[0], canvasWidthPx * 5 / 4))
            val pageHeight = pageSide(maxOf(heldHeight, wanted[1]))
            pages = createPages(pageWidth, pageHeight)
        }
        val shelves = pages!!.shelves
        if (heldWidth > shelves.width || heldHeight > shelves.height) {
            if (heldWidth <= maxTextureSize && heldHeight <= maxTextureSize) {
                pagesWanted = intArrayOf(maxOf(heldWidth, shelves.width), maxOf(heldHeight, shelves.height))
            }
            return null
        }
        val slot = shelves.allocate(heldWidth, heldHeight)
            ?: if (growPages()) shelves.allocate(heldWidth, heldHeight) ?: return null else return null
        val (layer, x, y) = slot
        val pages = pages!!
        // The space may hold a line released earlier; its margin must be empty.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, pages.framebuffer)
        GLES30.glFramebufferTextureLayer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, pages.texture, 0, layer)
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        GLES30.glScissor(x, y, heldWidth, heldHeight)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + PAGES_UNIT)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, pages.texture)
        // Rows go up in the order the bitmap holds them, its top row at v = y.
        val bitmap = if (source.config == Bitmap.Config.ARGB_8888) source else source.copy(Bitmap.Config.ARGB_8888, false)
        val rowLength = bitmap.rowBytes / 4
        val data = pixelsOf(bitmap)
        if (bitmap !== source) bitmap.recycle()
        if (rowLength != width) GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, rowLength)
        GLES30.glTexSubImage3D(
            GLES30.GL_TEXTURE_2D_ARRAY, 0, x, y, layer, width, height, 1,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, data,
        )
        if (rowLength != width) GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
        // Read when the line is drawn into the blur atlas at a fraction of its size.
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
        return LineTexture(layer, x, y, heldWidth, heldHeight, pages.generation, width, height)
    }

    fun release(texture: LineTexture) {
        val pages = pages ?: return
        if (pages.generation == texture.generation) {
            pages.shelves.free(texture.layer, texture.x, texture.y, texture.heldWidth)
        }
    }

    /**
     * Whether a line was too large for the pages. The renderer then releases every line and calls
     * [resetPages], and the lines are drawn again into larger ones.
     */
    fun needsPageReset(): Boolean = pagesWanted != null

    fun resetPages() {
        val pages = pages ?: return
        this.pages = null
        deleteTexture(pages.texture)
        deleteFramebuffer(pages.framebuffer)
    }

    /** The bytes the line pages take, mip levels included. */
    fun pageBytes(): Long {
        val shelves = pages?.shelves ?: return 0
        return shelves.width.toLong() * shelves.height * 4 * shelves.layers.size * 4 / 3
    }

    private fun pageSide(atLeast: Int): Int = minOf(align(maxOf(atLeast, MIN_PAGE_SIDE)), maxTextureSize)

    /** An array texture for the pages, [layers] deep, with its mip levels, bound to the pages unit. */
    private fun pageTexture(width: Int, height: Int, layers: Int): Int {
        val texture = genTexture()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + PAGES_UNIT)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texture)
        GLES30.glTexStorage3D(GLES30.GL_TEXTURE_2D_ARRAY, PAGE_LEVELS, GLES30.GL_RGBA8, width, height, layers)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return texture
    }

    private fun createPages(width: Int, height: Int): Pages {
        val texture = pageTexture(width, height, 1)
        GLES30.glGenFramebuffers(1, ids, 0)
        return Pages(texture, Shelves(width, height, 1), ids[0], pagesGenerations.incrementAndGet())
    }

    /** Doubles the pages' layers, keeping every line where it is. */
    private fun growPages(): Boolean {
        val pages = pages ?: return false
        val width = pages.shelves.width
        val height = pages.shelves.height
        val count = pages.shelves.layers.size
        if (count >= MAX_LAYERS) return false
        val grownCount = minOf(count * 2, MAX_LAYERS)
        val grown = pageTexture(width, height, grownCount)
        // Layer by layer, read from the old texture into the new one, which pageTexture left bound.
        // The mip levels follow with the next upload's glGenerateMipmap.
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, pages.framebuffer)
        for (layer in 0 until count) {
            GLES30.glFramebufferTextureLayer(
                GLES30.GL_READ_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, pages.texture, 0, layer,
            )
            GLES30.glCopyTexSubImage3D(GLES30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, layer, 0, 0, width, height)
        }
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 0)
        deleteTexture(pages.texture)
        pages.texture = grown
        pages.shelves.addLayers(grownCount - count)
        return true
    }

    /** Turns GPU timing on or off. Returns whether the GPU can be timed at all. */
    fun setProfiling(on: Boolean): Boolean {
        if (!on) {
            timer?.let { dropTimer(it) }
            timer = null
            return true
        }
        val supported = "GL_EXT_disjoint_timer_query" in extensions
        if (supported && timer == null) timer = Timer()
        return supported
    }

    /** The GPU milliseconds of each frame timed since the last call. */
    fun takeGpuSamples(): FloatArray {
        val timer = timer ?: return FloatArray(0)
        val taken = timer.samples.copyOf(timer.sampleCount)
        timer.sampleCount = 0
        return taken
    }

    /** Average GPU milliseconds per frame, while profiling. */
    fun gpuMs(): Double? = timer?.averageMs

    private fun pollTimer() {
        val timer = timer ?: return
        GLES30.glGetIntegerv(GPU_DISJOINT_EXT, ids, 0)
        val disjoint = ids[0] != 0
        while (timer.pending.isNotEmpty()) {
            val query = timer.pending.peekFirst()!!
            GLES30.glGetQueryObjectuiv(query, GLES30.GL_QUERY_RESULT_AVAILABLE, ids, 0)
            if (ids[0] == 0) break
            timer.pending.pollFirst()
            if (!disjoint) {
                GLES30.glGetQueryObjectuiv(query, GLES30.GL_QUERY_RESULT, ids, 0)
                val ms = (ids[0].toLong() and 0xFFFFFFFFL) / 1e6
                timer.averageMs = timer.averageMs * 0.9 + ms * 0.1
                if (timer.sampleCount < 1 shl 16) {
                    if (timer.sampleCount == timer.samples.size) timer.samples = timer.samples.copyOf(timer.samples.size * 2)
                    timer.samples[timer.sampleCount++] = ms.toFloat()
                }
            }
            ids[0] = query
            GLES30.glDeleteQueries(1, ids, 0)
        }
        if (timer.pending.size < 8) {
            GLES30.glGenQueries(1, ids, 0)
            if (ids[0] != 0) {
                GLES30.glBeginQuery(TIME_ELAPSED_EXT, ids[0])
                timer.active = ids[0]
            }
        }
    }

    private fun dropTimer(timer: Timer) {
        if (timer.active != 0) GLES30.glEndQuery(TIME_ELAPSED_EXT)
        val all = timer.pending.toIntArray() + if (timer.active != 0) intArrayOf(timer.active) else IntArray(0)
        if (all.isNotEmpty()) GLES30.glDeleteQueries(all.size, all, 0)
    }

    /** Starts a frame. */
    fun begin() {
        pollTimer()
    }

    /** Ends the frame's GPU timing, if any. */
    fun end() {
        val timer = timer ?: return
        if (timer.active != 0) {
            GLES30.glEndQuery(TIME_ELAPSED_EXT)
            timer.pending.addLast(timer.active)
            timer.active = 0
        }
    }

    /** The atlas size that holds [width] x [height] texels, never smaller than it already is. */
    fun atlasSizeFor(width: Int, height: Int): AtlasSize {
        val w0 = atlas?.width ?: 256
        val h0 = atlas?.height ?: 256
        return AtlasSize(
            minOf(maxOf(w0, nextPowerOfTwo(width)), MAX_ATLAS),
            minOf(maxOf(h0, nextPowerOfTwo(height)), MAX_ATLAS),
        )
    }

    /**
     * Draws the blur jobs' [quads] into the atlas, sized at least [width] x [height], and blurs
     * [regions] of it. Sets the regions' direction params as it goes.
     */
    fun drawJobs(quads: QuadList, regions: BlurRegionList, width: Int, height: Int) {
        val pages = pages
        if (quads.isEmpty() || regions.isEmpty() || pages == null) return
        val (atlasWidth, atlasHeight) = atlasSizeFor(width, height)
        val current = atlas
        val atlas = if (current != null && current.width == atlasWidth && current.height == atlasHeight) {
            current
        } else {
            if (current != null) {
                this.atlas = null
                deleteAtlas(current)
            }
            (createAtlas(atlasWidth, atlasHeight) ?: return).also { this.atlas = it }
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, atlas.framebuffers[0])
        GLES30.glViewport(0, 0, atlasWidth, atlasHeight)
        writeGlobals(atlasGlobals, atlasWidth.toFloat(), atlasHeight.toFloat())
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, Shaders.GLOBALS_BINDING, atlasGlobals.buffer)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glUseProgram(program)
        GLES30.glBindVertexArray(jobs.vao)
        uploadQuads(jobs, quads)
        // The blur unit must not hold the texture being drawn into, though no job reads it.
        bindUnits(pages.texture, atlas.textures[1])
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, quads.size)
        blur(atlas, regions)
    }

    private fun createAtlas(width: Int, height: Int): Atlas? {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + BLUR_UNIT)
        val textures = IntArray(2)
        val framebuffers = IntArray(2)
        for (i in 0..1) {
            textures[i] = genTexture()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[i])
            if (halfFloat) {
                GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, width, height, 0,
                    GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null,
                )
            } else {
                GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, width, height, 0,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
                )
            }
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glGenFramebuffers(1, ids, 0)
            framebuffers[i] = ids[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffers[i])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, textures[i], 0,
            )
        }
        var complete = true
        for (framebuffer in framebuffers) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) complete = false
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val made = Atlas(textures, framebuffers, width, height)
        if (complete) return made
        deleteAtlas(made)
        // Some drivers list the extension yet cannot draw into half floats: 8 bits then.
        if (halfFloat) {
            halfFloat = false
            return createAtlas(width, height)
        }
        return null
    }

    private fun deleteAtlas(atlas: Atlas) {
        GLES30.glDeleteTextures(2, atlas.textures, 0)
        GLES30.glDeleteFramebuffers(2, atlas.framebuffers, 0)
    }

    /**
     * Blurs every region of the atlas across, then down. The result is back in the first texture,
     * where the canvas reads it.
     */
    private fun blur(atlas: Atlas, regions: BlurRegionList) {
        GLES30.glUseProgram(blurProgram)
        GLES30.glBindVertexArray(blurVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, blurInstances)
        val count = regions.size
        if (count > blurCapacity) {
            blurCapacity = maxOf(nextPowerOfTwo(count), 32)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, blurCapacity * BlurRegion.FLOATS * 4, null, GLES30.GL_DYNAMIC_DRAW)
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + BLUR_UNIT)
        for (pass in 0..1) {
            val from = pass
            val to = 1 - pass
            for (i in 0 until count) {
                val params = regions[i].params
                params[1] = if (pass == 0) 1f else 0f
                params[2] = if (pass == 0) 0f else 1f
            }
            val data = floatsFor(count * BlurRegion.FLOATS)
            regions.writeTo(data)
            data.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, count * BlurRegion.FLOATS * 4, data)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, atlas.framebuffers[to])
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlas.textures[from])
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
        }
        GLES30.glEnable(GLES30.GL_BLEND)
    }

    /** Clears the canvas and draws [quads] onto it; with none, only clears it. */
    fun drawCanvas(quads: QuadList? = null) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, canvasWidthPx, canvasHeightPx)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val pages = pages ?: return
        if (quads == null || quads.isEmpty()) return
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, Shaders.GLOBALS_BINDING, canvasGlobals.buffer)
        GLES30.glUseProgram(program)
        GLES30.glBindVertexArray(canvas.vao)
        uploadQuads(canvas, quads)
        bindUnits(pages.texture, atlas?.textures?.get(0) ?: empty)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, quads.size)
        drawEdgeFade()
    }

    /**
     * Fades the canvas out toward its top and bottom edges: transparent above [outerTop], opaque from
     * [innerTop] to [innerBottom], transparent below [outerBottom], all fractions of the height. Null
     * stops it.
     */
    fun setEdgeFade(stops: FloatArray?) {
        edgeFade = stops?.copyOf()
    }

    private fun drawEdgeFade() {
        val stops = edgeFade ?: return
        val h = canvasHeightPx.toFloat()
        GLES30.glUseProgram(fadeProgram)
        GLES30.glUniform4f(fadeStops, stops[0] * h, stops[1] * h, stops[2] * h, stops[3] * h)
        GLES30.glUniform1f(fadeHeight, h)
        GLES30.glBindVertexArray(0)
        GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_SRC_ALPHA)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    /**
     * Deletes every GL object. Only while the context is still current; a lost context took them
     * with it, and the [Gpu] is just dropped.
     */
    fun destroy() {
        timer?.let { dropTimer(it) }
        timer = null
        resetPages()
        atlas?.let { deleteAtlas(it) }
        atlas = null
        GLES30.glDeleteProgram(program)
        GLES30.glDeleteProgram(blurProgram)
        GLES30.glDeleteProgram(fadeProgram)
        GLES30.glDeleteVertexArrays(3, intArrayOf(jobs.vao, canvas.vao, blurVao), 0)
        GLES30.glDeleteBuffers(
            6, intArrayOf(jobs.buffer, canvas.buffer, blurInstances, corners, canvasGlobals.buffer, atlasGlobals.buffer), 0,
        )
        deleteTexture(empty)
    }

    private fun bindUnits(pages: Int, blur: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + PAGES_UNIT)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, pages)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + BLUR_UNIT)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, blur)
    }

    /** Uploads a draw's quads into its instance buffer, which its vertex array already reads. */
    private fun uploadQuads(stream: InstanceStream, quads: QuadList) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, stream.buffer)
        if (quads.size > stream.capacity) {
            stream.capacity = maxOf(nextPowerOfTwo(quads.size), 256)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, stream.capacity * Quad.FLOATS * 4, null, GLES30.GL_DYNAMIC_DRAW)
        }
        val data = floatsFor(quads.size * Quad.FLOATS)
        quads.writeTo(data)
        data.position(0)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, quads.size * Quad.FLOATS * 4, data)
    }

    /** The shared upload buffer, cleared, holding at least [count] floats. */
    private fun floatsFor(count: Int): FloatBuffer {
        if (floats.capacity() < count) floats = directFloats(nextPowerOfTwo(count))
        floats.clear()
        return floats
    }

    /** [bitmap]'s pixels in the shared pixel buffer, rows as the bitmap lays them out. */
    private fun pixelsOf(bitmap: Bitmap): ByteBuffer {
        val bytes = bitmap.rowBytes * bitmap.height
        val buffer = pixels?.takeIf { it.capacity() >= bytes }
            ?: ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).also { pixels = it }
        buffer.clear()
        bitmap.copyPixelsToBuffer(buffer)
        buffer.position(0)
        return buffer
    }

    /** Writes a target's size into its `Globals`, when it changed. */
    private fun writeGlobals(globals: Globals, width: Float, height: Float) {
        if (globals.width == width && globals.height == height) return
        globals.width = width
        globals.height = height
        globalsData.clear()
        globalsData.put(width).put(height).put(0f).put(0f)
        globalsData.position(0)
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, globals.buffer)
        GLES30.glBufferSubData(GLES30.GL_UNIFORM_BUFFER, 0, GLOBALS_FLOATS * 4, globalsData)
    }

    private fun uniformBuffer(): Int {
        val buffer = genBuffer()
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, buffer)
        GLES30.glBufferData(GLES30.GL_UNIFORM_BUFFER, GLOBALS_FLOATS * 4, null, GLES30.GL_DYNAMIC_DRAW)
        return buffer
    }

    /** A vertex array reading the shared corner at location 0, with [instances] bound for what follows. */
    private fun vertexArray(instances: Int): Int {
        GLES30.glGenVertexArrays(1, ids, 0)
        val vao = ids[0]
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, corners)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instances)
        return vao
    }

    /** Points locations 1 to [count] at consecutive vec4s of the bound instance buffer, one per instance. */
    private fun instanceAttributes(strideFloats: Int, count: Int) {
        for (i in 0 until count) {
            val location = i + 1
            GLES30.glEnableVertexAttribArray(location)
            GLES30.glVertexAttribPointer(location, 4, GLES30.GL_FLOAT, false, strideFloats * 4, i * 4 * 4)
            GLES30.glVertexAttribDivisor(location, 1)
        }
    }

    private fun instanceStream(): InstanceStream {
        val buffer = genBuffer()
        val vao = vertexArray(buffer)
        instanceAttributes(Quad.FLOATS, 6)
        return InstanceStream(vao, buffer)
    }

    /** Points a program's samplers at their units and its `Globals` block at its binding. */
    private fun bindResources(program: Int, samplers: Array<Pair<String, Int>>) {
        GLES30.glUseProgram(program)
        for ((name, unit) in samplers) {
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, name), unit)
        }
        val index = GLES30.glGetUniformBlockIndex(program, Shaders.GLOBALS_BLOCK)
        if (index != GLES30.GL_INVALID_INDEX) GLES30.glUniformBlockBinding(program, index, Shaders.GLOBALS_BINDING)
    }

    private fun genBuffer(): Int {
        GLES30.glGenBuffers(1, ids, 0)
        return ids[0]
    }

    private fun genTexture(): Int {
        GLES30.glGenTextures(1, ids, 0)
        return ids[0]
    }

    private fun deleteTexture(texture: Int) {
        ids[0] = texture
        GLES30.glDeleteTextures(1, ids, 0)
    }

    private fun deleteFramebuffer(framebuffer: Int) {
        ids[0] = framebuffer
        GLES30.glDeleteFramebuffers(1, ids, 0)
    }

    private fun compile(kind: Int, source: String): Int {
        val shader = GLES30.glCreateShader(kind)
        check(shader != 0) { "no shader" }
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ids, 0)
        if (ids[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("shader: $log")
        }
        return shader
    }

    private fun link(vertex: String, fragment: String): Int {
        val program = GLES30.glCreateProgram()
        check(program != 0) { "no program" }
        val vs = compile(GLES30.GL_VERTEX_SHADER, vertex)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragment)
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        // The program keeps them; they go when it does.
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ids, 0)
        if (ids[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(program)
            GLES30.glDeleteProgram(program)
            throw IllegalStateException("link: $log")
        }
        return program
    }
}

private fun directFloats(count: Int): FloatBuffer =
    ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
