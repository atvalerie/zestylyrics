package com.tx24.spicyplayer.lyrics.braccato.paint

import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.core.Group
import com.tx24.spicyplayer.lyrics.braccato.core.Line
import com.tx24.spicyplayer.lyrics.braccato.core.Part
import com.tx24.spicyplayer.lyrics.braccato.core.RowKind
import com.tx24.spicyplayer.lyrics.braccato.core.SyncType
import com.tx24.spicyplayer.lyrics.braccato.css.CssEnv
import com.tx24.spicyplayer.lyrics.braccato.css.Element
import com.tx24.spicyplayer.lyrics.braccato.css.StyleEngine
import com.tx24.spicyplayer.lyrics.braccato.gpu.Quad
import com.tx24.spicyplayer.lyrics.braccato.gpu.QuadList
import com.tx24.spicyplayer.lyrics.braccato.layout.BuiltInStyles
import com.tx24.spicyplayer.lyrics.braccato.layout.Glyph
import com.tx24.spicyplayer.lyrics.braccato.layout.Ink
import com.tx24.spicyplayer.lyrics.braccato.layout.LineLayout
import com.tx24.spicyplayer.lyrics.braccato.layout.Owner
import com.tx24.spicyplayer.lyrics.braccato.layout.PartStyle
import com.tx24.spicyplayer.lyrics.braccato.layout.Rect
import com.tx24.spicyplayer.lyrics.braccato.layout.ShadowStates
import com.tx24.spicyplayer.lyrics.braccato.layout.Slot
import com.tx24.spicyplayer.lyrics.braccato.layout.SweepMap
import com.tx24.spicyplayer.lyrics.braccato.theme.CommentSettings
import com.tx24.spicyplayer.lyrics.braccato.theme.Motion
import com.tx24.spicyplayer.lyrics.braccato.theme.Theme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import com.tx24.spicyplayer.lyrics.braccato.layout.Placement as TexturePlacement

class PaintTest {
    private val defaults: Theme by lazy {
        val html = Element("html")
        val container = html.child("body").child("div", "blyrics-container brs-layout").setAttr("data-sync", "richsync")
        container.child("div", "blyrics--line")
        val engine = StyleEngine(BuiltInStyles.withTheme(""), CssEnv(1080f, 2400f))
        Theme.read(container, engine, CommentSettings.parse(""), Theme.rootFontPx(engine, container))
    }

    private fun placement(saturate: Float = 1f, brightness: Float = 1f, x: Float = 0f, y: Float = 0f) = Placement(
        x = x,
        y = y,
        dpr = 1f,
        opacity = 1f,
        entry = 1f,
        hoverScale = 1f to 0f,
        hoverColor = null,
        hovered = 0f,
        saturate = saturate,
        brightness = brightness,
        snap = true,
    )

    private fun part(
        startS: Float,
        durationS: Float,
        lettered: Boolean = false,
        longWord: Boolean = false,
        lineSynced: Boolean = false,
    ) = Part("word", startS, durationS, 0, 0, false, lineSynced, longWord, lettered, false, false)

    private fun line(startS: Float, durationS: Float, vararg parts: Part): Line {
        val line = Line(startS, durationS, null, false, false, false, "en")
        line.parts += parts
        line.groups += Group(0, RowKind.Main, parts.indices.toMutableList(), false, false, false)
        return line
    }

    private fun live(lyric: Float, sync: SyncType = SyncType.Richsync) = Moment(lyric, 0.0, sync)

    private fun style(pastOpacity: Float = 1f, rest: Motion = Motion.IDENTITY, letters: Int = 4) = PartStyle(
        inactive = floatArrayOf(1f, 1f, 1f, 0.5f),
        active = floatArrayOf(1f, 1f, 1f, 1f),
        glow = floatArrayOf(1f, 1f, 1f, 0.5f),
        em = 40f,
        letters = letters,
        atomic = true,
        pastOpacity = pastOpacity,
        rest = rest,
    )

