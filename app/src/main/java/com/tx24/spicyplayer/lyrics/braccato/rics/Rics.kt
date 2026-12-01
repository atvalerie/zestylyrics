package com.tx24.spicyplayer.lyrics.braccato.rics

/** A position in the source being compiled; [line] counts from 1, [column] from 0. */
data class RicsLocation(val line: Int, val column: Int, val offset: Int)

/** A compile error or warning. [code] is one of [RicsErrorCode], or `UNDEFINED_VARIABLE` for warnings. */
data class RicsMessage(
    val code: String,
    val message: String,
    val start: RicsLocation? = null,
    val end: RicsLocation? = null,
)

data class RicsResult(
    val css: String,
    val errors: List<RicsMessage>,
    val warnings: List<RicsMessage>,
    /** The compile ran past its time limit, which is also reported in [errors]. */
    val timedOut: Boolean,
)

data class RicsConfig(
    val maxIterations: Int = 10000,
    val maxOutputRules: Int = 50000,
    /** Largest source accepted, in UTF-16 units; 0 for no limit. */
    val maxInputSize: Int = 1024 * 1024,
    val timeoutMs: Long = 5000,
    /** Stop at the first error. */
    val strictMode: Boolean = false,
    /** Drop newlines, indentation and block comments (except ones opened with a `!`) from the output. */
    val minify: Boolean = false,
)

object RicsErrorCode {
    const val SYNTAX_ERROR = "SYNTAX_ERROR"
    const val UNCLOSED_BLOCK = "UNCLOSED_BLOCK"
    const val UNDEFINED_MIXIN = "UNDEFINED_MIXIN"
    const val UNDEFINED_VARIABLE = "UNDEFINED_VARIABLE"
    const val MAX_ITERATIONS = "MAX_ITERATIONS"
    const val MAX_OUTPUT_RULES = "MAX_OUTPUT_RULES"
    const val MAX_INPUT_SIZE = "MAX_INPUT_SIZE"
    const val TIMEOUT = "TIMEOUT"
    const val TYPE_ERROR = "TYPE_ERROR"
    const val DIVISION_BY_ZERO = "DIVISION_BY_ZERO"
}

/** Compiles RICS, the SCSS-like language Better Lyrics themes are written in, to CSS. */
object Rics {
    fun compile(source: String, timeoutMs: Long = 3000, maxIterations: Int = 10000): RicsResult =
        compile(source, RicsConfig(maxIterations = maxIterations, timeoutMs = timeoutMs))

    fun compile(source: String, config: RicsConfig): RicsResult = RicsCompiler(config).compile(source)
}

private const val HARD_TIMEOUT_MS = 5000L

/**
 * A theme's CSS as Better Lyrics applies it: the compiled stylesheet, or [source] unchanged when
 * compiling reports an error, times out or takes longer than five seconds.
 */
fun compileTheme(source: String): String {
    val started = System.nanoTime()
    val result = try {
        Rics.compile(source)
    } catch (e: Exception) {
        return source
    } catch (e: StackOverflowError) {
        return source
    }
    val elapsedMs = (System.nanoTime() - started) / 1_000_000
    if (elapsedMs > HARD_TIMEOUT_MS || result.timedOut || result.errors.isNotEmpty()) return source
    return result.css
}
