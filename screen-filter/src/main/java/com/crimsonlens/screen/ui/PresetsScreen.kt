package com.crimsonlens.screen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.crimsonlens.color.BuiltInPresets
import com.crimsonlens.color.CurveChannel
import com.crimsonlens.color.CurveSpec
import com.crimsonlens.color.Curves
import com.crimsonlens.color.Preset
import com.crimsonlens.color.RedProtectionParams
import com.crimsonlens.ui.components.CalloutTone
import com.crimsonlens.ui.components.CrimsonButton
import com.crimsonlens.ui.components.CrimsonDialog
import com.crimsonlens.ui.components.InfoCard
import com.crimsonlens.ui.components.PresetRow
import com.crimsonlens.ui.components.SeverityCallout
import com.crimsonlens.ui.components.TextInputDialog
import com.crimsonlens.ui.components.TopBar
import com.crimsonlens.ui.components.formatPercent
import com.crimsonlens.ui.components.formatSigned
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType
import com.crimsonlens.ui.tune.curveOf
import kotlin.math.roundToInt

@Composable
fun PresetsScreen(
    presets: List<Preset>,
    defaultPresetId: String,
    initialSelectedId: String,
    onBack: () -> Unit,
    onSetDefault: (Preset) -> Unit,
    onTunePreset: (Preset) -> Unit,
    onDeletePreset: (Preset) -> Unit,
    onNewPreset: (String, Preset) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedId by remember { mutableStateOf(initialSelectedId) }
    var showNewDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val defaultPreset = presets.firstOrNull { it.id == defaultPresetId }
        ?: presets.firstOrNull { it.id == BuiltInPresets.DEFAULT_ID }
    val selected = presets.firstOrNull { it.id == selectedId } ?: defaultPreset ?: presets.firstOrNull()

    Column(modifier.fillMaxSize()) {
        TopBar(
            title = "预设",
            subtitle = "${presets.size} 个预设 · 默认：${defaultPreset?.name ?: "未选择"}",
            onBack = onBack,
            actions = {
                CrimsonButton(
                    text = "新建",
                    onClick = { showNewDialog = true },
                    enabled = selected != null
                )
            }
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            if (presets.isEmpty()) {
                BoxEmptyPresets(Modifier.padding(horizontal = 16.dp))
                return@Column
            }
            PresetRow(
                presets = presets,
                selectedId = selected?.id ?: "",
                onSelect = { selectedId = it.id }
            )
            Spacer(Modifier.height(12.dp))
            if (selected == null) return@Column

            Column(Modifier.padding(horizontal = 16.dp)) {
                // ---- Summary ----------------------------------------------------------
                InfoCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = selected.name,
                            style = CrimsonType.Title,
                            color = CrimsonColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected.id == defaultPresetId) {
                            Text(
                                text = "默认",
                                style = CrimsonType.Label,
                                color = CrimsonColors.Accent
                            )
                        }
                    }
                    if (selected.description.isNotBlank()) {
                        Text(
                            text = selected.description,
                            style = CrimsonType.Body,
                            color = CrimsonColors.TextSecondary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    Text(
                        text = if (selected.builtIn) "内置预设" else "自定义预设",
                        style = CrimsonType.Label,
                        color = CrimsonColors.TextTertiary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                Spacer(Modifier.height(10.dp))

                // ---- Curves -----------------------------------------------------------
                InfoCard(Modifier.fillMaxWidth()) {
                    Text("曲线（输入 → 输出）", style = CrimsonType.Label, color = CrimsonColors.TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    CurvePreviewGrid(selected)
                }

                Spacer(Modifier.height(10.dp))

                // ---- Red protection + intensity --------------------------------------
                InfoCard(Modifier.fillMaxWidth()) {
                    Text("红色保护与强度", style = CrimsonType.Label, color = CrimsonColors.TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    KeyValueRow("红色保护", if (selected.params.redProtection.enabled) "已启用" else "已关闭")
                    val rp = selected.params.redProtection
                    KeyValueRow("色相中心", "${rp.hueCenterDeg.roundToInt()}°")
                    KeyValueRow(
                        "色相范围 / 容差",
                        "±${rp.hueRangeDeg.roundToInt()}° / ±${rp.hueToleranceDeg.roundToInt()}°"
                    )
                    KeyValueRow("最低饱和度", formatPercent(rp.minSaturation))
                    KeyValueRow("红色提亮", formatSigned(rp.redBoost))
                    KeyValueRow("非红去饱和", formatPercent(rp.nonRedDesaturation))
                    KeyValueRow("边缘羽化", formatPercent(rp.feather))
                    KeyValueRow("整体强度", formatPercent(selected.params.intensity))
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isDefault = selected.id == defaultPresetId
                    CrimsonButton(
                        text = if (isDefault) "已是默认" else "设为默认",
                        onClick = { onSetDefault(selected) },
                        modifier = Modifier.weight(1f),
                        primary = true,
                        enabled = !isDefault
                    )
                    CrimsonButton(
                        text = "调色",
                        onClick = { onTunePreset(selected) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                CrimsonButton(
                    text = "复制并调色为新预设",
                    onClick = { showNewDialog = true },
                    modifier = Modifier.fillMaxWidth()
                )
                if (!selected.builtIn) {
                    Spacer(Modifier.height(8.dp))
                    CrimsonButton(
                        text = "删除预设",
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        danger = true
                    )
                }
                Spacer(Modifier.height(12.dp))
                SeverityCallout(
                    text = "内置预设不可删除或覆盖。调色时修改内置预设，会引导你另存为新的自定义预设。" +
                        "「设为默认」后，下次打开应用与开始滤镜时会自动使用它。",
                    tone = CalloutTone.INFO
                )
            }
        }
    }

    if (showNewDialog) {
        val base = selected
        TextInputDialog(
            title = "新建预设",
            initialText = if (base != null) "${base.name} 副本" else "",
            label = "名称",
            confirmText = "创建",
            onConfirm = { name ->
                showNewDialog = false
                if (base != null) onNewPreset(name, base)
            },
            onDismiss = { showNewDialog = false }
        )
    }

    if (showDeleteDialog && selected != null) {
        val isDefault = selected.id == defaultPresetId
        val target = selected
        CrimsonDialog(
            title = "删除预设",
            message = if (isDefault) {
                "「${target.name}」是当前默认预设，删除后将回退到内置默认预设「${BuiltInPresets.default.name}」。此操作无法撤销。"
            } else {
                "确定删除自定义预设「${target.name}」？此操作无法撤销。"
            },
            confirmText = "删除",
            dismissText = "取消",
            onConfirm = {
                showDeleteDialog = false
                onDeletePreset(target)
            },
            onDismiss = { showDeleteDialog = false },
            destructive = true
        )
    }
}

@Composable
private fun BoxEmptyPresets(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        InfoCard(Modifier.fillMaxWidth()) {
            Text(
                text = "没有可用预设。请返回后重试，或重启应用以重新加载内置预设。",
                style = CrimsonType.Body,
                color = CrimsonColors.TextSecondary
            )
        }
    }
}

@Composable
private fun KeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = CrimsonType.Body,
            color = CrimsonColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = CrimsonType.Numeric,
            color = CrimsonColors.TextPrimary
        )
    }
}

@Composable
private fun CurvePreviewGrid(preset: Preset) {
    val channels = listOf(
        CurveChannel.MASTER,
        CurveChannel.RED,
        CurveChannel.GREEN,
        CurveChannel.BLUE
    )
    val curveColors = mapOf(
        CurveChannel.MASTER to CrimsonColors.Accent,
        CurveChannel.RED to Color(0xFFE5484D),
        CurveChannel.GREEN to Color(0xFF3FB950),
        CurveChannel.BLUE to Color(0xFF4C8DFF)
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        channels.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { channel ->
                    CurvePreviewTile(
                        channel = channel,
                        spec = preset.params.curveOf(channel),
                        lineColor = curveColors[channel] ?: CrimsonColors.Accent,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CurvePreviewTile(
    channel: CurveChannel,
    spec: CurveSpec,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    val samples = remember(spec) { Curves.sample(spec, 65) }
    val shape = RoundedCornerShape(6.dp)
    Column(modifier) {
        Text(
            text = "${channel.label} 曲线",
            style = CrimsonType.Label,
            color = CrimsonColors.TextSecondary
        )
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(CrimsonColors.Background)
                .border(1.dp, CrimsonColors.Outline, shape)
        ) {
            val w = size.width
            val h = size.height
            // Grid lines.
            for (i in 1..3) {
                val x = w * i / 4f
                val y = h * i / 4f
                drawLine(
                    color = CrimsonColors.OutlineSoft,
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = 1f
                )
                drawLine(
                    color = CrimsonColors.OutlineSoft,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f
                )
            }
            // Identity reference.
            drawLine(
                color = CrimsonColors.TextTertiary.copy(alpha = 0.45f),
                start = Offset(0f, h),
                end = Offset(w, 0f),
                strokeWidth = 1.5f
            )
            // Curve.
            if (samples.size >= 2) {
                val path = Path()
                for (i in samples.indices) {
                    val x = w * i / (samples.size - 1)
                    val y = h - h * samples[i].coerceIn(0f, 1f)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 2.5f)
                )
            }
        }
    }
}
