package com.crimsonlens.screen.ui

import android.os.Build
import android.widget.Toast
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.crimsonlens.screen.Prefs
import com.crimsonlens.screen.ShizukuController.ShizukuState
import com.crimsonlens.ui.components.CalloutTone
import com.crimsonlens.ui.components.CrimsonButton
import com.crimsonlens.ui.components.CrimsonSwitch
import com.crimsonlens.ui.components.InfoCard
import com.crimsonlens.ui.components.LabeledSlider
import com.crimsonlens.ui.components.SectionHeader
import com.crimsonlens.ui.components.SeverityCallout
import com.crimsonlens.ui.components.SettingRow
import com.crimsonlens.ui.components.StatusDot
import com.crimsonlens.ui.components.TopBar
import com.crimsonlens.ui.components.formatPercent
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType

@Composable
fun SettingsScreen(
    shizukuState: ShizukuState,
    hasOverlayPermission: Boolean,
    hasNotificationPermission: Boolean,
    serviceRunning: Boolean,
    defaultPresetName: String,
    onBack: () -> Unit,
    onOpenPresets: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onRequestNotification: () -> Unit,
    onRequestShizuku: () -> Unit,
    onRefreshShizuku: () -> Unit,
    onOverlayPrefsChanged: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember(context) { Prefs.get(context) }
    var bootStart by remember { mutableStateOf(prefs.bootStartEnabled) }
    var overlayControl by remember { mutableStateOf(prefs.overlayControlEnabled) }
    var overlayOpacity by remember { mutableStateOf(prefs.overlayOpacity) }
    var showPerformance by remember { mutableStateOf(prefs.showPerformance) }
    var renderScale by remember { mutableStateOf(prefs.renderScale) }
    val sdkInt = Build.VERSION.SDK_INT

    Column(modifier.fillMaxSize()) {
        TopBar(title = "设置", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp)
        ) {
            // ---- Startup & presets --------------------------------------------------------
            SectionHeader("启动与预设")
            SettingRow(
                title = "开机提示启动",
                subtitle = "开机后通过通知提示启动（Android 14+ 每次启动都需用户授权屏幕捕获），不会自动开始捕获",
                trailing = {
                    CrimsonSwitch(
                        checked = bootStart,
                        onCheckedChange = { enabled ->
                            bootStart = enabled
                            prefs.bootStartEnabled = enabled
                            if (enabled && sdkInt >= 33 && !hasNotificationPermission) {
                                onRequestNotification()
                            }
                        }
                    )
                }
            )
            SettingRow(
                title = "默认预设",
                subtitle = defaultPresetName,
                onClick = onOpenPresets,
                trailing = {
                    Text(
                        text = "管理",
                        style = CrimsonType.Label,
                        color = CrimsonColors.TextSecondary
                    )
                }
            )

            // ---- Overlay control ----------------------------------------------------------
            SectionHeader("悬浮控制")
            SettingRow(
                title = "悬浮控制条",
                subtitle = "显示可拖动的迷你控制条（暂停/恢复、切换预设、停止）；关闭后仍保留全屏滤镜层",
                trailing = {
                    CrimsonSwitch(
                        checked = overlayControl,
                        onCheckedChange = { enabled ->
                            overlayControl = enabled
                            prefs.overlayControlEnabled = enabled
                            onOverlayPrefsChanged()
                        }
                    )
                }
            )
            Spacer(Modifier.height(4.dp))
            LabeledSlider(
                label = "悬浮控制透明度",
                value = overlayOpacity,
                onValueChange = { v ->
                    val clamped = v.coerceIn(Prefs.MIN_OVERLAY_OPACITY, 1f)
                    overlayOpacity = clamped
                    prefs.overlayOpacity = clamped
                },
                valueRange = Prefs.MIN_OVERLAY_OPACITY..1f,
                valueText = { formatPercent(it) },
                onValueChangeFinished = { onOverlayPrefsChanged() }
            )
            SettingRow(
                title = "显示性能统计",
                subtitle = "在悬浮控制条和首页显示实时帧率与处理分辨率",
                trailing = {
                    CrimsonSwitch(
                        checked = showPerformance,
                        onCheckedChange = { enabled ->
                            showPerformance = enabled
                            prefs.showPerformance = enabled
                            onOverlayPrefsChanged()
                        }
                    )
                }
            )

            // ---- Quality & performance ----------------------------------------------------
            SectionHeader("画质与性能")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "渲染分辨率",
                    style = CrimsonType.Body,
                    color = CrimsonColors.TextPrimary
                )
                Text(
                    text = "影响流畅度、清晰度与耗电；需要停止滤镜后重新开始才会生效" +
                        if (serviceRunning) "（当前正在运行，修改将在下次开始时生效）" else "",
                    style = CrimsonType.Label,
                    color = CrimsonColors.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1f to "原始 100%", 0.75f to "75%", 0.5f to "50%").forEach { (scale, label) ->
                        CrimsonButton(
                            text = label,
                            onClick = {
                                renderScale = scale
                                prefs.renderScale = scale
                                if (serviceRunning) {
                                    Toast.makeText(
                                        context,
                                        "已保存：停止并重新开始滤镜后生效",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            primary = renderScale == scale
                        )
                    }
                }
            }

            // ---- Permissions --------------------------------------------------------------
            SectionHeader("权限")
            SettingRow(
                title = "悬浮窗权限",
                subtitle = if (hasOverlayPermission) {
                    "已授权：可用于显示全屏滤镜层与悬浮控制条"
                } else {
                    "未授权：无法显示全屏滤镜与悬浮控制条"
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
                subtitle = when {
                    sdkInt < 33 -> "Android 13 以下无需单独授予通知权限"
                    hasNotificationPermission -> "已允许：运行状态通知与开机提示可显示"
                    else -> "未允许：运行状态通知与开机提示无法显示（不影响滤镜本身）"
                },
                trailing = if (sdkInt < 33 || hasNotificationPermission) {
                    null
                } else {
                    { CrimsonButton(text = "允许通知", onClick = onRequestNotification) }
                }
            )
            SettingRow(
                title = "屏幕捕获授权",
                subtitle = "每次开始滤镜时由系统弹窗确认（Android 14 及以上必须确认）；取消则不会启动"
            )
            SettingRow(
                title = "Shizuku 权限",
                subtitle = "${shizukuState.label()} · 可选增强，基础屏幕滤镜不依赖它",
                trailing = {
                    if (shizukuState.canRequestPermission()) {
                        CrimsonButton(text = "请求权限", onClick = onRequestShizuku, primary = true)
                    } else {
                        StatusDot(shizukuState.dotColor(), shizukuState.label())
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoCard(Modifier.fillMaxWidth()) {
                    Text(
                        text = shizukuState.detail(),
                        style = CrimsonType.Label,
                        color = CrimsonColors.TextSecondary
                    )
                    Text(
                        text = "Shizuku 是可选增强：基础屏幕滤镜只需要悬浮窗权限与系统屏幕捕获授权。",
                        style = CrimsonType.Label,
                        color = CrimsonColors.TextTertiary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    CrimsonButton(text = "刷新 Shizuku 状态", onClick = onRefreshShizuku)
                }
            }

            // ---- Privacy ------------------------------------------------------------------
            SectionHeader("隐私")
            Column(Modifier.padding(horizontal = 16.dp)) {
                SeverityCallout(
                    text = "所有画面处理均在本机完成，滤镜不上传、不网络传输、不保存屏幕内容。",
                    tone = CalloutTone.GOOD
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "应用不申请网络权限；屏幕捕获仅在本机 GPU 内存中处理并显示到本机悬浮层。",
                    style = CrimsonType.Label,
                    color = CrimsonColors.TextTertiary
                )
            }

            // ---- About --------------------------------------------------------------------
            SectionHeader("关于")
            SettingRow(
                title = "关于与帮助",
                subtitle = "赤曜屏幕滤镜 · 版本 1.0.0",
                onClick = onOpenAbout
            )
        }
    }
}
