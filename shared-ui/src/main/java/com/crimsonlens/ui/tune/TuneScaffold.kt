package com.crimsonlens.ui.tune

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.crimsonlens.color.Histogram
import com.crimsonlens.color.Preset
import com.crimsonlens.ui.components.CrimsonButton
import com.crimsonlens.ui.components.CrimsonDialog
import com.crimsonlens.ui.components.CrimsonIconButton
import com.crimsonlens.ui.components.CrimsonSwitch
import com.crimsonlens.ui.components.LabeledSlider
import com.crimsonlens.ui.components.PresetRow
import com.crimsonlens.ui.components.SectionHeader
import com.crimsonlens.ui.components.StatusDot
import com.crimsonlens.ui.components.TextInputDialog
import com.crimsonlens.ui.components.TopBar
import com.crimsonlens.ui.components.formatSigned
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType
import kotlin.math.roundToInt

/**
 * Full tune screen: preview + curve editor + channel tabs + red protection + intensity
 * + preset chooser, wrapped around a caller-supplied preview composable.
 *
 * Wide (>= 720dp) shows preview on the left and controls on the right; narrow stacks the
 * preview above a scrollable control column.
 */
@Composable
fun TuneScaffold(
    presetName: String,
    state: CurveEditState,
    histogram: Histogram?,
    presets: List<Preset>,
    currentPresetId: String,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onSaveAsNew: (String) -> Unit,
    onSelectPreset: (Preset) -> Unit,
    compareActive: Boolean,
    onCompareToggle: (Boolean) -> Unit,
    preview: @Composable (Modifier, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    presetsUnavailable: Boolean = false
) {
    var showDiscard by remember { mutableStateOf(false) }
    var showSaveAs by remember { mutableStateOf(false) }

    val handleBack: () -> Unit = {
        if (state.dirty) showDiscard = true else onBack()
    }
    BackHandler(enabled = true) { handleBack() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CrimsonColors.Background)
    ) {
        TopBar(
            title = presetName,
            subtitle = "曲线调色",
            onBack = handleBack,
            actions = {
                val undoEnabled = state.canUndo
                val redoEnabled = state.canRedo
                CrimsonIconButton(
                    contentDescription = "撤销",
                    onClick = { state.undo() },
                    enabled = undoEnabled
                ) {
                    HistoryGlyph(
                        pointLeft = true,
                        tint = if (undoEnabled) CrimsonColors.TextPrimary else CrimsonColors.TextTertiary
                    )
                }
                CrimsonIconButton(
                    contentDescription = "重做",
                    onClick = { state.redo() },
                    enabled = redoEnabled
                ) {
                    HistoryGlyph(
                        pointLeft = false,
                        tint = if (redoEnabled) CrimsonColors.TextPrimary else CrimsonColors.TextTertiary
                    )
                }
                CrimsonButton(text = "保存", onClick = onSave, primary = true)
            }
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val wide = maxWidth >= 720.dp
            if (wide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        PreviewPanel(
                            preview = preview,
                            compareActive = compareActive,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                        Spacer(Modifier.height(8.dp))
                        StatusDot(
                            color = if (compareActive) CrimsonColors.Good else CrimsonColors.TextTertiary,
                            label = if (compareActive) "对比中：显示原图" else "实时预览：当前曲线"
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                    ) {
                        TuneControlsColumn(
                            state = state,
                            histogram = histogram,
                            presets = presets,
                            currentPresetId = currentPresetId,
                            presetsUnavailable = presetsUnavailable,
                            compareActive = compareActive,
                            onCompareToggle = onCompareToggle,
                            onSelectPreset = onSelectPreset,
                            onSaveAsClick = { showSaveAs = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    PreviewPanel(
                        preview = preview,
                        compareActive = compareActive,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
                            .height(200.dp)
                    )
                    TuneControlsColumn(
                        state = state,
                        histogram = histogram,
                        presets = presets,
                        currentPresetId = currentPresetId,
                        presetsUnavailable = presetsUnavailable,
                        compareActive = compareActive,
                        onCompareToggle = onCompareToggle,
                        onSelectPreset = onSelectPreset,
                        onSaveAsClick = { showSaveAs = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showDiscard) {
        CrimsonDialog(
            title = "放弃未保存的修改？",
            message = "当前有尚未保存的曲线与红色保护修改，放弃后这些修改将丢失。",
            confirmText = "放弃",
            dismissText = "取消",
            onConfirm = {
                showDiscard = false
                onBack()
            },
            onDismiss = { showDiscard = false },
            destructive = true
        )
    }

    if (showSaveAs) {
        TextInputDialog(
            title = "保存为新预设",
            initialText = "",
            label = "名称",
            confirmText = "保存",
            onConfirm = { name ->
                showSaveAs = false
                onSaveAsNew(name)
            },
            onDismiss = { showSaveAs = false }
        )
    }
}

@Composable
private fun TuneControlsColumn(
    state: CurveEditState,
    histogram: Histogram?,
    presets: List<Preset>,
    currentPresetId: String,
    presetsUnavailable: Boolean,
    compareActive: Boolean,
    onCompareToggle: (Boolean) -> Unit,
    onSelectPreset: (Preset) -> Unit,
    onSaveAsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val params = state.params
    val channel = state.channel
    val curve = params.curveOf(channel)
    val red = params.redProtection

    Column(modifier = modifier) {
        CurveEditor(
            curve = curve,
            channel = channel,
            histogram = histogram,
            onCurveChange = { state.updateCurveLive(it) },
            onEditCommit = { state.commit() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        CurveChannelTabs(
            selected = channel,
            onSelect = { state.setChannel(it) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        SectionHeader(
            text = "红色保护",
            action = {
                CrimsonSwitch(
                    checked = red.enabled,
                    onCheckedChange = { checked ->
                        state.updateRedProtectionLive(red.copy(enabled = checked))
                        state.commit()
                    }
                )
            }
        )
        LabeledSlider(
            label = "识别范围",
            value = red.hueRangeDeg,
            onValueChange = { state.updateRedProtectionLive(red.copy(hueRangeDeg = it)) },
            valueRange = 5f..90f,
            valueText = { "${it.roundToInt()}°" },
            enabled = red.enabled,
            onValueChangeFinished = { state.commit() }
        )
        LabeledSlider(
            label = "色相容差",
            value = red.hueToleranceDeg,
            onValueChange = { state.updateRedProtectionLive(red.copy(hueToleranceDeg = it)) },
            valueRange = 0f..45f,
            valueText = { "${it.roundToInt()}°" },
            enabled = red.enabled,
            onValueChangeFinished = { state.commit() }
        )
        LabeledSlider(
            label = "最低饱和度",
            value = red.minSaturation,
            onValueChange = { state.updateRedProtectionLive(red.copy(minSaturation = it)) },
            valueRange = 0f..1f,
            enabled = red.enabled,
            onValueChangeFinished = { state.commit() }
        )
        LabeledSlider(
            label = "红色强化",
            value = red.redBoost,
            onValueChange = { state.updateRedProtectionLive(red.copy(redBoost = it)) },
            valueRange = -0.5f..1.0f,
            valueText = { formatSigned(it, 2) },
            enabled = red.enabled,
            onValueChangeFinished = { state.commit() }
        )
        LabeledSlider(
            label = "非红去饱和",
            value = red.nonRedDesaturation,
            onValueChange = { state.updateRedProtectionLive(red.copy(nonRedDesaturation = it)) },
            valueRange = 0f..1f,
            enabled = red.enabled,
            onValueChangeFinished = { state.commit() }
        )
        LabeledSlider(
            label = "过渡羽化",
            value = red.feather,
            onValueChange = { state.updateRedProtectionLive(red.copy(feather = it)) },
            valueRange = 0f..1f,
            enabled = red.enabled,
            onValueChangeFinished = { state.commit() }
        )

        SectionHeader(text = "整体强度")
        LabeledSlider(
            label = "应用强度",
            value = params.intensity,
            onValueChange = { state.setIntensityLive(it) },
            valueRange = 0f..1f,
            onValueChangeFinished = { state.commit() }
        )

        if (!presetsUnavailable) {
            SectionHeader(text = "预设")
            PresetRow(
                presets = presets,
                selectedId = currentPresetId,
                onSelect = onSelectPreset,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CrimsonButton(
                text = "重置",
                onClick = { state.reset() },
                modifier = Modifier.weight(1f)
            )
            CrimsonButton(
                text = if (compareActive) "对比中" else "对比",
                onClick = { onCompareToggle(!compareActive) },
                primary = compareActive,
                modifier = Modifier.weight(1f)
            )
            CrimsonButton(
                text = "保存为新预设",
                onClick = onSaveAsClick,
                modifier = Modifier.weight(1.4f)
            )
        }
    }
}

@Composable
private fun PreviewPanel(
    preview: @Composable (Modifier, Boolean) -> Unit,
    compareActive: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(CrimsonColors.Surface)
    ) {
        // Outline drawn by a sibling overlay so the preview content isn't inset.
        preview(Modifier.matchParentSize(), compareActive)
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokeWidth = 1.dp.toPx()
            val half = strokeWidth / 2f
            drawRoundRect(
                color = CrimsonColors.Outline,
                topLeft = Offset(half, half),
                size = Size(
                    (size.width - strokeWidth).coerceAtLeast(0f),
                    (size.height - strokeWidth).coerceAtLeast(0f)
                ),
                cornerRadius = CornerRadius(10.dp.toPx() - half, 10.dp.toPx() - half),
                style = Stroke(width = strokeWidth)
            )
        }
        if (compareActive) {
            val pillShape = RoundedCornerShape(4.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(pillShape)
                    .background(Color(0xCC0A0A0B))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "原图",
                    style = CrimsonType.Label.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = CrimsonColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun HistoryGlyph(pointLeft: Boolean, tint: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        fun x(unit: Float): Float = if (pointLeft) unit * w else (1f - unit) * w
        val stroke = Stroke(
            width = 1.7.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        val shaft = Path().apply {
            moveTo(x(0.80f), h * 0.70f)
            cubicTo(x(0.86f), h * 0.36f, x(0.58f), h * 0.24f, x(0.30f), h * 0.30f)
        }
        drawPath(shaft, tint, style = stroke)
        val head = Path().apply {
            moveTo(x(0.43f), h * 0.13f)
            lineTo(x(0.26f), h * 0.30f)
            lineTo(x(0.43f), h * 0.47f)
        }
        drawPath(head, tint, style = stroke)
    }
}
