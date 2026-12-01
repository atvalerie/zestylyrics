package com.tx24.spicyplayer.lyrics.braccato.core

/** A CSS timing function. */
sealed class Easing {
    data object Linear : Easing()

    /** `cubic-bezier(x1, y1, x2, y2)`. */
    data class Bezier(val x1: Float, val y1: Float, val x2: Float, val y2: Float) : Easing()

    /** `linear(...)`, as (input, output) stops with every input filled in and in order. */
    class Stops(private val xs: FloatArray, private val ys: FloatArray) : Easing() {
        val size: Int get() = xs.size
        fun input(i: Int): Float = xs[i]
        fun output(i: Int): Float = ys[i]

        override fun equals(other: Any?): Boolean =
            other is Stops && xs.contentEquals(other.xs) && ys.contentEquals(other.ys)

        override fun hashCode(): Int = 31 * xs.contentHashCode() + ys.contentHashCode()

        override fun toString(): String = "Stops(" + xs.indices.joinToString { "${ys[it]} ${xs[it]}" } + ")"
    }

    /** Eased progress for linear progress [t], clamped to 0..1 on the way in. */
    fun at(t: Float): Float {
        val p = t.coerceIn(0f, 1f)
        return when (this) {
            Linear -> p
            is Bezier -> {
                if (p == 0f || p == 1f) return p
                val s = solveBezierX(p, x1, x2)
                bezier(s, y1, y2)
            }
            is Stops -> {
                // The segment from the last stop at or before t; the end segments carry on past
                // the stops, and a repeated input takes the later value.
                var count = 0
                while (count < size && input(count) <= p) count++
                val a = maxOf(count - 1, 0).coerceAtMost(size - 2)
                val x0 = input(a)
                val y0 = output(a)
                val x1 = input(a + 1)
                val y1 = output(a + 1)
                if (x1 == x0) return y1
                y0 + (y1 - y0) * (p - x0) / (x1 - x0)
            }
        }
    }

    companion object {
        val EASE: Easing = Bezier(0.25f, 0.1f, 0.25f, 1.0f)
        val EASE_IN: Easing = Bezier(0.42f, 0.0f, 1.0f, 1.0f)
        val EASE_OUT: Easing = Bezier(0.0f, 0.0f, 0.58f, 1.0f)
        val EASE_IN_OUT: Easing = Bezier(0.42f, 0.0f, 0.58f, 1.0f)

        /** Reads a CSS timing function; anything unreadable is `ease`. */
        fun parse(text: String): Easing {
            val value = Strings.trim(text)
            when (value) {
                "linear" -> return Linear
                "ease", "" -> return EASE
                "ease-in" -> return EASE_IN
                "ease-out" -> return EASE_OUT
                "ease-in-out" -> return EASE_IN_OUT
            }
            if (value.startsWith("linear(") && value.endsWith(")") && value.length >= "linear()".length) {
                val stops = linearStops(value.substring("linear(".length, value.length - 1)) ?: return EASE
                return Stops(FloatArray(stops.size) { stops[it].first }, FloatArray(stops.size) { stops[it].second })
            }
            if (value.startsWith("cubic-bezier(") && value.endsWith(")") && value.length >= "cubic-bezier()".length) {
                val numbers = value.substring("cubic-bezier(".length, value.length - 1)
                    .split(',').mapNotNull { Strings.parseFloat(Strings.trim(it)) }
                if (numbers.size == 4) {
                    return Bezier(numbers[0].coerceIn(0f, 1f), numbers[1], numbers[2].coerceIn(0f, 1f), numbers[3])
                }
            }
            return EASE
        }

        /**
         * The stops of `linear(args)` with inputs filled in: a stop with two percentages is two
         * stops, the first and last default to 0% and 100%, an input below an earlier one is raised
         * to it, and missing inputs are spread evenly between their neighbours.
         */
        private fun linearStops(args: String): List<Pair<Float, Float>>? {
            val outputs = ArrayList<Float>()
            val inputs = ArrayList<Float?>()
            for (arg in args.split(',')) {
                var output: Float? = null
                val percents = ArrayList<Float>()
                for (token in Strings.splitWhitespace(arg)) {
                    if (token.endsWith('%')) {
                        val v = Strings.parseFloat(token.dropLast(1))?.takeIf { it.isFinite() } ?: return null
                        percents += v / 100f
                    } else if (output == null) {
                        output = Strings.parseFloat(token)?.takeIf { it.isFinite() } ?: return null
                    } else {
                        return null
                    }
                }
                val y = output ?: return null
                when (percents.size) {
                    0 -> { outputs += y; inputs += null }
                    1 -> { outputs += y; inputs += percents[0] }
                    2 -> { outputs += y; inputs += percents[0]; outputs += y; inputs += percents[1] }
                    else -> return null
                }
            }
            if (outputs.size < 2) return null
            val last = outputs.size - 1
            if (inputs[0] == null) inputs[0] = 0f
            if (inputs[last] == null) inputs[last] = 1f
            var highest = Float.NEGATIVE_INFINITY
            for (k in inputs.indices) {
                val x = inputs[k] ?: continue
                val raised = maxOf(x, highest)
                inputs[k] = raised
                highest = raised
            }
            var i = 0
            while (i < last) {
                val start = i
                i++
                while (inputs[i] == null) i++
                val from = inputs[start] ?: 0f
                val to = inputs[i] ?: 1f
                val gap = (i - start).toFloat()
                for (k in start + 1 until i) {
                    inputs[k] = from + (to - from) * (k - start).toFloat() / gap
                }
            }
            return outputs.indices.map { (inputs[it] ?: 0f) to outputs[it] }
        }

        private fun bezier(s: Float, p1: Float, p2: Float): Float {
            val inv = 1f - s
            return 3f * inv * inv * s * p1 + 3f * inv * s * s * p2 + s * s * s
        }

        private fun bezierSlope(s: Float, p1: Float, p2: Float): Float {
            val inv = 1f - s
            return 3f * inv * inv * p1 + 6f * inv * s * (p2 - p1) + 3f * s * s * (1f - p2)
        }

        /** The curve parameter whose x is [x]: Newton's method, then bisection where the slope flattens. */
        private fun solveBezierX(x: Float, x1: Float, x2: Float): Float {
            var s = x
            for (step in 0 until 8) {
                val error = bezier(s, x1, x2) - x
                if (kotlin.math.abs(error) < 1e-5f) return s
                val slope = bezierSlope(s, x1, x2)
                if (kotlin.math.abs(slope) < 1e-6f) break
                s -= error / slope
            }
            var lo = 0f
            var hi = 1f
            s = x
            for (step in 0 until 24) {
                val value = bezier(s, x1, x2)
                if (kotlin.math.abs(value - x) < 1e-5f) break
                if (value < x) lo = s else hi = s
                s = (lo + hi) * 0.5f
            }
            return s
        }
    }
}
