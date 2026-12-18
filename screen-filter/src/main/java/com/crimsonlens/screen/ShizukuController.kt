package com.crimsonlens.screen

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

/**
 * Honest Shizuku status controller.
 *
 * Shizuku is an optional enhancement only: the base screen filter works with just overlay
 * permission + MediaProjection consent. This controller never fakes an authorization state; it
 * mirrors what Shizuku's binder / permission APIs actually report.
 */
object ShizukuController {

    enum class ShizukuState {
        NOT_INSTALLED,
        NOT_RUNNING,
        PERMISSION_NEEDED,
        AUTHORIZED,
        DENIED,
        UNAVAILABLE
    }

    private const val REQUEST_CODE_PERMISSION = 4211
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    private val _state = MutableStateFlow(ShizukuState.NOT_INSTALLED)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var initialized = false
    private var listenersRegistered = false
    private var stickyListenerRegistered = false

    private val requestPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode != REQUEST_CODE_PERMISSION) return@OnRequestPermissionResultListener
        val ctx = appContext
        if (ctx != null) {
            Prefs.get(ctx).shizukuDenied = grantResult != PackageManager.PERMISSION_GRANTED
        }
        refresh()
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refresh()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refresh()
    }

    /**
     * Registers listeners (idempotent) and refreshes the state. Call from Activity onCreate and
     * whenever the app resumes.
     */
    @JvmStatic
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (initialized) {
            refresh()
            return
        }
        initialized = true
        registerListeners()
        refresh()
    }

    /** One-shot refresh; safe to call from any lifecycle point. */
    @JvmStatic
    fun refresh() {
        val ctx = appContext ?: return
        val installed = isInstalled(ctx)
        val state = detect(ctx, installed)
        if (state != _state.value) {
            _state.value = state
        }
    }

    /**
     * Requests the Shizuku runtime permission when possible (binder alive, API v11+, not yet
     * granted). Returns true when a request was actually issued.
     */
    @JvmStatic
    fun requestPermission(): Boolean {
        val ctx = appContext ?: return false
        if (!isInstalled(ctx)) {
            refresh()
            return false
        }
        val ping = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
        if (!ping) {
            refresh()
            return false
        }
        val preV11 = try {
            Shizuku.isPreV11()
        } catch (_: Throwable) {
            true
        }
        if (preV11) {
            _state.value = ShizukuState.UNAVAILABLE
            return false
        }
        val granted = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
        if (granted) {
            Prefs.get(ctx).shizukuDenied = false
            refresh()
            return false
        }
        return try {
            Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
            true
        } catch (_: Throwable) {
            refresh()
            false
        }
    }

    private fun detect(context: Context, installed: Boolean): ShizukuState {
        if (!installed) return ShizukuState.NOT_INSTALLED
        val ping = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
        if (!ping) return ShizukuState.NOT_RUNNING
        val preV11 = try {
            Shizuku.isPreV11()
        } catch (_: Throwable) {
            true
        }
        if (preV11) return ShizukuState.UNAVAILABLE
        val granted = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            return ShizukuState.UNAVAILABLE
        }
        if (granted) {
            Prefs.get(context).shizukuDenied = false
            return ShizukuState.AUTHORIZED
        }
        return if (Prefs.get(context).shizukuDenied) {
            ShizukuState.DENIED
        } else {
            ShizukuState.PERMISSION_NEEDED
        }
    }

    private fun isInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun registerListeners() {
        if (listenersRegistered) return
        listenersRegistered = true
        try {
            Shizuku.addRequestPermissionResultListener(requestPermissionListener, mainHandler)
        } catch (_: Throwable) {
        }
        try {
            Shizuku.addBinderReceivedListener(binderReceivedListener, mainHandler)
        } catch (_: Throwable) {
        }
        try {
            Shizuku.addBinderDeadListener(binderDeadListener, mainHandler)
        } catch (_: Throwable) {
        }
        try {
            // Sticky listener also fires when the binder is already alive at registration time.
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            stickyListenerRegistered = true
        } catch (_: Throwable) {
        }
    }
}
