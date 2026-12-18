# CrimsonLens 赤曜影像 · 黑白红影像滤镜系统

两个独立安装的 Android 应用，共用同一套黑白红调色算法与曲线/预设/UI 代码：

| 应用 | 包名 | 说明 |
| --- | --- | --- |
| **赤曜屏幕滤镜** `screen-filter` | `com.crimsonlens.screenfilter` | 基于 MediaProjection + OpenGL ES 的全局黑白红屏幕滤镜，支持 Shizuku 状态/授权、悬浮控制条 |
| **赤曜相机** `crimson-camera` | `com.crimsonlens.camera` | 前后置相机实时黑白红预览，拍摄真实滤镜照片与真实滤镜视频，独立曲线调色与自定义预设 |

> 所有画面处理都在本机完成，不上传、不联网、不保存屏幕内容。没有静态图片伪装、没有写死的假状态。

## 功能概览

### 共同的曲线调色与红色保护
- 四条独立曲线：RGB 主曲线 + R / G / B 通道曲线；大尺寸近方形曲线编辑器（深色底、低对比网格、半透明 RGB 直方图、对角参考线、高对比当前曲线、可见控制点）。
- 控制点交互：点空白处添加、拖动、长按删除，端点固定，越界钳制；撤销 / 重做、重置、前后对比、保存为新预设。
- 红色保护（不只是 RGB 曲线）：保护开关、色相中心与范围、容差、最低饱和度、红色强化、非红去饱和、过渡羽化；色相按环形距离计算，覆盖橙红 / 紫红绕回；关闭后完全按 RGB 曲线处理全画面。
- 处理管线：输入色彩空间 → 红色蒙版 → 非红去饱和 → 主曲线 + R/G/B 曲线 → 输出；预览 / 照片 / 视频共用同一管线（GPU 通过 33³ 3D LUT 实现，与 CPU 路径使用同一算法生成）。
- 四个原创内置预设，曲线与红色保护参数各不相同：**赤曜 Scarlet**（默认）、**猩红 Crimson**、**蚀影 Eclipse**、**银盐 Silver**；所有预设可编辑、可另存为自定义预设。

### 赤曜屏幕滤镜
- MediaProjection 屏幕捕获 + 虚拟显示器 + EGL/GLES 渲染到全屏悬浮窗（OpenGL ES 处理，非逐像素 CPU）。
- 前台服务 + 常驻通知（暂停 / 继续 / 停止），支持暂停、继续、停止与屏幕旋转 / 分辨率变化重建。
- 低干扰悬浮控制条（可拖动、可折叠）：暂停 / 继续、停止、切换预设、显示帧率。
- Shizuku 状态显示与授权流程（可选增强，不伪造授权状态；未授权也能使用基础滤镜）。
- 开机提示启动（Android 14+ 每次启动捕获都必须由用户重新授权，所以开机只发通知提示启动）。
- 设置：默认预设、悬浮控制条开关与透明度、渲染分辨率、帧率统计、开机提示、权限入口。

### 赤曜相机
- CameraX 前后置相机；自建 EGL 管线：相机 OES 纹理 → 3D LUT 滤镜 → SurfaceView 预览。
- 实时预览 / 照片 / 视频共用当前预设与曲线（调色界面实时预览 + 实时直方图）。
- 照片：CameraX ImageCapture 内存捕获 → 旋转校正 → CPU/GPU 滤镜 → 保存到 `相册/Pictures/CrimsonLens`（JPEG 质量 90/95/100）。
- 视频：MediaRecorder Surface 输入 + EGL 滤镜渲染 → 真实滤镜 MP4，含麦克风 AAC 音频，保存到 `相册/Movies/CrimsonLens`；支持 720p/1080p、目标帧率 30/60fps（设备支持性检测）、录音开关。
- 设置：照片质量、视频分辨率 / 帧率、录音、默认滤镜、默认红色保护参数、预设管理、媒体存储位置、隐私说明。

## 项目结构

```
CrimsonLens/
├── shared-color-engine/   # 共用算法：曲线、红色保护、3D LUT、预设、直方图、GLES 渲染
├── shared-ui/             # 共用设计系统与曲线编辑器、调色界面（Compose）
├── screen-filter/         # 赤曜屏幕滤镜 App
├── crimson-camera/        # 赤曜相机 App
├── .github/workflows/     # GitHub Actions：测试 + 构建 + Release
├── signing/               # Release keystore（见下方安全说明）
├── scripts/upload_gh.py   # 通过 gh API 上传文件到 GitHub
├── docs/                  # 安装、Shizuku、权限、预设数据、测试与兼容性报告
└── ARCHITECTURE.md        # 模块契约与设计说明
```

## 云编译与打包（GitHub Actions）

本地不编译、不打包。每次推送到 `main` 触发 `.github/workflows/android.yml`：

1. JDK 17 + Gradle 8.14.3（AGP 8.13.2，Kotlin 2.2.21，compileSdk/targetSdk 36，minSdk 26）
2. `gradle :shared-color-engine:testDebugUnitTest`（曲线 / 色彩 / 预设单元测试）
3. `gradle :screen-filter:assembleRelease :crimson-camera:assembleRelease`
4. 产物上传为 Actions Artifact `crimson-lens-apks`：
   - `dist/crimson-screen-filter-1.0.0.apk`
   - `dist/crimson-camera-1.0.0.apk`
