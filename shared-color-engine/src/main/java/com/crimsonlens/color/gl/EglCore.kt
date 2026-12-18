package com.crimsonlens.color.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.util.Log
import android.view.Surface

/**
 * Minimal EGL 1.4 wrapper creating one OpenGL ES 3.0 context.
 *
 * Config selection prefers a config supporting both window and pbuffer surfaces plus
 * EGL_RECORDABLE_ANDROID (required by MediaCodec encoder input surfaces), then falls back to
 * a window-only config and finally to a pbuffer-only config for offscreen rendering.
 * Every method is safe to call before [init] or after [release].
 */
class EglCore {
    private var eglDisplay: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var windowConfig: EGLConfig? = null
    private var pbufferConfig: EGLConfig? = null
    private var initialized = false

    /** The EGL display after a successful [init], otherwise null. */
    val display: EGLDisplay? get() = eglDisplay

    /** The EGL context after a successful [init], otherwise null. */
    val context: EGLContext? get() = eglContext

    fun isInitialized(): Boolean = initialized

    /**
     * Initializes the EGL display, picks configs and creates an OpenGL ES 3.0 context.
     * Idempotent: returns true immediately if already initialized.
     */
    fun init(): Boolean {
        if (initialized) return true
        val d: EGLDisplay? = try {
            EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        } catch (e: Exception) {
            Log.w(TAG, "eglGetDisplay threw: ${e.message}")
            null
        }
        if (d == null || d == EGL14.EGL_NO_DISPLAY) {
            Log.w(TAG, "eglGetDisplay failed")
            return false
        }
        val version = IntArray(2)
        if (!EGL14.eglInitialize(d, version, 0, version, 1)) {
            Log.w(TAG, "eglInitialize failed")
            return false
        }

        // Prefer a recordable window+pbuffer config, then progressively relax the constraints.
        val winCfg = chooseConfig(d, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, true)
            ?: chooseConfig(d, EGL14.EGL_WINDOW_BIT, true)
            ?: chooseConfig(d, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, false)
            ?: chooseConfig(d, EGL14.EGL_WINDOW_BIT, false)
        val pbufCfg = chooseConfig(d, EGL14.EGL_PBUFFER_BIT, true)
            ?: chooseConfig(d, EGL14.EGL_PBUFFER_BIT, false)
            ?: winCfg
        val contextCfg = winCfg ?: pbufCfg
        if (contextCfg == null) {
            Log.w(TAG, "no suitable EGL config found")
            EGL14.eglTerminate(d)
            return false
        }

        val ctxAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE
        )
        val ctx: EGLContext? = try {
            EGL14.eglCreateContext(d, contextCfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        } catch (e: Exception) {
            Log.w(TAG, "eglCreateContext threw: ${e.message}")
            null
        }
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) {
            Log.w(TAG, "eglCreateContext failed")
            EGL14.eglTerminate(d)
            return false
        }

