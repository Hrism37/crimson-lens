package com.crimsonlens.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.crimsonlens.color.ColorParams
import com.crimsonlens.color.Histogram
import com.crimsonlens.color.HistogramBuilder
import com.crimsonlens.color.LutBuilder
import com.crimsonlens.color.gl.CropMode
import com.crimsonlens.color.gl.EglCore
import com.crimsonlens.color.gl.LiveFrameFilter
import java.nio.ByteBuffer

/**
 * Owns the OpenGL ES 3.0 preview pipeline on a dedicated "CrimsonGL" thread.
 *
 * A single persistent OES [SurfaceTexture] is the camera input; CameraX renders into wrappers
 * created around that texture. The [EglCore] context is created and kept current on this thread.
 * Between frames the 1×1 "resting" pbuffer is current, so (a) no window surface is ever current
 * without a live target and (b) SurfaceTexture updates and LUT uploads always have a context.
 *
 * Frame handling: updateTexImage() → upload pending LUT → draw filtered frame into each attached
 * preview window surface → draw filtered (unmirrored, sensor-natural) frame into the recorder
 * window surface when recording → optional raw-frame histogram readback into a 96×64 pbuffer.
 *
 * All public methods are thread-safe and post to the GL thread; callbacks are delivered on the
 * main thread.
 */