5. 推送 `v*` tag 时自动创建 GitHub Release 并附带两个 APK。

手动触发：仓库 **Actions → Android CI → Run workflow**。

## 安装

1. 从 [Releases](https://github.com/Hrism37/crimson-lens/releases) 或 Actions Artifact 下载两个 APK。
2. 分别安装（两个应用独立，可同时安装，包名不同）。
3. 首次打开按提示授予权限：
   - **赤曜屏幕滤镜**：悬浮窗权限 + 通知权限 + 屏幕捕获授权（每次启动需用户确认）；Shizuku 可选。
   - **赤曜相机**：相机权限；录像录音时请求麦克风权限；Android 8/9 保存照片需要存储写入权限。

## Shizuku 配置（可选）

1. 安装并启动 [Shizuku](https://shizuku.rikka.app/)（ADB 或无线调试方式）。
2. 在 Shizuku 应用中授权「赤曜屏幕滤镜」。
3. 回到应用首页 / 设置查看状态：`已授权 / 需要授权 / 未运行 / 未安装`。
4. 未安装或未启动 Shizuku 时，基础屏幕滤镜仍可用（悬浮窗 + MediaProjection）；Shizuku 状态不会伪造。

## 权限说明

| 应用 | 权限 | 用途 |
| --- | --- | --- |
| 赤曜屏幕滤镜 | `SYSTEM_ALERT_WINDOW` | 全屏滤镜悬浮窗与悬浮控制条 |
|  | `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PROJECTION` | 屏幕滤镜前台服务 |
|  | `POST_NOTIFICATIONS` | 前台服务常驻通知 |
|  | `RECEIVE_BOOT_COMPLETED` | 开机后发通知提示启动（不静默采集） |
|  | `moe.shizuku.manager.permission.API_V23` | 可选 Shizuku 授权 |
| 赤曜相机 | `CAMERA` | 相机预览与拍摄 |
|  | `RECORD_AUDIO` | 录像时录制声音（可关闭） |
|  | `WRITE_EXTERNAL_STORAGE`（≤ Android 9） | 旧系统保存照片/视频 |

不使用无障碍、文件管理、设备管理员等不必要权限。

## 已知限制与兼容性说明

- **DRM / 安全窗口**：受保护内容（如部分流媒体 DRM 视频、银行类安全窗口）在 MediaProjection 中会显示为黑色，这是 Android 平台限制，滤镜无法覆盖。
- **递归问题**：全屏滤镜悬浮窗使用 `FLAG_SECURE` 防止被再次捕获；该行为依赖设备实现，部分机型可能仍捕获到悬浮窗，导致递归画面，属于已知兼容性风险。
- **Android 14 / 15 / 16**：每次开始屏幕捕获都需要用户重新授权；前台服务类型受限，应用已按规范在前台服务中启动投影；更严格的系统策略下可能被拒绝并显示错误。
- **虚拟显示分辨率**：默认跟随当前屏幕分辨率（可通过设置降低比例以改善发热和帧率）。
- **相机**：GPU 预览 / 照片 / 视频共用同一管线；不同厂商相机 HDR / 美颜 / 多摄切换可能与滤镜叠加，兼容性按机型不同；录像帧率 60fps 仅在设备支持时可用。
- **无真机验证声明**：本项目在 GitHub Actions 云编译并通过单元测试，但本仓库开发环境没有 Android 真机，界面与实际设备兼容性（悬浮窗递归、Shizuku、相机方向、MediaRecorder 时间戳等）需在真机按 [`docs/TEST_REPORT.md`](docs/TEST_REPORT.md) 清单验证，未验证项不会伪造为通过。

## 预设与曲线数据

- 内置预设：`赤曜 Scarlet`、`猩红 Crimson`、`蚀影 Eclipse`、`银盐 Silver`（定义见 `shared-color-engine` 的 `BuiltInPresets`）。
- 自定义预设保存在应用私有存储 `crimson_presets.json`（通过 `PresetJson` 序列化）；两个应用各自独立存储，但同一 id / 名称的预设使用相同算法与参数。
- 详细参数表见 [`docs/PRESETS.md`](docs/PRESETS.md)。

## 安全说明（发布签名）

`signing/crimson-release.jks` 随开源仓库公开，仅用于让任何人都能复现签名一致的 Release APK；该密钥**不是机密**，正式商用或上架前请自行替换为你自己的私有 keystore，并妥善保管密码。

## 开发约定

- 禁止在本地运行 Gradle / 打包（无 Android SDK）；所有编译与测试由 GitHub Actions 完成。
- 推送文件使用 `gh api`（`scripts/upload_gh.py` 通过 Git Data API 上传，支持增删改并保留删除）。
- `ARCHITECTURE.md` 定义共享模块契约；两个 App 之间不共享运行状态，只共享算法、预设数据与 UI 代码。

## 文档

- [安装与使用](docs/INSTALL.md)
- [Shizuku 配置](docs/SHIZUKU.md)
- [权限说明](docs/PERMISSIONS.md)
- [预设与曲线数据](docs/PRESETS.md)
- [测试与兼容性报告](docs/TEST_REPORT.md)
