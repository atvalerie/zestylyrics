package com.tx24.spicyplayer.lyrics.braccato.view

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import coil.imageLoader
import coil.request.ImageRequest
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.braccato.BraccatoOptions
import com.tx24.spicyplayer.lyrics.braccato.core.TtmlParser
import com.tx24.spicyplayer.lyrics.braccato.core.lyricsOptions
import com.tx24.spicyplayer.lyrics.braccato.core.toBraccatoLyrics
import com.tx24.spicyplayer.lyrics.braccato.core.withAppDecorations
import com.tx24.spicyplayer.lyrics.braccato.gpu.BraccatoSurface
import com.tx24.spicyplayer.lyrics.braccato.layout.FontStore
import com.tx24.spicyplayer.lyrics.braccato.rics.compileTheme
import com.tx24.spicyplayer.lyrics.spicy.canvas.ActiveLineDirection
import com.tx24.spicyplayer.lyrics.spicy.canvas.LyricsLayoutMetrics
import com.tx24.spicyplayer.lyrics.spicy.canvas.LyricsViewState
import com.tx24.spicyplayer.lyrics.spicy.canvas.PinnedFooterMode
import com.tx24.spicyplayer.lyrics.spicy.canvas.lyricsMaskStops
import com.tx24.spicyplayer.lyrics.spicy.models.FooterLine
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsFooter
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The Braccato renderer: a theme-styled lyrics view drawn with GLES on its own thread. */
@Composable
fun BraccatoLyricsView(
    lines: List<TimedLine>,
    ttml: String?,
    durationMs: Long,
    lyricsType: LyricsType,
    songwriters: List<String>,
    translationLanguage: String?,
    translations: List<String?>?,
    options: BraccatoOptions,
    currentTimeMs: () -> Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    romanize: Boolean,
    fontSizeScale: Float,
    visible: () -> Boolean,
    focusLiftPx: Float,
    activeLineTopPx: Float?,
    modifier: Modifier = Modifier,
    /** Scales the top and bottom edge fade; under 1 for a window too small for the full one. */
    maskScale: Float = 1f,
    /** False leaves the top edge unfaded. */
    fadeTop: Boolean = true,
    /** Shares which way the sung line lies once scrolled away, and takes the button back to it. */
    viewState: LyricsViewState? = null,
    /** How long after a reader's last scroll the lyrics follow the song again; null waits for the button. */
    resumeAfterMs: Double? = USER_SCROLL_PAUSE_MS,
    /** Where the lyrics come from and who synced them, shown under them; the writers are the renderer's own. */
    footer: LyricsFooter? = null,
    /** The credits the screen pins in place, left out here. */
    pinnedFooter: PinnedFooterMode = PinnedFooterMode.Off,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val onSeekUpdated by rememberUpdatedState(onSeek)
    val viewStateUpdated by rememberUpdatedState(viewState)
    val timeUpdated by rememberUpdatedState(currentTimeMs)
    val playingUpdated by rememberUpdatedState(isPlaying)
    val visibleUpdated by rememberUpdatedState(visible)

    val surface = remember { BraccatoSurface(context) }
    val contentEnd = remember { mutableFloatStateOf(Float.NaN) }
    // Made on the render thread, where it lives: reading the stylesheets is too slow for the main thread.
    val holder = remember {
        val holder = arrayOfNulls<BraccatoRenderer>(1)
        val main = Handler(Looper.getMainLooper())
        surface.post {
            val renderer = BraccatoRenderer(context, density)
            renderer.requestFrame = surface::requestFrame
            renderer.onSeek = { ms -> main.post { onSeekUpdated(ms) } }
            renderer.onActiveLineSide = { side ->
                main.post {
                    viewStateUpdated?.activeLineDirection = when {
                        side < 0 -> ActiveLineDirection.Above
                        side > 0 -> ActiveLineDirection.Below
                        else -> null
                    }
                }
            }
            renderer.onContentEnd = { y -> main.post { contentEnd.floatValue = y } }
            renderer.onImageWanted = { url ->
                main.post { loadImage(context, url) { bitmap -> surface.post { renderer.imageLoaded(url, bitmap) } } }
            }
            holder[0] = renderer
            surface.setCallbacks(renderer)
        }
        holder
    }
    DisposableEffect(surface) {
        onDispose {
            surface.post { holder[0]?.destroy() }
            surface.release()
            viewStateUpdated?.activeLineDirection = null
        }
    }
    if (viewState != null) {
        SideEffect {
            viewState.shownFooter = footer
            viewState.footerAlignEnd = false
        }
        DisposableEffect(viewState) { onDispose { viewState.shownFooter = null } }
    }
    val footerLines = remember(footer, pinnedFooter) {
        footer?.lines().orEmpty().filterNot { it.kind == FooterLine.Kind.WRITERS || pinnedFooter.pins(it.kind) }
    }

    fun send(block: BraccatoRenderer.() -> Unit) {
        surface.post { holder[0]?.block() }
        surface.requestFrame()
    }

    LaunchedEffect(resumeAfterMs) { send { setResumeAfter(resumeAfterMs) } }
    val scrollRequests = viewState?.scrollToActiveRequests ?: 0
    var handledRequests by remember { mutableIntStateOf(scrollRequests) }
    LaunchedEffect(scrollRequests) {
        if (scrollRequests == handledRequests) return@LaunchedEffect
        handledRequests = scrollRequests
        send { resumeAutoscroll() }
    }

    // Themes are written in RICS; what it compiles to is the stylesheet.
    val compiledCss by produceState<String?>(null, options.themeCss) {
        value = withContext(Dispatchers.Default) { compileTheme(options.themeCss) }
    }
    val themeOptions = options.copy(font = null)
    LaunchedEffect(themeOptions, compiledCss) {
        val css = compiledCss ?: return@LaunchedEffect
        send { setTheme(themeOptions.copy(themeCss = css)) }
    }
    LaunchedEffect(options.font) { send { setUserFont(options.font) } }
    LaunchedEffect(compiledCss) {
        val css = compiledCss ?: return@LaunchedEffect
        val fonts = FontStore.get(context).load(css)
        send { setFonts(fonts) }
    }

    LaunchedEffect(lines, ttml, durationMs, lyricsType, romanize, translations, translationLanguage, songwriters) {
        val (lyrics, songOptions) = withContext(Dispatchers.Default) {
            val withTranslations = if (translations == null) lines else lines.mapIndexed { i, line ->
                translations.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { line.copy(translation = it) } ?: line
            }
            val parsed = ttml?.let { TtmlParser.parse(it, durationMs.toDouble()) }?.takeIf { it.lyrics.isNotEmpty() }
            val lyrics = if (parsed != null) {
                withAppDecorations(parsed.lyrics, withTranslations, lyricsType, romanize, translationLanguage)
            } else toBraccatoLyrics(withTranslations, lyricsType, romanize, translationLanguage, durationMs.toDouble())
            lyrics to lyricsOptions(songwriters, language = parsed?.language, noLyrics = lines.isEmpty(), songKey = songKey(lines))
        }
        send { setLyrics(lyrics, songOptions) }
    }

    LaunchedEffect(activeLineTopPx, density) { send { setFocusTop(activeLineTopPx?.div(density)) } }

    // The player's time, read a few times a second and carried forward between reads by the renderer.
    LaunchedEffect(Unit) {
        var shown: Boolean? = null
        while (true) {
            val nowVisible = visibleUpdated()
            if (nowVisible != shown) {
                shown = nowVisible
                send { setHidden(!nowVisible) }
            }
            if (nowVisible) {
                val timeS = timeUpdated() / 1000.0
                val playing = playingUpdated
                val eventMs = System.nanoTime() / 1e6
                surface.post { holder[0]?.setSnapshot(timeS, playing, eventMs) }
            }
            delay(if (playingUpdated) SNAPSHOT_PLAYING_MS else SNAPSHOT_PAUSED_MS)
        }
    }
    LaunchedEffect(isPlaying) {
        val timeS = timeUpdated() / 1000.0
        val eventMs = System.nanoTime() / 1e6
        send { setSnapshot(timeS, isPlaying, eventMs) }
    }

    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        LaunchedEffect(widthPx, fontSizeScale, lyricsType, density) {
            // The theme's sizes are in rem with 3rem as the lyric size: the app's own lyric size sets it.
            val lyricSp = LyricsLayoutMetrics.baseFontSizeSp(lyricsType, widthPx / density) * fontSizeScale
            send { setRootFontPx(lyricSp / 3f) }
        }
        val stops = remember(heightPx, density, maskScale, fadeTop) { lyricsMaskStops(heightPx, density * maskScale, fadeTop) }
        LaunchedEffect(stops) {
            val fade = floatArrayOf(stops.outerTop, stops.innerTop, stops.innerBottom, stops.outerBottom)
            send { setEdgeFade(fade) }
        }
        AndroidView(factory = { surface }, modifier = Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(surface) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onDragEnd = {
                            val velocity = tracker.calculateVelocity().y / density
                            send { fling(velocity, System.nanoTime() / 1e6) }
                        },
                        onDragCancel = { send { release(System.nanoTime() / 1e6) } },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            send { drag(dy / density, System.nanoTime() / 1e6) }
                        },
                    )
                }
                .pointerInput(surface) {
                    detectTapGestures { at ->
                        send { tap(at.x / density, at.y / density, System.nanoTime() / 1e6) }
                    }
                },
        )
        BraccatoFooter(footerLines, contentEnd, SIDE_EDGE, stops) { line -> viewStateUpdated?.requestProfile(line) }
    }
}

private const val SNAPSHOT_PLAYING_MS = 100L
private const val SNAPSHOT_PAUSED_MS = 250L

/** Lines from another source for the same song keep this key, so they swap in place. */
private fun songKey(lines: List<TimedLine>): String =
    lines.asSequence().take(4).joinToString("\n") { line -> line.words.joinToString("") { it.text } }

private fun loadImage(context: android.content.Context, url: String, done: (Bitmap) -> Unit) {
    val request = ImageRequest.Builder(context)
        .data(url)
        .allowHardware(false)
        .target(onSuccess = { drawable -> (drawable as? BitmapDrawable)?.bitmap?.let(done) })
        .build()
    context.imageLoader.enqueue(request)
}