    /** One 100x50 word at the line's origin, its texels at (10, 20) in the texture. */
    private fun wordLayout(vararg extra: Slot): LineLayout {
        val layout = LineLayout(height = 50f, width = 200f)
        val rect = Rect(0f, 0f, 100f, 50f)
        layout.slots += Slot(
            Ink.Text(emptyList()),
            Owner.Part(0),
            rect,
            margin = 8f,
            halo = true,
            glyphs = mutableListOf(Glyph(rect, null, SweepMap(0f, 100f, 0f, 1f))),
            placement = TexturePlacement(texX = 10f, texY = 20f),
        )
        layout.slots += extra
        layout.parts += style()
        layout.groups += rect
        return layout
    }

    /** What a quad's ramp makes of texel (u, v), clamped as the shader does. */
    private fun lit(ramp: FloatArray, u: Float, v: Float = 0f): Float =
        (u * ramp[0] + v * ramp[1] + ramp[2]).coerceIn(0f, 1f)

    @Test
    fun `line filters work as css filters`() {
        val red = floatArrayOf(1f, 0f, 0f, 0.5f)
        assertArrayEquals(red, filtered(red, placement(1f, 1f), FloatArray(4)), 0f)
        // saturate(0) leaves the luminance, as grey; the alpha is untouched.
        val grey = filtered(red, placement(0f, 1f), FloatArray(4))
        for (i in 0 until 3) assertEquals(0.213f, grey[i], 1e-6f)
        assertEquals(0.5f, grey[3])
        // brightness() scales the channels, clamped.
        assertArrayEquals(
            floatArrayOf(0.6f, 1f, 0.3f, 1f),
            filtered(floatArrayOf(0.4f, 0.8f, 0.2f, 1f), placement(1f, 1.5f), FloatArray(4)),
            1e-6f,
        )
    }

    @Test
    fun `line scale through a line's life`() {
        val theme = defaults.copy(
            animateLineScale = true,
            restScale = 0.9f,
            activeScale = 1.1f,
            scaleDurationS = 0.2f,
            enterEasing = Easing.Linear,
            exitEasing = Easing.Linear,
        )
        val l = line(10f, 2f, part(10f, 2f))
        fun scale(phase: Phase, moment: Moment) = lineScale(l, phase, moment, theme)
        fun share(phase: Phase, moment: Moment) = activeShare(l, phase, moment, theme)
        assertEquals(0.9f, scale(Phase.Idle, live(10.5f)), 1e-6f)
        // Live a little early: still at rest until the line starts.
        assertEquals(0.9f, scale(Phase.Live, live(9.9f)), 1e-6f)
        assertEquals(0f, share(Phase.Live, live(9.9f)), 1e-6f)
        assertEquals(1.0f, scale(Phase.Live, live(10.1f)), 1e-4f)
        assertEquals(0.5f, share(Phase.Live, live(10.1f)), 1e-4f)
        assertEquals(1.1f, scale(Phase.Live, live(11f)), 1e-6f)
        assertEquals(1f, share(Phase.Live, live(11f)), 1e-6f)
        // The exit runs on the wall clock, back to rest, and stays there.
        val exiting = Phase.Exiting(sinceMs = 1000.0, lyricS = 12f)
        assertEquals(1.1f, scale(exiting, Moment(12f, 1000.0, SyncType.Richsync)), 1e-6f)
        assertEquals(1.0f, scale(exiting, Moment(12f, 1100.0, SyncType.Richsync)), 1e-4f)
        assertEquals(0.5f, share(exiting, Moment(12f, 1100.0, SyncType.Richsync)), 1e-4f)
        assertEquals(0.9f, scale(exiting, Moment(12f, 1200.0, SyncType.Richsync)), 1e-6f)
        assertEquals(0.9f, scale(exiting, Moment(12f, 5000.0, SyncType.Richsync)), 1e-6f)
        assertEquals(0f, share(exiting, Moment(12f, 5000.0, SyncType.Richsync)), 1e-6f)
        // Switched off: always at rest.
        assertEquals(0.9f, lineScale(l, Phase.Live, live(11f), theme.copy(animateLineScale = false)), 1e-6f)
    }

