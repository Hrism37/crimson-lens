# 测试与兼容性报告

> 重要：本仓库的代码开发在无 Android SDK / 无真机的环境中完成，编译与单元测试在 GitHub Actions 上执行。以下「自动化验证」为 CI 实际结果；「真机验证」为需要在真实设备上执行的清单，当前仓库没有真机测试记录，未执行项不会被标记为通过。

## 1. 已执行的自动化验证（GitHub Actions）

CI 工作流 [`.github/workflows/android.yml`](../.github/workflows/android.yml) 每次推送 `main` 执行：

| 步骤 | 命令 | 结果 |
| --- | --- | --- |
| 单元测试 | `gradle :shared-color-engine:testDebugUnitTest` | ✅ 通过（Curves / ColorMath / Presets 共 50 个测试） |
| Release 构建 | `gradle :screen-filter:assembleRelease :crimson-camera:assembleRelease` | ✅ 通过 |
| 产物归档 | `crimson-lens-apks` Artifact | ✅ 已上传 `crimson-screen-filter-1.0.0.apk`、`crimson-camera-1.0.0.apk` |

最近一次成功构建：[run 50326425389](https://github.com/Hrism37/crimson-lens/actions/runs/50326425389)，提交 `262b9bc791acbcb99a50d13d5a897241f3b83be5`。  
此前两次构建分别修复了 `CurveEditState` 的 JVM 属性/方法签名冲突，以及 `SurfaceHolder.getSurfaceFrame()` 参数、`MediaProjection.createVirtualDisplay()` 参数顺序、`DisplayManager.DisplayListener` SAM 构造这三处编译错误。当前代码已通过编译与单元测试；尚未进行真机测试（见第 2 节）。

具体运行结果见仓库 Actions 页面：https://github.com/Hrism37/crimson-lens/actions

### 单元测试覆盖的算法点

- 曲线插值 `Curves.evaluate`：单调三次 Hermite、端点 (0,0)/(1,1)、越界钳制、`sample()` 首尾一致。
- 控制点操作：`addPoint` 上限 17 点、`removePoint` 不可删除端点、`movePoint` 内部点 x 不越邻点、端点 x 固定、`nearestIndex` 距离判断。
- 色相（0° 为红）：`circularHueDistanceDeg` 处理 0/360 绕回；`redMask` 在红 / 橙红 / 紫红 / 绿 / 蓝 / 灰 / 极暗像素上的行为；`feather=0` 和 `feather=1` 边界。
- 管线：`applyPipeline` 在 `redProtection.enabled=false` 时跳过红色保护只走曲线；`applyWithIntensity` 在 0 时为原图、1 时为完整效果。
- 3D LUT：33³×4 字节尺寸、下标 `((b*N+g)*N+r)*4`、四角与某些体素值符合管线。
- 预设：至少 4 个内置预设且各自曲线 / 参数确实不同；`PresetJson` 往返序列化一致、损坏 JSON 返回空。

## 2. 真机验证清单（待执行）

### 2.1 通用

- [ ] Android 16 / 17 系统（优先）与 Android 8~15 至少各一台
- [ ] 竖屏 / 横屏 / 平板 / 折叠屏切换无崩溃、预览比例正确
- [ ] 不同刷新率（60/90/120/144Hz）下滤镜帧率、发热、耗电
- [ ] 权限拒绝 / 撤销 / 重新授权路径
- [ ] 应用切后台 / 锁屏 / 通知栏操作后的服务与相机状态

### 2.2 赤曜屏幕滤镜

- [ ] 首次授权流程：悬浮窗 → 通知 → MediaProjection 同意 → 启动
- [ ] 拒绝屏幕捕获：不启动、不显示假运行状态
- [ ] 全屏滤镜覆盖桌面与普通应用；暂停 / 继续 / 停止
- [ ] 悬浮控制条拖动、折叠、透明度、切换预设、FPS 显示
- [ ] 旋转屏幕 / 分屏 / 分辨率变化后画面不拉伸
- [ ] DRM 视频 / 银行类安全窗口：如预期为黑色（已知平台限制）
- [ ] 递归检查：全屏悬浮窗不被捕获（若出现递归画面记录机型与系统版本）
- [ ] Shizuku 已安装未运行 / 需要授权 / 已授权 / 已拒绝各状态
- [ ] 开机提示启动通知
- [ ] 前台服务通知按钮与 Android 14+ 前台服务类型是否正确
- [ ] 长时间运行 10 分钟以上内存、温度、帧率稳定性
- [ ] 调色界面实时修改预设并保存后，运行中的滤镜实时应用新预设

### 2.3 赤曜相机

- [ ] 前后置相机预览方向、镜像、比例（竖屏 / 横屏）
- [ ] 拍摄照片：滤镜真实应用、方向正确、分辨率保持、保存到 `Pictures/CrimsonLens`
- [ ] 拍摄视频：滤镜真实应用（不是原片）、方向正确、音频同步、时长正确、保存到 `Movies/CrimsonLens`
- [ ] 720p / 1080p、30 / 60fps 选择与本机支持检测
- [ ] 关闭录音时录制无声视频；未授予麦克风权限时的录音提示流程
- [ ] 调色界面：点加控制点、拖动、长按删除、撤销 / 重做、重置、对比、保存与另存为新预设
- [ ] 编辑内置预设保存 → 生成新的自定义预设；编辑自定义预设保存 → 覆盖更新
- [ ] 实时直方图随相机画面变化
- [ ] 切换相机、退出重进、后台恢复不崩溃；录像中禁止切换相机 / 进入调色
- [ ] 长时间预览 / 录像发热与稳定性

## 3. 已知风险与未验证项（如实列出）

1. **屏幕滤镜递归**：用 `FLAG_SECURE` 悬浮窗避免被 MediaProjection 捕获，该行为依赖 ROM 实现；部分设备可能仍出现递归，需真机确认并记录机型。未验证。
2. **Shizuku**：当前仅做状态显示与权限请求，未在真机上验证授权流程与绑定/解绑监听；未验证。
3. **相机画面方向**：预览旋转公式（后摄 `sensor - display`、前摄 `sensor + display`）与 MediaRecorder Surface 输入的 `orientationHint` 需在真机横竖屏下验证；未验证。
4. **录像时间戳**：MediaRecorder Surface 输入使用 `System.nanoTime()` 作为 EGL 呈现时间，音画同步与厂商兼容性需真机验证；未验证。
5. **照片旋转**：使用 `ImageProxy.imageInfo.rotationDegrees` 旋转 Bitmap；需验证各旋转角度与前置相机。
6. **性能**：VirtualDisplay 原生分辨率 + GPU LUT 对高分辨率屏幕的帧率 / 温度未在真机量化；未验证。
7. **`MediaRecorder` API 差异**：Android 12+ 使用 `MediaRecorder(Context)`；Android 8/9 的存储写入路径（`WRITE_EXTERNAL_STORAGE` + 手动目录）需真机验证。
8. **Compose 界面**：所有界面代码仅通过编译检查，未做真机交互与视觉走查。

> 以上未验证项均在 README 的「已知限制」中同步说明，不在应用内显示虚假的“兼容/已连接/已生效”状态。
