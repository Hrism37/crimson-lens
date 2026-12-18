package com.crimsonlens.camera.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.crimsonlens.camera.CameraController
import com.crimsonlens.camera.Prefs
import com.crimsonlens.color.BuiltInPresets
import com.crimsonlens.color.ColorParams
import com.crimsonlens.color.Preset
import com.crimsonlens.color.PresetRepository
import com.crimsonlens.ui.components.CrimsonDialog
import com.crimsonlens.ui.components.TextInputDialog
import com.crimsonlens.ui.tune.CurveEditState
import com.crimsonlens.ui.tune.TuneScaffold

/**
 * Tune screen: shared curve editor / histogram / preset strip driven by the live camera preview.
 *
 * Live-edit policy: every edit in [CurveEditState.params] is pushed to the controller immediately
 * so the preview is real-time. Compare sends intensity 0 to the preview without touching the LUT.
 * Tune is never reachable while recording, so applying params here can never alter a recording.
 */
@Composable
fun TuneScreen(
    controller: CameraController,
    prefs: Prefs,
    repository: PresetRepository,
    presets: List<Preset>,
    initialPreset: Preset,
    onCurrentPresetChanged: (String) -> Unit,
    onPresetsChanged: (List<Preset>) -> Unit,
    onExit: () -> Unit
) {
    val ui by controller.state.collectAsStateWithLifecycle()

    // Built-in presets start from the user's default red-protection parameters; custom presets
    // carry their own saved parameters untouched.
    val initialParams = remember {
        if (initialPreset.builtIn) {
            initialPreset.params.copy(redProtection = prefs.defaultRedProtection())
        } else {
            initialPreset.params
        }
    }
    val state = remember { CurveEditState(initialParams) }

    var currentPresetId by remember { mutableStateOf(initialPreset.id) }
    var currentPresetName by remember { mutableStateOf(initialPreset.name) }
    var currentIsBuiltIn by remember { mutableStateOf(initialPreset.builtIn) }
    var compareActive by remember { mutableStateOf(false) }
    var pendingSaveName by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Live preview: push edits into the renderer as they happen.
    LaunchedEffect(state.params) {
        controller.setParams(state.params)
    }

    // Histogram readback only while the tune screen is on screen.
    DisposableEffect(controller) {
        controller.setHistogramEnabled(true)
        onDispose {
            controller.setHistogramEnabled(false)
            controller.setShowOriginal(false)
        }
    }

    LaunchedEffect(compareActive) {
        controller.setShowOriginal(compareActive)
    }

    fun paramsFor(preset: Preset): ColorParams =
        if (preset.builtIn) preset.params.copy(redProtection = prefs.defaultRedProtection()) else preset.params

    fun exitTune() {
        controller.setShowOriginal(false)
        controller.setHistogramEnabled(false)
        val saved = repository.loadAll().firstOrNull { it.id == currentPresetId } ?: BuiltInPresets.default
        controller.setParams(saved.params)
        onExit()
    }

    fun selectPreset(preset: Preset) {
        state.load(paramsFor(preset))
        currentPresetId = preset.id
        currentPresetName = preset.name
        currentIsBuiltIn = preset.builtIn
        compareActive = false
        controller.setShowOriginal(false)
        onCurrentPresetChanged(preset.id)
    }

    fun savePreset(preset: Preset) {
        if (!repository.saveCustom(preset)) {
            errorMessage = "保存预设失败，请重试"
            return
        }
        val updated = repository.loadAll()
        currentPresetId = preset.id
        currentPresetName = preset.name
        currentIsBuiltIn = false
        state.markSaved()
        onCurrentPresetChanged(preset.id)
        onPresetsChanged(updated)
    }

    fun saveAsNew(name: String) {
        val trimmed = name.trim().ifEmpty { "自定义预设" }
        val preset = Preset(
            id = repository.newCustomId(),
            name = trimmed,
            description = "用户自定义预设",
            params = state.params,
            builtIn = false
        )
        savePreset(preset)
    }

    fun saveCurrent() {
        if (currentIsBuiltIn) {
            // Built-in presets are immutable: create a custom copy instead.
            pendingSaveName = "$currentPresetName 副本"
            return
        }
        val existing = repository.loadAll().firstOrNull { it.id == currentPresetId }
        if (existing == null) {
            pendingSaveName = "$currentPresetName 副本"
            return
        }
        savePreset(
            existing.copy(
                params = state.params,
                description = existing.description.ifBlank { "用户自定义预设" },
                builtIn = false
            )
        )
    }

    TuneScaffold(
        presetName = currentPresetName,
        state = state,
        histogram = ui.histogram,
        presets = presets,
        currentPresetId = currentPresetId,
        onBack = { exitTune() },
        onSave = { saveCurrent() },
        onSaveAsNew = { name -> saveAsNew(name) },
        onSelectPreset = { preset -> selectPreset(preset) },
        compareActive = compareActive,
        onCompareToggle = { active -> compareActive = active },
        preview = { modifier, _ ->
            CameraPreviewView(controller = controller, modifier = modifier)
        },
        modifier = Modifier.fillMaxSize()
    )

    val pendingName = pendingSaveName
    if (pendingName != null) {
        TextInputDialog(
            title = "保存为新预设",
            initialText = pendingName,
            label = "预设名称",
            confirmText = "保存",
            onConfirm = { name ->
                pendingSaveName = null
                saveAsNew(name)
            },
            onDismiss = { pendingSaveName = null }
        )
    }

    val error = errorMessage
    if (error != null) {
        CrimsonDialog(
            title = "提示",
            message = error,
            confirmText = "知道了",
            dismissText = "关闭",
            onConfirm = { errorMessage = null },
            onDismiss = { errorMessage = null }
        )
    }
}