    @Test
    fun `exit fade and exit length`() {
        val theme = defaults.copy(animateFade = true, fadeOutS = 0.5f, fadeOutEasing = Easing.Linear, scaleDurationS = 0.2f)
        assertEquals(500.0, exitMs(theme), 1e-3)
        assertEquals(200.0, exitMs(theme.copy(animateFade = false)), 1e-3)
        assertEquals(500.0, exitMs(theme.copy(scaleDurationS = 0.1f)), 1e-3)
        assertEquals(800.0, exitMs(theme.copy(scaleDurationS = 0.8f)), 1e-3)

        val exiting = Phase.Exiting(sinceMs = 1000.0, lyricS = 3f)
        fun at(ms: Double) = Moment(3.2f, ms, SyncType.Richsync)
        val glow = floatArrayOf(1f, 1f, 1f, 0.5f)
        val sung = part(2f, 0.5f)
        assertEquals(1f, wordLook(sung, exiting, at(1000.0), theme, glow).lit, 1e-6f)
        assertEquals(0.5f, exitFade(1000.0, at(1250.0), theme), 1e-6f)
        val half = wordLook(sung, exiting, at(1250.0), theme, glow)
        assertEquals(0.5f, half.lit, 1e-6f)
        assertEquals(ALL_LIT, half.edge)
        assertEquals(0f, half.glow)
        assertEquals(0f, wordLook(sung, exiting, at(1500.0), theme, glow).lit, 1e-6f)
        // A word the line never reached stays dark through the exit.
        assertEquals(0f, wordLook(part(4f, 0.5f), exiting, at(1000.0), theme, glow).lit, 0f)
        // Without the fade the lit words go at once.
        assertEquals(1f, exitFade(1000.0, at(1000.0), theme.copy(animateFade = false)), 0f)
        assertEquals(0f, wordLook(sung, exiting, at(1000.0), theme.copy(animateFade = false), glow).lit, 0f)

        // A sung word's past opacity eases back to 1 with the exit.
        val faded = style(pastOpacity = 0.4f)
        val word = part(1f, 1f)
        assertEquals(0.4f, pastOpacity(word, faded, Phase.Live, live(3f), theme), 1e-6f)
        assertEquals(0.4f, pastOpacity(word, faded, exiting, at(1000.0), theme), 1e-6f)
        assertEquals(0.7f, pastOpacity(word, faded, exiting, at(1250.0), theme), 1e-6f)
        assertEquals(1f, pastOpacity(word, faded, exiting, at(1500.0), theme), 1e-6f)
        assertEquals(1f, pastOpacity(word, faded, Phase.Idle, live(3f), theme), 0f)
        // Only word-by-word timing has a past.
        assertEquals(1f, pastOpacity(word, faded, Phase.Live, live(3f, SyncType.Synced), theme), 0f)
    }

