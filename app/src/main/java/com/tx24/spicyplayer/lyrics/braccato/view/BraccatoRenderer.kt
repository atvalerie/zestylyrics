package com.tx24.spicyplayer.lyrics.braccato.view

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.tx24.spicyplayer.lyrics.braccato.BraccatoFont
import com.tx24.spicyplayer.lyrics.braccato.BraccatoOptions
import com.tx24.spicyplayer.lyrics.braccato.core.AutoScroll
import com.tx24.spicyplayer.lyrics.braccato.core.Clock
import com.tx24.spicyplayer.lyrics.braccato.core.Curve
import com.tx24.spicyplayer.lyrics.braccato.core.Decorations
import com.tx24.spicyplayer.lyrics.braccato.core.Hung
import com.tx24.spicyplayer.lyrics.braccato.core.Line
import com.tx24.spicyplayer.lyrics.braccato.core.Lyric
import com.tx24.spicyplayer.lyrics.braccato.core.LyricPart
import com.tx24.spicyplayer.lyrics.braccato.core.LyricsOptions
import com.tx24.spicyplayer.lyrics.braccato.core.Plan
import com.tx24.spicyplayer.lyrics.braccato.core.ScrollLine
import com.tx24.spicyplayer.lyrics.braccato.core.ScrollParams
import com.tx24.spicyplayer.lyrics.braccato.core.Side
import com.tx24.spicyplayer.lyrics.braccato.core.Song
import com.tx24.spicyplayer.lyrics.braccato.core.Stage
import com.tx24.spicyplayer.lyrics.braccato.core.SyncType
import com.tx24.spicyplayer.lyrics.braccato.core.Viewport
import com.tx24.spicyplayer.lyrics.braccato.core.buildSong
import com.tx24.spicyplayer.lyrics.braccato.core.carryHung
import com.tx24.spicyplayer.lyrics.braccato.core.matchLines
import com.tx24.spicyplayer.lyrics.braccato.core.offset
import com.tx24.spicyplayer.lyrics.braccato.core.pixelShift
import com.tx24.spicyplayer.lyrics.braccato.core.startGlides
import com.tx24.spicyplayer.lyrics.braccato.css.CssEnv
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.gpu.BlurRegionList
import com.tx24.spicyplayer.lyrics.braccato.gpu.BraccatoSurface
import com.tx24.spicyplayer.lyrics.braccato.gpu.Gpu
import com.tx24.spicyplayer.lyrics.braccato.gpu.LineTexture
import com.tx24.spicyplayer.lyrics.braccato.gpu.MAX_ATLAS
import com.tx24.spicyplayer.lyrics.braccato.gpu.Quad
import com.tx24.spicyplayer.lyrics.braccato.gpu.QuadList
import com.tx24.spicyplayer.lyrics.braccato.layout.AndroidFonts
import com.tx24.spicyplayer.lyrics.braccato.layout.BuiltInStyles
import com.tx24.spicyplayer.lyrics.braccato.layout.Layout
import com.tx24.spicyplayer.lyrics.braccato.layout.LayoutDom
import com.tx24.spicyplayer.lyrics.braccato.layout.LineDom
import com.tx24.spicyplayer.lyrics.braccato.layout.LineLayout
import com.tx24.spicyplayer.lyrics.braccato.layout.LoadedFont
import com.tx24.spicyplayer.lyrics.braccato.layout.Measured
import com.tx24.spicyplayer.lyrics.braccato.layout.Owner
import com.tx24.spicyplayer.lyrics.braccato.layout.Rasterizer
import com.tx24.spicyplayer.lyrics.braccato.paint.BlurList
import com.tx24.spicyplayer.lyrics.braccato.paint.Moment
import com.tx24.spicyplayer.lyrics.braccato.paint.Phase
import com.tx24.spicyplayer.lyrics.braccato.paint.exitMs
import com.tx24.spicyplayer.lyrics.braccato.paint.paintLine
import com.tx24.spicyplayer.lyrics.braccato.theme.CommentSettings
import com.tx24.spicyplayer.lyrics.braccato.theme.LineLook
import com.tx24.spicyplayer.lyrics.braccato.theme.Theme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import com.tx24.spicyplayer.lyrics.braccato.paint.Placement as LinePlacement

/** A blur narrower than this many device pixels is not worth blurring: drawn as it is. */
private const val MIN_BLUR_PX = 1f
/** How far in from each side the lyric text starts, as a fraction of the view's width. */
internal const val SIDE_EDGE = 0.05f
/** Lines are built this far ahead of their time while playing. */
private const val PREPARE_S = 2f
/** Lines this many viewports away are rasterized ahead, and dropped beyond the second number. */
private const val PREFETCH_VIEWPORTS = 1f
private const val EVICT_VIEWPORTS = 3f
/** At most this many lines are rasterized ahead of need in one frame. */
private const val PREFETCH_PER_FRAME = 2
/** How long lines take to slide to where a swap or a new decoration moved them. */
private const val SETTLE_MS = 350.0
/** The blur atlas's row width, in texels. */
private const val ROW_WIDTH = 1024f
private const val TAG = "BraccatoRenderer"

/** Offsets and options the app passes with the clock. Offsets in seconds. */
data class TickOptions(
    val lyricOffsetS: Double = 0.0,
    val globalOffsetS: Double = 0.0,
    /** Subtracted for richsync and for line-synced lyrics respectively, on top of the two above. */
    val richsyncTrimS: Double = 0.0,
    val lineTrimS: Double = 0.0,
    val rate: Double = 1.0,
    val smoothScroll: Boolean = true,
    /** Unsynced lyrics drift down the page while the song plays. */
    val passiveScroll: Boolean = false,
)

/** What a line carries from frame to frame. */
private class LineState {
    var phase: Phase = Phase.Idle
    /** Scroll glides still running on the line, added together. */
    val curves: MutableList<Curve> = ArrayList(2)
    var texture: LineTexture? = null
    /** The line's layout has nothing to rasterize, so it has no texture to wait for. */
    var inkless = false
    /** When the line's translation or romanization appeared, which their entry runs from. */
    var decoratedMs = 0.0
    /** How far the line has eased toward the theme's hover look, 0 to 1. */
    val hover = Tween()
    /** How far the line has eased to the theme's browsing opacity, 0 to 1. */
    val browse = Tween()
    /** Whether the line is being sung, which `brs-sung` on its layout line says. */
    var sung = false

    fun glideOffset(nowMs: Double): Float {
        var sum = 0f
        for (i in curves.indices) sum += curves[i].value(nowMs)
        return sum
    }
}

/**
 * What the lines looked like before a rebuild, so the measurement after it can keep the textures
 * of lines that did not change and slide the ones that moved.
 */
private class Prior(
    /** The layout each line had, by its new index; null for a line that is new. */
    val layouts: List<LineLayout?>,
    val credits: LineLayout?,
    /** The scroll position the layouts were seen at. */
    val scrollTop: Float,
    /** Whether lines that moved slide to their new places, holding the one being followed still. */
    val settle: Boolean,
)

/** A start time set on a built line or part, which outlives a rebuild of the same lyrics. */
private class TimeOverride(val line: Int, val part: Int?, val startS: Float)

/** Something drawn blurred this frame, and where [BraccatoRenderer.submit] packed it in the atlas. */
private class BlurJob {
    val quads = QuadList(32)
    /** Standard deviation in CSS pixels. */
    var sigma = 0f
    /** Which canvas quad is its composite. */
    var composite = 0
    var placed = false
    var atlasX = 0f
    var atlasY = 0f
    var scale = 1f
    var regionX = 0f
    var regionY = 0f
    var regionW = 0f
    var regionH = 0f
}

/**
 * The lyrics view: the song, a hidden layout DOM the theme cascades onto, the scroll position and
 * every line's state, drawn with [Gpu] on a [BraccatoSurface].
 *
 * Every public member runs on the surface's GL thread only; other threads hand work over with
 * [BraccatoSurface.post]. Times are milliseconds on the monotonic clock the frames use
 * (`System.nanoTime() / 1e6`, the same as `SystemClock.uptimeMillis()`). Positions are CSS px:
 * device px divided by [dpr].
 */
