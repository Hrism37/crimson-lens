package com.crimsonlens.camera.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.crimsonlens.camera.CameraController
import com.crimsonlens.camera.CameraEvent
import com.crimsonlens.camera.LensFacing
import com.crimsonlens.camera.Prefs
import com.crimsonlens.color.Preset
import com.crimsonlens.ui.components.CalloutTone
import com.crimsonlens.ui.components.CrimsonButton
import com.crimsonlens.ui.components.CrimsonDialog
import com.crimsonlens.ui.components.PresetRow
import com.crimsonlens.ui.components.SeverityCallout
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType
import java.util.Locale

/**
 * Capture screen: full-bleed filtered preview with the preset row, shutter, record button, camera
 * switch, torch, last-photo preview, settings and tune entry points.
 */
@Composable
fun CameraScreen(
    controller: CameraController,
    prefs: Prefs,
    presets: List<Preset>,
    currentPresetId: String,
    onSelectPreset: (Preset) -> Unit,
    onOpenTune: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val ui by controller.state.collectAsStateWithLifecycle()
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showStopDialog by remember { mutableStateOf(false) }
    var showPhotoPreview by remember { mutableStateOf(false) }
    var micDeniedDialog by remember { mutableStateOf(false) }
    var linearZoom by remember { mutableFloatStateOf(0f) }
    var pendingStorageAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(controller) {
        controller.events.collect { event ->
            when (event) {
                is CameraEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_SHORT).show()
                is CameraEvent.Error -> errorMessage = event.text
            }
        }
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            controller.startRecording(audioEnabled = true)
        } else {
            micDeniedDialog = true
        }
    }

    val storageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingStorageAction
        pendingStorageAction = null
        if (granted) {
            action?.invoke()
        } else {
            errorMessage = "未授予存储权限，无法保存照片或视频"
        }
    }

    fun startRecordFlow() {
        if (controller.state.value.isRecording) return
        if (!prefs.recordAudio) {
            controller.startRecording(audioEnabled = false)
            return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            controller.startRecording(audioEnabled = true)
        } else {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun canWriteStorage(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun runWithStoragePermission(action: () -> Unit) {
        if (canWriteStorage()) {
            action()
        } else {
            pendingStorageAction = action
            storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    fun onShutterClick() {
        val s = controller.state.value
        if (s.isRecording || s.isCapturingPhoto) return
        runWithStoragePermission { controller.takePhoto() }
    }

    fun onRecordClick() {
        val s = controller.state.value
        if (s.isCapturingPhoto) return
        if (s.isRecording) {
            controller.stopRecording()
            return
        }
        runWithStoragePermission { startRecordFlow() }
    }

    BackHandler(enabled = ui.isRecording) { showStopDialog = true }

    val currentPresetName = presets.firstOrNull { it.id == currentPresetId }?.name ?: "自定义预设"
    val recording = ui.isRecording
    val capturing = ui.isCapturingPhoto
    val canOpenOverlay = !recording && !capturing
    val showTorch = ui.hasFlash && ui.lensFacing == LensFacing.BACK

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Pinch-to-zoom over the live preview.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        linearZoom = (linearZoom + (zoom - 1f) * 1.5f).coerceIn(0f, 1f)
                        controller.setLinearZoom(linearZoom)
                    }
                }
        ) {
            CameraPreviewView(controller = controller, modifier = Modifier.fillMaxSize())
        }

        // Readability gradients.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(132.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(300.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))
                    )
                )
        )

        // Top bar.
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "赤曜相机", style = CrimsonType.Title, color = Color.White)
                Text(
                    text = currentPresetName,
                    style = CrimsonType.Label,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showTorch) {
                CameraTopChip(
                    label = if (ui.torchOn) "闪光灯 开" else "闪光灯",
                    active = ui.torchOn,
                    enabled = ui.isBound && canOpenOverlay,
                    onClick = { controller.toggleTorch() }
                )
            }
            Spacer(Modifier.width(8.dp))
            CameraTopChip(
                label = "设置",
                active = false,
                enabled = canOpenOverlay,
                onClick = onOpenSettings
            )
            Spacer(Modifier.width(8.dp))
            CameraTopChip(
                label = "调色",
                active = false,
                enabled = ui.isBound && canOpenOverlay,
                onClick = onOpenTune
            )
        }

        // Recording indicator.
        if (recording) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 68.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(CrimsonColors.Danger)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatElapsed(ui.recordingElapsedSeconds),
                    style = CrimsonType.Numeric,
                    color = Color.White
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "REC",
                    style = CrimsonType.Label,
                    color = Color.White.copy(alpha = 0.75f)
                )
            }
        }

        // Bind error / loading state.
        val bindError = ui.bindError
        if (bindError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SeverityCallout(text = bindError, tone = CalloutTone.DANGER)
                CrimsonButton(text = "重试", onClick = { controller.retryBinding() }, primary = true)
            }
        } else if (!ui.isBound) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = CrimsonColors.Accent,
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "正在启动相机…",
                    style = CrimsonType.Label,
                    color = CrimsonColors.TextPrimary
                )
            }
        }

        // Bottom controls.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                PresetRow(
                    presets = presets,
                    selectedId = currentPresetId,
                    onSelect = { preset ->
                        if (!recording && !capturing) onSelectPreset(preset)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (recording) {
                    // Lock preset switching while recording so the encoder keeps one look.
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    val lastPhoto = ui.lastPhoto
                    if (lastPhoto != null) {
                        val imageBitmap = remember(lastPhoto) { lastPhoto.asImageBitmap() }
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = "查看最近拍摄的照片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                                .clickable(enabled = !recording) { showPhotoPreview = true }
                        )
                    }
                }

                RecordButton(
                    recording = recording,
                    enabled = (ui.isBound && !capturing && ui.bindError == null) || recording,
                    onClick = { onRecordClick() }
                )
                Spacer(Modifier.width(12.dp))
                ShutterButton(
                    capturing = capturing,
                    enabled = ui.isBound && !recording && !capturing && ui.bindError == null,
                    onClick = { onShutterClick() }
                )
                Spacer(Modifier.width(12.dp))

                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    CameraSideButton(
                        label = "切换",
                        enabled = ui.isBound && !recording && !capturing && (ui.hasFrontCamera || ui.hasBackCamera),
                        onClick = { controller.switchCamera() }
                    )
                }
            }

            Text(
                text = when {
                    recording -> "录像中 · 轻点方形按钮停止"
                    capturing -> "正在处理照片…"
                    else -> "双指缩放变焦"
                },
                style = CrimsonType.Label,
                color = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
            )
        }
    }

    // Stop-recording confirmation when Back is pressed during a recording.
    if (showStopDialog) {
        CrimsonDialog(
            title = "停止录制？",
            message = "当前正在录像，停止后会保存已录制的视频。",
            confirmText = "停止并保存",
            dismissText = "继续录制",
            onConfirm = {
                showStopDialog = false
                controller.stopRecording()
            },
            onDismiss = { showStopDialog = false }
        )
    }

    // Microphone denied while audio recording is enabled: never silently drop audio.
    if (micDeniedDialog) {
        CrimsonDialog(
            title = "未授予麦克风权限",
            message = "未授予麦克风权限，将录制无声视频。",
            confirmText = "继续无声录制",
            dismissText = "取消",
            onConfirm = {
                micDeniedDialog = false
                controller.startRecording(audioEnabled = false)
            },
            onDismiss = { micDeniedDialog = false }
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

    if (showPhotoPreview) {
        val photo = ui.lastPhoto
        if (photo != null) {
            val imageBitmap = remember(photo) { photo.asImageBitmap() }
            PhotoPreviewDialog(
                imageBitmap = imageBitmap,
                onDismiss = { showPhotoPreview = false }
            )
        }
    }
}

@Composable
private fun CameraTopChip(
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (active) CrimsonColors.Accent.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.45f)
            )
            .border(
                1.dp,
                if (active) Color.White.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.35f),
                RoundedCornerShape(50)
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, style = CrimsonType.Label, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun CameraSideButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .border(1.dp, Color.White.copy(alpha = if (enabled) 0.55f else 0.2f), CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, style = CrimsonType.Label, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun ShutterButton(
    capturing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(76.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White.copy(alpha = 0.92f), CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled || capturing) 1f else 0.4f),
        contentAlignment = Alignment.Center
    ) {
        if (capturing) {
            CircularProgressIndicator(
                modifier = Modifier.size(30.dp),
                color = CrimsonColors.Accent,
                strokeWidth = 3.dp
            )
        } else {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(
                        if (enabled) CrimsonColors.Accent else CrimsonColors.Accent.copy(alpha = 0.45f)
                    )
            )
        }
    }
}

@Composable
private fun RecordButton(
    recording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .border(2.dp, Color.White.copy(alpha = if (enabled) 0.8f else 0.3f), CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center
    ) {
        if (recording) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(CrimsonColors.Danger)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(CrimsonColors.Danger)
            )
        }
    }
}

@Composable
private fun PhotoPreviewDialog(imageBitmap: ImageBitmap, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "最近拍摄的照片",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .clickable { onDismiss() }
            )
            CameraTopChip(
                label = "关闭",
                active = false,
                enabled = true,
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp)
            )
        }
    }
}

private fun formatElapsed(seconds: Long): String {
    val s = seconds.coerceAtLeast(0L)
    val m = s / 60L
    val r = s % 60L
    return String.format(Locale.US, "%02d:%02d", m, r)
}
