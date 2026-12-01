package com.tx24.spicyplayer.lyrics.braccato.theme

import com.tx24.spicyplayer.lyrics.braccato.core.Strings

/**
 * A 2D transform made of translations and scales only, which is all the word and letter keyframes
 * use. Translations are kept in both em and px so they can be resolved against each word's size.
 */
data class Motion(
    val txEm: Float = 0f,
    val tyEm: Float = 0f,
    val txPx: Float = 0f,
    val tyPx: Float = 0f,
    val sx: Float = 1f,
    val sy: Float = 1f,
) {
    /** Composes this after [inner] (both about the same origin). */
    fun then(inner: Motion): Motion = Motion(
        txEm = txEm + inner.txEm * sx,
        tyEm = tyEm + inner.tyEm * sy,
        txPx = txPx + inner.txPx * sx,
        tyPx = tyPx + inner.tyPx * sy,
        sx = sx * inner.sx,
        sy = sy * inner.sy,
    )

    /** The translation in px for a font size of [em] px. */
    fun offsetPx(em: Float): Pair<Float, Float> = Pair(txEm * em + txPx, tyEm * em + tyPx)

    companion object {
        val IDENTITY = Motion()

        fun lerp(a: Motion, b: Motion, t: Float): Motion {
            fun mix(x: Float, y: Float) = x + (y - x) * t
            return Motion(
                txEm = mix(a.txEm, b.txEm),
                tyEm = mix(a.tyEm, b.tyEm),
                txPx = mix(a.txPx, b.txPx),
                tyPx = mix(a.tyPx, b.tyPx),
                sx = mix(a.sx, b.sx),
                sy = mix(a.sy, b.sy),
            )
        }

        /**
         * Reads a CSS transform list of translate and scale functions, the way it composes: each
         * function applies inside the ones before it. Anything else (rotations, matrices) is ignored.
         */
        fun parse(text: String): Motion {
            var motion = IDENTITY
            var rest = Strings.trim(text)
            while (true) {
                val open = rest.indexOf('(')
                if (open < 0) break
                val close = rest.indexOf(')', open)
                if (close < 0) break
                val name = Strings.trim(rest.substring(0, open))
                val args = rest.substring(open + 1, close).split(',').map(Strings::trim)
                rest = rest.substring(close + 1)
                val step = when (name) {
                    "translateX" -> translation(args.getOrNull(0), null)
                    "translateY" -> translation(null, args.getOrNull(0))
                    "translate" -> translation(args.getOrNull(0), args.getOrNull(1))
                    "scaleX" -> Motion(sx = number(args.getOrNull(0), 1f))
                    "scaleY" -> Motion(sy = number(args.getOrNull(0), 1f))
                    "scale" -> {
                        val x = number(args.getOrNull(0), 1f)
                        Motion(sx = x, sy = number(args.getOrNull(1), x))
                    }
                    else -> IDENTITY
                }
                motion = motion.then(step)
            }
            return motion
        }

        private fun number(arg: String?, fallback: Float): Float =
            arg?.let { Strings.parseFloat(Strings.trim(it)) } ?: fallback

        private fun translation(x: String?, y: String?): Motion {
            val (txEm, txPx) = if (x != null) splitLength(x) else Pair(0f, 0f)
            val (tyEm, tyPx) = if (y != null) splitLength(y) else Pair(0f, 0f)
            return Motion(txEm = txEm, tyEm = tyEm, txPx = txPx, tyPx = tyPx)
        }
    }
}

/** A length as (em, px). Rem is folded into px at 16px. */
internal fun splitLength(text: String): Pair<Float, Float> {
    val t = Strings.trim(text)
    return when {
        t.endsWith("rem") -> Pair(0f, (Strings.parseFloat(t.dropLast(3)) ?: 0f) * 16f)
        t.endsWith("em") -> Pair(Strings.parseFloat(t.dropLast(2)) ?: 0f, 0f)
        t.endsWith("px") -> Pair(0f, Strings.parseFloat(t.dropLast(2)) ?: 0f)
        else -> Pair(0f, Strings.parseFloat(t) ?: 0f)
    }
}

/** A length in px, em and rem lengths resolved against [emPx] and [rootPx]. */
fun lengthPx(text: String, emPx: Float, rootPx: Float): Float {
    val t = Strings.trim(text)
    if (t.endsWith("rem")) return (Strings.parseFloat(Strings.trim(t.dropLast(3))) ?: 0f) * rootPx
    val (em, px) = splitLength(text)
    return em * emPx + px
}