class BraccatoRenderer(
    context: Context,
    dpr: Float,
    private val now: () -> Double = { System.nanoTime() / 1e6 },
) : BraccatoSurface.Callbacks {
    private val fonts = AndroidFonts(context.applicationContext)
    private val raster = Rasterizer(fonts)
    private var gpu: Gpu? = null
    private var destroyed = false
    private var edgeFade: FloatArray? = null

    private val root = Element("html")
    private val host = root.child("div", "brs-host")
    private val container = host.child("div", "blyrics-container ${BuiltInStyles.LAYOUT_CLASS}")
    private var engine: StyleEngine
    /** The DOM changed since the engine last cascaded it. */
    private var styleDirty = false

    private var options = BraccatoOptions()
    private var themeCss: String = options.stylesheet()
    private var settings = CommentSettings.parse(themeCss)
    private var theme: Theme
    private var lineEffectsEmpty = true
    private var rootFontPx = 16f

    private var lyrics: List<Lyric> = emptyList()
    /** Decorations hung on each line by the app, by line. */
    private var hung: MutableList<Hung> = ArrayList()
    private val timeOverrides = ArrayList<TimeOverride>()
    private var lyricsOptions = LyricsOptions()
    private var decorations = Decorations(translations = true, romanizations = true)

    private var song: Song? = null
    private var dom: LayoutDom? = null
    private var measured: Measured? = null
    /** The container's height, its paddings included. */
    private var contentHeight = 0f
    private var lines: MutableList<LineState> = ArrayList()
    private var creditsTexture: LineTexture? = null
    private var creditsFocused = false
    private var creditsFocusMs = 0.0
    /** The credits' colour before the focus last changed, which they ease from. */
    private val creditsColorFrom = FloatArray(4)
    private val creditsColor = FloatArray(4)
    /** Scroll glides running on the credits, which move with the lines. */
    private val creditsCurves: MutableList<Curve> = ArrayList(2)
    private var prior: Prior? = null
    /** Image-highlight addresses already asked for, loaded or not. */
    private val imagesAsked = HashSet<String>()
    /** A rebuild of the lyrics on hand queued for the next frame, and whether it slides what moved. */
    private var pendingRefresh: Boolean? = null
    private var stageRoles: List<Stage.Role> = emptyList()

    private val clock = Clock()
    private var manualTime = 0.0
    private var manualPlaying = false
    /** When [manualTime] was read off the player; negative when it was not. */
    private var manualEventMs = -1.0
    private var tickOptions = TickOptions()
    private var hidden = false
    /** Where the pointer is over the view, CSS px; NaN for none. */
    private var pointerX = Float.NaN
    private var pointerY = Float.NaN
    /** The time of the frame on the screen, which a tap is judged by. */
    private var drawnMs = 0.0
    private var started = false
    private var lastLyric = 0f
    /** Another song was put up and has not been scrolled to yet. */
    private var freshSong = false

    /** The scroll position and the reader's touch on it. */
    val scroll = ScrollHost()
    private val autoscroll = AutoScroll()
    private var viewport = Viewport()
    private var scrollParams = ScrollParams(0.37f, 0.54f, 0.5f)
    /** Every line as autoscroll sees it, rebuilt with each layout. */
    private var scrollLines: List<ScrollLine> = emptyList()
    private var creditsScrollLine: ScrollLine? = null
    private var viewWidth = 0f
    private var viewHeight = 0f
    /** Seconds of playback the passive scroll has accumulated, and the frame it last advanced on. */
    private var passiveS = 0.0
    private var passiveLastMs = Double.NaN

    var dpr: Float = dpr
        private set
    /** Where the followed line's top sits in the view, CSS px; null for the theme's target ratio. */
    var focusTopPx: Float? = null
        private set
    private var needsBuild = false
    private var needsLayout = false

    /** The quads drawn this frame, in order, and scratch space for a line's paint and the blurs. */
    private var quads = QuadList(256)
    private var quadsSpare = QuadList(256)
    private val blurJobs = ArrayList<BlurJob>()
    private var blurJobCount = 0
    private val lineQuads = QuadList(128)
    private val lineUnder = QuadList(32)
    /** Cleared before each line; its blurs are reused, so none is held past the line. */
    private val lineBlurs = BlurList()
    private val jobQuads = QuadList(128)
    private val regions = BlurRegionList()

    private val focus = Focus()
    /** How strongly the distance effects apply: easing from, to, since. */
    private var effectsFrom = 1f
    private var effectsTo = 1f
    private var effectsSinceMs = 0.0

    /** The stage layout: only the lines being sung, at the bottom of the view. */
    var stage = false
        private set
    private var stageMotion: MutableList<Stage.Motion> = ArrayList()
    private var stageArea: FloatArray? = null

    /** Asks the surface for a frame; set by the view to [BraccatoSurface.requestFrame]. */
    var requestFrame: (() -> Unit)? = null
    /** A tap on a line asked to seek the player, in ms of player time. */
    var onSeek: ((timeMs: Long) -> Unit)? = null
    /** Autoscroll paused for a reader, or resumed. */
    var onScrollState: ((userScrolling: Boolean) -> Unit)? = null
    /** Which way the line being sung lies while a reader has scrolled it out of view: -1 above, 1 below, 0 in view. */
    var onActiveLineSide: ((side: Int) -> Unit)? = null
    private var activeLineSide = 0
    /** Where the last line or the credits end, CSS px from the view's top; NaN on the stage or with no lyrics. */
    var onContentEnd: ((y: Float) -> Unit)? = null
    private var contentEnd = Float.NaN
    /** How long after a reader's last scroll autoscroll takes over again; null waits for [resumeAutoscroll]. */
    private var resumeAfterMs: Double? = USER_SCROLL_PAUSE_MS
    /** The theme wants an image loaded; answer with [imageLoaded]. */
    var onImageWanted: ((url: String) -> Unit)? = null
    /** The box around the sung lines on the stage, x, y, width, height in CSS px, or null. */
    var onStageArea: ((area: FloatArray?) -> Unit)? = null

    init {
        root.setStyle("font-size", cssPx(rootFontPx))
        engine = makeEngine()
        theme = readThemeNow()
        scroll.onPauseChanged = { paused ->
            container.toggleClass("blyrics-user-scrolling", paused)
            styleDirty = true
            onScrollState?.invoke(paused)
        }
    }

    // -- Surface callbacks --------------------------------------------

    override fun onSurfaceReady(width: Int, height: Int) {
        if (destroyed) return
        if (gpu == null) {
            gpu = try {
                Gpu()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "GPU setup failed", e)
                null
            }
            gpu?.setEdgeFade(edgeFade)
        }
        setViewport(width, height, dpr)
    }

    override fun onFrame(frameTimeNanos: Long): Boolean = frame(frameTimeNanos / 1e6)

    override fun onSurfaceLost() {
        // The context took every GL object with it.
        gpu = null
        for (state in lines) state.texture = null
        creditsTexture = null
    }

    // -- Inputs --------------------------------------------

    /** The surface's size in device pixels, and how many of them a CSS pixel is. */
    fun setViewport(widthDevicePx: Int, heightDevicePx: Int, dpr: Float) {
        val ratio = if (dpr > 0f) dpr else 1f
        val width = widthDevicePx / ratio
        val height = heightDevicePx / ratio
        val ratioChanged = abs(ratio - this.dpr) > 1e-3f
        if (ratioChanged) {
            // Lines rasterized at another ratio would draw blurred or oversized.
            this.dpr = ratio
            releaseTextures()
        }
        if (ratioChanged || width != viewWidth || height != viewHeight) {
            viewWidth = width
            viewHeight = height
            engine = makeEngine()
            needsLayout = true
        }
        measureViewport()
        requestFrame()
    }

    /** The edge fade's stops as fractions of the height from the top (see [Gpu.setEdgeFade]); null for none. */
    fun setEdgeFade(stops: FloatArray?) {
        edgeFade = stops?.copyOf()
        gpu?.setEdgeFade(edgeFade)
        requestFrame()
    }

    /** The root font size in CSS px, which the app's text size setting scales. */
    fun setRootFontPx(px: Float) {
        if (px <= 0f || px == rootFontPx) return
        rootFontPx = px
        root.setStyle("font-size", cssPx(px))
        engine = makeEngine()
        needsLayout = true
        requestFrame()
    }

    /** Downloaded font files, by the family names stylesheets ask for. Lines are measured and drawn again. */
    fun setFonts(faces: List<LoadedFont>) {
        if (!fonts.setFaces(faces)) return
        releaseTextures()
        needsLayout = true
        requestFrame()
    }

    /** The reader's font over the theme's; null for the theme's. */
    fun setUserFont(font: BraccatoFont?) {
        if (!fonts.setUserFont(font)) return
        releaseTextures()
        needsLayout = true
        requestFrame()
    }

    /** Where the followed line's top should sit in the view, CSS px; null for the theme's own target. */
    fun setFocusTop(px: Float?) {
        if (px == focusTopPx) return
        focusTopPx = px
        needsLayout = true
        autoscroll.force = true
        requestFrame()
    }

    /**
     * A new song, built at once. Lyrics given with the `songKey` of the song on screen are swapped
     * into it instead. Returns whether they are another song.
     */
    fun setLyrics(lyrics: List<Lyric>, options: LyricsOptions): Boolean {
        val sameSong = options.songKey != null && options.songKey == lyricsOptions.songKey
        if (sameSong && song != null && !options.noLyrics && !lyricsOptions.noLyrics) {
            swap(lyrics, options)
            requestFrame()
            return false
        }
        if (!sameSong) {
            lastLyric = 0f
            passiveS = 0.0
            passiveLastMs = Double.NaN
            freshSong = true
        }
        hung = MutableList(lyrics.size) { Hung() }
        timeOverrides.clear()
        this.lyrics = lyrics
        lyricsOptions = options
        autoscroll.reset()
        scroll.resume()
        started = false
        clock.reset()
        build(keepHost = false)
        requestFrame()
        return !sameSong
    }

    fun setTheme(options: BraccatoOptions) {
        if (options == this.options) return
        this.options = options
        val css = options.stylesheet()
        if (css != themeCss) {
            themeCss = css
            settings = CommentSettings.parse(css)
            engine = makeEngine()
        }
        needsBuild = true
        requestFrame()
    }

    /** Drives the clock by hand, with no time of reading. */
    fun setTime(seconds: Double, playing: Boolean) {
        manualTime = seconds
        manualPlaying = playing
        manualEventMs = -1.0
        requestFrame()
    }

    /**
     * A player snapshot: the time it showed, whether it was playing, and when it was read, so frames
     * between snapshots carry it forward. Asks for a frame only when that can change what is drawn.
     */
    fun setSnapshot(timeS: Double, playing: Boolean, eventMs: Double) {
        val flipped = playing != manualPlaying
        val changed = flipped || timeS != manualTime
        manualTime = timeS
        manualPlaying = playing
        manualEventMs = eventMs
        val song = song ?: return
        val wanted = when {
            stage -> true
            song.noLyrics -> false
            // Only the passive drift follows the player, and only whether it plays.
            song.sync == SyncType.None -> flipped
            else -> changed
        }
        if (wanted) requestFrame()
    }

    /** Forgets the player's time, as a new song should. */
    fun resetClock() {
        clock.reset()
        manualTime = 0.0
        manualPlaying = false
        manualEventMs = -1.0
    }

    fun setTickOptions(options: TickOptions) {
        tickOptions = options
        requestFrame()
    }

    /** Which decorations to show from the lyrics' own fields. */
    fun setDecorations(translations: Boolean, romanizations: Boolean) {
        decorations = Decorations(translations, romanizations)
        needsBuild = true
        requestFrame()
    }

    /** Shows only the lines being sung, at the bottom of the view, rather than scrolling. */
    fun setStage(stage: Boolean) {
        if (this.stage != stage) {
            this.stage = stage
            needsBuild = true
        }
        requestFrame()
    }

    /** Whether the view is off the screen. A hidden view draws nothing until shown. */
    fun setHidden(hidden: Boolean) {
        val was = this.hidden
        this.hidden = hidden
        if (was && !hidden) requestFrame()
    }

    fun resumeAutoscroll() {
        if (scroll.resume()) autoscroll.force = true
        requestFrame()
    }

    /** Measures again on the next frame. */
    fun invalidateLayout() {
        needsLayout = true
        requestFrame()
    }

    /**
     * Measures again on the next frame, and with [settle] slides the lines that moved from where
     * they are now, holding the one in view still.
     */
    fun relayout(settle: Boolean) {
        if (settle && prior == null) {
            measured?.let { m ->
                prior = Prior(m.lines.toList(), m.credits, scroll.scrollTop, true)
            }
        }
        needsLayout = true
        requestFrame()
    }

    /** An image the theme asked for through [onImageWanted] finished loading. */
    fun imageLoaded(url: String, image: Bitmap) {
        raster.images[url] = image
        needsLayout = true
        requestFrame()
    }

    /** Hangs a translation (text, language) on line [index], or takes it off. Returns whether it had one. */
    fun hangTranslation(index: Int, translation: Pair<String, String>?): Boolean {
        val current = hung.getOrNull(index) ?: return false
        val had = current.translation != null
        if (current.translation != translation) {
            hung[index] = current.copy(translation = translation)
            pendingRefresh = true
        }
        requestFrame()
        return had
    }

    /** Hangs a romanization on line [index], swept by timed parts if given, or takes it off. */
    fun hangRomanization(index: Int, romanization: Pair<String, List<LyricPart>?>?): Boolean {
        val current = hung.getOrNull(index) ?: return false
        val had = current.romanization != null
        if (current.romanization != romanization) {
            hung[index] = current.copy(romanization = romanization)
            pendingRefresh = true
        }
        requestFrame()
        return had
    }

    /** A late-detected language for the lyrics, which only changes the lines it applies to. */
    fun setLanguage(language: String?) {
        val value = language?.takeIf { it.isNotEmpty() }
        if (lyricsOptions.language != value) {
            lyricsOptions = lyricsOptions.copy(language = value)
            pendingRefresh = pendingRefresh ?: false
        }
        requestFrame()
    }

    /** Moves line [index]'s start, or with [part] one of its parts', in seconds. */
    fun setStart(index: Int, part: Int?, startS: Float) {
        val song = song ?: return
        val line = song.lines.getOrNull(index) ?: return
        val moved = if (part == null) {
            line.copy(startS = startS)
        } else {
            val old = line.parts.getOrNull(part) ?: return
            line.parts[part] = old.copy(startS = startS)
            line
        }
        if (moved !== line) this.song = song.copy(lines = song.lines.toMutableList().also { it[index] = moved })
        timeOverrides.removeAll { it.line == index && it.part == part }
        timeOverrides.add(TimeOverride(index, part, startS))
        requestFrame()
    }

    /** How far ahead of the player word-synced and line-synced lines light, in seconds, before any trim. */
    fun timingOffsets(): Pair<Float, Float> = theme.richsyncOffsetS to theme.lineOffsetS

    /** Line [index]'s start and duration, or with [part] one of its parts', in seconds. */
    fun timing(index: Int, part: Int?): Pair<Float, Float>? {
        val line = song?.lines?.getOrNull(index) ?: return null
        if (part == null) return line.startS to line.durationS
        val p = line.parts.getOrNull(part) ?: return null
        return p.startS to p.durationS
    }

    fun hasSong(): Boolean = song != null

    fun syncType(): SyncType? = song?.sync

    /** Takes the lines off the screen, keeping the container. Returns whether there were any. */
    fun clearOnScreen(): Boolean {
        val dom = dom
        val had = dom != null && (dom.lines.isNotEmpty() || dom.credits != null)
        if (dom != null) {
            for (line in dom.lines) line.element.remove()
            dom.credits?.remove()
        }
        this.dom = null
        dropSong()
        return had
    }

    /** Drops the song and empties the container; [setLyrics] builds both again. */
    fun clear() {
        dom = null
        dropSong()
        container.clearChildren()
        styleDirty = true
    }

    /** Frees every GL object and drops the song. The renderer draws nothing afterwards. */
    fun destroy() {
        if (destroyed) return
        releaseTextures()
        dom = null
        dropSong()
        gpu?.destroy()
        gpu = null
        destroyed = true
        requestFrame = null
        onSeek = null
        onScrollState = null
        onActiveLineSide = null
        onContentEnd = null
        onImageWanted = null
        onStageArea = null
        scroll.onPauseChanged = null
    }

    // -- The reader's touch --------------------------------------------

    /** The finger moved [dyCssPx] (positive down); the content follows it. */
    fun drag(dyCssPx: Float, nowMs: Double) {
        scroll.drag(dyCssPx, nowMs)
        autoscroll.lastWritten = null
        requestFrame()
    }

    /** The finger left the screen moving at [velocityCssPxPerS] (positive down). */
    fun fling(velocityCssPxPerS: Float, nowMs: Double) {
        scroll.fling(velocityCssPxPerS, nowMs)
        autoscroll.lastWritten = null
        requestFrame()
    }

    /** The finger left the screen after a drag, with no fling. */
    fun release(nowMs: Double) {
        scroll.release(nowMs)
        autoscroll.lastWritten = null
        requestFrame()
    }

    /**
     * A tap at ([xCss], [yCss]) in the view: a line drawn there seeks the player to its start and
     * resumes autoscroll. Taps on the credits, or on nothing, do nothing.
     */
    fun tap(xCss: Float, yCss: Float, nowMs: Double) {
        scroll.stopFling()
        val song = song ?: return
        if (song.sync == SyncType.None || song.noLyrics) return
        // What was tapped is what the last frame drew: the glides have moved on since.
        val index = lineAt(xCss, yCss, drawnMs) ?: return
        val line = song.lines.getOrNull(index) ?: return
        val shift = lyricShift(song.sync)
        manualTime = seekTime(line.startS, shift)
        if (manualEventMs >= 0.0) manualEventMs = nowMs
        resumeAutoscroll()
        autoscroll.force = true
        onSeek?.invoke(seekMs(line.startS, shift))
        requestFrame()
    }

    /** The pointer is at ([xCss], [yCss]) in the view, for a theme's hover look. */
    fun setPointer(xCss: Float, yCss: Float) {
        val entered = pointerX.isNaN()
        pointerX = xCss
        pointerY = yCss
        if (pointerChanged(entered)) requestFrame()
    }

    fun clearPointer() {
        val left = !pointerX.isNaN()
        pointerX = Float.NaN
        pointerY = Float.NaN
        if (pointerChanged(left)) requestFrame()
    }

    private fun pointerChanged(enteredOrLeft: Boolean): Boolean {
        val song = song ?: return false
        if (enteredOrLeft && theme.lineOpacityBrowsing != null) return true
        val hovered = lines.indexOfFirst { it.hover.to == 1f }.takeIf { it >= 0 }
        return pointedLine(song, now()) != hovered
    }

    // -- Song --------------------------------------------

    /**
     * Lyrics for the song already on screen: lines the two share keep their elements, state and
     * textures, and the line being followed holds still while the rest slide to where they now are.
     */
    private fun swap(lyrics: List<Lyric>, options: LyricsOptions) {
        // Matched as given, without what the app hung on them.
        val oldBare = buildSong(this.lyrics, emptyList(), lyricsOptions, settings, decorations).lines
        val newBare = buildSong(lyrics, emptyList(), options, settings, decorations).lines
        val origins = matchLines(oldBare, newBare)
        hung = carryHung(this.lyrics, hung, lyrics, origins).toMutableList()
        timeOverrides.clear()
        this.lyrics = lyrics
        lyricsOptions = options
        applySong(makeSong(), origins, settle = true)
        layout()
    }

    /** Rebuilds the song on hand and refills only the lines that came out different. */
    private fun refresh(settle: Boolean) {
        if (song == null) return
        val song = applyTimeOverrides(makeSong())
        applySong(song, List(song.lines.size) { it }, settle)
    }

    /** Puts [newSong] on screen in place of the one there, given where each new line came from. */
    private fun applySong(newSong: Song, origins: List<Int?>, settle: Boolean) {
        val now = now()
        val oldSong = song ?: return
        val oldDom = dom ?: return
        song = null
        dom = null
        val scrollTop = scroll.scrollTop
        val oldMeasured = measured
        measured = null
        val oldStates: Array<LineState?> = lines.toTypedArray()
        val oldLines: Array<LineDom?> = oldDom.lines.toTypedArray()
        for (line in oldLines) line?.element?.remove()
        val container = oldDom.container
        val firstForeign = container.children.firstOrNull { it !== oldDom.credits }

        val newLines = ArrayList<LineDom>(newSong.lines.size)
        val states = ArrayList<LineState>(newSong.lines.size)
        val priorLayouts = ArrayList<LineLayout?>(newSong.lines.size)
        for ((index, line) in newSong.lines.withIndex()) {
            val o = origins.getOrNull(index)
            val oldLine = o?.let { oldLines.getOrNull(it) }
            val oldState = o?.let { oldStates.getOrNull(it) }
            val lineDom: LineDom
            if (o != null && oldLine != null && oldState != null) {
                oldLines[o] = null
                oldStates[o] = null
                val before = oldSong.lines[o]
                lineDom = if (before == line) {
                    oldLine
                } else {
                    if (decorated(before) != decorated(line)) oldState.decoratedMs = now
                    Layout.fillLine(oldLine.element, line, index, theme)
                }
                lineDom.element.setAttr("data-line-number", index.toString())
                states.add(oldState)
                priorLayouts.add(oldMeasured?.lines?.getOrNull(o))
            } else {
                lineDom = Layout.fillLine(Element("div"), line, index, theme)
                states.add(LineState().also { it.decoratedMs = now })
                priorLayouts.add(null)
            }
            container.insertBefore(lineDom.element, firstForeign)
            newLines.add(lineDom)
        }
        for (state in oldStates) state?.texture?.let { gpu?.release(it) }

        val sameCredits = oldSong.credits == newSong.credits
        val credits = if (sameCredits) {
            oldDom.credits
        } else {
            oldDom.credits?.remove()
            creditsTexture?.let { gpu?.release(it) }
            creditsTexture = null
            styleDirty = true
            Layout.buildCredits(container, newSong, styles())
        }
        if (credits != null) container.insertBefore(credits, firstForeign)

        autoscroll.remap { old -> origins.indexOf(old).takeIf { it >= 0 } }
        if (stageMotion.isNotEmpty()) {
            val motions = ArrayList<Stage.Motion>(origins.size + 1)
            for (o in origins) {
                motions.add(o?.let { stageMotion.getOrNull(it)?.copy() } ?: Stage.Motion.atRest(0f, false))
            }
            if (newSong.credits != null) stageMotion.lastOrNull()?.let { motions.add(it.copy()) }
            stageMotion = motions
            stageRoles = emptyList()
        }
        Layout.markContainer(container, newSong)
        val newDom = LayoutDom(container, newLines, credits)
        markStage(newSong, newDom)
        prior = Prior(priorLayouts, oldMeasured?.credits?.takeIf { sameCredits }, scrollTop, settle)
        lines = states
        song = newSong
        dom = newDom
        styleDirty = true
        needsLayout = true
        updatePause()
    }

    private fun decorated(line: Line) = Triple(line.translation, line.romanization, line.rows.size)

    private fun applyTimeOverrides(song: Song): Song {
        if (timeOverrides.isEmpty()) return song
        val lines = song.lines.toMutableList()
        for (o in timeOverrides) {
            val line = lines.getOrNull(o.line) ?: continue
            if (o.part == null) {
                lines[o.line] = line.copy(startS = o.startS)
            } else {
                val part = line.parts.getOrNull(o.part) ?: continue
                line.parts[o.part] = part.copy(startS = o.startS)
            }
        }
        return song.copy(lines = lines)
    }

    /** The song from the lyrics on hand, with the theme's no-lyrics message and icon in place of the app's. */
    private fun makeSong(): Song {
        val message = theme.noLyricsText?.takeIf { lyricsOptions.noLyrics }
        val source = if (message != null) lyrics.take(1).map { it.copy(words = message, parts = null) } else lyrics
        val song = buildSong(source, hung, lyricsOptions, settings, decorations)
        if (song.noLyrics) song.lines.firstOrNull()?.icon = theme.noLyricsIcon
        return song
    }

    private fun dropSong() {
        releaseTextures()
        song = null
        measured = null
        prior = null
        lines = ArrayList()
        lyrics = emptyList()
        hung = ArrayList()
        timeOverrides.clear()
        stageMotion = ArrayList()
        stageRoles = emptyList()
        scrollLines = emptyList()
        creditsScrollLine = null
        lyricsOptions = lyricsOptions.copy(songKey = null)
        updatePause()
        // The next frame clears the canvas.
        requestFrame()
    }

    private fun updatePause() {
        val song = song
        scroll.pausable = song != null && !song.noLyrics
        scroll.pauseMs = if (song?.sync == SyncType.None) USER_SCROLL_PAUSE_UNSYNCED_MS else resumeAfterMs ?: Double.POSITIVE_INFINITY
    }

    fun setResumeAfter(ms: Double?) {
        resumeAfterMs = ms
        updatePause()
    }

    /** Tells the view which way the sung line lies while a reader has it out of view. */
    private fun reportActiveLineSide(song: Song, lyric: Float, following: Boolean) {
        val measured = measured
        val index = if (following || stage || measured == null || song.sync == SyncType.None) {
            -1
        } else {
            song.lines.indexOfLast { !it.instrumental && it.startS <= lyric && lyric < it.endS }
                .takeIf { it >= 0 } ?: song.lines.indexOfLast { it.startS <= lyric }
        }
        val layout = measured?.lines?.getOrNull(index)
        val side = when {
            layout == null -> 0
            layout.top + layout.height <= scroll.scrollTop -> -1
            layout.top >= scroll.scrollTop + viewHeight -> 1
            else -> 0
        }
        if (side == activeLineSide) return
        activeLineSide = side
        onActiveLineSide?.invoke(side)
    }

    /** Tells the view where the lyrics end on screen, so it can place what follows them. */
    private fun reportContentEnd(song: Song) {
        val measured = measured
        val last = measured?.credits?.takeIf { it.height > 0f } ?: measured?.lines?.lastOrNull()
        val y = if (stage || song.noLyrics || last == null) Float.NaN else last.top + last.height - canvasTopAt(scroll.scrollTop)
        if (y == contentEnd || (y.isNaN() && contentEnd.isNaN())) return
        contentEnd = y
        onContentEnd?.invoke(y)
    }

    // -- Theme --------------------------------------------

    private fun makeEngine(): StyleEngine {
        styleDirty = false
        return StyleEngine(
            BuiltInStyles.withTheme(themeCss),
            CssEnv(
                viewportWidthPx = viewWidth,
                viewportHeightPx = viewHeight,
                rootFontPx = rootFontPx,
                devicePixelRatio = dpr,
            ),
        )
    }

    /** The engine, its caches dropped if the DOM changed since. */
    private fun styles(): StyleEngine {
        if (styleDirty) {
            engine.invalidate()
            styleDirty = false
        }
        return engine
    }

    private fun readThemeNow(): Theme {
        val engine = styles()
        val theme = Theme.read(container, engine, settings, Theme.rootFontPx(engine, root)).withOptions(options)
        theme.highlightImage?.let { theme.highlightImageReady = raster.images.containsKey(it) }
        lineEffectsEmpty = theme.lineEffects.isEmpty()
        return theme
    }

    private fun readTheme() {
        theme = readThemeNow()
    }

    /** An image the theme wants that has not been loaded or asked for yet; asking marks it asked. */
    private fun takeWantedImage(): String? {
        val url = theme.highlightImage ?: return null
        if (raster.images.containsKey(url) || !imagesAsked.add(url)) return null
        return url
    }

    // -- Building and layout --------------------------------------------

    /** Builds the lines from scratch. [keepHost] keeps the container's other children and the hover state. */
    private fun build(keepHost: Boolean) {
        if (!keepHost) {
            pointerX = Float.NaN
            pointerY = Float.NaN
        }
        needsBuild = false
        pendingRefresh = null
        if (container.parent !== host) host.append(container)
        while (hung.size < lyrics.size) hung.add(Hung())
        while (hung.size > lyrics.size) hung.removeAt(hung.lastIndex)
        // The theme is read with the container marked for this song, so what a theme scopes by
        // `data-sync` or `data-no-lyrics` applies. A no-lyrics song is built again once its message
        // and icon are read.
        var song = makeSong()
        Layout.markContainer(container, song)
        styleDirty = true
        readTheme()
        if (song.noLyrics) song = makeSong()
        song = applyTimeOverrides(song)
        releaseTextures()
        val oldDom = dom?.takeIf { keepHost }
        dom = null
        var hostInCredits: List<Element> = emptyList()
        if (oldDom != null) {
            for (line in oldDom.lines) line.element.remove()
            oldDom.credits?.let { credits ->
                hostInCredits = Layout.hostChildren(credits)
                credits.remove()
            }
        }
        val newDom = Layout.buildDom(container, song, theme, oldDom != null, styles())
        newDom.credits?.let { credits -> for (node in hostInCredits) credits.append(node) }
        styleDirty = true
        markStage(song, newDom)
        stageMotion = ArrayList()
        stageRoles = emptyList()
        stageArea = null
        val now = now()
        // A rebuild of the same lyrics keeps how far each line has eased to its hover look and the
        // browsing opacity, so neither flashes.
        val old = if (keepHost) lines else emptyList()
        lines = MutableList(song.lines.size) { i ->
            LineState().also { state ->
                state.decoratedMs = now
                old.getOrNull(i)?.let {
                    state.hover.set(it.hover)
                    state.browse.set(it.browse)
                }
            }
        }
        this.song = song
        dom = newDom
        measured = null
        prior = null
        scrollLines = emptyList()
        creditsScrollLine = null
        creditsFocused = false
        creditsFocusMs = 0.0
        needsLayout = true
        updatePause()
    }

    /** Stage attributes: the layout on the container, and in a duet which side each singer takes. */
    private fun markStage(song: Song, dom: LayoutDom) {
        styleDirty = true
        if (!stage) {
            container.removeAttr("data-layout")
            container.removeAttr("data-stage-duet")
            return
        }
        container.setAttr("data-layout", "stage")
        fun second(agent: String?) = agent == "v2" || agent == "v3"
        val sung = song.lines.filter { it.hasText() && it.agent != "v1000" }
        val duet = sung.any { second(it.agent) } && sung.any { !second(it.agent) }
        if (duet) container.setAttr("data-stage-duet", "true") else container.removeAttr("data-stage-duet")
        for ((line, lineDom) in song.lines.zip(dom.lines)) {
            val side = when {
                !duet || line.agent == "v1000" -> "center"
                second(line.agent) != line.rtl -> "right"
                else -> "left"
            }
            lineDom.element.setAttr("data-stage-side", side)
        }
    }

    private fun releaseTextures() {
        for (state in lines) {
            state.texture?.let { gpu?.release(it) }
            state.texture = null
        }
        creditsTexture?.let { gpu?.release(it) }
        creditsTexture = null
    }

    /** The target position as a fraction of the view's height, from [focusTopPx] or the theme. */
    private fun targetRatio(): Float {
        val top = focusTopPx ?: return theme.targetScrollRatio
        return if (viewHeight > 0f) (top / viewHeight).coerceIn(0f, 1f) else theme.targetScrollRatio
    }

    private fun layout() {
        needsLayout = false
        val song = song ?: return
        val dom = dom ?: return
        // With no size yet every scroll target would be read off nothing: the measurement waits.
        if (viewWidth <= 0f || viewHeight <= 0f) {
            needsLayout = true
            return
        }
        val prior = prior ?: Prior(measured?.lines?.toList() ?: emptyList(), null, scroll.scrollTop, false)
        this.prior = null
        readTheme()
        measureViewport()
        // Text starts SIDE_EDGE of the width in from either side, level with the app's header; the
        // line's own padding counts toward it.
        val lineInset = dom.lines.firstOrNull()?.let { styles().computed(it.element).length("padding-left", viewWidth) } ?: 0f
        val side = cssPx(maxOf(viewWidth * SIDE_EDGE - lineInset, 0f))
        container.setStyle("padding-left", side)
        container.setStyle("padding-right", side)
        styleDirty = true
        val measured = Layout.measure(dom, song, theme, Theme.rootFontPx(styles(), root), styles(), fonts, viewWidth)

        // Room above the first line and below the last so both can reach the target position: the
        // top as `--blyrics-padding-top`, which the page sheet uses and a theme may replace, and the
        // bottom also inline, where no theme can take it away. The measurement is relative to the
        // content box, which the paddings do not move.
        container.removeStyle("padding-top")
        styleDirty = true
        if (!stage) {
            var top = 0f
            var bottom = 0f
            if (!song.noLyrics && measured.lines.isNotEmpty()) {
                val vh = viewport.height
                val ratio = targetRatio()
                top = focusTopPx?.coerceAtLeast(0f) ?: maxOf(vh * ratio - measured.lines[0].height / 2f, 0f)
                publish("--blyrics-padding-top", top)
                // The bottom is sized against whatever top the stylesheet made of that.
                val actualTop = inset("padding-top", "border-top-width")
                val last = measured.credits?.takeIf { it.height > 0f } ?: measured.lines.last()
                val content = measured.contentHeight + actualTop
                val lastCentre = last.top + actualTop + last.height / 2f
                val below = vh * (1f - ratio)
                bottom = ceil(
                    maxOf(maxOf(lastCentre + below - content, vh - content), below - last.height / 2f).coerceAtLeast(0f),
                )
            }
            publish("--blyrics-padding-top", top)
            publish("--blyrics-padding-bottom", bottom)
            container.setStyle("padding-bottom", cssPx(bottom))
            styleDirty = true
        }
        // From the content box to the container's own top-left, which is the lyrics' origin.
        val top = inset("padding-top", "border-top-width")
        val bottom = inset("padding-bottom", "border-bottom-width")
        val left = inset("padding-left", "border-left-width")
        for (line in measured.lines) {
            line.top += top
            line.left += left
        }
        measured.credits?.let {
            it.top += top
            it.left += left
        }
        contentHeight = measured.contentHeight + top + bottom
        if (stage) {
            // On the stage a line scales about its centre, or the side its singer stands on.
            for ((layout, lineDom) in measured.lines.zip(dom.lines)) {
                layout.originX = when (lineDom.element.attr("data-stage-side")) {
                    "left" -> 0f
                    "right" -> layout.width
                    else -> layout.width / 2f
                }
            }
        }
        measureViewport()

        // A line that draws the same keeps its texture; one that changed is drawn again.
        for ((index, layout) in measured.lines.withIndex()) {
            val state = lines.getOrNull(index) ?: continue
            val old = prior.layouts.getOrNull(index)
            if (old != null && layout.sameInk(old) && state.texture != null) {
                layout.adoptPlacements(old)
            } else {
                state.texture?.let { gpu?.release(it) }
                state.texture = null
                state.inkless = false
            }
        }
        val credits = measured.credits
        val oldCredits = prior.credits
        if (credits != null && oldCredits != null && credits.sameInk(oldCredits) && creditsTexture != null) {
            credits.adoptPlacements(oldCredits)
        } else {
            creditsTexture?.let { gpu?.release(it) }
            creditsTexture = null
        }
        if (prior.settle && !stage) settle(prior, measured)
        this.measured = measured
        scrollLines = song.lines.zip(measured.lines) { line, layout ->
            ScrollLine(line.startS, line.durationS, layout.top, layout.scrollHeight, line.instrumental)
        }
        creditsScrollLine = credits?.let { ScrollLine(Float.POSITIVE_INFINITY, 0f, it.top, it.height, false) }
        scrollParams = ScrollParams(targetRatio(), settings.earlyScrollConsiderS, settings.lyricEndingThresholdS)
        autoscroll.force = true
    }

    /** The container's padding [name] plus its border [border], CSS px. */
    private fun inset(name: String, border: String): Float {
        val style = styles().computed(container)
        val padding = style.length(name, viewWidth)?.coerceAtLeast(0f) ?: 0f
        return padding + (style.px(border).takeIf { !it.isNaN() } ?: 0f)
    }

    private fun publish(name: String, value: Float) {
        host.setStyle(name, cssPx(value))
        styleDirty = true
    }

    /**
     * After a rebuild: scrolls by however far the line in view moved, so it holds still, and slides
     * every other line from where it was to where it now is.
     */
    private fun settle(prior: Prior, measured: Measured) {
        val now = now()
        val following = scroll.following(now)
        val viewTop = prior.scrollTop
        fun had(i: Int) = prior.layouts.getOrNull(i)
        val anchor = autoscroll.followed()?.takeIf { following && had(it) != null }
            ?: measured.lines.indices.firstOrNull { i -> had(i)?.let { it.top + it.height > viewTop } == true }
        if (anchor != null) {
            val moved = measured.lines[anchor].top - (had(anchor)?.top ?: 0f)
            if (abs(moved) >= 0.5f) writeScrollTop(prior.scrollTop + moved)
        }
        if (theme.reducedMotion || !theme.animateDecorationEntry) return
        val scrollTop = scroll.scrollTop
        fun slide(oldTop: Float, newTop: Float): Curve? {
            val from = (oldTop - prior.scrollTop) - (newTop - scrollTop)
            return if (abs(from) >= 0.5f) Curve(from, now, SETTLE_MS, DECORATION_EASE) else null
        }
        for ((index, layout) in measured.lines.withIndex()) {
            val old = had(index) ?: continue
            slide(old.top, layout.top)?.let { lines[index].curves.add(it) }
        }
        val newCredits = measured.credits
        val oldCredits = prior.credits
        if (newCredits != null && oldCredits != null) slide(oldCredits.top, newCredits.top)?.let { creditsCurves.add(it) }
    }

    /** The view's size, the scroll range and the canvas that covers the view. */
    private fun measureViewport() {
        val focus = focusTopPx
        val insetTop = if (focus != null && focus > 0f && focus < viewHeight) focus else 0f
        scroll.setSize(viewHeight, contentHeight)
        viewport = Viewport(height = viewHeight, insetTop = insetTop, insetBottom = 0f, maxScroll = scroll.maxScroll)
        gpu?.resize(viewWidth, viewHeight, dpr)
    }

    /** Where the canvas's top is in the lyrics, for a scroll position: the view's top, within the lyrics. */
    private fun canvasTopAt(scrollTop: Float): Float = scrollTop.coerceIn(0f, maxOf(contentHeight - viewHeight, 0f))

    private fun writeScrollTop(value: Float) {
        if (hidden) return
        autoscroll.lastWritten = scroll.write(value)
    }

    // -- Hit testing --------------------------------------------

    /** Whether the line under the pointer matters. */
    private fun tracksHover(): Boolean = theme.tracksHover() || measured?.hoverShadows == true

    private fun pointedLine(song: Song, nowMs: Double): Int? {
        if (stage || song.noLyrics || pointerX.isNaN() || !tracksHover()) return null
        return lineAt(pointerX, pointerY, nowMs)
    }

    /** The line drawn at ([x], [y]) in the view at [nowMs]. */
    private fun lineAt(x: Float, y: Float, nowMs: Double): Int? {
        val measured = measured ?: return null
        if (stage) {
            // Each line is drawn where its stage motion puts it, the view's top at 0.
            return hitLine(measured.lines, x, y) { index ->
                val motion = stageMotion.getOrNull(index)
                if (motion == null || motion.opacity(nowMs) <= 0.001f) Float.NaN else motion.y(nowMs) - measured.lines[index].top
            }
        }
        return hitLine(measured.lines, x, y + scroll.scrollTop) { index -> lines.getOrNull(index)?.glideOffset(nowMs) ?: 0f }
    }

    private fun lyricShift(sync: SyncType): Double {
        val o = tickOptions
        val base = if (sync == SyncType.Richsync) {
            theme.richsyncOffsetS.toDouble() - o.richsyncTrimS
        } else {
            theme.lineOffsetS.toDouble() - o.lineTrimS
        }
        return base - o.globalOffsetS - o.lyricOffsetS
    }

    // -- A frame --------------------------------------------

    /** Draws the frame at [nowMs]. Returns whether another frame is wanted. */
    fun frame(nowMs: Double): Boolean {
        val gpu = gpu ?: return false
        if (destroyed) return false
        if (hidden) {
            clearCanvas(gpu)
            return false
        }
        if (needsBuild) build(keepHost = true)
        pendingRefresh?.let {
            pendingRefresh = null
            refresh(it)
        }
        if (needsLayout) layout()
        // A line came out larger than the line pages hold: every line is drawn again into larger ones.
        if (gpu.needsPageReset()) {
            releaseTextures()
            gpu.resetPages()
        }
        val song = song
        val again = if (song == null) {
            clearCanvas(gpu)
            false
        } else {
            frameWith(gpu, song, nowMs)
        }
        takeWantedImage()?.let { url -> onImageWanted?.invoke(url) }
        return again
    }

    private fun clearCanvas(gpu: Gpu) {
        gpu.begin()
        gpu.drawCanvas(null)
        gpu.end()
    }

    private fun frameWith(gpu: Gpu, song: Song, nowMs: Double): Boolean {
        // The clock.
        val rate = tickOptions.rate
        val carried = if (manualPlaying && manualEventMs >= 0.0) {
            maxOf((nowMs - manualEventMs) / 1000.0, 0.0) * maxOf(rate, 0.0)
        } else {
            0.0
        }
        val playing = manualPlaying
        val reported = manualTime + carried
        val reading = clock.sample(reported, playing, rate, nowMs)
        if (playing || reported != 0.0) started = true
        val lyric = (reading.timeS + lyricShift(song.sync)).toFloat()
        val scrollTime = lyric + theme.scrollOffsetS
        val jumped = reading.jumped || (abs(lyric - lastLyric) > 0.5f && !playing)
        lastLyric = lyric
        val moment = Moment(lyric, nowMs, song.sync)
        val animating = started && !song.noLyrics && song.sync != SyncType.None

        // Phases.
        val prepare = if (playing) PREPARE_S else 0f
        val exitMs = exitMs(theme)
        var moving = false
        val dom = dom
        for (index in song.lines.indices) {
            val line = song.lines[index]
            val state = lines[index]
            val nextStart = song.lines.getOrNull(index + 1)?.startS ?: Float.POSITIVE_INFINITY
            val end = maxOf(nextStart, line.endS + 0.05f)
            val inWindow = animating && lyric + prepare >= line.startS && lyric < end
            val stale = lyric > end + theme.fadeOutS + 0.05f && lyric >= line.startS
            val phase = state.phase
            state.phase = when {
                inWindow -> Phase.Live
                phase == Phase.Live && stale && jumped -> Phase.Idle
                phase == Phase.Live -> Phase.Exiting(nowMs, lyric)
                phase is Phase.Exiting && nowMs - phase.sinceMs >= exitMs -> Phase.Idle
                else -> phase
            }
            if (state.phase is Phase.Exiting) moving = true
            val sung = state.phase == Phase.Live && lyric >= line.startS
            if (sung != state.sung) {
                state.sung = sung
                dom?.lines?.getOrNull(index)?.element?.toggleClass("brs-sung", sung)
                styleDirty = true
            }
        }

        // Credits take the focus once the last line is over.
        val lastEnd = song.lines.lastOrNull { !it.instrumental }?.endS ?: Float.POSITIVE_INFINITY
        val focused = song.sync == SyncType.None || (started && scrollTime >= lastEnd)
        if (focused != creditsFocused) {
            creditsFocused = focused
            creditsFocusMs = nowMs
            if (focused) container.setAttr("data-credits-focused", "true") else container.removeAttr("data-credits-focused")
            styleDirty = true
            // A theme can colour the credits by the focus, as it does their opacity.
            val text = dom?.credits?.elementChildren?.firstOrNull()
            val credits = measured?.credits
            if (text != null && credits != null) {
                val engine = styles()
                val color = Layout.parseColor(engine.computed(text).get("color"))
                val opacity = Layout.ownOpacity(text, engine)
                credits.staticColor.copyInto(creditsColorFrom)
                credits.staticColor = floatArrayOf(color[0], color[1], color[2], color[3] * opacity)
            } else {
                // Nothing drawn yet to ease from.
                creditsFocusMs = 0.0
            }
        }

        // The reader's fling, and the pause it keeps up. A held drag draws every frame, not only
        // the frames a move arrives in time for.
        if (scroll.tick(nowMs) || scroll.dragging) moving = true
        val scrollTop = scroll.scrollTop
        if (scroll.resumeIfDue(nowMs)) autoscroll.force = true
        val following = scroll.following(nowMs)

        // Another song starts where its first scroll would put it, before it plays.
        val fresh = freshSong && measured != null && !stage
        if (fresh) {
            freshSong = false
            // Unsynced lyrics drift from the top, and a message stands at it.
            if ((song.noLyrics || song.sync == SyncType.None) && scrollTop > 0.5f) writeScrollTop(0f)
        }
        val synced = !song.noLyrics && song.sync != SyncType.None
        val first = fresh && synced
        // Whether autoscroll moved this frame, which has the glide's start to draw.
        var committed = false
        if ((animating || first) && following && !stage && (started || autoscroll.force || first) && measured != null) {
            val plan = autoscroll.tick(scrollLines, creditsScrollLine, scrollTime, scrollParams, viewport, scrollTop, jumped || first, lyric)
            if (plan != null) {
                // Written first, so the glide starts from where the scroll landed.
                writeScrollTop(plan.to)
                val landed = scroll.scrollTop
                committed = true
                if (!first && tickOptions.smoothScroll && theme.animateScroll) {
                    startScrollGlides(Plan(landed, plan.lead, plan.continues), scrollTop, landed, nowMs)
                }
            }
        }

        // The distance effects follow the lines being sung, and give way while a reader scrolls.
        autoscroll.followedRange()?.let { (followedFirst, followedLast) ->
            val packed = if (animating) {
                effectsRange(followedFirst, followedLast) { i ->
                    when {
                        lines[i].sung -> LineTime.Sung
                        lyric < song.lines[i].startS -> LineTime.Before
                        else -> LineTime.Over
                    }
                }
            } else {
                packRange(followedFirst, followedLast)
            }
            val toFirst = rangeFirst(packed).toFloat()
            val toLast = rangeLast(packed).toFloat()
            if (toFirst != focus.toFirst || toLast != focus.toLast) {
                // They follow the sung lines to their next place as the sung line's glide does.
                val (durationMs, easing) = theme.lineScroll.at(Side.Active, 0)
                focus.retarget(toFirst, toLast, nowMs, durationMs, easing)
            }
        }
        val wanted = if (following) 1f else 0f
        if (wanted != effectsTo) {
            val current = effectStrength(effectsFrom, effectsTo, effectsSinceMs, nowMs)
            effectsFrom = current
            effectsTo = wanted
            effectsSinceMs = nowMs
        }
        val effectsOn = !stage && animating && !lineEffectsEmpty
        if (effectsOn && (focus.moving(nowMs) || nowMs < effectsSinceMs + EFFECTS_FADE_MS)) moving = true
        // Lines other than the sung and hovered ones ease to the browsing opacity while the pointer
        // is over the lyrics or a reader scrolls.
        val hover = theme.lineHover
        val browsingOpacity = theme.lineOpacityBrowsing?.takeIf { !stage && !song.noLyrics }
        val browsing = browsingOpacity != null && (!pointerX.isNaN() || !following)
        // Unsynced lyrics have nothing to follow, so they drift instead.
        if (song.sync == SyncType.None && !song.noLyrics && !stage && tickOptions.passiveScroll &&
            settings.passiveScrollEnabled
        ) {
            if (passiveScroll(song, playing, nowMs)) moving = true
        }

        // The stage.
        if (stage && placeStage(song, lyric, nowMs, jumped, animating)) moving = true
        reportActiveLineSide(song, lyric, following)
        reportContentEnd(song)

        // Draw.
        val measured = measured ?: run {
            clearCanvas(gpu)
            return false
        }
        val canvasTop = if (stage) 0f else canvasTopAt(scroll.scrollTop)
        quads.clear()
        blurJobCount = 0
        val viewH = viewHeight
        val dpr = dpr
        var prefetched = 0
        val pointed = pointedLine(song, nowMs)
        val tracksHover = tracksHover()
        val strength = if (effectsOn) effectStrength(effectsFrom, effectsTo, effectsSinceMs, nowMs) else 0f
        val focusFirst = focus.first(nowMs)
        val focusLast = focus.last(nowMs)
        for (index in song.lines.indices) {
            val line = song.lines[index]
            val layout = measured.lines[index]
            val state = lines[index]
            val glide = offset(state.curves, nowMs)
            if (state.curves.isNotEmpty()) moving = true
            val motion = stageMotion.getOrNull(index)
            val y: Float
            var opacity: Float
            if (stage) {
                y = motion?.y(nowMs) ?: 0f
                opacity = motion?.opacity(nowMs) ?: 0f
            } else {
                // Its place at rest is on whole device pixels, and its glides start and end on such
                // places, so the line is never pulled to the grid while it moves.
                val rest = layout.top - canvasTop
                y = rest + pixelShift(rest, dpr) + glide
                opacity = 1f
            }
            var look = LineLook.PLAIN
            if (effectsOn) {
                val at = index.toFloat()
                val distance = when {
                    at < focusFirst -> at - focusFirst
                    at > focusLast -> at - focusLast
                    else -> 0f
                }
                look = theme.lineEffects.at(distance).scaled(strength)
                opacity *= look.opacity
            }
            var lineBlur = look.blur
            // The line under the pointer eases to the theme's hover look.
            state.hover.aim(if (pointed == index) 1f else 0f, nowMs, hover.durationS, hover.easing)
            val hovered = if (stage || song.noLyrics || !tracksHover) {
                0f
            } else {
                if (state.hover.moving(nowMs, hover.durationS)) moving = true
                state.hover.at(nowMs, hover.durationS, hover.easing)
            }
            if (browsingOpacity != null) {
                // The lines being sung now, not the ones autoscroll last followed.
                val isSung = state.phase == Phase.Live && lyric >= line.startS
                state.browse.aim(if (browsing && !isSung) 1f else 0f, nowMs, hover.durationS, hover.easing)
                if (state.browse.moving(nowMs, hover.durationS)) moving = true
                val share = state.browse.at(nowMs, hover.durationS, hover.easing) * (1f - hovered)
                if (share > 0f) opacity += (browsingOpacity - opacity) * share
            }
            if (hovered > 0f) {
                hover.opacity?.let { opacity += (it - opacity) * hovered }
                hover.blurPx?.let { lineBlur += (it - lineBlur) * hovered }
            }
            val margin = layout.fontPx
            val visible = opacity > 0.001f && y + layout.height + margin > 0f && y - margin < viewH
            val near = y + layout.height > -viewH * PREFETCH_VIEWPORTS && y < viewH * (1f + PREFETCH_VIEWPORTS)
            val far = y + layout.height < -viewH * EVICT_VIEWPORTS || y > viewH * (1f + EVICT_VIEWPORTS)
            if (far) {
                state.texture?.let { gpu.release(it) }
                state.texture = null
                continue
            }
            // Not on the frame a scroll starts, which already has a glide to start smoothly.
            val prefetch = near && !committed && prefetched < PREFETCH_PER_FRAME
            if (state.texture == null && !state.inkless && (visible || prefetch)) {
                if (!visible) prefetched++
                val bitmap = raster.drawLine(layout, dpr)
                if (bitmap == null) state.inkless = true else state.texture = gpu.uploadLine(bitmap)
            }
            val texture = state.texture
            // A line with no ink still draws its box, which reads no texture.
            if (!visible || (texture == null && !state.inkless)) continue
            val entry = decorationEntry(state.decoratedMs, nowMs, theme)
            if (entry < 1f && (line.translation != null || line.romanization != null || line.rows.size > 1)) moving = true
            val x = layout.left
            val placement = LinePlacement(
                x = if (stage) x else x + pixelShift(x, dpr),
                y = y,
                dpr = dpr,
                opacity = opacity,
                entry = entry,
                hoverScale = (hover.scale ?: 1f) to (if (hover.scale != null) hovered else 0f),
                hoverColor = hover.color?.let { it to hovered },
                // An easing that overshoots moves the line, but no colour or shadow past its own.
                hovered = hovered.coerceIn(0f, 1f),
                saturate = look.saturate,
                brightness = look.brightness,
                snap = stage,
            )
            lineQuads.clear()
            lineUnder.clear()
            lineBlurs.clear()
            paintLine(lineQuads, lineUnder, lineBlurs, line, layout, state.phase, moment, placement, theme)
            if (texture != null) {
                texture.place(lineQuads)
                texture.place(lineUnder)
                for (blur in lineBlurs) texture.place(blur.quads)
            }
            // A line the theme blurs for its distance is drawn whole into the atlas, glows and all.
            if (lineBlur * dpr >= MIN_BLUR_PX) {
                val job = nextJob(lineBlur)
                job.quads.addAll(lineUnder)
                for (blur in lineBlurs) job.quads.addAll(blur.quads)
                job.quads.addAll(lineQuads)
                lineBlurs.clear()
                continue
            }
            // Shadows go under everything of the line, and glows under its text: blurred, or as they
            // are once too small to blur.
            quads.addAll(lineUnder)
            for (blur in lineBlurs) {
                if (blur.sigma * dpr >= MIN_BLUR_PX) nextJob(blur.sigma).quads.addAll(blur.quads) else quads.addAll(blur.quads)
            }
            lineBlurs.clear()
            quads.addAll(lineQuads)
        }

        // Credits.
        val credits = measured.credits
        if (credits != null) {
            val creditsMotion = stageMotion.getOrNull(song.lines.size)
            val y: Float
            val stageOpacity: Float
            if (stage) {
                y = creditsMotion?.y(nowMs) ?: 0f
                stageOpacity = creditsMotion?.opacity(nowMs) ?: 0f
            } else {
                y = credits.top + offset(creditsCurves, nowMs) - canvasTop
                stageOpacity = 1f
            }
            if (creditsCurves.isNotEmpty()) moving = true
            if (stageOpacity > 0.001f && y + credits.height > 0f && y < viewH) {
                if (creditsTexture == null) {
                    raster.drawLine(credits, dpr)?.let { bitmap -> creditsTexture = gpu.uploadLine(bitmap) }
                }
                val from = if (creditsFocused) theme.creditsOpacity else theme.creditsFocusedOpacity
                val to = if (creditsFocused) theme.creditsFocusedOpacity else theme.creditsOpacity
                val t = ((nowMs - creditsFocusMs) / 350.0).toFloat()
                val eased = if (creditsFocusMs == 0.0) 1f else DECORATION_EASE.at(t)
                val opacity = from + (to - from) * eased
                val target = credits.staticColor
                for (i in 0..3) creditsColor[i] = creditsColorFrom[i] + (target[i] - creditsColorFrom[i]) * eased
                if (t < 1f && creditsFocusMs != 0.0) moving = true
                val texture = creditsTexture
                if (texture != null) {
                    val firstQuad = quads.size
                    val shown = if (stage) stageOpacity * theme.creditsFocusedOpacity else opacity
                    paintStatic(quads, credits, creditsColor, credits.left, y, shown, dpr, theme.restScale)
                    texture.place(quads, firstQuad, quads.size)
                }
            }
        }

        submit(gpu)
        drawnMs = nowMs
        return (playing && animating) || moving || gpu.needsPageReset()
    }

    /** Glides every line the scroll moved through view from where it was drawn. */
    private fun startScrollGlides(plan: Plan, before: Float, landed: Float, nowMs: Double) {
        val dpr = dpr
        val beforeTop = canvasTopAt(before)
        val afterTop = canvasTopAt(landed)
        val shifts = ArrayList<Float>(scrollLines.size)
        val tops = ArrayList<Pair<Float, Float>>(scrollLines.size + 1)
        val curves = ArrayList<MutableList<Curve>>(scrollLines.size + 1)
        for (index in scrollLines.indices) {
            val line = scrollLines[index]
            shifts.add(pixelShift(line.top - beforeTop, dpr) - pixelShift(line.top - afterTop, dpr))
            tops.add(line.top to line.height)
            curves.add(lines[index].curves)
        }
        creditsScrollLine?.let { tops.add(it.top to it.height) }
        curves.add(creditsCurves)
        startGlides(curves, tops, shifts, plan, before, viewport.height, nowMs, theme.lineScroll)
    }

    private fun nextJob(sigma: Float): BlurJob {
        if (blurJobCount == blurJobs.size) blurJobs.add(BlurJob())
        val job = blurJobs[blurJobCount++]
        job.quads.clear()
        job.sigma = sigma
        job.composite = quads.size
        job.placed = false
        quads.add()
        return job
    }

    /**
     * Draws the frame: the blur jobs into the atlas and blurred there, then the canvas, where each
     * job is one quad of the atlas in the place its quads would have been.
     */
    private fun submit(gpu: Gpu) {
        val dpr = dpr
        // Pack the jobs into rows of the atlas, each scaled down so its sigma spans 1.5 to 3 texels.
        var x = 0f
        var y = 0f
        var rowH = 0f
        jobQuads.clear()
        regions.clear()
        var anyUnplaced = false
        for (j in 0 until blurJobCount) {
            val job = blurJobs[j]
            val sigmaPx = job.sigma * dpr
            // What the job covers, and three sigma around it where the blur still shows.
            var left = 0f
            var top = 0f
            var right = 0f
            var bottom = 0f
            for (i in 0 until job.quads.size) {
                val r = job.quads[i].rect
                if (i == 0) {
                    left = r[0]; top = r[1]; right = r[0] + r[2]; bottom = r[1] + r[3]
                } else {
                    left = minOf(left, r[0]); top = minOf(top, r[1])
                    right = maxOf(right, r[0] + r[2]); bottom = maxOf(bottom, r[1] + r[3])
                }
            }
            val reach = 3f * job.sigma
            val rx = left - reach
            val ry = top - reach
            val rw = right - left + 2f * reach
            val rh = bottom - top + 2f * reach
            // A job wider than a row is drawn coarser until it fits; its blur hides the difference.
            var ds = coarseness(sigmaPx)
            while ((ceil(rw * dpr / ds) + 2f > ROW_WIDTH || ceil(rh * dpr / ds) + 2f > MAX_ATLAS) && ds < 256f) ds *= 2f
            val scale = dpr / ds
            val w = ceil(rw * dpr / ds) + 2f
            val h = ceil(rh * dpr / ds) + 2f
            if (x + w > ROW_WIDTH) {
                x = 0f
                y += rowH
                rowH = 0f
            }
            if (w > ROW_WIDTH || y + h > MAX_ATLAS) {
                anyUnplaced = true
                continue
            }
            val level = ln(ds) / ln(2f)
            for (i in 0 until job.quads.size) {
                val q = jobQuads.add(job.quads[i])
                q.rect[0] = (q.rect[0] - rx) * scale + x + 1f
                q.rect[1] = (q.rect[1] - ry) * scale + y + 1f
                q.rect[2] *= scale
                q.rect[3] *= scale
                q.wave[3] = level
            }
            val region = regions.add()
            region.rect[0] = x
            region.rect[1] = y
            region.rect[2] = w
            region.rect[3] = h
            region.params[0] = blurSigma(sigmaPx, ds) / ds
            job.placed = true
            job.atlasX = x
            job.atlasY = y
            job.scale = scale
            job.regionX = rx
            job.regionY = ry
            job.regionW = rw
            job.regionH = rh
            x += w
            rowH = maxOf(rowH, h)
        }
        val usedW = ROW_WIDTH.toInt()
        val usedH = ceil(y + rowH).toInt()
        val atlasH = gpu.atlasSizeFor(usedW, usedH).height.toFloat()

        // The composites: each job's place on the canvas, reading its region of the atlas, whose rows
        // the framebuffer counts from the bottom. A job that did not fit keeps an empty quad.
        for (j in 0 until blurJobCount) {
            val job = blurJobs[j]
            if (!job.placed) continue
            val q = quads[job.composite].reset()
            q.rect[0] = job.regionX
            q.rect[1] = job.regionY
            q.rect[2] = job.regionW
            q.rect[3] = job.regionH
            q.uv[0] = job.atlasX + 1f
            q.uv[1] = atlasH - (job.atlasY + 1f)
            q.uv[2] = job.atlasX + 1f + job.regionW * job.scale
            q.uv[3] = atlasH - (job.atlasY + 1f + job.regionH * job.scale)
            q.unlit.fill(1f)
            q.lit.fill(1f)
            q.ramp[2] = 1f
            q.wave[2] = Quad.BLURRED
        }
        for (i in regions.indices) {
            val rect = regions[i].rect
            rect[1] = atlasH - (rect[1] + rect[3])
        }
        // With the atlas full, what is left is drawn sharp, in place of its composite.
        if (anyUnplaced) {
            val out = quadsSpare
            out.clear()
            var next = 0
            for (index in 0 until quads.size) {
                while (next < blurJobCount && blurJobs[next].placed) next++
                val job = if (next < blurJobCount) blurJobs[next] else null
                if (job != null && job.composite == index) {
                    out.addAll(job.quads)
                    next++
                } else {
                    out.add(quads[index])
                }
            }
            quadsSpare = quads
            quads = out
        }

        gpu.begin()
        gpu.drawJobs(jobQuads, regions, usedW, usedH)
        gpu.drawCanvas(quads)
        gpu.end()
    }

    /**
     * Down the lyrics at a fixed pace per line, a pause at the bottom, a quick return to the top, a
     * pause there, and again. Only playback time counts, and a reader's scroll is picked up from.
     */
    private fun passiveScroll(song: Song, playing: Boolean, nowMs: Double): Boolean {
        val max = viewport.maxScroll.toDouble()
        val down = song.lines.size * settings.passiveSecondsPerLine.toDouble()
        val bottom = settings.passiveBottomPauseS.toDouble()
        val reset = settings.passiveResetS.toDouble()
        val top = settings.passiveTopPauseS.toDouble()
        val last = passiveLastMs
        passiveLastMs = nowMs
        if (!playing || max <= 0.0 || down <= 0.0) {
            passiveLastMs = Double.NaN
            return false
        }
        if (scroll.pausedUntil > nowMs) {
            // Carry on from wherever the reader leaves it.
            passiveS = (scroll.scrollTop / max) * down
            return true
        }
        if (!last.isNaN()) passiveS += minOf((nowMs - last) / 1000.0, 0.5)
        val period = down + bottom + reset + top
        val cycle = ((passiveS % period) + period) % period
        val target = when {
            cycle < down -> cycle / down * max
            cycle < down + bottom -> max
            cycle < down + bottom + reset -> {
                val u = (cycle - down - bottom) / reset
                max * (1.0 - u) * (1.0 - u)
            }
            else -> 0.0
        }
        if (abs(target.toFloat() - scroll.scrollTop) >= 0.5f) writeScrollTop(target.toFloat())
        return true
    }

    /**
     * Moves each line toward where its role puts it, and reports the box around what is sung.
     * Returns whether anything is still moving.
     */
    private fun placeStage(song: Song, lyric: Float, nowMs: Double, jumped: Boolean, animating: Boolean): Boolean {
        val measured = measured ?: return false
        val items = ArrayList<Stage.Item>(song.lines.size + 1)
        for (line in song.lines) {
            val kind = when {
                line.instrumental -> Stage.Kind.Instrumental
                line.blank -> Stage.Kind.Blank
                else -> Stage.Kind.Line
            }
            items.add(Stage.Item(kind, line.startS, line.endS))
        }
        val heights = ArrayList<Float>(song.lines.size + 1)
        for (layout in measured.lines) heights.add(layout.height)
        val credits = measured.credits
        if (credits != null) {
            val lastEnd = song.lines.fold(0f) { acc, l -> maxOf(acc, l.endS) }
            items.add(Stage.Item(Stage.Kind.Credits, lastEnd, Float.POSITIVE_INFINITY))
            heights.add(credits.height)
        }
        // Unsynced lyrics have nothing to follow, so the stage stays empty.
        val roles = if (animating) Stage.roles(items, lyric) else List(items.size) { Stage.Role.Queued }
        if (roles != stageRoles) {
            dom?.let { dom ->
                val elements = dom.lines.map { it.element } + listOfNotNull(dom.credits)
                for ((i, element) in elements.withIndex()) {
                    if (stageRoles.getOrNull(i) != roles.getOrNull(i)) {
                        val name = when (roles.getOrNull(i)) {
                            Stage.Role.Current -> "current"
                            Stage.Role.Previous -> "previous"
                            Stage.Role.Gone -> "gone"
                            else -> "queued"
                        }
                        element.setAttr("data-stage-role", name)
                    }
                }
                styleDirty = true
            }
            stageRoles = roles
        }
        val gap = Stage.GAP_EM * (measured.lines.firstOrNull()?.fontPx ?: 16f)
        val lastY = stageMotion.map { it.toY }
        val rests = Stage.targets(roles, heights, viewHeight, gap, lastY)
        val instant = jumped || theme.reducedMotion || stageMotion.size != items.size
        if (stageMotion.size != items.size) {
            stageMotion = rests.mapTo(ArrayList()) { (y, _) -> Stage.Motion.atRest(y, false) }
        }
        var moving = false
        for ((i, motion) in stageMotion.withIndex()) {
            val (y, visible) = rests[i]
            // A line coming into view rises from just below the floor.
            if (visible && !motion.visible && !instant) {
                motion.fromY = y + gap
                motion.toY = y + gap
            }
            motion.retarget(y, visible, nowMs, instant)
            if (motion.moving(nowMs)) moving = true
        }

        // The box around the sung lines, as the app draws a plate behind them.
        val scale = theme.activeScale
        var area: FloatArray? = null
        for ((i, role) in roles.withIndex()) {
            if (role != Stage.Role.Current && role != Stage.Role.Previous) continue
            if (items[i].kind != Stage.Kind.Line && items[i].kind != Stage.Kind.Credits) continue
            val layout = measured.lines.getOrNull(i) ?: credits ?: continue
            val y = rests[i].first
            val box = floatArrayOf(
                layout.left + layout.originX * (1f - scale),
                y + layout.height * (1f - scale) / 2f,
                layout.width * scale,
                layout.height * scale,
            )
            val a = area
            area = if (a == null) {
                box
            } else {
                val ax = minOf(a[0], box[0])
                val ay = minOf(a[1], box[1])
                floatArrayOf(ax, ay, maxOf(a[0] + a[2], box[0] + box[2]) - ax, maxOf(a[1] + a[3], box[1] + box[3]) - ay)
            }
        }
        if (!area.contentEquals(stageArea)) {
            stageArea = area
            onStageArea?.invoke(area?.copyOf())
        }
        return moving
    }

    private fun requestFrame() {
        requestFrame?.invoke()
    }
}

