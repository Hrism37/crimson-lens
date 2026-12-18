package com.crimsonlens.screen.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.crimsonlens.screen.LiveParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** State of the screen filter service as observed by the UI (in-process, updated on the main thread). */
data class ScreenUiState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val error: String? = null,
    val fps: Int = 0,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val presetName: String? = LiveParams.current.presetName,
    val presetId: String? = LiveParams.current.presetId
)

/**
 * In-process bridge to [ScreenFilterService]. The service lives in the same process as the UI, so
 * a [StateFlow] is enough to keep the screens in sync; state is never faked and resets when the
 * process dies.
 */
object ServiceController {

    private val _state = MutableStateFlow(ScreenUiState())
    val state: StateFlow<ScreenUiState> = _state.asStateFlow()

    /** Main-thread state update helpers used by the service. */
    internal fun update(transform: (ScreenUiState) -> ScreenUiState) {
        _state.update(transform)
    }

    /** Aligns the exposed active preset with [LiveParams] after the UI changes the preset. */
    @JvmStatic
    fun syncFromLive() {
        val snapshot = LiveParams.current
        _state.update { current ->
            if (current.presetName == snapshot.presetName && current.presetId == snapshot.presetId) {
                current
            } else {
                current.copy(presetName = snapshot.presetName, presetId = snapshot.presetId)
            }
        }
    }

    /**
     * Starts the filter service with the MediaProjection consent result:
     * resultCode = Activity.RESULT_OK and the consent Intent data returned by the system dialog.
     */
    @JvmStatic
    fun start(context: Context, resultCode: Int, data: Intent): Boolean {
        val app = context.applicationContext
        val intent = Intent(app, ScreenFilterService::class.java).apply {
            action = ScreenFilterService.ACTION_START
            putExtra(ScreenFilterService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenFilterService.EXTRA_RESULT_DATA, data)
        }
        return try {
            _state.update { it.copy(error = null) }
            ContextCompat.startForegroundService(app, intent)
            true
        } catch (t: Throwable) {
            val message = "无法启动屏幕滤镜服务：${t.message ?: t.javaClass.simpleName}"
            _state.update { it.copy(running = false, paused = false, error = message, fps = 0) }
            false
        }
    }

    @JvmStatic
    fun stop(context: Context) {
        send(context, ScreenFilterService.ACTION_STOP)
    }

    @JvmStatic
    fun pause(context: Context) {
        send(context, ScreenFilterService.ACTION_PAUSE)
    }

    @JvmStatic
    fun resume(context: Context) {
        send(context, ScreenFilterService.ACTION_RESUME)
    }

    /** Re-reads overlay preferences (control visibility / opacity / performance) in a running service. */
    @JvmStatic
    fun reloadOverlay(context: Context) {
        send(context, ScreenFilterService.ACTION_RELOAD_OVERLAY)
    }

    private fun send(context: Context, action: String) {
        val app = context.applicationContext
        try {
            app.startService(Intent(app, ScreenFilterService::class.java).setAction(action))
        } catch (t: Throwable) {
            if (action == ScreenFilterService.ACTION_STOP) {
                _state.update {
                    it.copy(
                        running = false,
                        paused = false,
                        fps = 0,
                        error = "无法连接到屏幕滤镜服务：${t.message ?: t.javaClass.simpleName}"
                    )
                }
            }
        }
    }
}
