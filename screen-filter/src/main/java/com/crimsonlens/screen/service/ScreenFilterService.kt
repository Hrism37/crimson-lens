package com.crimsonlens.screen.service

import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.crimsonlens.color.PresetRepository
import com.crimsonlens.screen.LiveParams
import com.crimsonlens.screen.Prefs

/**
 * Foreground service that runs the real screen filter pipeline:
 * MediaProjection -> SurfaceTexture (OES) -> GL filter with 3D LUT -> overlay SurfaceView.
 *
 * The service owns the MediaProjection session, the overlay windows and the render thread; all of
 * its state is reported through [ServiceController] on the main thread. Nothing is faked: if the
 * capture consent is missing/denied, the projection stops or a window cannot be added, the
 * service stops and reports the error.
 */
class ScreenFilterService : Service() {

    private lateinit var prefs: Prefs
    private lateinit var overlayController: OverlayController
    private val mainHandler = Handler(Looper.getMainLooper())

    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var renderer: ScreenFilterRenderer? = null
    private var sessionActive = false
    private var paused = false
    private var sessionToken = 0

    private var lastFps = 0
    private var lastFrameW = 0
    private var lastFrameH = 0

    private var displayManager: DisplayManager? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var lastDisplayW = 0
    private var lastDisplayH = 0

