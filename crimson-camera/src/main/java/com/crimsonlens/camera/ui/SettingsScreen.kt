package com.crimsonlens.camera.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.crimsonlens.camera.CameraController
import com.crimsonlens.camera.Prefs
import com.crimsonlens.color.Preset
import com.crimsonlens.color.RedProtectionParams
import com.crimsonlens.ui.components.CrimsonButton
import com.crimsonlens.ui.components.CrimsonDialog
import com.crimsonlens.ui.components.CrimsonSwitch
import com.crimsonlens.ui.components.InfoCard
import com.crimsonlens.ui.components.LabeledSlider
import com.crimsonlens.ui.components.PresetRow
import com.crimsonlens.ui.components.SectionHeader
import com.crimsonlens.ui.components.SettingRow
import com.crimsonlens.ui.components.TopBar
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType
import kotlin.math.roundToInt

/**
 * Settings: capture options, default filter, default red-protection parameters, preset management,
 * storage paths and privacy statement. Everything is persisted through [Prefs].
 */
@Composable
fun SettingsScreen(
    controller: CameraController,
    prefs: Prefs,
    presets: List<Preset>,
    currentPresetId: String,
    onSelectPreset: (Preset) -> Unit,
    onDeletePreset: (Preset) -> Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val ui by controller.state.collectAsStateWithLifecycle()

    var photoQuality by remember { mutableIntStateOf(prefs.photoQuality) }
    var videoResolution by remember { mutableStateOf(prefs.videoResolution) }
    var videoFps by remember { mutableIntStateOf(prefs.videoFps) }
    var recordAudio by remember { mutableStateOf(prefs.recordAudio) }
    var defaultPresetId by remember { mutableStateOf(prefs.defaultPresetId) }
    var redProtection by remember { mutableStateOf(prefs.defaultRedProtection()) }
    var pendingDelete by remember { mutableStateOf<Preset?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    BackHandler { onBack() }

    // Keep the selected options honest once camera capabilities are known.
    LaunchedEffect(ui.capabilitiesKnown, ui.supports720p, ui.supports1080p, ui.supports60fps) {
        if (!ui.capabilitiesKnown) return@LaunchedEffect
        if (videoResolution == Prefs.RES_1080P && !ui.supports1080p && ui.supports720p) {
            videoResolution = Prefs.RES_720P
            prefs.videoResolution = Prefs.RES_720P
        } else if (videoResolution == Prefs.RES_720P && !ui.supports720p && ui.supports1080p) {
            videoResolution = Prefs.RES_1080P
            prefs.videoResolution = Prefs.RES_1080P
        }
        if (videoFps >= 60 && !ui.supports60fps) {
            videoFps = 30
            prefs.videoFps = 30
        }
    }

    // If the preset list changed (e.g. the chosen default was deleted elsewhere), resync.
    LaunchedEffect(presets) {
        if (presets.none { it.id == defaultPresetId }) {
            defaultPresetId = prefs.defaultPresetId
        }
    }

    fun updateRedProtection(transform: (RedProtectionParams) -> RedProtectionParams) {
        val updated = transform(redProtection)
        redProtection = updated
        prefs.setDefaultRedProtection(updated)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CrimsonColors.Background)
            .statusBarsPadding()
    ) {
        TopBar(title = "设置", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            SectionHeader("拍摄")

            SettingRow(
                title = "照片质量",
                subtitle = "JPEG 输出质量；数值越高细节越多、文件越大"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (q in listOf(90, 95, 100)) {
                    CrimsonButton(
                        text = "$q%",
                        onClick = {
                            photoQuality = q
                            prefs.photoQuality = q
                        },
                        modifier = Modifier.weight(1f),
                        primary = photoQuality == q
                    )
                }
            }

            SettingRow(
                title = "视频分辨率",
                subtitle = when {
                    ui.capabilitiesKnown && !ui.supports720p && !ui.supports1080p ->
                        "本机未报告可用的录像尺寸，将尝试使用所选规格"
                    else -> "按所选规格选取本机摄像头支持的最接近尺寸"
                }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OptionColumn(
                    label = "720p",
                    detail = "1280×720",
                    selected = videoResolution == Prefs.RES_720P,
                    enabled = ui.supports720p || !ui.capabilitiesKnown,
                    onClick = {
                        videoResolution = Prefs.RES_720P
                        prefs.videoResolution = Prefs.RES_720P
                    },
                    modifier = Modifier.weight(1f)
                )
                OptionColumn(
                    label = "1080p",
                    detail = "1920×1080",
                    selected = videoResolution == Prefs.RES_1080P,
                    enabled = ui.supports1080p || !ui.capabilitiesKnown,
                    onClick = {
                        videoResolution = Prefs.RES_1080P
                        prefs.videoResolution = Prefs.RES_1080P
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            SettingRow(
                title = "录像帧率",
                subtitle = "编码帧率目标值；实际采集帧率取决于设备与预览流"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OptionColumn(
                    label = "30 fps",
                    detail = "标准",
                    selected = videoFps == 30,
                    enabled = true,
                    onClick = {
                        videoFps = 30
                        prefs.videoFps = 30
                    },
                    modifier = Modifier.weight(1f)
                )
                OptionColumn(
                    label = "60 fps",
                    detail = "高帧率",
                    selected = videoFps == 60,
                    enabled = ui.supports60fps || !ui.capabilitiesKnown,
                    onClick = {
                        videoFps = 60
                        prefs.videoFps = 60
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            SettingRow(
                title = "录像时录音",
                subtitle = if (recordAudio) {
                    "使用麦克风录制 AAC 音频；未授予麦克风权限时会先询问"
                } else {
                    "录像将不包含声音"
                },
                trailing = {
                    CrimsonSwitch(
                        checked = recordAudio,
                        onCheckedChange = {
                            recordAudio = it
                            prefs.recordAudio = it
                        }
                    )
                }
            )

            SectionHeader("滤镜与调色")

            SettingRow(
                title = "默认滤镜",
                subtitle = "启动时默认使用的滤镜；在此更改会立即应用到当前预览"
            )
            PresetRow(
                presets = presets,
                selectedId = defaultPresetId,
                onSelect = { preset ->
                    defaultPresetId = preset.id
                    prefs.defaultPresetId = preset.id
                    onSelectPreset(preset)
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))

            SectionHeader("默认红色保护参数")

            SettingRow(
                title = "启用红色保护",
                subtitle = "进入内置预设的调色界面时，作为初始红色保护参数",
                trailing = {
                    CrimsonSwitch(
                        checked = redProtection.enabled,
                        onCheckedChange = { checked ->
                            updateRedProtection { it.copy(enabled = checked) }
                        }
                    )
                }
            )
            LabeledSlider(
                label = "红色范围",
                value = redProtection.hueRangeDeg,
                onValueChange = { v -> updateRedProtection { it.copy(hueRangeDeg = v) } },
                valueRange = 5f..90f,
                valueText = { "${it.roundToInt()}°" },
                enabled = redProtection.enabled
            )
            LabeledSlider(
                label = "色相容差",
                value = redProtection.hueToleranceDeg,
                onValueChange = { v -> updateRedProtection { it.copy(hueToleranceDeg = v) } },
                valueRange = 0f..45f,
                valueText = { "${it.roundToInt()}°" },
                enabled = redProtection.enabled
            )
            LabeledSlider(
                label = "最低饱和度",
                value = redProtection.minSaturation,
                onValueChange = { v -> updateRedProtection { it.copy(minSaturation = v) } },
                valueRange = 0f..1f,
                valueText = { "${(it * 100f).roundToInt()}%" },
                enabled = redProtection.enabled
            )
            LabeledSlider(
                label = "红色强化",
                value = redProtection.redBoost,
                onValueChange = { v -> updateRedProtection { it.copy(redBoost = v) } },
                valueRange = -0.5f..1f,
                valueText = { value ->
                    val sign = if (value >= 0f) "+" else ""
                    "$sign${String.format(java.util.Locale.US, "%.2f", value)}"
                },
                enabled = redProtection.enabled
            )
            LabeledSlider(
                label = "非红色去饱和",
                value = redProtection.nonRedDesaturation,
                onValueChange = { v -> updateRedProtection { it.copy(nonRedDesaturation = v) } },
                valueRange = 0f..1f,
                valueText = { "${(it * 100f).roundToInt()}%" },
                enabled = redProtection.enabled
            )
            LabeledSlider(
                label = "过渡羽化",
                value = redProtection.feather,
                onValueChange = { v -> updateRedProtection { it.copy(feather = v) } },
                valueRange = 0f..1f,
                valueText = { "${(it * 100f).roundToInt()}%" },
                enabled = redProtection.enabled
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.End
            ) {
                CrimsonButton(
                    text = "恢复默认",
                    onClick = {
                        val defaults = RedProtectionParams()
                        redProtection = defaults
                        prefs.resetDefaultRedProtection()
                    }
                )
            }

            SectionHeader("预设管理")

            for (preset in presets) {
                val subtitle = buildString {
                    append(if (preset.builtIn) "内置预设" else "自定义预设")
                    if (preset.id == currentPresetId) append(" · 当前使用")
                    if (preset.description.isNotBlank()) {
                        append("\n")
                        append(preset.description)
                    }
                }
                SettingRow(
                    title = preset.name,
                    subtitle = subtitle,
                    onClick = { onSelectPreset(preset) },
                    trailing = if (!preset.builtIn) {
                        {
                            CrimsonButton(
                                text = "删除",
                                onClick = { pendingDelete = preset },
                                danger = true
                            )
                        }
                    } else {
                        null
                    }
                )
            }

            SectionHeader("媒体与存储")

            InfoCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "照片保存到 相册/Pictures/CrimsonLens · 视频保存到 相册/Movies/CrimsonLens",
                    style = CrimsonType.Body,
                    color = CrimsonColors.TextPrimary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Android 10 及以上通过系统 MediaStore 保存，无需存储权限；Android 8–9 首次保存时会请求存储写入权限。",
                    style = CrimsonType.Label,
                    color = CrimsonColors.TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                CrimsonButton(
                    text = "打开系统相册",
                    onClick = { openSystemGallery(context) }
                )
            }
            Spacer(Modifier.height(12.dp))

            SectionHeader("隐私")

            InfoCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "所有处理均在本机完成",
                    style = CrimsonType.Body,
                    color = CrimsonColors.TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "实时滤镜、曲线调色、拍照与录像都在本机 GPU/CPU 上处理；应用不申请网络权限，不会上传相机画面、照片、视频、预设或设置数据。相机权限用于取景与拍摄；麦克风权限仅用于录像录音（可选）；存储写入权限仅在 Android 8–9 保存媒体时使用。",
                    style = CrimsonType.Label,
                    color = CrimsonColors.TextSecondary
                )
            }
            Spacer(Modifier.height(12.dp))

            SectionHeader("关于")

            SettingRow(
                title = "赤曜相机",
                subtitle = "版本 1.0.0 · CrimsonLens"
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    val deleteTarget = pendingDelete
    if (deleteTarget != null) {
        CrimsonDialog(
            title = "删除预设",
            message = "确定删除自定义预设「${deleteTarget.name}」吗？此操作无法撤销。",
            confirmText = "删除",
            dismissText = "取消",
            onConfirm = {
                pendingDelete = null
                if (!onDeletePreset(deleteTarget)) {
                    errorMessage = "无法删除预设「${deleteTarget.name}」"
                } else if (defaultPresetId == deleteTarget.id) {
                    defaultPresetId = prefs.defaultPresetId
                }
            },
            onDismiss = { pendingDelete = null },
            destructive = true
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

@Composable
private fun OptionColumn(
    label: String,
    detail: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        CrimsonButton(
            text = label,
            onClick = onClick,
            enabled = enabled,
            primary = selected,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = if (enabled) detail else "$detail · 本机不支持",
            style = CrimsonType.Label,
            color = if (enabled) CrimsonColors.TextTertiary else CrimsonColors.TextTertiary.copy(alpha = 0.6f),
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

private fun openSystemGallery(context: Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "无法打开系统相册", Toast.LENGTH_SHORT).show()
    }
}