internal class GlRenderer(
    initialParams: ColorParams,
    private val onHistogram: (Histogram) -> Unit
) {
    @Volatile private var params: ColorParams = initialParams
    @Volatile private var paramsVersion: Long = 1L
    @Volatile private var previewIntensity: Float = initialParams.intensity
    @Volatile private var rotationDeg: Int = 90
    @Volatile private var mirrorX: Boolean = false
    @Volatile private var frameWidth: Int = 0
    @Volatile private var frameHeight: Int = 0
    @Volatile private var histogramEnabled: Boolean = false
    @Volatile private var released: Boolean = false
    @Volatile private var inputTexture: SurfaceTexture? = null

    private val thread = HandlerThread("CrimsonGL").apply { start() }
    private val handler = Handler(thread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())

    // GL-thread-confined state.
    private var eglCore: EglCore? = null
    private var filter: LiveFrameFilter? = null
    private var inputOesTex = 0
    private var lutTex = 0
    private var restingSurface: EGLSurface? = null
    private var currentSurface: EGLSurface? = null
    private var uploadedVersion = -1L
    private var initialized = false

    private var previewEglSurface: EGLSurface? = null
    private var previewSource: Surface? = null
    private var previewWidth = 0
    private var previewHeight = 0

    private var recorderEglSurface: EGLSurface? = null
    private var recorderSource: Surface? = null
    private var recorderWidth = 0
    private var recorderHeight = 0
    private var recorderActive = false

    private var histogramSurface: EGLSurface? = null
    private var histogramBuffer: ByteBuffer? = null
    private var histogramPixels: IntArray? = null
    private var lastHistogramAt = 0L

    private val texMatrix = FloatArray(16)

    // ---------------------------------------------------------------------------------------
    // Configuration (any thread)
    // ---------------------------------------------------------------------------------------

    fun setParams(newParams: ColorParams) {
        params = newParams
        paramsVersion += 1
    }

    fun setPreviewIntensity(intensity: Float) {
        previewIntensity = if (intensity.isFinite()) intensity.coerceIn(0f, 1f) else 0f
    }

    fun setRotation(degrees: Int, mirror: Boolean) {
        rotationDeg = ((degrees % 360) + 360) % 360
        mirrorX = mirror
    }

    fun setHistogramEnabled(enabled: Boolean) {
        histogramEnabled = enabled
    }

    fun setInputSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        frameWidth = width
        frameHeight = height
        handler.post {
            try {
                inputTexture?.setDefaultBufferSize(width, height)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Creates a fresh [SurfaceTexture] around the persistent input OES texture and returns a
     * [Surface] for CameraX to render into. A new consumer is created for every surface request
     * so two camera bindings can never hold Surfaces for the same SurfaceTexture at once.
     * [onReady] is invoked on the main thread.
     */
    fun newInputSurface(onReady: (Surface?) -> Unit) {
        handler.post {
            if (released || eglCore == null || inputOesTex == 0) {
                mainHandler.post { onReady(null) }
                return@post
            }
            try {
                val old = inputTexture
                inputTexture = null
                try {
                    old?.setOnFrameAvailableListener(null)
                } catch (_: Throwable) {
                }
                try {
                    old?.release()
                } catch (_: Throwable) {
                }
                val texture = SurfaceTexture(inputOesTex)
                texture.setOnFrameAvailableListener({
                    if (inputTexture === texture) onFrameAvailable()
                }, handler)
                val w = frameWidth
                val h = frameHeight
                if (w > 0 && h > 0) {
                    try {
                        texture.setDefaultBufferSize(w, h)
                    } catch (_: Throwable) {
                    }
                }
                inputTexture = texture
                val surface = Surface(texture)
                mainHandler.post { onReady(surface) }
            } catch (t: Throwable) {
                Log.w(TAG, "newInputSurface failed", t)
                mainHandler.post { onReady(null) }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------

    fun initialize(onReady: (Boolean) -> Unit) {
        handler.post {
            val ok = if (released) false else compileOnGlThread()
            mainHandler.post { onReady(ok) }
        }
    }

    private fun compileOnGlThread(): Boolean {
        if (initialized) return true
        return try {
            val core = EglCore()
            if (!core.init()) {
                Log.e(TAG, "EglCore.init failed")
                return false
            }
            eglCore = core
            val rest = core.createPbufferSurface(1, 1)
            if (rest === EGL14.EGL_NO_SURFACE) {
                Log.e(TAG, "resting pbuffer creation failed")
                releaseGlLocked()
                return false
            }
            restingSurface = rest
            if (core.makeCurrent(rest)) {
                currentSurface = rest
            }
            val f = LiveFrameFilter()
            if (!f.init()) {
                Log.e(TAG, "LiveFrameFilter.init failed")
                releaseGlLocked()
                return false
            }
            filter = f
            inputOesTex = f.createInputOesTexture()
            lutTex = f.createLutTexture()
            if (inputOesTex == 0 || lutTex == 0) {
                Log.e(TAG, "texture creation failed")
                releaseGlLocked()
                return false
            }
            f.uploadLut(lutTex, LutBuilder.build(params))
            uploadedVersion = paramsVersion
            inputTexture = null
            initialized = true
            true
        } catch (t: Throwable) {
            Log.e(TAG, "GL initialization failed", t)
            releaseGlLocked()
            false
        }
    }

    private fun releaseGlLocked() {
        val texture = inputTexture
        inputTexture = null
        try {
            texture?.setOnFrameAvailableListener(null)
        } catch (_: Throwable) {
        }
        try {
            texture?.release()
        } catch (_: Throwable) {
        }
        recorderActive = false
        releasePreviewLocked()
        releaseRecorderLocked()
        val hist = histogramSurface
        if (hist != null) {
            if (currentSurface === hist) restingSurface?.let { makeCurrentTracked(it) }
            try {
                eglCore?.releaseSurface(hist)
            } catch (_: Throwable) {
            }
        }
        histogramSurface = null
        histogramBuffer = null
        histogramPixels = null
        val rest = restingSurface
        if (rest != null && currentSurface !== rest) {
            makeCurrentTracked(rest)
        }
        try {
            filter?.release()
        } catch (_: Throwable) {
        }
        filter = null
        if (rest != null) {
            try {
                eglCore?.releaseSurface(rest)
            } catch (_: Throwable) {
            }
        }
        restingSurface = null
        currentSurface = null
        try {
            eglCore?.release()
        } catch (_: Throwable) {
        }
        eglCore = null
        inputOesTex = 0
        lutTex = 0
        finalized = false
        initialized = false
    }

    private var finalized = false

    fun release() {
        if (released) return
        released = true
        handler.post {
            if (finalized) return@post
            finalized = true
            releaseGlLocked()
            try {
                thread.quitSafely()
            } catch (_: Throwable) {
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Output attachment (any thread)
    // ---------------------------------------------------------------------------------------

    fun attachPreviewWindow(surface: Surface, width: Int, height: Int) {
        handler.post {
            if (released) return@post
            val core = eglCore ?: return@post
            val w = maxOf(1, width)
            val h = maxOf(1, height)
            if (previewSource === surface && previewEglSurface != null) {
                previewWidth = w
                previewHeight = h
                return@post
            }
            releasePreviewLocked()
            try {
                val eglSurface = core.createWindowSurface(surface)
                if (eglSurface === EGL14.EGL_NO_SURFACE) {
                    Log.w(TAG, "could not create preview EGL surface")
                    return@post
                }
                previewEglSurface = eglSurface
                previewSource = surface
                previewWidth = w
                previewHeight = h
            } catch (t: Throwable) {
                Log.w(TAG, "attachPreviewWindow failed", t)
            }
        }
    }

    fun detachPreviewWindow(surface: Surface) {
        handler.post {
            if (previewSource === surface) releasePreviewLocked()
        }
    }

    private fun releasePreviewLocked() {
        val surf = previewEglSurface
        if (surf != null) {
            if (currentSurface === surf) restingSurface?.let { makeCurrentTracked(it) }
            try {
                eglCore?.releaseSurface(surf)
            } catch (_: Throwable) {
            }
        }
        previewEglSurface = null
        previewSource = null
        previewWidth = 0
        previewHeight = 0
    }

    fun attachRecorder(surface: Surface, width: Int, height: Int, onDone: (Boolean) -> Unit) {
        handler.post {
            if (released || eglCore == null) {
                mainHandler.post { onDone(false) }
                return@post
            }
            releaseRecorderLocked()
            var ok = false
            try {
                val eglSurface = eglCore?.createWindowSurface(surface)
                if (eglSurface != null && eglSurface !== EGL14.EGL_NO_SURFACE) {
                    recorderEglSurface = eglSurface
                    recorderSource = surface
                    recorderWidth = maxOf(1, width)
                    recorderHeight = maxOf(1, height)
                    ok = true
                }
            } catch (t: Throwable) {
                Log.w(TAG, "attachRecorder failed", t)
            }
            mainHandler.post { onDone(ok) }
        }
    }

    fun setRecorderActive(active: Boolean) {
        handler.post {
            if (!released) recorderActive = active
        }
    }

    fun detachRecorder(onDone: (() -> Unit)?) {
        handler.post {
            recorderActive = false
            releaseRecorderLocked()
            mainHandler.post { onDone?.invoke() }
        }
    }

    private fun releaseRecorderLocked() {
        val surf = recorderEglSurface
        if (surf != null) {
            if (currentSurface === surf) restingSurface?.let { makeCurrentTracked(it) }
            try {
                eglCore?.releaseSurface(surf)
            } catch (_: Throwable) {
            }
        }
        recorderEglSurface = null
        recorderSource = null
        recorderWidth = 0
        recorderHeight = 0
    }

    // ---------------------------------------------------------------------------------------
    // GL thread internals
    // ---------------------------------------------------------------------------------------

    private fun makeCurrentTracked(surface: EGLSurface): Boolean {
        val core = eglCore ?: return false
        if (currentSurface === surface) return true
        return try {
            val ok = core.makeCurrent(surface)
            if (ok) currentSurface = surface
            ok
        } catch (t: Throwable) {
            Log.w(TAG, "makeCurrent failed", t)
            false
        }
    }

    private fun restoreResting() {
        restingSurface?.let { makeCurrentTracked(it) }
    }

    private fun onFrameAvailable() {
        if (released) return
        val texture = inputTexture ?: return
        val core = eglCore ?: return
        val f = filter ?: return
        try {
            if (currentSurface == null) restoreResting()
            texture.updateTexImage()
            texture.getTransformMatrix(texMatrix)
            applyPendingLut(f)

            val fw = frameWidth
            val fh = frameHeight
            if (fw > 0 && fh > 0) {
                // Live preview window (the display rotation / mirroring is applied here).
                val pv = previewEglSurface
                if (pv != null && previewWidth > 0 && previewHeight > 0) {
                    if (makeCurrentTracked(pv)) {
                        f.drawOesToCurrentTarget(
                            inputOesTex, lutTex, texMatrix, previewIntensity,
                            previewWidth, previewHeight, fw, fh, rotationDeg, mirrorX, CropMode.FILL
                        )
                        core.swapBuffers(pv)
                    }
                }

                // Recorder: sensor-natural landscape frames; MediaRecorder's orientation hint
                // rotates the stored video for playback. Always uses the real preset intensity.
                val rec = recorderEglSurface
                if (rec != null && recorderActive) {
                    if (makeCurrentTracked(rec)) {
                        f.drawOesToCurrentTarget(
                            inputOesTex, lutTex, texMatrix, params.intensity,
                            recorderWidth, recorderHeight, fw, fh, 0, false, CropMode.FILL
                        )
                        core.setPresentationTimeNanos(rec, System.nanoTime())
                        core.swapBuffers(rec)
                    }
                }

                // Histogram: raw camera input (intensity 0), throttled.
                if (histogramEnabled) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastHistogramAt >= HISTOGRAM_INTERVAL_MS) {
                        lastHistogramAt = now
                        readHistogram(f, core, fw, fh)
                    }
                }
            }
            restoreResting()
        } catch (t: Throwable) {
            Log.w(TAG, "frame render failed", t)
            restoreResting()
        }
    }

    private fun applyPendingLut(f: LiveFrameFilter) {
        val version = paramsVersion
        if (version == uploadedVersion) return
        try {
            f.uploadLut(lutTex, LutBuilder.build(params))
            uploadedVersion = version
        } catch (t: Throwable) {
            Log.w(TAG, "LUT upload failed", t)
        }
    }

    private fun readHistogram(f: LiveFrameFilter, core: EglCore, fw: Int, fh: Int) {
        try {
            var hs = histogramSurface
            if (hs == null) {
                hs = core.createPbufferSurface(HISTOGRAM_W, HISTOGRAM_H)
                if (hs === EGL14.EGL_NO_SURFACE) return
                histogramSurface = hs
            }
            if (!makeCurrentTracked(hs)) return
            f.drawOesToCurrentTarget(
                inputOesTex, lutTex, texMatrix, 0f,
                HISTOGRAM_W, HISTOGRAM_H, fw, fh, 0, false, CropMode.FILL
            )
            val count = HISTOGRAM_W * HISTOGRAM_H
            val buffer = histogramBuffer
                ?: ByteBuffer.allocateDirect(count * 4).also { histogramBuffer = it }
            val pixels = histogramPixels
                ?: IntArray(count).also { histogramPixels = it }
            buffer.position(0)
            GLES20.glReadPixels(
                0, 0, HISTOGRAM_W, HISTOGRAM_H,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer
            )
            buffer.position(0)
            for (i in 0 until count) {
                val base = i * 4
                val r = buffer.get(base).toInt() and 0xFF
                val g = buffer.get(base + 1).toInt() and 0xFF
                val b = buffer.get(base + 2).toInt() and 0xFF
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            val histogram = HistogramBuilder.fromArgbPixels(pixels)
            onHistogram(histogram)
        } catch (t: Throwable) {
            Log.w(TAG, "histogram readback failed", t)
        }
    }

    private companion object {
        const val TAG = "CrimsonGL"
        const val HISTOGRAM_W = 96
        const val HISTOGRAM_H = 64
        const val HISTOGRAM_INTERVAL_MS = 500L
    }
}