    // ---------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        ScreenNotifications.ensureFilterChannel(this)
        ScreenNotifications.ensureReadyChannel(this)
        overlayController = OverlayController(applicationContext, overlayCallbacks, prefs)
        registerDisplayListener()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_STOP -> stopOrIdle()
            ACTION_PAUSE -> pauseSession()
            ACTION_RESUME -> resumeSession()
            ACTION_RELOAD_OVERLAY -> applyOverlayPrefs()
            else -> if (!sessionActive) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the ongoing filter alive when the task is swiped away.
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post { handleDisplayMaybeChanged() }
    }

    override fun onDestroy() {
        unregisterDisplayListener()
        stopSession(error = null, stopService = false)
        try {
            overlayController.removeAll()
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun stopOrIdle() {
        if (sessionActive || renderer != null || projection != null) {
            stopSession(error = null, stopService = true)
        } else {
            stopSelf()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Start / stop / pause / resume
    // ---------------------------------------------------------------------------------------

    private fun handleStart(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data: Intent? = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)

        // Android 14+: the foreground service (type mediaProjection) must be started before
        // getMediaProjection() is called. The user consent dialog was already shown by the UI.
        try {
            startForegroundCompat(
                ScreenNotifications.buildFilterNotification(
                    this,
                    paused = false,
                    starting = true,
                    presetName = LiveParams.current.presetName
                )
            )
        } catch (t: Throwable) {
            failToStart("无法启动前台服务：${t.message ?: t.javaClass.simpleName}")
            return
        }

        if (resultCode != Activity.RESULT_OK || data == null) {
            failToStart("屏幕捕获授权无效或已取消，滤镜未启动")
            return
        }

        // Restarting: stop any existing session cleanly before creating the new one.
        if (sessionActive || renderer != null || projection != null) {
            stopSession(error = null, stopService = false)
        }

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (manager == null) {
            failToStart("系统不支持 MediaProjection")
            return
        }
        val newProjection: MediaProjection? = try {
            manager.getMediaProjection(resultCode, data)
        } catch (t: Throwable) {
            failToStart("无法获取屏幕捕获会话：${t.message ?: t.javaClass.simpleName}")
            return
        }
        if (newProjection == null) {
            failToStart("无法获取屏幕捕获会话（授权可能已失效，请重新开始）")
            return
        }
        projection = newProjection

        val token = ++sessionToken
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    if (projection === newProjection) {
                        stopSession(error = null, stopService = true)
                    }
                }
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                mainHandler.post {
                    if (projection === newProjection && token == sessionToken) {
                        renderer?.onCapturedContentResize(width, height)
                    }
                }
            }
        }
        try {
            newProjection.registerCallback(callback, mainHandler)
        } catch (t: Throwable) {
            projection = null
            try {
                newProjection.stop()
            } catch (_: Throwable) {
            }
            failToStart("无法注册屏幕捕获回调：${t.message ?: t.javaClass.simpleName}")
            return
        }
        projectionCallback = callback

        sessionActive = true
        paused = false
        lastFps = 0
        lastFrameW = 0
        lastFrameH = 0

        val listener = object : ScreenFilterRenderer.Listener {
            override fun onRendererStats(fps: Int, width: Int, height: Int, presetName: String?) {
                mainHandler.post { handleRendererStats(token, fps, width, height, presetName) }
            }

            override fun onRendererError(message: String) {
                mainHandler.post { handleRendererError(token, message) }
            }
        }
        val newRenderer = ScreenFilterRenderer(applicationContext, newProjection, listener)
        renderer = newRenderer
        try {
            newRenderer.start()
        } catch (t: Throwable) {
            stopSession(
                error = "无法启动渲染线程：${t.message ?: t.javaClass.simpleName}",
                stopService = true
            )
            return
        }

        try {
            overlayController.showFullscreen()
            if (prefs.overlayControlEnabled) {
                overlayController.showControl()
                overlayController.updateControlState(
                    paused = false,
                    presetName = LiveParams.current.presetName,
                    fps = 0,
                    showPerformance = prefs.showPerformance
                )
            }
        } catch (t: Throwable) {
            stopSession(
                error = "无法显示悬浮层：请确认已授予「显示在其他应用上层」权限（" +
                    "${t.message ?: t.javaClass.simpleName}）",
                stopService = true
            )
            return
        }

        ServiceController.update {
            it.copy(
                running = true,
                paused = false,
                error = null,
                fps = 0,
                frameWidth = 0,
                frameHeight = 0,
                presetName = LiveParams.current.presetName,
                presetId = LiveParams.current.presetId
            )
        }
        updateNotification()
    }

    private fun failToStart(message: String) {
        sessionToken++
        sessionActive = false
        paused = false
        try {
            overlayController.removeAll()
        } catch (_: Throwable) {
        }
        ServiceController.update {
            it.copy(
                running = false,
                paused = false,
                error = message,
                fps = 0,
                frameWidth = 0,
                frameHeight = 0
            )
        }
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        stopSelf()
    }

    /**
     * Tears the session down: removes overlay windows, releases the renderer on its thread and
     * stops the MediaProjection (via the renderer release callback so the GL cleanup runs first).
     * State is published on the main thread; never throws.
     */
    private fun stopSession(error: String?, stopService: Boolean) {
        sessionToken++
        sessionActive = false
        paused = false

        try {
            overlayController.removeAll()
        } catch (_: Throwable) {
        }

        val oldRenderer = renderer
        renderer = null
        val oldProjection = projection
        val oldCallback = projectionCallback
        projection = null
        projectionCallback = null

        if (oldProjection != null && oldCallback != null) {
            try {
                oldProjection.unregisterCallback(oldCallback)
            } catch (_: Throwable) {
            }
        }

        if (oldRenderer != null) {
            oldRenderer.release {
                if (oldProjection != null) {
                    try {
                        oldProjection.stop()
                    } catch (_: Throwable) {
                    }
                }
            }
        } else if (oldProjection != null) {
            try {
                oldProjection.stop()
            } catch (_: Throwable) {
            }
        }

        lastFps = 0
        lastFrameW = 0
        lastFrameH = 0

        ServiceController.update {
            it.copy(
                running = false,
                paused = false,
                fps = 0,
                frameWidth = 0,
                frameHeight = 0,
                error = error,
                presetName = LiveParams.current.presetName,
                presetId = LiveParams.current.presetId
            )
        }

        if (stopService) {
            try {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            } catch (_: Throwable) {
            }
            stopSelf()
        }
    }

    private fun pauseSession() {
        if (!sessionActive || paused) return
        paused = true
        renderer?.setPaused(true)
        try {
            overlayController.setFullscreenVisible(false)
        } catch (_: Throwable) {
        }
        ServiceController.update { it.copy(paused = true, fps = 0) }
        try {
            overlayController.updateControlState(
                paused = true,
                presetName = LiveParams.current.presetName,
                fps = 0,
                showPerformance = prefs.showPerformance
            )
        } catch (_: Throwable) {
        }
        updateNotification()
    }

    private fun resumeSession() {
        if (!sessionActive || !paused) return
        try {
            overlayController.setFullscreenVisible(true)
        } catch (t: Throwable) {
            stopSession(
                error = "无法恢复全屏悬浮层：${t.message ?: t.javaClass.simpleName}",
                stopService = true
            )
            return
        }
        paused = false
        renderer?.setPaused(false)
        ServiceController.update { it.copy(paused = false) }
        try {
            overlayController.updateControlState(
                paused = false,
                presetName = LiveParams.current.presetName,
                fps = lastFps,
                showPerformance = prefs.showPerformance
            )
        } catch (_: Throwable) {
        }
        updateNotification()
    }

    /** Re-reads overlay preferences and applies them to the running session. */
    private fun applyOverlayPrefs() {
        if (!sessionActive) return
        try {
            overlayController.reloadControl()
            overlayController.updateControlState(
                paused = paused,
                presetName = LiveParams.current.presetName,
                fps = if (paused) 0 else lastFps,
                showPerformance = prefs.showPerformance
            )
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------------------------------
    // Floating pill callbacks
    // ---------------------------------------------------------------------------------------

    private fun cyclePreset() {
        if (!sessionActive) return
        try {
            val repository = PresetRepository(applicationContext)
            val all = repository.loadAll()
            if (all.isEmpty()) return
            val currentId = LiveParams.current.presetId
            val index = all.indexOfFirst { it.id == currentId }
            val next = all[(index + 1).mod(all.size)]
            LiveParams.update(next.params, next.params.intensity, next.name, next.id)
            prefs.defaultPresetId = next.id
            prefs.filterIntensity = next.params.intensity
            ServiceController.syncFromLive()
            overlayController.updateControlState(
                paused = paused,
                presetName = next.name,
                fps = if (paused) 0 else lastFps,
                showPerformance = prefs.showPerformance
            )
            updateNotification()
            Toast.makeText(this, "当前预设：${next.name}", Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------------------------------
    // Renderer callbacks (main thread)
    // ---------------------------------------------------------------------------------------

    private fun handleRendererStats(
        token: Int,
        fps: Int,
        width: Int,
        height: Int,
        presetName: String?
    ) {
        if (token != sessionToken || !sessionActive) return
        lastFps = fps
        lastFrameW = width
        lastFrameH = height
        ServiceController.update {
            it.copy(
                fps = if (paused) 0 else fps,
                frameWidth = width,
                frameHeight = height,
                presetName = presetName ?: it.presetName
            )
        }
        try {
            overlayController.updateControlState(
                paused = paused,
                presetName = presetName,
                fps = fps,
                showPerformance = prefs.showPerformance
            )
        } catch (_: Throwable) {
        }
    }

    private fun handleRendererError(token: Int, message: String) {
        if (token != sessionToken || !sessionActive) return
        stopSession(error = message, stopService = true)
    }

    // ---------------------------------------------------------------------------------------
    // Notifications & foreground
    // ---------------------------------------------------------------------------------------

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            ScreenNotifications.FILTER_NOTIFICATION_ID,
            notification,
            type
        )
    }

    private fun updateNotification() {
        if (!sessionActive) return
        val notification = ScreenNotifications.buildFilterNotification(
            this,
            paused = paused,
            starting = false,
            presetName = LiveParams.current.presetName
        )
        ScreenNotifications.notifyIfAllowed(
            this,
            ScreenNotifications.FILTER_NOTIFICATION_ID,
            notification
        )
    }

    // ---------------------------------------------------------------------------------------
    // Display changes (rotation / resolution)
    // ---------------------------------------------------------------------------------------

    private fun registerDisplayListener() {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        displayManager = dm
        val size = currentDisplaySize()
        lastDisplayW = size[0]
        lastDisplayH = size[1]
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
            }

            override fun onDisplayRemoved(displayId: Int) {
            }

            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) {
                    mainHandler.post { handleDisplayMaybeChanged() }
                }
            }
        }
        displayListener = listener
        try {
            dm.registerDisplayListener(listener, mainHandler)
        } catch (_: Throwable) {
        }
    }

    private fun unregisterDisplayListener() {
        val listener = displayListener
        val dm = displayManager
        displayListener = null
        if (listener != null && dm != null) {
            try {
                dm.unregisterDisplayListener(listener)
            } catch (_: Throwable) {
            }
        }
    }

    private fun handleDisplayMaybeChanged() {
        val size = currentDisplaySize()
        if (size[0] <= 0 || size[1] <= 0) return
        if (size[0] == lastDisplayW && size[1] == lastDisplayH) return
        lastDisplayW = size[0]
        lastDisplayH = size[1]
        try {
            overlayController.onDisplayChanged()
        } catch (_: Throwable) {
        }
        renderer?.onDisplayChanged()
    }

    private fun currentDisplaySize(): IntArray {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val wm = getSystemService(WindowManager::class.java)
                val bounds = wm?.maximumWindowMetrics?.bounds
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    return intArrayOf(bounds.width(), bounds.height())
                }
            } catch (_: Throwable) {
            }
        }
        val dm = displayManager ?: getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) {
            val point = Point()
            @Suppress("DEPRECATION")
            display.getRealSize(point)
            if (point.x > 0 && point.y > 0) return intArrayOf(point.x, point.y)
        }
        val metrics = resources.displayMetrics
        return intArrayOf(metrics.widthPixels, metrics.heightPixels)
    }

    // ---------------------------------------------------------------------------------------
    // Overlay callbacks
    // ---------------------------------------------------------------------------------------

    private val overlayCallbacks = object : OverlayController.Callbacks {
        override fun onSurfaceCreated(surface: Surface, width: Int, height: Int) {
            renderer?.setOutputSurface(surface, width, height)
        }

        override fun onSurfaceChanged(width: Int, height: Int) {
            renderer?.updateOutputSize(width, height)
        }

        override fun onSurfaceDestroyed() {
            renderer?.setOutputSurface(null, 0, 0)
        }

        override fun onPauseToggle() {
            if (!sessionActive) return
            if (paused) {
                resumeSession()
            } else {
                pauseSession()
            }
        }

        override fun onStop() {
            stopOrIdle()
        }

        override fun onPresetCycle() {
            cyclePreset()
        }
    }

    companion object {
        const val ACTION_START = "com.crimsonlens.screen.action.START"
        const val ACTION_STOP = "com.crimsonlens.screen.action.STOP"
        const val ACTION_PAUSE = "com.crimsonlens.screen.action.PAUSE"
        const val ACTION_RESUME = "com.crimsonlens.screen.action.RESUME"
        const val ACTION_RELOAD_OVERLAY = "com.crimsonlens.screen.action.RELOAD_OVERLAY"

        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
    }
}
