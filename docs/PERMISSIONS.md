# 权限说明

## 赤曜屏幕滤镜（`com.crimsonlens.screenfilter`）

| 权限 | 何时请求 | 用途 |
| --- | --- | --- |
| `android.permission.SYSTEM_ALERT_WINDOW` | 用户点击开始滤镜前，通过系统「显示在其他应用上层」设置页授权 | 添加全屏滤镜悬浮窗与悬浮控制条 |
| `android.permission.FOREGROUND_SERVICE` | Manifest 声明 | 前台服务运行屏幕滤镜 |
| `android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION` | Manifest 声明（Android 14+ 必需） | 前台服务类型 mediaProjection |
| `android.permission.POST_NOTIFICATIONS` | Android 13+ 首次启动或开始前 | 显示前台服务常驻通知与开机提示通知 |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Manifest 声明 | 开机后发送「点击启动屏幕滤镜」通知 |
| `moe.shizuku.manager.permission.API_V23` | 用户主动请求 Shizuku 授权 | 可选 Shizuku 授权 |

另外通过系统弹窗每次获取 **MediaProjection 屏幕捕获授权**（不是普通权限，退出即失效）。

## 赤曜相机（`com.crimsonlens.camera`）

| 权限 | 何时请求 | 用途 |
| --- | --- | --- |
| `android.permission.CAMERA` | 首次打开相机界面 | 相机预览、拍照、录像 |
| `android.permission.RECORD_AUDIO` | 开始录像且开启录音时 | 录制视频音轨（可在设置关闭录音，改为无声视频） |
| `android.permission.WRITE_EXTERNAL_STORAGE`（maxSdkVersion=28） | 仅 Android 8/9 保存照片 / 视频时 | 旧系统写入公共相册目录 |

Android 10+ 使用 MediaStore（`RELATIVE_PATH`）写入 `Pictures/CrimsonLens` 与 `Movies/CrimsonLens`，无需存储权限。

## 不申请的权限

两个应用均不申请无障碍服务、读取所有文件（MANAGE_EXTERNAL_STORAGE）、设备管理员、通讯录、位置、网络等与本功能无关的权限。没有网络访问权限，所有画面处理只在本机发生。
