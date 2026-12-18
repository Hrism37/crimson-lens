package com.crimsonlens.screen.ui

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.crimsonlens.ui.components.CalloutTone
import com.crimsonlens.ui.components.InfoCard
import com.crimsonlens.ui.components.SectionHeader
import com.crimsonlens.ui.components.SeverityCallout
import com.crimsonlens.ui.components.TopBar
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        TopBar(
            title = "关于与帮助",
            subtitle = "赤曜屏幕滤镜 · 版本 1.0.0",
            onBack = onBack
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp)
        ) {
            Spacer(Modifier.height(4.dp))

            SectionHeader("使用方法")
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoCard(Modifier.fillMaxWidth()) {
                    Step(1, "授予「显示在其他应用上层」（悬浮窗）权限。开始前必须授予，否则无法显示滤镜层。")
                    Step(2, "点击首页「开始滤镜」，在系统屏幕捕获弹窗中允许。Android 14 及以上每次开始都需要确认。")
                    Step(3, "滤镜实时作用于整个屏幕；可通过首页按钮或悬浮控制条暂停、恢复、切换预设、停止。")
                    Step(4, "在「调色」中调整曲线、红色保护与强度并实时预览，满意后保存为自定义预设，或在「预设」中设为默认。")
                    Step(5, "不需要时请停止滤镜：持续 GPU 逐帧处理会耗电、发热。")
                }
            }

            SectionHeader("Shizuku（可选）")
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoCard(Modifier.fillMaxWidth()) {
                    Bullet("Shizuku 是可选增强，基础屏幕滤镜只需要悬浮窗权限与系统屏幕捕获授权，不依赖 Shizuku。")
                    Bullet("安装 Shizuku 应用（Google Play 或官网发布页），通过 ADB 或无线调试方式启动 Shizuku 服务。")
                    Bullet("回到本应用，在首页或「设置」中点击「请求 Shizuku 权限」，并在 Shizuku 弹窗中允许。")
                    Bullet("若 Shizuku 未安装、未运行或授权被拒，本应用会如实显示对应状态，不会伪造已授权；基础滤镜仍可正常使用。")
                }
            }

            SectionHeader("已知限制与兼容性")
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoCard(Modifier.fillMaxWidth()) {
                    Bullet("受 DRM 保护的画面（部分流媒体/视频应用的安全窗口）在系统屏幕捕获中会显示为黑色，这是 Android 平台对安全层的限制，无法绕过。")
                    Bullet("全屏滤镜层使用 FLAG_SECURE，尽量避免被屏幕捕获再次录入而造成递归画面；该保护在部分设备/系统版本上可能不生效。如看到「屏幕套屏幕」的递归画面，请立即停止滤镜。")
                    Bullet("Android 14+ 每次开始屏幕捕获都需要用户在系统弹窗中同意；Android 15/16 对前台服务启动与媒体投影有更严格的限制。若启动失败，本应用会明确显示错误，不会假装运行。")
                    Bullet("开机提示不会自动开始捕获：即使在设置中开启「开机提示启动」，开机后也只是发出一条可点击的通知，Android 14+ 仍需你手动确认屏幕捕获。")
                    Bullet("全屏滤镜层不可触摸、不拦截点击；悬浮控制条只覆盖它自身所在的小区域。")
                    Bullet("锁屏界面、密码输入等安全界面不会被滤镜处理。")
                    Bullet("渲染在 GPU 上逐帧进行，持续运行会耗电和发热；分辨率越高、帧率越高，耗电越大。可在设置中降低渲染分辨率，或不用时停止滤镜。")
                }
            }

            SectionHeader("权限说明")
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoCard(Modifier.fillMaxWidth()) {
                    Bullet("悬浮窗（SYSTEM_ALERT_WINDOW）：显示全屏滤镜层与悬浮控制条。")
                    Bullet("前台服务 + 媒体投影（FOREGROUND_SERVICE、FOREGROUND_SERVICE_MEDIA_PROJECTION）：保持滤镜运行并捕获屏幕。")
                    Bullet("通知（POST_NOTIFICATIONS）：显示运行状态通知与开机提示。")
                    Bullet("开机启动（RECEIVE_BOOT_COMPLETED）：仅用于开机后发送提示通知，不会自动启动滤镜。")
                    Bullet("Shizuku（moe.shizuku.manager.permission.API_V23）：可选，仅用于读取 Shizuku 服务状态与申请授权。")
                }
            }

            SectionHeader("隐私")
            Column(Modifier.padding(horizontal = 16.dp)) {
                SeverityCallout(
                    text = "所有画面处理均在本机完成，滤镜不上传、不网络传输、不保存屏幕内容。",
                    tone = CalloutTone.GOOD
                )
                Spacer(Modifier.height(6.dp))
                InfoCard(Modifier.fillMaxWidth()) {
                    Bullet("应用不申请网络权限；屏幕捕获的帧只在 GPU 内存中处理并显示到本机悬浮层，不写入磁盘。")
                    Bullet("预设与设置保存在本机应用私有存储中，不会同步或分享。")
                }
            }

            Spacer(Modifier.height(16.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "赤曜屏幕滤镜 1.0.0",
                    style = CrimsonType.Label,
                    color = CrimsonColors.TextSecondary
                )
                Text(
                    text = "CrimsonLens · 黑白红影像滤镜系统",
                    style = CrimsonType.Label,
                    color = CrimsonColors.TextTertiary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Text(
            text = "$number.",
            style = CrimsonType.Label,
            color = CrimsonColors.Accent,
            modifier = Modifier.padding(end = 6.dp)
        )
        Text(
            text = text,
            style = CrimsonType.Label,
            color = CrimsonColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun Bullet(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Text(
            text = "·",
            style = CrimsonType.Label,
            color = CrimsonColors.TextSecondary,
            modifier = Modifier.padding(end = 6.dp)
        )
        Text(
            text = text,
            style = CrimsonType.Label,
            color = CrimsonColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}
