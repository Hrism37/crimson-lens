package com.crimsonlens.screen

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.crimsonlens.color.BuiltInPresets
import com.crimsonlens.color.Preset
import com.crimsonlens.color.PresetRepository
import com.crimsonlens.screen.service.ServiceController
import com.crimsonlens.screen.ui.AboutScreen
import com.crimsonlens.screen.ui.HomeScreen
import com.crimsonlens.screen.ui.PresetsScreen
import com.crimsonlens.screen.ui.SettingsScreen
import com.crimsonlens.screen.ui.TuneScreen
import com.crimsonlens.ui.components.CrimsonDialog
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonTheme

/** Lightweight navigation graph; screens are kept on an explicit back stack. */
private sealed interface AppScreen {
    data object Home : AppScreen
    data object Presets : AppScreen
    data class Tune(val presetId: String) : AppScreen
    data object Settings : AppScreen
    data object About : AppScreen
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ShizukuController.init(applicationContext)
        setContent {
            CrimsonTheme {
                CrimsonApp()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ShizukuController.refresh()
    }
}

@Composable
private fun CrimsonApp() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val repository = remember { PresetRepository(appContext) }
    val prefs = remember { Prefs.get(appContext) }

    var presets by remember { mutableStateOf(repository.loadAll().ifEmpty { BuiltInPresets.all }) }
    var defaultPresetId by remember {
        mutableStateOf(
            prefs.defaultPresetId.takeIf { id -> presets.any { it.id == id } } ?: BuiltInPresets.DEFAULT_ID
        )
    }
    var intensity by remember { mutableStateOf(prefs.filterIntensity.coerceIn(0f, 1f)) }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(appContext)) }
    var hasNotificationPermission by remember { mutableStateOf(notificationPermissionGranted(appContext)) }
    var showPerformance by remember { mutableStateOf(prefs.showPerformance) }
    var notice by remember { mutableStateOf<String?>(null) }
    var backStack by remember { mutableStateOf(listOf<AppScreen>(AppScreen.Home)) }
    var launchCaptureAfterNotification by remember { mutableStateOf(false) }
    var showOverlayDialog by remember { mutableStateOf(false) }

    val uiState by ServiceController.state.collectAsStateWithLifecycle()
    val shizukuState by ShizukuController.state.collectAsStateWithLifecycle()

    // Refresh permission flags whenever we come back to the foreground (e.g. from system settings).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(appContext)
                hasNotificationPermission = notificationPermissionGranted(appContext)
                showPerformance = prefs.showPerformance
                ShizukuController.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Load live params from prefs at app start; never overwrite a running session's preset.
    LaunchedEffect(Unit) {
        val loaded = repository.loadAll().ifEmpty { BuiltInPresets.all }
        presets = loaded
        var id = prefs.defaultPresetId
        if (loaded.none { it.id == id }) {
            id = BuiltInPresets.DEFAULT_ID
            prefs.defaultPresetId = id
        }
        defaultPresetId = id
        val preset = loaded.firstOrNull { it.id == id } ?: BuiltInPresets.default
        if (!ServiceController.state.value.running) {
            val value = prefs.filterIntensity.coerceIn(0f, 1f)
            intensity = value
            LiveParams.update(preset.params, value, preset.name, preset.id)
        } else {
            intensity = LiveParams.current.intensity
        }
        ServiceController.syncFromLive()
    }

    // ---- Navigation helpers ----------------------------------------------------------------
    fun push(screen: AppScreen) {
        backStack = backStack + screen
    }

    fun pop() {
        if (backStack.size > 1) backStack = backStack.dropLast(1)
    }

    // ---- Capture consent launcher ------------------------------------------------------------
    val captureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            notice = null
            ServiceController.start(appContext, result.resultCode, data)
        } else {
            notice = "已取消屏幕捕获授权，滤镜未启动"
        }
    }

    fun launchCapture() {
        try {
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            captureLauncher.launch(manager.createScreenCaptureIntent())
        } catch (t: Throwable) {
            notice = "无法打开屏幕捕获授权界面：${t.message ?: "未知错误"}"
        }
    }

    // ---- Notification permission launcher -----------------------------------------------------
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        hasNotificationPermission = notificationPermissionGranted(appContext)
        if (launchCaptureAfterNotification) {
            launchCaptureAfterNotification = false
            launchCapture()
        } else if (!hasNotificationPermission) {
            notice = "未允许通知：运行状态通知与开机提示将无法显示（不影响滤镜本身）"
        }
    }

    fun requestNotification() {
        if (Build.VERSION.SDK_INT >= 33) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            try {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (t: Throwable) {
                notice = "无法打开通知设置：${t.message ?: "未知错误"}"
            }
        }
    }

    fun openOverlaySettings() {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            context.startActivity(intent)
        } catch (t: Throwable) {
            notice = "无法打开悬浮窗权限设置：${t.message ?: "未知错误"}"
        }
    }

    fun requestShizukuPermission() {
        val requested = ShizukuController.requestPermission()
        if (!requested) {
            notice = "Shizuku 未安装或未运行：请先安装并启动 Shizuku（ADB 或无线调试方式），再回来授权。"
        }
    }

    // ---- Start flow ---------------------------------------------------------------------------
    fun handleStart() {
        if (!Settings.canDrawOverlays(context)) {
            hasOverlayPermission = false
            notice = "需要「显示在其他应用上层」权限才能显示滤镜，请先授予悬浮窗权限。"
            showOverlayDialog = true
            return
        }
        notice = null
        if (ServiceController.state.value.running) {
            ServiceController.stop(appContext)
        }
        if (Build.VERSION.SDK_INT >= 33 && !hasNotificationPermission) {
            launchCaptureAfterNotification = true
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchCapture()
        }
    }

    // ---- Preset operations --------------------------------------------------------------------
    fun reloadPresets() {
        val loaded = repository.loadAll()
        presets = loaded
        if (loaded.isNotEmpty() && loaded.none { it.id == defaultPresetId }) {
            defaultPresetId = BuiltInPresets.DEFAULT_ID
            prefs.defaultPresetId = BuiltInPresets.DEFAULT_ID
        }
    }

    fun applyPresetAsDefault(preset: Preset) {
        prefs.defaultPresetId = preset.id
        defaultPresetId = preset.id
        val value = preset.params.intensity.coerceIn(0f, 1f)
        intensity = value
        prefs.filterIntensity = value
        LiveParams.update(preset.params, value, preset.name, preset.id)
        ServiceController.syncFromLive()
    }

    fun deletePreset(preset: Preset) {
        if (!repository.deleteCustom(preset.id)) {
            Toast.makeText(context, "内置预设不可删除", Toast.LENGTH_SHORT).show()
            return
        }
        if (defaultPresetId == preset.id) {
            val fallback = BuiltInPresets.default
            prefs.defaultPresetId = BuiltInPresets.DEFAULT_ID
            defaultPresetId = BuiltInPresets.DEFAULT_ID
            val value = fallback.params.intensity.coerceIn(0f, 1f)
            intensity = value
            prefs.filterIntensity = value
            LiveParams.update(fallback.params, value, fallback.name, fallback.id)
            ServiceController.syncFromLive()
        }
        reloadPresets()
        Toast.makeText(context, "已删除预设「${preset.name}」", Toast.LENGTH_SHORT).show()
    }

    fun createPresetAndTune(name: String, base: Preset) {
        val created = Preset(
            id = repository.newCustomId(),
            name = name,
            description = "用户自定义预设",
            params = base.params,
            builtIn = false
        )
        if (repository.saveCustom(created)) {
            reloadPresets()
            push(AppScreen.Tune(created.id))
        } else {
            Toast.makeText(context, "保存失败：预设名称不能为空", Toast.LENGTH_SHORT).show()
        }
    }

    fun exitTune() {
        val loaded = repository.loadAll()
        presets = loaded
        var id = defaultPresetId
        if (loaded.none { it.id == id }) {
            id = BuiltInPresets.DEFAULT_ID
            prefs.defaultPresetId = id
        }
        defaultPresetId = id
        val defaultPreset = loaded.firstOrNull { it.id == id } ?: BuiltInPresets.default
        val value = defaultPreset.params.intensity.coerceIn(0f, 1f)
        intensity = value
        prefs.filterIntensity = value
        LiveParams.update(defaultPreset.params, value, defaultPreset.name, defaultPreset.id)
        ServiceController.syncFromLive()
        pop()
    }

    // ---- Screen --------------------------------------------------------------------------------
    val current = backStack.lastOrNull() ?: AppScreen.Home
    val activePresetId = if (uiState.running) (uiState.presetId ?: defaultPresetId) else defaultPresetId
    val defaultPreset = presets.firstOrNull { it.id == defaultPresetId }

    BackHandler(enabled = backStack.size > 1 && current !is AppScreen.Tune) { pop() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CrimsonColors.Background)
            .safeDrawingPadding()
    ) {
        when (current) {
            AppScreen.Home -> HomeScreen(
                uiState = uiState,
                shizukuState = shizukuState,
                presets = presets,
                activePresetId = activePresetId,
                intensity = intensity,
                hasOverlayPermission = hasOverlayPermission,
                hasNotificationPermission = hasNotificationPermission,
                showPerformance = showPerformance,
                notice = notice,
                onStart = { handleStart() },
                onStop = { ServiceController.stop(appContext) },
                onPauseResume = {
                    if (uiState.paused) ServiceController.resume(appContext) else ServiceController.pause(appContext)
                },
                onIntensityChange = { value ->
                    intensity = value
                    prefs.filterIntensity = value
                    LiveParams.setIntensity(value)
                    ServiceController.syncFromLive()
                },
                onSelectPreset = { preset -> applyPresetAsDefault(preset) },
                onOpenPresets = { push(AppScreen.Presets) },
                onOpenTune = { push(AppScreen.Tune(activePresetId)) },
                onOpenSettings = { push(AppScreen.Settings) },
                onOpenAbout = { push(AppScreen.About) },
                onRequestShizuku = { requestShizukuPermission() },
                onOpenOverlaySettings = { openOverlaySettings() },
                onRequestNotification = { requestNotification() }
            )

            AppScreen.Presets -> PresetsScreen(
                presets = presets,
                defaultPresetId = defaultPresetId,
                initialSelectedId = activePresetId,
                onBack = { pop() },
                onSetDefault = { preset -> applyPresetAsDefault(preset) },
                onTunePreset = { preset -> push(AppScreen.Tune(preset.id)) },
                onDeletePreset = { preset -> deletePreset(preset) },
                onNewPreset = { name, base -> createPresetAndTune(name, base) }
            )

            is AppScreen.Tune -> TuneScreen(
                presets = presets,
                initialPresetId = current.presetId,
                defaultPresetId = defaultPresetId,
                onPresetsChanged = { reloadPresets() },
                onBack = { exitTune() }
            )

            AppScreen.Settings -> SettingsScreen(
                shizukuState = shizukuState,
                hasOverlayPermission = hasOverlayPermission,
                hasNotificationPermission = hasNotificationPermission,
                serviceRunning = uiState.running,
                defaultPresetName = defaultPreset?.name ?: "未选择",
                onBack = { pop() },
                onOpenPresets = { push(AppScreen.Presets) },
                onOpenOverlaySettings = { openOverlaySettings() },
                onRequestNotification = { requestNotification() },
                onRequestShizuku = { requestShizukuPermission() },
                onRefreshShizuku = { ShizukuController.refresh() },
                onOverlayPrefsChanged = {
                    showPerformance = prefs.showPerformance
                    ServiceController.reloadOverlay(appContext)
                },
                onOpenAbout = { push(AppScreen.About) }
            )

            AppScreen.About -> AboutScreen(onBack = { pop() })
        }
    }

    if (showOverlayDialog) {
        CrimsonDialog(
            title = "需要悬浮窗权限",
            message = "「显示在其他应用上层」权限用于显示全屏滤镜层与悬浮控制条。请先授予权限，再回来开始滤镜。",
            confirmText = "去授权",
            dismissText = "取消",
            onConfirm = {
                showOverlayDialog = false
                openOverlaySettings()
            },
            onDismiss = { showOverlayDialog = false }
        )
    }
}

private fun notificationPermissionGranted(context: Context): Boolean {
    val runtimeGranted = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
}
