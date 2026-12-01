package com.tx24.spicyplayer.lyrics.braccato.gpu

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.util.AttributeSet
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A transparent view drawn with GLES 3.0 on a render thread of its own, one frame per vsync while
 * [Callbacks.onFrame] asks for another. What is drawn is composited with premultiplied alpha.
 *
 * The GL context lives as long as the view (until [release]): a window surface coming and going
 * keeps every texture, and between surfaces a 1x1 pbuffer keeps the context current for [post]ed
 * work. Only a lost context, or [release], takes the GL objects with it ([Callbacks.onSurfaceLost]).
 */
class BraccatoSurface @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    /** Called on the render thread with the context current. */
    interface Callbacks {
        /** A surface [width] x [height] pixels is ready to draw into; again whenever its size changes. */
        fun onSurfaceReady(width: Int, height: Int)

        /**
         * Draws a frame into the default framebuffer, which is then shown. Returns whether to draw
         * again next vsync.
         */
        fun onFrame(frameTimeNanos: Long): Boolean

        /**
         * The GL context is gone or going, and every GL object with it: drop them without calling
         * GL. A new context follows with [onSurfaceReady] when there is a surface to draw into.
         */
        fun onSurfaceLost()
    }

    private val thread = HandlerThread("BraccatoGL").apply { start() }
    private val handler = Handler(thread.looper)
    private val framePosted = AtomicBoolean(false)

    // Everything below belongs to the render thread.
    private var callbacks: Callbacks? = null
    private var display: EGLDisplay? = null
    private var config: EGLConfig? = null
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var idleSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var windowSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texture: SurfaceTexture? = null
    private var width = 0
    private var height = 0
    private var choreographer: Choreographer? = null
    private var frameScheduled = false
    private var released = false
    /** Set when no GLES 3 context could be made; nothing is drawn then. */
    private var failed = false

    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos -> doFrame(frameTimeNanos) }

    init {
        isOpaque = false
        surfaceTextureListener = this
        handler.post {
            choreographer = Choreographer.getInstance()
            setUpContext()
        }
    }

    /** Sets what draws, from any thread. */
    fun setCallbacks(callbacks: Callbacks?) {
        handler.post {
            if (released) return@post
            this.callbacks = callbacks
            if (callbacks != null && windowSurface != EGL14.EGL_NO_SURFACE && makeCurrent(windowSurface)) {
                callbacks.onSurfaceReady(width, height)
                scheduleFrame()
            }
        }
    }

    /** Runs [block] on the render thread with the context current; dropped when there is none. */
    fun post(block: () -> Unit) {
        handler.post {
            if (released || failed || eglContext == EGL14.EGL_NO_CONTEXT) return@post
            val surface = if (windowSurface != EGL14.EGL_NO_SURFACE) windowSurface else idleSurface
            if (makeCurrent(surface)) block()
        }
    }

    /** Asks for a frame at the next vsync, from any thread; wakes a resting loop. */
    fun requestFrame() {
        if (!framePosted.compareAndSet(false, true)) return
        handler.post {
            framePosted.set(false)
            scheduleFrame()
        }
    }

    /** Destroys the context and stops the render thread. The view draws nothing after this. */
    fun release() {
        handler.post {
            if (released) return@post
            choreographer?.removeFrameCallback(frameCallback)
            frameScheduled = false
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                val surface = if (windowSurface != EGL14.EGL_NO_SURFACE) windowSurface else idleSurface
                makeCurrent(surface)
                callbacks?.onSurfaceLost()
            }
            released = true
            callbacks = null
            tearDown()
            EGL14.eglReleaseThread()
            // Still the view's; onSurfaceTextureDestroyed releases it once the thread is gone.
            texture = null
        }
        thread.quitSafely()
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        handler.post {
            texture = surface
            this.width = width
            this.height = height
            attachWindow()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        handler.post {
            this.width = width
            this.height = height
            if (windowSurface != EGL14.EGL_NO_SURFACE && makeCurrent(windowSurface)) {
                callbacks?.onSurfaceReady(width, height)
                scheduleFrame()
            }
        }
    }

    /** The render thread stops drawing into it, then releases it; until then the view keeps it. */
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        val posted = handler.post {
            detachWindow()
            if (texture === surface) texture = null
            surface.release()
        }
        if (!posted) surface.release()
        return false
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun setUpContext() {
        val display = display ?: Egl.display()
        val config = config ?: display?.let { Egl.config(it) }
        val context = if (display != null && config != null) Egl.context(display, config) else null
        if (display == null || config == null || context == null) {
            Log.w(TAG, "No GLES 3 context")
            failed = true
            return
        }
        this.display = display
        this.config = config
        eglContext = context
        idleSurface = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        if (!makeCurrent(idleSurface)) {
            Log.w(TAG, "eglMakeCurrent failed: ${EGL14.eglGetError()}")
            tearDown()
            failed = true
        }
    }

    /** Makes a window surface of the view's texture and tells the callbacks it is ready. */
    private fun attachWindow() {
        val texture = texture ?: return
        val display = display ?: return
        if (released || failed || windowSurface != EGL14.EGL_NO_SURFACE) return
        val surface = try {
            EGL14.eglCreateWindowSurface(display, config, texture, intArrayOf(EGL14.EGL_NONE), 0)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Window surface refused", e)
            return
        }
        if (surface == null || surface == EGL14.EGL_NO_SURFACE) {
            Log.w(TAG, "eglCreateWindowSurface failed: ${EGL14.eglGetError()}")
            return
        }
        windowSurface = surface
        if (!makeCurrent(surface)) {
            if (EGL14.eglGetError() == EGL14.EGL_CONTEXT_LOST) recoverContext() else detachWindow()
            return
        }
        // Paced by the choreographer; a swap never waits on the compositor.
        EGL14.eglSwapInterval(display, 0)
        callbacks?.onSurfaceReady(width, height)
        scheduleFrame()
    }

    private fun detachWindow() {
        choreographer?.removeFrameCallback(frameCallback)
        frameScheduled = false
        val display = display ?: return
        if (windowSurface == EGL14.EGL_NO_SURFACE) return
        if (idleSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(display, idleSurface, idleSurface, eglContext)
        } else {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        }
        EGL14.eglDestroySurface(display, windowSurface)
        windowSurface = EGL14.EGL_NO_SURFACE
    }

    private fun scheduleFrame() {
        if (frameScheduled || released || callbacks == null || windowSurface == EGL14.EGL_NO_SURFACE) return
        val choreographer = choreographer ?: return
        frameScheduled = true
        choreographer.postFrameCallback(frameCallback)
    }

    private fun doFrame(frameTimeNanos: Long) {
        frameScheduled = false
        val callbacks = callbacks ?: return
        val display = display ?: return
        if (released || windowSurface == EGL14.EGL_NO_SURFACE) return
        if (!makeCurrent(windowSurface)) {
            if (EGL14.eglGetError() == EGL14.EGL_CONTEXT_LOST) recoverContext() else detachWindow()
            return
        }
        val again = callbacks.onFrame(frameTimeNanos)
        if (!EGL14.eglSwapBuffers(display, windowSurface)) {
            val error = EGL14.eglGetError()
            Log.w(TAG, "eglSwapBuffers failed: $error")
            // A lost context needs a new one; a lost window waits for the view's next surface.
            if (error == EGL14.EGL_CONTEXT_LOST) recoverContext() else detachWindow()
            return
        }
        if (again) scheduleFrame()
    }

    /** Replaces a lost context: the callbacks drop what they had and are told when a surface is ready. */
    private fun recoverContext() {
        callbacks?.onSurfaceLost()
        tearDown()
        setUpContext()
        attachWindow()
    }

    /** Destroys the surfaces and the context; the context takes its GL objects with it. */
    private fun tearDown() {
        choreographer?.removeFrameCallback(frameCallback)
        frameScheduled = false
        val display = display ?: return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (windowSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, windowSurface)
        if (idleSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, idleSurface)
        if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
        windowSurface = EGL14.EGL_NO_SURFACE
        idleSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
    }

    private fun makeCurrent(surface: EGLSurface): Boolean {
        val display = display ?: return false
        if (eglContext == EGL14.EGL_NO_CONTEXT || surface == EGL14.EGL_NO_SURFACE) return false
        if (EGL14.eglGetCurrentContext() == eglContext && EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW) == surface) return true
        return EGL14.eglMakeCurrent(display, surface, surface, eglContext)
    }

    private companion object {
        const val TAG = "BraccatoSurface"
    }
}
