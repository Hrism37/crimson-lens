# Shizuku 配置（可选）

Shizuku 用于在不 Root 的情况下提供受系统限制的增强能力；**赤曜屏幕滤镜的基础功能（悬浮窗 + MediaProjection + OpenGL 滤镜）不依赖 Shizuku**。应用不会伪造 Shizuku 授权状态。

## 安装与启动 Shizuku

1. 从 [Shizuku 官方页面](https://shizuku.rikka.app/) 安装 Shizuku。
2. 通过以下任一方式启动 Shizuku 服务：
   - **ADB**：手机开启 USB 调试并连接电脑，在电脑执行 `adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh`（路径以 Shizuku 应用内提示为准）。
   - **无线调试**（Android 11+）：开发者选项 → 无线调试 → 按 Shizuku 应用内步骤配对并启动。
3. 保持 Shizuku 应用在前台运行，或按系统提示设置自启动。

## 授权本应用

1. 打开应用 → 设置（或首页）→「Shizuku 权限」。
2. 状态为「需要授权」时点击「请求 Shizuku 权限」，在 Shizuku 弹窗中允许。
3. 若被拒绝，状态显示「已拒绝」，可再次请求；若 Shizuku 未运行/未安装，状态如实显示，并给出操作提示文字。

## 应用内显示的状态

| 状态 | 含义 |
| --- | --- |
| 已授权 | `Shizuku.pingBinder()` 正常且权限已授予 |
| 需要授权 | Shizuku 在运行，但本应用尚未获得 `API_V23` 权限 |
| 未运行 | 未检测到 Shizuku 服务（binder 未就绪） |
| 未安装 / 不可用 | 未安装 Shizuku 或当前环境不支持 |
| 已拒绝 | 用户拒绝过授权请求 |

## 说明

- 权限声明：`moe.shizuku.manager.permission.API_V23`。
- 实现使用 `dev.rikka.shizuku:api:13.1.5` 与 `provider:13.1.5`，Manifest 中 `rikka.shizuku.ShizukuProvider` 已按官方要求声明。
- 授权状态改变（binder 到达 / 死亡、权限请求结果）会自动刷新界面状态。
- 当前版本中 Shizuku 仅用于状态显示与授权（按实际可用能力实现，未使用它绕过任何系统限制）；不申请多余权限。
