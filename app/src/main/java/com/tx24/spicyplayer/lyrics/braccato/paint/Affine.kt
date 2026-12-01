package com.tx24.spicyplayer.lyrics.braccato.paint

import com.tx24.spicyplayer.lyrics.braccato.core.Easing
import com.tx24.spicyplayer.lyrics.braccato.layout.Rect
import com.tx24.spicyplayer.lyrics.braccato.theme.Motion

/**
 * A scale and translation applied to rects: `x * sx + tx`, `y * sy + ty`. Mutable so a frame can
 * reuse the same few instances.
 */
internal class Affine(
    var sx: Float = 1f,
    var sy: Float = 1f,
    var tx: Float = 0f,
    var ty: Float = 0f,
) {
    fun set(other: Affine): Affine {
        sx = other.sx
        sy = other.sy
        tx = other.tx
        ty = other.ty
        return this
    }

    fun set(sx: Float, sy: Float, tx: Float, ty: Float): Affine {
        this.sx = sx
        this.sy = sy
        this.tx = tx
        this.ty = ty
        return this
    }

    /** [motion] about ([cx], [cy]), with em lengths resolved against [em]. */
    fun about(cx: Float, cy: Float, motion: Pose, em: Float): Affine = set(
        motion.sx,
        motion.sy,
        cx * (1f - motion.sx) + motion.txEm * em + motion.txPx,
        cy * (1f - motion.sy) + motion.tyEm * em + motion.tyPx,
    )

    fun scaleAbout(cx: Float, cy: Float, scale: Float): Affine =
        set(scale, scale, cx * (1f - scale), cy * (1f - scale))

    /** Becomes this after [inner]. */
    fun then(inner: Affine): Affine {
        tx += sx * inner.tx
        ty += sy * inner.ty
        sx *= inner.sx
        sy *= inner.sy
        return this
    }

    fun rect(r: Rect): Rect = Rect(r.x * sx + tx, r.y * sy + ty, r.w * sx, r.h * sy)

    /** The rect ([x], [y], [w], [h]) through this, offset by ([dx], [dy]), into [out] as x, y, w, h. */
    fun rectInto(x: Float, y: Float, w: Float, h: Float, dx: Float, dy: Float, out: FloatArray): FloatArray {
        out[0] = x * sx + tx + dx
        out[1] = y * sy + ty + dy
        out[2] = w * sx
        out[3] = h * sy
        return out
    }
}

/** A mutable [Motion], so keyframes can be sampled without allocating. */
internal class Pose(
    var txEm: Float = 0f,
    var tyEm: Float = 0f,
    var txPx: Float = 0f,
    var tyPx: Float = 0f,
    var sx: Float = 1f,
    var sy: Float = 1f,
) {
    fun set(m: Motion): Pose {
        txEm = m.txEm
        tyEm = m.tyEm
        txPx = m.txPx
        tyPx = m.tyPx
        sx = m.sx
        sy = m.sy
        return this
    }

    fun set(p: Pose): Pose {
        txEm = p.txEm
        tyEm = p.tyEm
        txPx = p.txPx
        tyPx = p.tyPx
        sx = p.sx
        sy = p.sy
        return this
    }

    fun identity(): Pose = set(Motion.IDENTITY)

    fun lerp(a: Pose, b: Pose, t: Float): Pose {
        txEm = a.txEm + (b.txEm - a.txEm) * t
        tyEm = a.tyEm + (b.tyEm - a.tyEm) * t
        txPx = a.txPx + (b.txPx - a.txPx) * t
        tyPx = a.tyPx + (b.tyPx - a.tyPx) * t
        sx = a.sx + (b.sx - a.sx) * t
        sy = a.sy + (b.sy - a.sy) * t
        return this
    }

    fun lerp(a: Motion, b: Motion, t: Float): Pose {
        txEm = a.txEm + (b.txEm - a.txEm) * t
        tyEm = a.tyEm + (b.tyEm - a.tyEm) * t
        txPx = a.txPx + (b.txPx - a.txPx) * t
        tyPx = a.tyPx + (b.tyPx - a.tyPx) * t
        sx = a.sx + (b.sx - a.sx) * t
        sy = a.sy + (b.sy - a.sy) * t
        return this
    }

    fun toMotion(): Motion = Motion(txEm, tyEm, txPx, tyPx, sx, sy)
}

/** Up to four keyframes: (offset, value, easing to the next), offsets in eased progress. */
internal class Keyframes {
    private val offsets = FloatArray(CAPACITY)
    private val values = Array(CAPACITY) { Pose() }
    private val easings = arrayOfNulls<Easing>(CAPACITY)
    var count = 0
        private set

    fun clear(): Keyframes {
        count = 0
        return this
    }

    /** Appends a frame; returns its value, which can still be changed. */
    fun add(offset: Float, value: Motion, easing: Easing): Pose {
        offsets[count] = offset
        easings[count] = easing
        return values[count++].set(value)
    }

    fun offset(i: Int): Float = offsets[i]
    fun value(i: Int): Pose = values[i]
    fun easing(i: Int): Easing = easings[i]!!

    companion object {
        const val CAPACITY = 4
    }
}