        eglDisplay = d
        eglContext = ctx
        windowConfig = winCfg
        pbufferConfig = pbufCfg
        initialized = true
        return true
    }

    /** Creates a window surface for [surface]; returns EGL_NO_SURFACE on failure. */
    fun createWindowSurface(surface: Surface): EGLSurface {
        val d = eglDisplay
        val cfg = windowConfig
        if (!initialized || d == null || cfg == null) return EGL14.EGL_NO_SURFACE
        val attribs = intArrayOf(EGL14.EGL_NONE)
        return try {
            val s = EGL14.eglCreateWindowSurface(d, cfg, surface, attribs, 0)
            if (s == null) EGL14.EGL_NO_SURFACE else s
        } catch (e: Exception) {
            Log.w(TAG, "eglCreateWindowSurface failed: ${e.message}")
            EGL14.EGL_NO_SURFACE
        }
    }

    /** Creates an offscreen pbuffer surface; returns EGL_NO_SURFACE on failure. */
    fun createPbufferSurface(width: Int, height: Int): EGLSurface {
        val d = eglDisplay
        val cfg = pbufferConfig
        if (!initialized || d == null || cfg == null || width <= 0 || height <= 0) {
            return EGL14.EGL_NO_SURFACE
        }
        val attribs = intArrayOf(
            EGL14.EGL_WIDTH, width,
            EGL14.EGL_HEIGHT, height,
            EGL14.EGL_NONE
        )
        return try {
            val s = EGL14.eglCreatePbufferSurface(d, cfg, attribs, 0)
            if (s == null) EGL14.EGL_NO_SURFACE else s
        } catch (e: Exception) {
            Log.w(TAG, "eglCreatePbufferSurface failed: ${e.message}")
            EGL14.EGL_NO_SURFACE
        }
    }

    /** Makes [surface] and the ES 3 context current on the calling thread. */
    fun makeCurrent(surface: EGLSurface?): Boolean {
        val d = eglDisplay
        val ctx = eglContext
        if (!initialized || d == null || ctx == null || surface == null) return false
        return try {
            EGL14.eglMakeCurrent(d, surface, surface, ctx)
        } catch (e: Exception) {
            Log.w(TAG, "eglMakeCurrent failed: ${e.message}")
            false
        }
    }

    /** Sets the presentation timestamp used by the encoder input surface. */
    fun setPresentationTimeNanos(surface: EGLSurface?, nanos: Long) {
        val d = eglDisplay
        if (!initialized || d == null || surface == null) return
        try {
            EGLExt.eglPresentationTimeANDROID(d, surface, nanos)
        } catch (e: Exception) {
            Log.w(TAG, "eglPresentationTimeANDROID failed: ${e.message}")
        }
    }

    /** Swaps the buffers of [surface]. Returns false when not initialized or on failure. */
    fun swapBuffers(surface: EGLSurface?): Boolean {
        val d = eglDisplay
        if (!initialized || d == null || surface == null) return false
        return try {
            EGL14.eglSwapBuffers(d, surface)
        } catch (e: Exception) {
            Log.w(TAG, "eglSwapBuffers failed: ${e.message}")
            false
        }
    }

    /** Destroys a surface created by this core. Repeated calls / EGL_NO_SURFACE are ignored. */
    fun releaseSurface(surface: EGLSurface?) {
        val d = eglDisplay
        if (d == null || surface == null || surface == EGL14.EGL_NO_SURFACE) return
        try {
            EGL14.eglDestroySurface(d, surface)
        } catch (e: Exception) {
            Log.w(TAG, "eglDestroySurface failed: ${e.message}")
        }
    }

    /** Unbinds and destroys the context and terminates the display. Safe to call repeatedly. */
    fun release() {
        val d = eglDisplay
        if (d != null && d != EGL14.EGL_NO_DISPLAY) {
            val ctx = eglContext
            if (ctx != null && ctx != EGL14.EGL_NO_CONTEXT) {
                try {
                    EGL14.eglMakeCurrent(
                        d,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "eglMakeCurrent(NO_SURFACE) failed: ${e.message}")
                }
                try {
                    EGL14.eglDestroyContext(d, ctx)
                } catch (e: Exception) {
                    Log.w(TAG, "eglDestroyContext failed: ${e.message}")
                }
            }
            try {
                EGL14.eglTerminate(d)
            } catch (e: Exception) {
                Log.w(TAG, "eglTerminate failed: ${e.message}")
            }
        }
        eglDisplay = null
        eglContext = null
        windowConfig = null
        pbufferConfig = null
        initialized = false
    }

    private fun chooseConfig(display: EGLDisplay, surfaceType: Int, recordable: Boolean): EGLConfig? {
        val attribs = ArrayList<Int>(24)
        attribs.add(EGL14.EGL_RED_SIZE); attribs.add(8)
        attribs.add(EGL14.EGL_GREEN_SIZE); attribs.add(8)
        attribs.add(EGL14.EGL_BLUE_SIZE); attribs.add(8)
        attribs.add(EGL14.EGL_ALPHA_SIZE); attribs.add(8)
        attribs.add(EGL14.EGL_DEPTH_SIZE); attribs.add(0)
        attribs.add(EGL14.EGL_STENCIL_SIZE); attribs.add(0)
        attribs.add(EGL14.EGL_RENDERABLE_TYPE); attribs.add(EGLExt.EGL_OPENGL_ES3_BIT_KHR)
        attribs.add(EGL14.EGL_SURFACE_TYPE); attribs.add(surfaceType)
        if (recordable) {
            attribs.add(EGL_RECORDABLE_ANDROID); attribs.add(1)
        }
        attribs.add(EGL14.EGL_NONE)

        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        val ok = try {
            EGL14.eglChooseConfig(display, attribs.toIntArray(), 0, configs, 0, 1, num, 0)
        } catch (e: Exception) {
            Log.w(TAG, "eglChooseConfig threw: ${e.message}")
            false
        }
        if (!ok || num[0] <= 0) return null
        return configs[0]
    }

    private companion object {
        const val TAG = "EglCore"

        /** EGL_RECORDABLE_ANDROID from EGL_ANDROID_recordable (not exposed by EGL14). */
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
