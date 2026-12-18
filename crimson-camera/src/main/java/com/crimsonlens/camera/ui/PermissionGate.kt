package com.crimsonlens.camera.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.crimsonlens.ui.components.CalloutTone
import com.crimsonlens.ui.components.CrimsonButton
import com.crimsonlens.ui.components.ScreenTitle
import com.crimsonlens.ui.components.SeverityCallout
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType

/**
 * Full-screen gate shown when the CAMERA permission has not been granted. Requests the permission
 * automatically on first appearance and, once the system dialog has been dismissed without a
 * grant, explains why the permission is needed and links to the app's system settings page.
 */
@Composable
fun PermissionGate(onGranted: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var requestedOnce by remember { mutableStateOf(false) }
    var showRationale by remember { mutableStateOf(granted) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        showRationale = !ok
    }

    // Pick up a grant made from the system settings screen.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                granted = now
                if (now) showRationale = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(granted) {
        if (granted) onGranted()
    }

    LaunchedEffect(Unit) {
        if (!granted && !requestedOnce) {
            requestedOnce = true
            launcher.launch(android.Manifest.permission.CAMERA)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CrimsonColors.Background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ScreenTitle(
            title = "需要相机权限",
            subtitle = "赤曜相机使用相机权限来显示实时取景画面、拍摄照片和录制视频。"
        )
        Spacer(Modifier.height(16.dp))
        if (showRationale) {
            SeverityCallout(
                text = "未授予相机权限，无法启动预览和拍摄。你可以在系统设置中为本应用开启相机权限。",
                tone = CalloutTone.WARN
            )
            Spacer(Modifier.height(12.dp))
        }
        Text(
            text = "所有画面均在本机处理，不会上传。",
            style = CrimsonType.Label,
            color = CrimsonColors.TextSecondary
        )
        Spacer(Modifier.height(24.dp))
        CrimsonButton(
            text = "去设置授权",
            onClick = {
                try {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                    context.startActivity(intent)
                } catch (_: Exception) {
                    showRationale = true
                }
            },
            primary = true
        )
        if (!showRationale) {
            Spacer(Modifier.height(12.dp))
            CrimsonButton(
                text = "重新请求权限",
                onClick = { launcher.launch(android.Manifest.permission.CAMERA) }
            )
        }
    }
}
