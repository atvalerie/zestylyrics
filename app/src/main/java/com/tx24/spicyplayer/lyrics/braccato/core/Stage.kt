package com.tx24.spicyplayer.lyrics.braccato.core

/**
 * The stage layout: only what is being sung, bottom-anchored, for subtitles over video. The
 * current line sits on the floor of the stage, a line it overlaps stays visible above it until it
 * ends, and the next line rises from just below the floor when its turn comes.
 */
object Stage {
    private const val LEAD_S = 0.5f
    private const val HANDOFF_S = 0.12f
    private const val OVERLAP_S = 0.15f
    /** The gap between stacked lines, in container font sizes. */
    const val GAP_EM = 0.32f
    const val MOVE_MS = 380.0
    val MOVE_EASING: Easing = Easing.Bezier(0.2f, 0.0f, 0.0f, 1.0f)
    const val SHOW_MS = 300.0
    const val SHOW_DELAY_MS = 70.0
    const val HIDE_MS = 220.0

    enum class Kind { Line, Instrumental, Blank, Credits }

    data class Item(val kind: Kind, val start: Float, val end: Float)

    enum class Role { Gone, Previous, Current, Queued }

    private fun overlapsPrevious(items: List<Item>, i: Int): Boolean =
        i > 0 &&
            items[i - 1].kind == Kind.Line &&
            items[i].kind != Kind.Blank &&
            items[i].start < items[i - 1].end - OVERLAP_S

    /** When item [i] takes the stage. */
    private fun enter(items: List<Item>, i: Int): Float {
        val item = items[i]
        val p = items.getOrNull(i - 1)
        return when {
            p != null && item.kind == Kind.Credits && p.kind == Kind.Instrumental -> (p.start + p.end) / 2f
            p != null && p.kind == Kind.Line && !overlapsPrevious(items, i) ->
                maxOf(item.start - LEAD_S, minOf(p.end, item.start) - HANDOFF_S)
            else -> item.start - LEAD_S
        }
    }

    /** Every item's role at lyric time [t]. */
    fun roles(items: List<Item>, t: Float): List<Role> {
        val current = items.indices.lastOrNull { enter(items, it) <= t }
        return items.indices.map { i ->
            when {
                current == null -> Role.Queued
                i < current -> {
                    val prevStillSung = i + 1 == current && items[i].kind == Kind.Line &&
                        overlapsPrevious(items, current) && t < items[i].end
                    if (prevStillSung) Role.Previous else Role.Gone
                }
                i > current -> Role.Queued
                else -> Role.Current
            }
        }
    }

    /** Where each item rests for its role: (y, visible). */
    fun targets(
        roles: List<Role>,
        heights: List<Float>,
        stageHeight: Float,
        gap: Float,
        lastY: List<Float>,
    ): List<Pair<Float, Boolean>> {
        val current = roles.indexOf(Role.Current).takeIf { it >= 0 }
        val currentY = current?.let { stageHeight - heights[it] } ?: stageHeight
        return roles.mapIndexed { i, role ->
            when (role) {
                Role.Current -> currentY to true
                Role.Previous -> (currentY - gap - heights[i]) to true
                Role.Queued -> (stageHeight - heights[i] + gap) to false
                Role.Gone -> (lastY.getOrNull(i) ?: currentY) to false
            }
        }
    }

    /** A line's motion on the stage: an eased move between rests and a fade. */
    data class Motion(
        var fromY: Float,
        var toY: Float,
        var movedMs: Double,
        var visible: Boolean,
        var fromOpacity: Float,
        var fadedMs: Double,
    ) {
        fun y(nowMs: Double): Float {
            val t = ((nowMs - movedMs) / MOVE_MS).toFloat()
            return fromY + (toY - fromY) * MOVE_EASING.at(t)
        }

        fun opacity(nowMs: Double): Float = if (visible) {
            val t = ((nowMs - fadedMs - SHOW_DELAY_MS) / SHOW_MS).toFloat()
            fromOpacity + (1f - fromOpacity) * Easing.EASE_OUT.at(t)
        } else {
            val t = ((nowMs - fadedMs) / HIDE_MS).toFloat()
            fromOpacity * (1f - Easing.EASE.at(t))
        }

        fun moving(nowMs: Double): Boolean =
            nowMs - movedMs < MOVE_MS || nowMs - fadedMs < SHOW_DELAY_MS + SHOW_MS

        /**
         * Heads for a new rest. A line coming into view rises from where it was queued; [instant]
         * (a seek, reduced motion) skips the motion.
         */
        fun retarget(y: Float, visible: Boolean, nowMs: Double, instant: Boolean) {
            if (instant) {
                val rest = atRest(y, visible)
                fromY = rest.fromY
                toY = rest.toY
                movedMs = rest.movedMs
                this.visible = rest.visible
                fromOpacity = rest.fromOpacity
                fadedMs = rest.fadedMs
                return
            }
            if (kotlin.math.abs(y - toY) > 0.01f) {
                fromY = this.y(nowMs)
                toY = y
                movedMs = nowMs
            }
            if (visible != this.visible) {
                fromOpacity = opacity(nowMs)
                this.visible = visible
                fadedMs = nowMs
            }
        }

        companion object {
            fun atRest(y: Float, visible: Boolean): Motion = Motion(
                fromY = y,
                toY = y,
                movedMs = Double.NEGATIVE_INFINITY,
                visible = visible,
                fromOpacity = if (visible) 1f else 0f,
                fadedMs = Double.NEGATIVE_INFINITY,
            )
        }
    }
}
