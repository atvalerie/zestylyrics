package com.tx24.spicyplayer.lyrics.braccato.gpu

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt

/** EGL set-up shared by [BraccatoSurface] and [GlesSupport]. */
internal object Egl {
    /** The initialized default display, or null. */
    fun display(): EGLDisplay? {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        return if (EGL14.eglInitialize(display, version, 0, version, 1)) display else null
    }

    /** An RGBA8888 config with alpha and no depth or stencil that GLES 3 renders to windows and pbuffers with. */
    fun config(display: EGLDisplay): EGLConfig? {
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 0,
            EGL14.EGL_STENCIL_SIZE, 0,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(16)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, configs.size, count, 0) || count[0] <= 0) {
            return null
        }
        // Sizes are minimums: prefer exactly 8 bits a channel.
        val value = IntArray(1)
        fun attribute(config: EGLConfig, name: Int): Int {
            EGL14.eglGetConfigAttrib(display, config, name, value, 0)
            return value[0]
        }
        val found = configs.take(count[0]).filterNotNull()
        return found.firstOrNull { config ->
            attribute(config, EGL14.EGL_RED_SIZE) == 8 && attribute(config, EGL14.EGL_GREEN_SIZE) == 8 &&
                attribute(config, EGL14.EGL_BLUE_SIZE) == 8 && attribute(config, EGL14.EGL_ALPHA_SIZE) == 8
        } ?: found.firstOrNull()
    }

    fun context(display: EGLDisplay, config: EGLConfig): EGLContext? {
        val context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        return if (context == null || context == EGL14.EGL_NO_CONTEXT) null else context
    }
}
