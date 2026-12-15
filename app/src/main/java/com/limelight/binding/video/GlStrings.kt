package com.limelight.binding.video

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20

/** GL_RENDERER and GL_VERSION, read once from a 1 × 1 pbuffer context (OpenGL ES 3, else 2) and kept for the process. */
internal object GlStrings {
    @Volatile private var cached: Pair<String?, String?>? = null
    @Volatile private var tried = false

    @Synchronized
    fun read(): Pair<String?, String?>? {
        if (!tried) {
            cached = query(3) ?: query(2)
            tried = true
        }
        return cached
    }

    private fun query(version: Int): Pair<String?, String?>? {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        return try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (!EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 0)) return null
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            // EGL_OPENGL_ES3_BIT_KHR (0x40) or EGL_OPENGL_ES2_BIT
            val renderable = if (version >= 3) 0x40 else EGL14.EGL_OPENGL_ES2_BIT
            if (!EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RENDERABLE_TYPE, renderable,
                    EGL14.EGL_NONE), 0, configs, 0, 1, count, 0) || count[0] == 0) return null
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, version, EGL14.EGL_NONE), 0)
            if (context == EGL14.EGL_NO_CONTEXT) return null
            surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return null
            GLES20.glGetString(GLES20.GL_RENDERER) to GLES20.glGetString(GLES20.GL_VERSION)
        } catch (e: Exception) {
            null
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
            }
        }
    }
}
