package com.crimsonlens.screen.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.crimsonlens.color.BitmapColorFilter
import com.crimsonlens.color.BuiltInPresets
import com.crimsonlens.color.Histogram
import com.crimsonlens.color.HistogramBuilder
import com.crimsonlens.color.Preset
import com.crimsonlens.color.PresetRepository
import com.crimsonlens.screen.LiveParams
import com.crimsonlens.screen.service.ServiceController
import com.crimsonlens.ui.components.TextInputDialog
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.tune.CurveEditState
import com.crimsonlens.ui.tune.TuneScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

@Composable
fun TuneScreen(
    presets: List<Preset>,
    initialPresetId: String,
    defaultPresetId: String,
    onPresetsChanged: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { PresetRepository(context) }

    val initialPreset = presets.firstOrNull { it.id == initialPresetId }
        ?: presets.firstOrNull { it.id == defaultPresetId }
        ?: presets.firstOrNull { it.id == BuiltInPresets.DEFAULT_ID }
        ?: BuiltInPresets.default

    val state = remember { CurveEditState(initialPreset.params) }
    var currentPresetId by remember { mutableStateOf(initialPreset.id) }
    var currentName by remember { mutableStateOf(initialPreset.name) }
    var currentIsCustom by remember { mutableStateOf(!initialPreset.builtIn) }
    var compareActive by remember { mutableStateOf(false) }
    var showNameDialog by remember { mutableStateOf(false) }

    val chart: Bitmap = remember { TestChart.create() }
    val histogram: Histogram = remember(chart) { HistogramBuilder.fromBitmap(chart) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Recompute the filtered test chart off the main thread whenever the parameters change
    // (collectLatest cancels and joins the previous computation, so GL work never overlaps).
    LaunchedEffect(chart) {
        snapshotFlow { state.params }
            .distinctUntilChanged()
            .collectLatest { params ->
                previewBitmap = withContext(Dispatchers.Default) {
                    runCatching { BitmapColorFilter.applyGpu(chart, params, params.intensity) }.getOrNull()
                }
            }
    }

    // Live: dragging curves updates the running screen filter in real time.
    LaunchedEffect(state.params, currentPresetId, currentName) {
        LiveParams.update(state.params, state.params.intensity, currentName, currentPresetId)
        ServiceController.syncFromLive()
    }

    fun persist(id: String, name: String, createNew: Boolean) {
        val preset = Preset(
            id = id,
            name = name,
            description = "用户自定义预设",
            params = state.params,
            builtIn = false
        )
        val saved = repository.saveCustom(preset)
        if (!saved) {
            Toast.makeText(context, "保存失败：预设名称不能为空", Toast.LENGTH_SHORT).show()
            return
        }
        currentPresetId = id
        currentName = name
        currentIsCustom = true
        state.markSaved()
        onPresetsChanged()
        LiveParams.update(state.params, state.params.intensity, name, id)
        ServiceController.syncFromLive()
        Toast.makeText(
            context,
            if (createNew) "已保存为新预设「$name」" else "已保存预设「$name」",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun saveExisting() {
        persist(id = currentPresetId, name = currentName, createNew = false)
    }

    fun saveAsNew(name: String) {
        persist(id = repository.newCustomId(), name = name, createNew = true)
    }

    TuneScaffold(
        presetName = currentName,
        state = state,
        histogram = histogram,
        presets = presets,
        currentPresetId = currentPresetId,
        onBack = onBack,
        onSave = {
            if (currentIsCustom) {
                saveExisting()
            } else {
                showNameDialog = true
            }
        },
        onSaveAsNew = { name -> saveAsNew(name) },
        onSelectPreset = { preset ->
            state.load(preset.params)
            currentPresetId = preset.id
            currentName = preset.name
            currentIsCustom = !preset.builtIn
        },
        compareActive = compareActive,
        onCompareToggle = { compareActive = it },
        preview = { previewModifier, showOriginal ->
            Box(
                modifier = previewModifier.background(CrimsonColors.Background),
                contentAlignment = Alignment.Center
            ) {
                val shown: Bitmap = if (showOriginal || previewBitmap == null) chart else previewBitmap!!
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = if (showOriginal) "原图测试色卡" else "滤镜实时预览",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        },
        modifier = modifier,
        presetsUnavailable = presets.isEmpty()
    )

    if (showNameDialog) {
        TextInputDialog(
            title = "保存为新预设",
            initialText = "${currentName} 副本",
            label = "名称",
            confirmText = "保存",
            onConfirm = { name ->
                showNameDialog = false
                saveAsNew(name)
            },
            onDismiss = { showNameDialog = false }
        )
    }
}