/** Credits: static text at the resting line scale. */
private fun paintStatic(
    out: QuadList,
    layout: LineLayout,
    color: FloatArray,
    x: Float,
    y: Float,
    opacity: Float,
    dpr: Float,
    scale: Float,
) {
    val alpha = color[3] * opacity
    val r0 = color[0] * alpha
    val g0 = color[1] * alpha
    val b0 = color[2] * alpha
    val cy = layout.height / 2f
    for (s in layout.slots.indices) {
        val slot = layout.slots[s]
        val p = slot.placement
        for (g in slot.glyphs.indices) {
            val r = slot.glyphs[g].rect
            val q = out.add()
            q.rect[0] = r.x * scale + x
            q.rect[1] = cy + (r.y - cy) * scale + y
            q.rect[2] = r.w * scale
            q.rect[3] = r.h * scale
            q.uv[0] = r.x * dpr - p.originX + p.texX
            q.uv[1] = r.y * dpr - p.originY + p.texY
            q.uv[2] = r.right * dpr - p.originX + p.texX
            q.uv[3] = r.bottom * dpr - p.originY + p.texY
            q.unlit[0] = r0; q.unlit[1] = g0; q.unlit[2] = b0; q.unlit[3] = alpha
            q.lit[0] = r0; q.lit[1] = g0; q.lit[2] = b0; q.lit[3] = alpha
            q.ramp[2] = 1f
            q.wave[2] = Quad.TEXT
        }
    }
}

/** A CSS pixel length, never in exponent notation. */
private fun cssPx(value: Float): String = String.format(Locale.ROOT, "%.3fpx", value)
