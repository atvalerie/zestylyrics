package com.tx24.spicyplayer.lyrics.spicy.canvas

import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Draws [layout] as only its [shadow] (the inactive look) from a recorded display list when the
 * canvas allows it, and returns false when the caller has to draw it itself.
 *
 * Drawing a TextLayoutResult shapes its text again on every call, for every word on screen every
 * frame. An inactive word's shadow only changes while its line's opacity or blur moves, so its
 * recording is replayed until then, and replaying draws the glyphs shaped when it was recorded.
 * Needs a hardware canvas on Android 10 or later; a software canvas (the widget's) draws directly.
 */
internal fun DrawScope.drawShadowTextCached(layout: TextLayoutResult, topLeft: Offset, shadow: Shadow): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    var drawn = false
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        if (native.isHardwareAccelerated) {
            InactiveTextNodes.draw(native, layout, topLeft, shadow)
            drawn = true
        }
    }
    return drawn
}

@RequiresApi(Build.VERSION_CODES.Q)
private object InactiveTextNodes {
    /** A word's recording and the shadow it was recorded with (alpha in 1/255, blur in 1/8 px). */
    private class Entry(val node: RenderNode, val pad: Int, var alpha: Int, var blur: Int)

    /** Keyed by the layout itself: a re-measured word is a new layout and gets a new recording. */
    private class LayoutKey(val layout: TextLayoutResult) {
        override fun equals(other: Any?) = other is LayoutKey && other.layout === layout
        override fun hashCode() = System.identityHashCode(layout)
    }

    // The words drawn most recently; a song's worth. Drawing happens on the UI thread only.
    private const val MAX_WORDS = 600
    private val entries = object : LinkedHashMap<LayoutKey, Entry>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LayoutKey, Entry>): Boolean {
            if (size <= MAX_WORDS) return false
            eldest.value.node.discardDisplayList()
            return true
        }
    }
    private val recorder = CanvasDrawScope()

    fun draw(canvas: android.graphics.Canvas, layout: TextLayoutResult, topLeft: Offset, shadow: Shadow) {
        // Steps finer than 8-bit alpha and an eighth of a pixel of blur can't be seen, and keep
        // an easing line from recording on every frame of its last, invisible steps.
        val alpha = (shadow.color.alpha * 255f).roundToInt()
        val blur = (shadow.blurRadius * 8f).roundToInt()
        val entry = entries.getOrPut(LayoutKey(layout)) {
            Entry(RenderNode("lyric word"), ceil(layout.size.height.toFloat()).toInt(), -1, -1)
        }
        if (entry.alpha != alpha || entry.blur != blur) {
            record(entry, layout, shadow.copy(color = shadow.color.copy(alpha = alpha / 255f), blurRadius = blur / 8f))
            entry.alpha = alpha
            entry.blur = blur
        }
        canvas.save()
        canvas.translate(topLeft.x - entry.pad, topLeft.y - entry.pad)
        canvas.drawRenderNode(entry.node)
        canvas.restore()
    }

    private fun record(entry: Entry, layout: TextLayoutResult, shadow: Shadow) {
        val pad = entry.pad
        val width = layout.size.width + 2 * pad
        val height = layout.size.height + 2 * pad
        val node = entry.node
        node.setPosition(0, 0, width, height)
        // The blur reaches past the word; nothing of it may be cut off.
        node.clipToBounds = false
        val recording = node.beginRecording(width, height)
        try {
            recorder.draw(layout.layoutInput.density, layout.layoutInput.layoutDirection, Canvas(recording),
                Size(width.toFloat(), height.toFloat())) {
                drawText(layout, color = Color.Transparent, shadow = shadow, topLeft = Offset(pad.toFloat(), pad.toFloat()))
            }
        } finally {
            node.endRecording()
        }
    }
}
