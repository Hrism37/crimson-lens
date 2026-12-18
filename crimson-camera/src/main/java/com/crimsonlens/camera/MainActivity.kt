package com.crimsonlens.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.crimsonlens.camera.ui.CameraScreen
import com.crimsonlens.camera.ui.PermissionGate
import com.crimsonlens.camera.ui.SettingsScreen
import com.crimsonlens.camera.ui.TuneScreen
import com.crimsonlens.color.BuiltInPresets
import com.crimsonlens.color.Preset
import com.crimsonlens.color.PresetRepository
import com.crimsonlens.ui.theme.CrimsonTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val controller = CameraController(applicationContext, Prefs(applicationContext))
        setContent {
            CrimsonTheme {
                CrimsonCameraApp(controller = controller)
            }
        }
    }
}

private enum class AppScreen { CAMERA, TUNE, SETTINGS }

@Composable
private fun CrimsonCameraApp(controller: CameraController) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context.applicationContext) }
    val repository = remember { PresetRepository(context.applicationContext) }

    var screen by rememberSaveable { mutableStateOf(AppScreen.CAMERA) }
    var presets by remember { mutableStateOf(repository.loadAll()) }
    var currentPresetId by remember { mutableStateOf(initialPresetId(prefs, presets)) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val currentPreset = presets.firstOrNull { it.id == currentPresetId } ?: BuiltInPresets.default

    fun selectPreset(preset: Preset) {
        currentPresetId = preset.id
        controller.setParams(preset.params)
        prefs.lastPresetId = preset.id
    }

    fun deletePreset(preset: Preset): Boolean {
        if (preset.builtIn) return false
        if (!repository.deleteCustom(preset.id)) return false
        val updated = repository.loadAll()
        presets = updated
        if (prefs.defaultPresetId == preset.id) {
            prefs.defaultPresetId = BuiltInPresets.DEFAULT_ID
        }
        if (currentPresetId == preset.id) {
            val fallback = updated.firstOrNull { it.id == prefs.defaultPresetId }
                ?: updated.firstOrNull { it.id == BuiltInPresets.DEFAULT_ID }
                ?: updated.firstOrNull()
            if (fallback != null) {
                currentPresetId = fallback.id
                controller.setParams(fallback.params)
                prefs.lastPresetId = fallback.id
            }
        }
        return true
    }

    // Apply the launch preset to the renderer.
    LaunchedEffect(Unit) {
        val preset = repository.loadAll().firstOrNull { it.id == currentPresetId } ?: BuiltInPresets.default
        controller.setParams(preset.params)
    }

    // Push the current display rotation to the controller (preview + capture + recording hint).
    // The DisplayListener below covers later rotations while the activity handles configChanges
    // itself and is not recreated.
    LaunchedEffect(Unit) {
        controller.setDisplayRotation(readDisplayRotationDegrees(context))
    }
    DisposableEffect(context) {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) {
                controller.setDisplayRotation(readDisplayRotationDegrees(context))
            }
        }
        try {
            displayManager?.registerDisplayListener(listener, null)
        } catch (_: Exception) {
        }
        onDispose {
            try {
                displayManager?.unregisterDisplayListener(listener)
            } catch (_: Exception) {
            }
        }
    }

    // Always release the controller when this app composition leaves, even when permission was
    // never granted and no camera binding ever happened (the GL thread must not leak).
    val ownerForRelease = LocalLifecycleOwner.current
    DisposableEffect(ownerForRelease) {
        onDispose { controller.release() }
    }

    // Camera permission gate. When denied, the gate handles requesting/settings itself.
    if (!hasCameraPermission) {
        PermissionGate(onGranted = { hasCameraPermission = true })
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        controller.bind(lifecycleOwner)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) controller.onHostStopped()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.release()
        }
    }

    // The tune screen always opens on the currently selected camera preset.
    var tuneInitialPreset by remember { mutableStateOf(currentPreset) }

    BackHandler(enabled = screen != AppScreen.CAMERA) {
        screen = AppScreen.CAMERA
    }

    when (screen) {
        AppScreen.CAMERA -> CameraScreen(
            controller = controller,
            prefs = prefs,
            presets = presets,
            currentPresetId = currentPresetId,
            onSelectPreset = { preset -> selectPreset(preset) },
            onOpenTune = {
                if (!controller.state.value.isRecording) {
                    tuneInitialPreset = currentPreset
                    screen = AppScreen.TUNE
                }
            },
            onOpenSettings = {
                if (!controller.state.value.isRecording) screen = AppScreen.SETTINGS
            }
        )

        AppScreen.TUNE -> TuneScreen(
            controller = controller,
            prefs = prefs,
            repository = repository,
            presets = presets,
            initialPreset = tuneInitialPreset,
            onCurrentPresetChanged = { id ->
                currentPresetId = id
                prefs.lastPresetId = id
            },
            onPresetsChanged = { updated -> presets = updated },
            onExit = { screen = AppScreen.CAMERA }
        )

        AppScreen.SETTINGS -> SettingsScreen(
            controller = controller,
            prefs = prefs,
            presets = presets,
            currentPresetId = currentPresetId,
            onSelectPreset = { preset -> selectPreset(preset) },
            onDeletePreset = { preset -> deletePreset(preset) },
            onBack = { screen = AppScreen.CAMERA }
        )
    }
}

/** Chooses the preset to show at launch: the last selection if it still exists, else the default. */
private fun initialPresetId(prefs: Prefs, presets: List<Preset>): String {
    val last = prefs.lastPresetId
    if (last.isNotEmpty() && presets.any { it.id == last }) return last
    val default = prefs.defaultPresetId
    if (presets.any { it.id == default }) return default
    return BuiltInPresets.DEFAULT_ID
}

/** Display rotation clockwise degrees (0/90/180/270) from the natural orientation. */
private fun readDisplayRotationDegrees(context: Context): Int {
    return try {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display: Display? = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        when (display?.rotation) {
            android.view.Surface.ROTATION_90 -> 90
            android.view.Surface.ROTATION_180 -> 180
            android.view.Surface.ROTATION_270 -> 270
            else -> 0
        }
    } catch (_: Exception) {
        0
    }
}
