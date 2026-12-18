package com.crimsonlens.screen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.crimsonlens.color.Preset
import com.crimsonlens.screen.ShizukuController.ShizukuState
import com.crimsonlens.screen.service.ScreenUiState
import com.crimsonlens.ui.components.CalloutTone
import com.crimsonlens.ui.components.CrimsonButton
import com.crimsonlens.ui.components.InfoCard
import com.crimsonlens.ui.components.LabeledSlider
import com.crimsonlens.ui.components.PresetRow
import com.crimsonlens.ui.components.SectionHeader
import com.crimsonlens.ui.components.SeverityCallout
import com.crimsonlens.ui.components.SettingRow
import com.crimsonlens.ui.components.StatusDot
import com.crimsonlens.ui.components.TopBar
import com.crimsonlens.ui.components.formatPercent
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType

@Composable
fun HomeScreen(
    uiState: ScreenUiState,
    shizukuState: ShizukuState,
    presets: List<Preset>,
    activePresetId: String,
    intensity: Float,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    showPerformance: Boolean,
    notice: String?,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPauseResume: () -> Unit,
    onIntensityChange: (Float) -> Unit,
    onSelectPreset: (Preset) -> Unit,
    onOpenPresets: () -> Unit,
    onOpenTune: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onRequestShizuku: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onRequestNotification: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activePreset = presets.firstOrNull { it.id == activePresetId }
    val activeName = activePreset?.name ?: "未选择"

    Column(modifier.fillMaxSize()) {
        TopBar(
            title = "赤曜屏幕滤镜",
            subtitle = "CrimsonLens · 黑白红影像"
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp)
        ) {
            Spacer(Modifier.height(10.dp))

            // ---- Honest status card -------------------------------------------------------
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoCard(Modifier.fillMaxWidth()) {
                    val dotColor: androidx.compose.ui.graphics.Color
                    val label: String
                    when {
                        uiState.running && uiState.paused -> {
                            dotColor = CrimsonColors.Warn
                            label = "滤镜已暂停"
                        }
                        uiState.running -> {
                            dotColor = CrimsonColors.Good
                            label = "滤镜运行中"
                        }
                        else -> {
                            dotColor = CrimsonColors.TextTertiary
                            label = "滤镜未运行"
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusDot(color = dotColor, label = label)
                        Spacer(Modifier.weight(1f))
                        if (showPerformance && uiState.running) {
                            Text(
                                text = "${uiState.fps} fps · ${uiState.frameWidth}×${uiState.frameHeight}",
                                style = CrimsonType.Numeric,
                                color = CrimsonColors.TextSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when {
                            uiState.running && uiState.paused ->
                                "已暂停滤镜效果，屏幕显示真实画面；屏幕捕获会话保持连接，可随时恢复。"
                            uiState.running ->
                                "正在通过系统屏幕捕获 + OpenGL 实时处理整个屏幕。"
                            uiState.error != null ->
                                "上次启动未成功，详情见下方提示。"
                            else ->
                                "尚未开始。开始后整个屏幕会实时套用所选黑白红滤镜。"
                        },
                        style = CrimsonType.Body,
                        color = CrimsonColors.TextSecondary
                    )
                    if (uiState.running) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "当前预设：${uiState.presetName ?: activeName}",
                            style = CrimsonType.Label,
                            color = CrimsonColors.TextPrimary
                        )
                    }
                }
                if (uiState.error != null) {
                    Spacer(Modifier.height(8.dp))
                    SeverityCallout(uiState.error, CalloutTone.DANGER)
                }
                if (notice != null) {
                    Spacer(Modifier.height(8.dp))
                    SeverityCallout(notice, CalloutTone.INFO)
                }
            }

            // ---- Primary controls ---------------------------------------------------------
            Spacer(Modifier.height(12.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (uiState.running) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CrimsonButton(
                            text = if (uiState.paused) "恢复滤镜" else "暂停滤镜",
                            onClick = onPauseResume,
                            modifier = Modifier.weight(1f),
                            primary = true
                        )
                        CrimsonButton(
                            text = "停止滤镜",
                            onClick = onStop,
                            modifier = Modifier.weight(1f),
                            danger = true
                        )
                    }
                } else {
                    CrimsonButton(
                        text = "开始滤镜",
                        onClick = onStart,
                        modifier = Modifier.fillMaxWidth(),
                        primary = true
                    )
                }
            }

            if (!uiState.running) {
                Spacer(Modifier.height(10.dp))
                Column(Modifier.padding(horizontal = 16.dp)) {
                    SeverityCallout(
                        text = "开始前需要两项授权：① 显示在其他应用上层（悬浮窗）权限；② 系统屏幕捕获授权弹窗。" +
                            "Android 14 及以上每次开始都需要重新确认屏幕捕获。",
                        tone = CalloutTone.INFO
                    )
                }
            }

            // ---- Permissions --------------------------------------------------------------
            Spacer(Modifier.height(14.dp))
            SectionHeader("权限与连接")
            Column(Modifier.padding(top = 4.dp)) {
                SettingRow(
                    title = "悬浮窗权限",
                    subtitle = if (hasOverlayPermission) {
                        "已授权：可用于显示全屏滤镜层与悬浮控制条"
                    } else {
                        "未授权：无法显示全屏滤镜与控制条，开始前必须授予"
                    },
                    trailing = {
                        if (hasOverlayPermission) {
                            StatusDot(CrimsonColors.Good, "已授权")
                        } else {
                            CrimsonButton(text = "去授权", onClick = onOpenOverlaySettings, primary = true)
                        }
                    }
                )
                SettingRow(
                    title = "通知权限",
                    subtitle = if (hasNotificationPermission) {
                        "已允许：运行状态通知与开机提示可显示"
                    } else {
                        "未允许：运行状态通知与开机提示无法显示（不影响滤镜本身）"
                    },
                    trailing = {
                        if (hasNotificationPermission) {
                            StatusDot(CrimsonColors.Good, "已允许")
                        } else {
                            CrimsonButton(text = "允许通知", onClick = onRequestNotification)
                        }
                    }
                )
                SettingRow(
                    title = "Shizuku 状态",
                    subtitle = "${shizukuState.label()} · Shizuku 为可选增强，基础屏幕滤镜不依赖它",
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusDot(shizukuState.dotColor(), shizukuState.label())
                            if (shizukuState.canRequestPermission()) {
                                CrimsonButton(
                                    text = "请求权限",
                                    onClick = onRequestShizuku,
                                    modifier = Modifier.padding(start = 8.dp),
                                    primary = true
                                )
                            }
                        }
                    }
                )
            }

            // ---- Preset + intensity --------------------------------------------------------
            Spacer(Modifier.height(14.dp))
            SectionHeader(
                text = "当前预设",
                action = { CrimsonButton(text = "管理", onClick = onOpenPresets) }
            )
            Spacer(Modifier.height(6.dp))
            PresetRow(
                presets = presets,
                selectedId = activePresetId,
                onSelect = onSelectPreset
            )
            Spacer(Modifier.height(8.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoCard(Modifier.fillMaxWidth()) {
                    Text(
                        text = activeName,
                        style = CrimsonType.Label,
                        color = CrimsonColors.TextPrimary
                    )
                    val description = activePreset?.description.orEmpty()
                    if (description.isNotBlank()) {
                        Text(
                            text = description,
                            style = CrimsonType.Label,
                            color = CrimsonColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Text(
                        text = "黑白灰阶映射与红色保护，仅在本机 GPU 实时处理",
                        style = CrimsonType.Label,
                        color = CrimsonColors.TextTertiary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            LabeledSlider(
                label = "滤镜强度",
                value = intensity,
                onValueChange = onIntensityChange,
                valueRange = 0f..1f,
                valueText = { formatPercent(it) },
                modifier = Modifier.padding(top = 8.dp)
            )

            // ---- Tools --------------------------------------------------------------------
            Spacer(Modifier.height(10.dp))
            SectionHeader("工具")
            Column(Modifier.padding(top = 4.dp)) {
                SettingRow(
                    title = "调色",
                    subtitle = "曲线、红色保护与强度；修改会实时作用于屏幕",
                    onClick = onOpenTune
                )
                SettingRow(
                    title = "预设管理",
                    subtitle = "查看曲线、设为默认、新建或删除自定义预设",
                    onClick = onOpenPresets
                )
                SettingRow(
                    title = "设置",
                    subtitle = "开机提示、悬浮控制、渲染分辨率与权限",
                    onClick = onOpenSettings
                )
                SettingRow(
                    title = "关于与帮助",
                    subtitle = "使用方法、Shizuku 配置、兼容性与隐私说明",
                    onClick = onOpenAbout
                )
            }

            Spacer(Modifier.height(14.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                SeverityCallout(
                    text = "所有画面处理都在本机完成，不上传、不联网、不保存屏幕内容。" +
                        "受 DRM 保护的画面在系统捕获中会显示为黑色，这是 Android 平台的限制。",
                    tone = CalloutTone.INFO
                )
            }
        }
    }
}
