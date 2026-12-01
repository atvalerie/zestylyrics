package com.tx24.spicyplayer.lyrics.braccato.gpu

import android.app.ActivityManager
import android.content.Context
import android.opengl.EGL14
import android.opengl.GLES30
import android.util.Log

/** Whether this device can make the GLES 3.0 context [BraccatoSurface] draws with. */
object GlesSupport {
    @Volatile
    private var known: Boolean? = null

    /**
     * Whether [BraccatoSurface] can draw here: the device declares GLES 3.0 and a context can be
     * made. Remembered after the first call.
     */
    fun gles3(context: Context): Boolean {
        known?.let { return it }
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val declared = activityManager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        if (declared in 1 until 0x30000) {
            known = false
            return false
        }
        return isAvailable()
    }

    /** Tries once, with a context of its own, and remembers the answer. Any thread. */
    fun isAvailable(): Boolean {
        known?.let { return it }
        val result = try {
            probe()
        } catch (e: RuntimeException) {
            Log.w(TAG, "GLES 3 probe failed", e)
            false
        }
        known = result
        return result
    }

    private fun probe(): Boolean {
        val display = Egl.display() ?: return false
        val config = Egl.config(display) ?: return false
        val context = Egl.context(display, config) ?: return false
        // Whatever the calling thread had current comes back afterwards.
        val previousContext = EGL14.eglGetCurrentContext()
        val previousDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val previousRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val surface = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        try {
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) return false
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return false
            val version = GLES30.glGetString(GLES30.GL_VERSION) ?: return false
            val major = Regex("""OpenGL ES (\d+)""").find(version)?.groupValues?.get(1)?.toIntOrNull() ?: return false
            return major >= 3
        } finally {
            if (previousContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(display, previousDraw, previousRead, previousContext)
            } else {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            if (surface != null && surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
        }
    }

    private const val TAG = "GlesSupport"
}
