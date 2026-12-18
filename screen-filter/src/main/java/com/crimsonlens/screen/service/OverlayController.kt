package com.crimsonlens.screen.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import com.crimsonlens.screen.MainActivity
import com.crimsonlens.screen.Prefs
import kotlin.math.max

/**
 * Manages the overlay windows owned by [ScreenFilterService]:
 *  - a fullscreen, non-touchable, FLAG_SECURE SurfaceView window that displays the filtered frame;
 *  - a small floating control pill in its own touchable window.
 *
 * All methods must be called from the main thread. Adding windows requires SYSTEM_ALERT_WINDOW.
 */
class OverlayController(
    private val context: Context,
    private val callbacks: Callbacks,
    private val prefs: Prefs
) {
    interface Callbacks {
        fun onSurfaceCreated(surface: Surface, width: Int, height: Int)
        fun onSurfaceChanged(width: Int, height: Int)
        fun onSurfaceDestroyed()
        fun onPauseToggle()
        fun onStop()
        fun onPresetCycle()
    }

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var fullscreenView: FrameLayout? = null
    private var surfaceView: SurfaceView? = null
    private var fullscreenParams: WindowManager.LayoutParams? = null

    private var controlView: OverlayControlView? = null
    private var controlParams: WindowManager.LayoutParams? = null
    private var controlX = 0
    private var controlY = 0

    private var pausedState = false
    private var presetNameState: String? = null
    private var fpsState = 0
    private var perfState = false

    private val controlListener = object : OverlayControlView.Listener {
        override fun onPauseToggle() {
            callbacks.onPauseToggle()
        }

        override fun onStop() {
            callbacks.onStop()
        }

        override fun onPresetCycle() {
            callbacks.onPresetCycle()
        }

        override fun onOpenApp() {
            openApp()
        }

        override fun onCollapsedChange(collapsed: Boolean) {
            prefs.controlCollapsed = collapsed
            clampControlIntoDisplay()
        }

        override fun onDragBy(dx: Int, dy: Int) {
            moveControlBy(dx, dy)
        }

        override fun onDragEnd() {
            prefs.controlX = controlX
            prefs.controlY = controlY
        }
    }

    // ---------------------------------------------------------------------------------------
    // Fullscreen filtered output window
    // ---------------------------------------------------------------------------------------

    fun showFullscreen() {
        if (fullscreenView != null) return

        val root = FrameLayout(context)
        root.setBackgroundColor(Color.TRANSPARENT)
        val sv = SurfaceView(context)
        sv.setBackgroundColor(Color.TRANSPARENT)
        sv.holder.setFormat(PixelFormat.TRANSLUCENT)
        sv.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                val surface = holder.surface
                if (!surface.isValid) return
                val size = surfaceSize(holder)
                callbacks.onSurfaceCreated(surface, size[0], size[1])
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (width > 0 && height > 0) callbacks.onSurfaceChanged(width, height)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                callbacks.onSurfaceDestroyed()
            }
        })
        root.addView(
            sv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                fitInsetsSides = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        wm.addView(root, params)
        fullscreenView = root
        fullscreenParams = params
        surfaceView = sv
    }

    private fun removeFullscreen() {
        val view = fullscreenView ?: return
        fullscreenView = null
        surfaceView = null
        fullscreenParams = null
        try {
            wm.removeViewImmediate(view)
        } catch (_: Throwable) {
            try {
                wm.removeView(view)
            } catch (_: Throwable) {
            }
        }
    }

    /** Pause/resume hides the fullscreen overlay so the real screen becomes visible again. */
    fun setFullscreenVisible(visible: Boolean) {
        if (visible) {
            showFullscreen()
        } else {
            removeFullscreen()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Floating control window
    // ---------------------------------------------------------------------------------------

    fun showControl() {
        if (controlView != null) return
        if (!prefs.overlayControlEnabled) return

        val view = OverlayControlView(context, controlListener)
        view.setCollapsed(prefs.controlCollapsed)
        view.setPaused(pausedState)
        view.setPresetName(presetNameState)
        view.setFps(fpsState, perfState)

        val display = displaySize()
        val savedX = prefs.controlX
        val savedY = prefs.controlY
        if (savedX >= 0 && savedY >= 0) {
            controlX = savedX
            controlY = savedY
        } else {
            controlX = max(0, display[0] - dp(300f))
            controlY = (display[1] * 0.30f).toInt()
        }
        val width = estimatedWidth(view)
        val height = estimatedHeight(view)
        controlX = controlX.coerceIn(0, max(0, display[0] - width))
        controlY = controlY.coerceIn(0, max(0, display[1] - height))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = controlX
            y = controlY
            alpha = prefs.overlayOpacity
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                fitInsetsSides = 0
            }
        }

        wm.addView(view, params)
        controlView = view
        controlParams = params
    }

    private fun removeControl() {
        val view = controlView ?: return
        controlView = null
        controlParams = null
        try {
            wm.removeViewImmediate(view)
        } catch (_: Throwable) {
            try {
                wm.removeView(view)
            } catch (_: Throwable) {
            }
        }
    }

    /** Updates the state shown on the pill (and remembers it for when the pill is created later). */
    fun updateControlState(paused: Boolean, presetName: String?, fps: Int, showPerformance: Boolean) {
        pausedState = paused
        presetNameState = presetName
        fpsState = fps
        perfState = showPerformance
        val view = controlView ?: return
        view.setPaused(paused)
        view.setPresetName(presetName)
        view.setFps(fps, showPerformance)
    }

    /** Applies overlay preference changes (control visibility, opacity) to the running session. */
    fun reloadControl() {
        if (!prefs.overlayControlEnabled) {
            removeControl()
            return
        }
        val view = controlView
        val params = controlParams
        if (view == null || params == null) {
            showControl()
            return
        }
        params.alpha = prefs.overlayOpacity
        view.setCollapsed(prefs.controlCollapsed)
        clampControlIntoDisplay()
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Throwable) {
        }
    }

    /** Display rotation / size change: keep the pill inside the screen. */
    fun onDisplayChanged() {
        clampControlIntoDisplay()
    }

    fun removeAll() {
        removeFullscreen()
        removeControl()
    }

    // ---------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------

    private fun moveControlBy(dx: Int, dy: Int) {
        val view = controlView ?: return
        val params = controlParams ?: return
        val display = displaySize()
        val width = if (view.width > 0) view.width else estimatedWidth(view)
        val height = if (view.height > 0) view.height else estimatedHeight(view)
        val maxX = max(0, display[0] - width)
        val maxY = max(0, display[1] - height)
        val newX = (params.x + dx).coerceIn(0, maxX)
        val newY = (params.y + dy).coerceIn(0, maxY)
        if (newX == params.x && newY == params.y) return
        params.x = newX
        params.y = newY
        controlX = newX
        controlY = newY
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Throwable) {
        }
    }

    private fun clampControlIntoDisplay() {
        val view = controlView ?: return
        val params = controlParams ?: return
        val display = displaySize()
        val width = max(estimatedWidth(view), view.width)
        val height = max(estimatedHeight(view), view.height)
        val maxX = max(0, display[0] - width)
        val maxY = max(0, display[1] - height)
        val newX = params.x.coerceIn(0, maxX)
        val newY = params.y.coerceIn(0, maxY)
        if (newX == params.x && newY == params.y) return
        params.x = newX
        params.y = newY
        controlX = newX
        controlY = newY
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Throwable) {
        }
    }

    private fun openApp() {
        try {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            context.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    private fun surfaceSize(holder: SurfaceHolder): IntArray {
        val rect = try {
            holder.surfaceFrame ?: Rect()
        } catch (_: Throwable) {
            Rect()
        }
        if (rect.width() > 0 && rect.height() > 0) {
            return intArrayOf(rect.width(), rect.height())
        }
        return displaySize()
    }

    private fun displaySize(): IntArray {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) {
            val point = Point()
            @Suppress("DEPRECATION")
            display.getRealSize(point)
            if (point.x > 0 && point.y > 0) return intArrayOf(point.x, point.y)
        }
        val metrics = context.resources.displayMetrics
        return intArrayOf(metrics.widthPixels, metrics.heightPixels)
    }

    private fun estimatedWidth(view: OverlayControlView?): Int {
        val collapsed = view?.isCollapsed() ?: prefs.controlCollapsed
        return if (collapsed) dp(32f) else dp(292f)
    }

    private fun estimatedHeight(view: OverlayControlView?): Int {
        val collapsed = view?.isCollapsed() ?: prefs.controlCollapsed
        return if (collapsed) dp(32f) else dp(46f)
    }

    private fun dp(value: Float): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