    @Test
    fun `a word's sweep ramp mid-syllable`() {
        val theme = defaults.copy(animateWobble = false, animateSwipe = true, animateGlow = true, activeScale = 1f)
        val l = line(0f, 1f, part(0f, 1f))
        val layout = wordLayout()
        val out = QuadList()
        val under = QuadList()
        val blurs = BlurList()
        paintLine(out, under, blurs, l, layout, Phase.Live, live(0.5f), placement(x = 5f, y = 7f), theme)
        assertEquals(1, out.size)
        assertEquals(0, under.size)
        val q = out[0]
        assertArrayEquals(floatArrayOf(5f, 7f, 100f, 50f), q.rect, 1e-4f)
        assertArrayEquals(floatArrayOf(10f, 20f, 110f, 70f), q.uv, 1e-4f)
        assertArrayEquals(floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f), q.unlit, 1e-6f)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, 1f), q.lit, 1e-6f)
        assertEquals(Quad.TEXT, q.wave[2])

        // The edge sits where the swipe has got to, and the ramp falls from 1 to 0 over the fade
        // after it, in texels of the word.
        val settings = theme.settings
        val progress = theme.swipeEasing.at((0.5f + settings.swipeLeadRatio) / settings.swipeDurationRatio)
        val edge = theme.swipeStartFrom + (theme.swipeStartTo - theme.swipeStartFrom) * progress
        assertTrue(edge > 0f && edge < 1f)
        val fade = theme.swipeFade()
        val edgeU = edge * 100f + 10f
        assertEquals(1f, lit(q.ramp, edgeU), 1e-3f)
        assertEquals(0.5f, lit(q.ramp, edgeU + fade * 50f), 1e-3f)
        assertEquals(0f, lit(q.ramp, edgeU + fade * 100f), 1e-3f)
        assertEquals(1f, lit(q.ramp, 10f), 0f)
        assertEquals(0f, lit(q.ramp, 110f), 0f)
        assertEquals(0f, q.ramp[1], 0f)

        // Its glow: the same quad in the glow colour, nothing where unlit, blurred by the shrinking radius.
        assertEquals(1, blurs.size)
        val glow = blurs[0]
        val span = maxOf(1f * theme.glowDurationRatio, theme.glowMinS)
        assertEquals(theme.glowRadiusPx * (1f - theme.glowEasing.at(0.5f / span)), glow.sigma, 1e-4f)
        assertEquals(1, glow.quads.size)
        val g = glow.quads[0]
        assertArrayEquals(q.rect, g.rect, 0f)
        assertArrayEquals(q.ramp, g.ramp, 0f)
        assertArrayEquals(FloatArray(4), g.unlit, 0f)
        assertArrayEquals(floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f), g.lit, 1e-6f)

        // Before the word: unlit and still. Once swept: wholly lit.
        assertEquals(edge, wordLook(l.parts[0], Phase.Live, live(0.5f), theme, layout.parts[0].glow).edge, 1e-5f)
        assertEquals(ALL_LIT, wordLook(l.parts[0], Phase.Live, live(-0.1f), theme, layout.parts[0].glow).edge)
        assertEquals(0f, wordLook(l.parts[0], Phase.Live, live(-0.1f), theme, layout.parts[0].glow).lit)
        val done = wordLook(l.parts[0], Phase.Live, live(5f), theme, layout.parts[0].glow)
        assertEquals(1f, lit(sweepRamp(layout.slots[0], layout.slots[0].glyphs[0], done.edge, fade, 1f), 110f), 0f)
        // No swipe: the whole word lights at once.
        val noSwipe = wordLook(l.parts[0], Phase.Live, live(0.5f), theme.copy(animateSwipe = false), layout.parts[0].glow)
        assertEquals(ALL_LIT, noSwipe.edge)
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 0f), sweepRamp(layout.slots[0], layout.slots[0].glyphs[0], ALL_LIT, fade, 1f), 0f)
    }

    @Test
    fun `the letter wave on a long word`() {
        val theme = defaults.copy(
            animateWobble = true,
            waveS = 0.9f,
            waveEmphasisScale = 1.2f,
            waveCrest = Motion(tyEm = -0.05f, sx = 1.5f, sy = 1.5f),
            waveSettle = Motion(tyEm = -0.02f),
            waveSpread = Motion(txEm = 0.1f),
            waveGlow = 0.5f,
            waveRiseEasing = Easing.Linear,
            waveFallEasing = Easing.Linear,
            swipeStartFrom = -0.2f,
            swipeStartTo = 1.4f,
            swipeEndFrom = -0.1f,
            swipeEndTo = 1.5f,
        )
        val settings = CommentSettings.parse("")
        assertEquals(0.1f, settings.swipeLeadRatio, 0f)
        assertEquals(1.6f, settings.swipeDurationRatio, 0f)
        val t = theme.copy(settings = settings)
        val held = part(0f, 2f, lettered = true, longWord = true)
        val frames = Keyframes()
        val pose = Pose()
        fun wave(p: Part, index: Int, lyric: Float, outward: Float = -1f): Pair<Motion, Float> {
            val near = letterWave(p, index, 6, outward, Phase.Live, live(lyric), t, frames, pose)
            return pose.toMotion() to near
        }
        // The first letter's wave runs over 533ms of lighting / 0.4 from the word's start: a fifth
        // of the way through it is half way up to the crest.
        val (rising, near) = wave(held, 0, 0.26667f)
        assertEquals(1.1f, rising.sx, 1e-3f)
        assertEquals(1.1f, rising.sy, 1e-3f)
        assertEquals(-0.025f, rising.tyEm, 1e-3f)
        assertEquals(-0.05f, rising.txEm, 1e-3f)
        assertEquals(0.5f, near, 1e-3f)
        // The last letter has not been reached yet.
        val (waiting, notYet) = wave(held, 5, 0.26667f)
        assertEquals(Motion.IDENTITY, waiting)
        assertEquals(0f, notYet)
        // At its crest, the held word's letter swells by the emphasis and moves out by the spread.
        val (crest, top) = wave(held, 0, 0.53333f)
        assertEquals(1.2f, crest.sx, 1e-3f)
        assertEquals(-0.05f, crest.tyEm, 1e-3f)
        assertEquals(-0.1f, crest.txEm, 1e-3f)
        assertEquals(1f, top, 1e-3f)
        assertEquals(0.1f, wave(held, 0, 0.53333f, outward = 1f).first.txEm, 1e-3f)
        // The last letter crests later, as the sweep reaches it: 1667ms in, plus its rise.
        assertEquals(1.2f, wave(held, 5, 1.66667f + 0.53333f).first.sx, 1e-3f)
        assertEquals(1f, wave(held, 5, 1.6f).first.sx, 1e-6f)
        // Settled once the wave is over.
        val (settled, after) = wave(held, 0, 3f)
        assertEquals(Motion(tyEm = -0.02f), settled)
        assertEquals(0f, after, 1e-6f)
        // A word that is not held keeps its size and does not spread or glow.
        val (short, shortNear) = wave(part(0f, 2f, lettered = true), 0, 0.53333f)
        assertEquals(1f, short.sx, 1e-6f)
        assertEquals(0f, short.txEm, 1e-6f)
        assertEquals(-0.05f, short.tyEm, 1e-3f)
        assertEquals(0f, shortNear)
        // No wave unless lettered, live and timed.
        assertEquals(Motion.IDENTITY, wave(part(0f, 2f, longWord = true), 0, 0.5f).first)
        letterWave(held, 0, 6, 0f, Phase.Idle, live(0.5f), t, frames, pose)
        assertEquals(Motion.IDENTITY, pose.toMotion())
        letterWave(held, 0, 6, 0f, Phase.Live, live(0.5f), t.copy(animateWobble = false), frames, pose)
        assertEquals(Motion.IDENTITY, pose.toMotion())
    }

    @Test
    fun `wobble follows the word and skips long groups`() {
        val theme = defaults.copy(
            animateWobble = true,
            wobbleS = 1f,
            wobbleDurationRatio = 0f,
            wobbleEasing = Easing.Linear,
            wobbleFrom = Motion.IDENTITY,
            wobblePeak = Motion(sx = 1.2f),
            wobbleSettle = Motion(sx = 1.1f),
            wobbleTo = Motion.IDENTITY,
            wobblePeakOffset = 0.25f,
            wobbleSettleOffset = 0.75f,
            wobblePeakEasing = Easing.Linear,
        )
        val frames = Keyframes()
        val pose = Pose()
        fun sx(lyric: Float, long: Boolean = false, phase: Phase = Phase.Live) =
            wobble(1f, 1f, long, phase, live(lyric), theme, frames, pose).sx
        assertEquals(1f, sx(0.5f), 0f)
        assertEquals(1.1f, sx(1.125f), 1e-5f)
        assertEquals(1.2f, sx(1.25f), 1e-5f)
        assertEquals(1.15f, sx(1.5f), 1e-5f)
        assertEquals(1.1f, sx(1.75f), 1e-5f)
        assertEquals(1f, sx(3f), 1e-5f)
        assertEquals(1f, sx(1.25f, long = true), 0f)
        assertEquals(1f, sx(1.25f, phase = Phase.Idle), 0f)
    }

    @Test
    fun `rest pose rises away as the word is sung`() {
        val theme = defaults.copy(reducedMotion = false, wordRiseExtraS = 0f, wordRiseEasing = Easing.Linear, animateFade = true, fadeOutS = 0.5f, fadeOutEasing = Easing.Linear)
        val rest = Motion(tyEm = 0.2f)
        val s = style(rest = rest)
        val word = part(1f, 1f)
        val pose = Pose()
        assertEquals(rest, restPose(word, s, Phase.Idle, live(1.5f), theme, pose).toMotion())
        assertEquals(0.1f, restPose(word, s, Phase.Live, live(1.5f), theme, pose).tyEm, 1e-6f)
        assertEquals(Motion.IDENTITY, restPose(word, s, Phase.Live, live(3f), theme, pose).toMotion())
        val exiting = Phase.Exiting(1000.0, 3f)
        assertEquals(0.1f, restPose(word, s, exiting, Moment(3f, 1250.0, SyncType.Richsync), theme, pose).tyEm, 1e-6f)
        assertEquals(Motion.IDENTITY, restPose(word, s, Phase.Live, live(0f), theme.copy(reducedMotion = true), pose).toMotion())
        assertEquals(Motion.IDENTITY, restPose(word, s, Phase.Live, live(0f, SyncType.Synced), theme, pose).toMotion())
    }

    @Test
    fun `shadows and the romanization box go under the text`() {
        val theme = defaults.copy(animateWobble = false, animateGlow = false)
        val pillRect = Rect(0f, 60f, 80f, 30f)
        val layout = wordLayout(
            Slot(Ink.Pill(4f, true), Owner.Pill, pillRect, 0f, false, mutableListOf(Glyph(pillRect, null, SweepMap()))),
        )
        val wordRect = Rect(0f, 0f, 100f, 50f)
        layout.slots.add(
            0,
            Slot(Ink.Shadow(emptyList(), emptyList(), ShadowStates.ALL), Owner.Part(0), wordRect, 8f, false),
        )
        layout.pillColor = floatArrayOf(1f, 0f, 0f, 0.5f)
        val out = QuadList()
        val under = QuadList()
        paintLine(out, under, BlurList(), line(0f, 1f, part(0f, 1f)), layout, Phase.Idle, live(0f), placement(), theme)
        assertEquals(1, out.size)
        assertEquals(2, under.size)
        // The pill first, then the word's shadow.
        assertArrayEquals(floatArrayOf(0.5f, 0f, 0f, 0.5f), under[0].lit, 1e-6f)
        assertEquals(Quad.COLOR, under[1].wave[2])
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f), under[1].lit, 0f)
        val scale = theme.restScale
        // Scaled about the line's left edge and middle, the shadow's margin included.
        assertEquals(-8f * scale + 25f * (1f - scale), under[1].rect[1], 1e-4f)
        assertEquals(116f * scale, under[1].rect[2], 1e-4f)
    }

    @Test
    fun `blur lists reuse their blurs`() {
        val theme = defaults.copy(animateWobble = false, animateGlow = true)
        val blurs = BlurList()
        val layout = wordLayout()
        val l = line(0f, 1f, part(0f, 1f))
        paintLine(QuadList(), QuadList(), blurs, l, layout, Phase.Live, live(0.1f), placement(), theme)
        assertEquals(1, blurs.size)
        val first = blurs[0]
        blurs.clear()
        assertEquals(0, blurs.size)
        paintLine(QuadList(), QuadList(), blurs, l, layout, Phase.Live, live(0.2f), placement(), theme)
        assertSame(first, blurs[0])
        assertEquals(1, first.quads.size)
        // A plain list works too.
        val plain = ArrayList<Blur>()
        paintLine(QuadList(), QuadList(), plain, l, layout, Phase.Live, live(0.2f), placement(), theme)
        assertNotEquals(first, plain[0])
        assertEquals(first.sigma, plain[0].sigma, 0f)
    }

    @Test
    fun `quad lists insert in place`() {
        val list = QuadList()
        list.add().rect[0] = 1f
        list.add().rect[0] = 2f
        list.insert(1).rect[0] = 3f
        list.insert(0).rect[0] = 4f
        list.insert(4).rect[0] = 5f
        assertEquals(listOf(4f, 1f, 3f, 2f, 5f), list.toList().map { it.rect[0] })
    }
}
