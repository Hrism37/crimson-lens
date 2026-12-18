# 预设与曲线数据

所有预设参数均为 `ColorParams`（见 `shared-color-engine/src/main/java/com/crimsonlens/color/Presets.kt`）。两个应用使用同一份 `BuiltInPresets` 与同一算法；自定义预设通过 `PresetJson`（kotlinx.serialization）序列化后存在各自应用的私有文件 `crimson_presets.json`。

曲线用控制点表示：`(x, y)` 均在 0..1，x 为输入亮度，y 为输出亮度；插值为单调三次 Hermite（PCHIP），曲线点集始终经过 `(0,0)` 与 `(1,1)`。每条曲线用 `Curves.sanitize` 规范化（最多 17 点）。

## 处理管线

对每个像素（RGB 0..1）：

1. 红色保护蒙版 `redMask(r,g,b) = hueWeight × satWeight`：
   - `hueWeight = smoothstep(hueRange + hueTolerance, hueRange, 与 hueCenter 的环形色相距离)`
   - `satWeight = smoothstep(minSat × (1 − feather), minSat, HSV 饱和度)`
   - `redProtection.enabled = false` 时蒙版为 0，完全跳过红色保护。
2. 非红去饱和：`sat' = sat × (1 − (1 − mask) × nonRedDesaturation)`。
3. 红色强化：`sat'' = sat' × (1 + redBoost)`（限制在合法范围）后转回 RGB。
4. 先对各通道应用 R/G/B 曲线，再对结果应用主曲线（RGB 曲线）。
5. 与输入按 `intensity` 混合：`out = mix(input, filtered, clamp(intensity))`。

GPU 路径（相机预览、屏幕滤镜、照片 GPU 加速）将上述管线烘焙为 33×33×33 RGBA8 3D LUT（下标 `((b*N+g)*N+r)*4`），片段着色器只做一次三线性 LUT 采样，再按 `intensity` 混合；CPU 路径逐步执行同一公式（用于照片与测试）。

## 内置预设

| id | 名称 | 主曲线 (x,y) | R 曲线 | G 曲线 | B 曲线 | hueRange° / hueTol° | minSat | redBoost | nonRedDesat | feather |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `scarlet`（默认） | 赤曜 / Scarlet | (0,0)(0.25,0.22)(0.5,0.52)(0.75,0.79)(1,1) | (0,0)(0.3,0.31)(0.7,0.74)(1,1) | (0,0)(0.5,0.49)(1,1) | (0,0)(0.5,0.48)(1,1) | 32 / 24 | 0.30 | +0.25 | 0.90 | 0.25 |
| `crimson` | 猩红 / Crimson | (0,0)(0.15,0.09)(0.4,0.35)(0.7,0.76)(0.88,0.94)(1,1) | (0,0)(0.25,0.28)(0.6,0.72)(1,1) | (0,0)(0.5,0.46)(1,1) | (0,0)(0.5,0.46)(1,1) | 36 / 24 | 0.28 | +0.55 | 0.95 | 0.22 |
| `eclipse` | 蚀影 / Eclipse | (0,0)(0.25,0.18)(0.5,0.42)(0.75,0.68)(1,0.94) | (0,0)(0.5,0.44)(1,0.96) | (0,0)(0.5,0.48)(1,0.98) | (0,0)(0.35,0.41)(0.7,0.75)(1,1) | 40 / 28 | 0.32 | −0.35 | 0.92 | 0.30 |
| `silver` | 银盐 / Silver | (0,0)(0.25,0.24)(0.5,0.52)(0.75,0.78)(1,0.97) | (0,0)(0.5,0.49)(1,1) | (0,0)(0.5,0.50)(1,1) | (0,0)(0.5,0.50)(1,1) | 28 / 18 | 0.35 | +0.10 | 1.00 | 0.35 |

各预设均为 `hueCenterDeg = 0`、`enabled = true`、`intensity = 1.0`。

设计意图：
- **赤曜**：自然 S 曲线、清晰红色，作为默认。
- **猩红**：更深的阴影、更陡的主曲线与更强的红色增益。
- **蚀影**：压暗、偏冷，蓝通道抬升，暗部红色被克制（redBoost 为负）。
- **银盐**：柔和胶片感黑白，仅保留微弱红色。

## 自定义预设

- 在相机或屏幕滤镜的调色界面点击「保存为新预设」，输入名称即可保存为 `builtIn = false` 的自定义预设。
- 自定义预设保存在应用私有目录：`filesDir/crimson_presets.json`（JSON 数组，`encodePresets`）。
- 预设管理可删除自定义预设；内置预设不可删除。
- 两个应用各自维护预设文件，互不干扰；同一预设参数在两端算法结果一致。
- 相机「默认红色保护参数」设置仅影响进入调色界面时内置预设的初始红色保护参数，不修改内置预设定义本身。

## JSON 结构

```json
{
  "id": "custom-1",
  "name": "我的赤曜",
  "description": "用户自定义预设",
  "builtIn": false,
  "params": {
    "master": { "points": [ { "x": 0.0, "y": 0.0 }, { "x": 1.0, "y": 1.0 } ] },
    "red": { "points": [ { "x": 0.0, "y": 0.0 }, { "x": 1.0, "y": 1.0 } ] },
    "green": { "points": [ { "x": 0.0, "y": 0.0 }, { "x": 1.0, "y": 1.0 } ] },
    "blue": { "points": [ { "x": 0.0, "y": 0.0 }, { "x": 1.0, "y": 1.0 } ] },
    "redProtection": {
      "enabled": true, "hueCenterDeg": 0.0, "hueRangeDeg": 32.0, "hueToleranceDeg": 24.0,
      "minSaturation": 0.3, "redBoost": 0.25, "nonRedDesaturation": 0.9, "feather": 0.25
    },
    "intensity": 1.0
  }
}
```

解析使用 `ignoreUnknownKeys = true`、`encodeDefaults = true`；损坏 JSON 返回空列表 / null，不会崩溃。
