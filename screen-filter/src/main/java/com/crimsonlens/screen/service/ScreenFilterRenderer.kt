package com.crimsonlens.screen.service

import android.content.Context
import android.graphics.Point
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.crimsonlens.color.ColorParams
import com.crimsonlens.color.LutBuilder
import com.crimsonlens.color.gl.CropMode
import com.crimsonlens.color.gl.EglCore
import com.crimsonlens.color.gl.LiveFrameFilter
import com.crimsonlens.screen.LiveParams
import com.crimsonlens.screen.Prefs
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the EGL context and the render loop of the screen filter.
 *
 * Everything GL-related runs on a dedicated HandlerThread ("CrimsonLens-EGL"): creation of the
 * SurfaceTexture / VirtualDisplay, the periodic LUT rebuild and the frame drawing. The service
 * only posts commands into this thread, so the overlay surface handed in by the SurfaceView can
 * come and go (rotation, pause/resume) without racing the GL context.
 */
class ScreenFilterRenderer(
    context: Context,
    private val projection: MediaProjection,
    private val listener: Listener
) {
    interface Listener {
        fun onRendererStats(fps: Int, width: Int, height: Int, presetName: String?)
        fun onRendererError(message: String)
    }

    private val appContext = context.applicationContext
    private val prefs = Prefs.get(context)

    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null

    @Volatile
    private var started = false

    @Volatile
    private var released = false

    @Volatile
    private var paused = false

    private var failed = false

    private var eglCore: EglCore? = null
    private var pbuffer: EGLSurface? = null
    private var frameFilter: LiveFrameFilter? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var oesTexture = 0
    private var lutTexture = 0
    private var outputSurface: Surface? = null
    private var outputEglSurface: EGLSurface? = null
    private var pendingSurface: Surface? = null
    private var pendingWidth = 0
    private var pendingHeight = 0

    private var frameW = 0
    private var frameH = 0
    private var densityDpi = 0
    private var viewportW = 0
    private var viewportH = 0
    private var lastParams: ColorParams? = null
    private var lastFps = 0
    private var framesSinceWindow = 0
    private var fpsWindowStart = 0L

    private val transform = FloatArray(16)
    private val frameScheduled = AtomicBoolean(false)

    private val frameListener = SurfaceTexture.OnFrameAvailableListener { onFrameAvailable() }

    private val renderRunnable = Runnable {
        frameScheduled.set(false)
        if (released || failed) return@Runnable
        renderFrame()
    }

    /** Starts the render thread and initialises EGL / the virtual display on it. */
    fun start() {
        if (started) return
        started = true
        val scale = prefs.renderScale
        val thread = HandlerThread("CrimsonLens-EGL")
        thread.start()
        handlerThread = thread
        val h = Handler(thread.looper)
        handler = h
        h.post { initGl(scale) }
    }

    /**
     * Hands in (or removes, with null) the overlay surface that receives the filtered frames.
     * The width/height are the SurfaceView viewport size in pixels.
     */
    fun setOutputSurface(surface: Surface?, width: Int, height: Int) {
        val h = handler
        if (h == null) {
            pendingSurface = surface
            pendingWidth = width
            pendingHeight = height
            return
        }
        h.post {
            if (released) return@post
            if (width > 0 && height > 0) {
                viewportW = width
                viewportH = height
            }
            if (surface == null) {
                releaseOutputSurface()
            } else if (eglCore == null) {
                pendingSurface = surface
                pendingWidth = width
                pendingHeight = height
            } else {
                applyOutputSurface(surface, width, height)
            }
        }
    }

    /** The SurfaceView was resized (configuration change) while its Surface stayed the same. */
    fun updateOutputSize(width: Int, height: Int) {
        val h = handler ?: return
        h.post {
            if (!released && width > 0 && height > 0) {
                viewportW = width
                viewportH = height
            }
        }
    }

    /** Display size / rotation changed: recreate the virtual display buffers at the new size. */
    fun onDisplayChanged() {
        val h = handler ?: return
        h.post {
            if (released || failed) return@post
            val scale = prefs.renderScale
            val display = displaySize()
            val density = effectiveDensity()
            resizeInternal(scaled(display[0], scale), scaled(display[1], scale), density)
        }
    }

    /** API 34+ MediaProjection.Callback.onCapturedContentResize (already in physical pixels). */
    fun onCapturedContentResize(width: Int, height: Int) {
        val h = handler ?: return
        h.post {
            if (released || failed) return@post
            val scale = prefs.renderScale
            resizeInternal(scaled(width, scale), scaled(height, scale), effectiveDensity())
        }
    }

    /** Pause stops drawing but keeps consuming the frame queue; the service hides the overlay. */
    fun setPaused(value: Boolean) {
        paused = value
    }

    /** Releases every resource on the render thread, then invokes [onReleased] on that thread. */
    fun release(onReleased: () -> Unit) {
        if (released) {
            onReleased()
            return
        }
        released = true
        val h = handler
        if (h == null) {
            // Render thread was never started.
            try {
                handlerThread?.quitSafely()
            } catch (_: Throwable) {
            }
            onReleased()
            return
        }
        val posted = h.post {
            try {
                cleanup()
            } catch (_: Throwable) {
            }
            try {
                onReleased()
            } catch (_: Throwable) {
            }
            try {
                handlerThread?.quitSafely()
            } catch (_: Throwable) {
            }
        }
        if (!posted) {
            try {
                handlerThread?.quitSafely()
            } catch (_: Throwable) {
            }
            onReleased()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Render thread only
    // ---------------------------------------------------------------------------------------

    private fun initGl(scale: Float) {
        if (released || failed) return
        try {
            val display = displaySize()
            val density = effectiveDensity()
            val w = scaled(display[0], scale)
            val h = scaled(display[1], scale)
            if (w <= 0 || h <= 0) {
                fail("无法获取屏幕尺寸")
                return
            }
            densityDpi = density

            val core = EglCore()
            if (!core.init()) {
                fail("EGL 初始化失败（设备可能不支持 OpenGL ES 3）")
                return
            }
            eglCore = core

            val pb = core.createPbufferSurface(1, 1)
            if (pb == null || pb == EGL14.EGL_NO_SURFACE) {
                fail("无法创建 EGL 离屏表面")
                return
            }
            pbuffer = pb
            if (!core.makeCurrent(pb)) {
                fail("无法激活 EGL 上下文")
                return
            }

            val filter = LiveFrameFilter()
            if (!filter.init()) {
                fail("滤镜着色器初始化失败")
                return
            }
            frameFilter = filter

            val oes = filter.createInputOesTexture()
            val lut = filter.createLutTexture()
            if (oes == 0 || lut == 0) {
                fail("无法创建 OpenGL 纹理")
                return
            }
            oesTexture = oes
            lutTexture = lut

            frameW = w
            frameH = h

            val st = SurfaceTexture(oes)
            surfaceTexture = st
            st.setOnFrameAvailableListener(frameListener, handler)
            st.setDefaultBufferSize(w, h)

            val inSurface = Surface(st)
            inputSurface = inSurface

            val displayName = "CrimsonLens"
            val vd = projection.createVirtualDisplay(
                displayName,
                w,
                h,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                inSurface,
                null,
                handler
            )
            if (vd == null) {
                fail("无法创建虚拟屏幕（MediaProjection 未授权或已失效）")
                return
            }
            virtualDisplay = vd

            val pending = pendingSurface
            val pendingW = pendingWidth
            val pendingH = pendingHeight
            pendingSurface = null
            if (pending != null) {
                applyOutputSurface(pending, pendingW, pendingH)
            }
            listener.onRendererStats(0, frameW, frameH, LiveParams.current.presetName)
        } catch (t: Throwable) {
            fail("渲染器初始化失败：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun onFrameAvailable() {
        if (released || failed) return
        if (frameScheduled.compareAndSet(false, true)) {
            handler?.post(renderRunnable)
        }
    }

    private fun renderFrame() {
        val core = eglCore ?: return
        val st = surfaceTexture ?: return
        val ff = frameFilter ?: return

        val outEgl = outputEglSurface
        val outSurface = outputSurface
        val canDraw = !paused && outEgl != null && outEgl != EGL14.EGL_NO_SURFACE &&
            outSurface != null && outSurface.isValid
        val target: EGLSurface? = if (canDraw) outEgl else pbuffer
        if (target == null || target == EGL14.EGL_NO_SURFACE) return

        // Snapshot the viewport / frame size on the render thread.
        val vw = viewportW
        val vh = viewportH
        val fw = frameW
        val fh = frameH

        try {
            if (!core.makeCurrent(target)) return
            st.updateTexImage()
            if (paused || released || failed || !canDraw) {
                return
            }
            if (vw <= 0 || vh <= 0 || fw <= 0 || fh <= 0) return

            val snapshot = LiveParams.current
            if (snapshot.params != lastParams) {
                val lut = LutBuilder.build(snapshot.params)
                ff.uploadLut(lutTexture, lut)
                lastParams = snapshot.params
            }

            st.getTransformMatrix(transform)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            ff.drawOesToCurrentTarget(
                oesTexture,
                lutTexture,
                transform,
                snapshot.intensity,
                vw,
                vh,
                fw,
                fh,
                0,
                false,
                CropMode.FILL
            )
            core.setPresentationTimeNanos(target, st.timestamp)
            core.swapBuffers(target)

            framesSinceWindow++
            val now = SystemClock.elapsedRealtime()
            if (fpsWindowStart == 0L) {
                fpsWindowStart = now
            }
            val elapsed = now - fpsWindowStart
            if (elapsed >= FPS_WINDOW_MS) {
                val fps = (framesSinceWindow * 1000L / elapsed).toInt()
                framesSinceWindow = 0
                fpsWindowStart = now
                lastFps = fps
                listener.onRendererStats(fps, fw, fh, snapshot.presetName)
            }
        } catch (t: Throwable) {
            fail("渲染帧失败：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun applyOutputSurface(surface: Surface, width: Int, height: Int) {
        val core = eglCore ?: return
        if (!surface.isValid) return
        releaseOutputSurface()
        try {
            val eglSurface = core.createWindowSurface(surface)
            if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) return
            outputSurface = surface
            outputEglSurface = eglSurface
            if (width > 0 && height > 0) {
                viewportW = width
                viewportH = height
            }
        } catch (t: Throwable) {
            fail("无法创建输出 Surface：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun releaseOutputSurface() {
        val core = eglCore
        val eglSurface = outputEglSurface
        outputEglSurface = null
        outputSurface = null
        if (core != null && eglSurface != null) {
            val pb = pbuffer
            if (pb != null) {
                try {
                    core.makeCurrent(pb)
                } catch (_: Throwable) {
                }
            }
            try {
                core.releaseSurface(eglSurface)
            } catch (_: Throwable) {
            }
        }
        // The Surface itself belongs to the SurfaceView's SurfaceHolder; we only drop the reference.
    }

    private fun resizeInternal(w: Int, h: Int, density: Int) {
        if (w <= 0 || h <= 0) return
        if (w == frameW && h == frameH) return
        val st = surfaceTexture ?: return
        try {
            st.setDefaultBufferSize(w, h)
            virtualDisplay?.resize(w, h, density)
            frameW = w
            frameH = h
            densityDpi = density
        } catch (t: Throwable) {
            fail("调整渲染分辨率失败：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun cleanup() {
        val core = eglCore
        val pb = pbuffer

        val vd = virtualDisplay
        virtualDisplay = null
        try {
            vd?.release()
        } catch (_: Throwable) {
        }

        val outEgl = outputEglSurface
        outputEglSurface = null
        outputSurface = null
        pendingSurface = null
        if (core != null && outEgl != null) {
            try {
                core.releaseSurface(outEgl)
            } catch (_: Throwable) {
            }
        }

        val st = surfaceTexture
        surfaceTexture = null
        try {
            st?.setOnFrameAvailableListener(null)
        } catch (_: Throwable) {
        }
        try {
            st?.release()
        } catch (_: Throwable) {
        }

        val inSurface = inputSurface
        inputSurface = null
        try {
            inSurface?.release()
        } catch (_: Throwable) {
        }

        val ff = frameFilter
        frameFilter = null
        if (ff != null) {
            if (core != null && pb != null) {
                try {
                    core.makeCurrent(pb)
                } catch (_: Throwable) {
                }
            }
            try {
                ff.release()
            } catch (_: Throwable) {
            }
        }

        if (core != null && pb != null) {
            try {
                core.releaseSurface(pb)
            } catch (_: Throwable) {
            }
        }
        pbuffer = null
        eglCore = null
        try {
            core?.release()
        } catch (_: Throwable) {
        }
        oesTexture = 0
        lutTexture = 0
    }

    private fun fail(message: String) {
        if (failed || released) return
        failed = true
        listener.onRendererError(message)
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private fun effectiveDensity(): Int {
        if (densityDpi > 0) return densityDpi
        return appContext.resources.displayMetrics.densityDpi
    }

    private fun scaled(value: Int, scale: Float): Int {
        val raw = (value * scale).toInt().coerceAtLeast(2)
        return (raw and 0x7FFFFFFE).coerceAtLeast(2)
    }

    private fun displaySize(): IntArray {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val wm = appContext.getSystemService(WindowManager::class.java)
                val bounds = wm?.maximumWindowMetrics?.bounds
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    return intArrayOf(bounds.width(), bounds.height())
                }
            } catch (_: Throwable) {
            }
        }
        val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) {
            val point = Point()
            @Suppress("DEPRECATION")
            display.getRealSize(point)
            if (point.x > 0 && point.y > 0) return intArrayOf(point.x, point.y)
        }
        val metrics = appContext.resources.displayMetrics
        return intArrayOf(metrics.widthPixels, metrics.heightPixels)
    }

    private companion object {
        const val FPS_WINDOW_MS = 500L
    }
}
