package com.crimsonlens.screen.ui

import androidx.compose.ui.graphics.Color
import com.crimsonlens.screen.ShizukuController.ShizukuState
import com.crimsonlens.ui.theme.CrimsonColors

/** Human readable, honest labels for the Shizuku status. */

fun ShizukuState.label(): String = when (this) {
    ShizukuState.NOT_INSTALLED -> "未安装"
    ShizukuState.NOT_RUNNING -> "未运行"
    ShizukuState.PERMISSION_NEEDED -> "需要授权"
    ShizukuState.AUTHORIZED -> "已授权"
    ShizukuState.DENIED -> "授权被拒绝"
    ShizukuState.UNAVAILABLE -> "不可用"
}

fun ShizukuState.dotColor(): Color = when (this) {
    ShizukuState.AUTHORIZED -> CrimsonColors.Good
    ShizukuState.NOT_RUNNING, ShizukuState.PERMISSION_NEEDED, ShizukuState.DENIED -> CrimsonColors.Warn
    ShizukuState.UNAVAILABLE -> CrimsonColors.Danger
    ShizukuState.NOT_INSTALLED -> CrimsonColors.TextTertiary
}

fun ShizukuState.detail(): String = when (this) {
    ShizukuState.NOT_INSTALLED ->
        "未检测到 Shizuku。Shizuku 是可选增强，不安装也可以使用基础屏幕滤镜。"
    ShizukuState.NOT_RUNNING ->
        "Shizuku 未运行：请先安装并启动 Shizuku（ADB 或无线调试方式），再回来授权。"
    ShizukuState.PERMISSION_NEEDED ->
        "Shizuku 服务已运行，但尚未授权本应用。请点击「请求 Shizuku 权限」并在 Shizuku 弹窗中允许。"
    ShizukuState.DENIED ->
        "上次 Shizuku 授权被拒绝。可再次点击「请求 Shizuku 权限」，或在 Shizuku 应用中重新授予。"
    ShizukuState.AUTHORIZED ->
        "Shizuku 已授权。Shizuku 为可选增强，基础屏幕滤镜不依赖它。"
    ShizukuState.UNAVAILABLE ->
        "Shizuku 版本过旧（需要 v11 及以上）或状态异常，请更新 Shizuku 后重试。"
}

/** True when asking Shizuku for the runtime permission makes sense right now. */
fun ShizukuState.canRequestPermission(): Boolean =
    this == ShizukuState.PERMISSION_NEEDED || this == ShizukuState.DENIED
