# CrimsonLens architecture & module contracts

Root Gradle project `CrimsonLens` (Kotlin + Jetpack Compose + Material 3, custom dark design system).
Modules:
- `shared-color-engine` — pure color math, curves, 3D LUT, presets, GLES helpers (namespace `com.crimsonlens.color`, GL helpers in `com.crimsonlens.color.gl`).
- `shared-ui` — Compose theme, design-system components, curve editor, `TuneScaffold` (namespace `com.crimsonlens.ui`).
- `screen-filter` — applicationId `com.crimsonlens.screenfilter`, namespace `com.crimsonlens.screen`.
- `crimson-camera` — applicationId `com.crimsonlens.camera`, namespace `com.crimsonlens.camera`.

Constraints:
- Do NOT run gradle/build/package locally (no Android SDK). Code is compiled by GitHub Actions.
- No KAPT, no Hilt, no Room. Keep dependencies to those declared in build.gradle.kts.
- No fake/mock functionality; every visible control must be wired to real code. Unsupported hardware options must be hidden/disabled.
- UI is dark: near-black background, graphite surfaces, cool white text, crimson accent, danger color distinct.
- Shared runtime state MUST NOT be shared between the two apps; only algorithms, presets data, and UI code are shared.

## shared-color-engine contract

```kotlin
package com.crimsonlens.color

@Serializable data class CurvePoint(val x: Float, val y: Float)
@Serializable data class CurveSpec(val points: List<CurvePoint>)
enum class CurveChannel(val label: String) { MASTER("RGB"), RED("R"), GREEN("G"), BLUE("B") }

@Serializable
data class RedProtectionParams(
    val enabled: Boolean = true,
    val hueCenterDeg: Float = 0f,
    val hueRangeDeg: Float = 32f,       // half-width of fully protected hue range (5..90)
    val hueToleranceDeg: Float = 24f,   // extra transition band outside hueRange (0..45)
    val minSaturation: Float = 0.30f,
    val redBoost: Float = 0.25f,        // -0.5..1.0, negative = restrained red
    val nonRedDesaturation: Float = 0.9f,// 0..1
    val feather: Float = 0.25f          // 0..1 transition feathering
)

@Serializable
data class ColorParams(
    val master: CurveSpec = Curves.linear(),
    val red: CurveSpec = Curves.linear(),
    val green: CurveSpec = Curves.linear(),
    val blue: CurveSpec = Curves.linear(),
    val redProtection: RedProtectionParams = RedProtectionParams(),
    val intensity: Float = 1f
)

@Serializable
data class Preset(
    val id: String,
    val name: String,
    val description: String,
    val params: ColorParams,
    val builtIn: Boolean = false
)

object Curves {
    const val MAX_POINTS = 17
    fun linear(): CurveSpec                                   // [(0,0),(1,1)]
    fun sanitize(spec: CurveSpec): CurveSpec                  // sorted, clamped 0..1, fixed endpoint x=0 and x=1, 2..MAX_POINTS points
    fun evaluate(spec: CurveSpec, x: Float): Float            // monotone cubic Hermite (PCHIP), result clamped 0..1
    fun sample(spec: CurveSpec, size: Int = 256): FloatArray  // size values for x = i/(size-1)
    fun addPoint(spec: CurveSpec, x: Float, y: Float): CurveSpec  // clamped; max MAX_POINTS; returns sanitized
    fun removePoint(spec: CurveSpec, index: Int): CurveSpec   // endpoints (0 and last) cannot be removed
    fun movePoint(spec: CurveSpec, index: Int, x: Float, y: Float): CurveSpec // endpoint x fixed; interior x constrained between neighbors
    fun nearestIndex(spec: CurveSpec, x: Float, y: Float): Int // Euclidean nearest in unit square
}

object ColorMath {
    fun clamp01(v: Float): Float
    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float // supports edge0 > edge1 (reversed)
    fun circularHueDistanceDeg(a: Float, b: Float): Float     // 0..180, handles wraparound 0/360
    fun redMask(r: Float, g: Float, b: Float, p: RedProtectionParams): Float // 0..1; 0 when !p.enabled
    fun applyPipeline(r: Float, g: Float, b: Float, params: ColorParams): FloatArray // 3 floats; includes red protection + curves, NOT intensity blend
    fun applyWithIntensity(r: Float, g: Float, b: Float, params: ColorParams, intensity: Float): FloatArray
}

object LutBuilder {
    const val LUT_SIZE = 33
    fun build(params: ColorParams): ByteArray // LUT_SIZE^3 * 4 RGBA8; index = ((b*N + g)*N + r)*4; no intensity; includes red protection + curves
}

object BuiltInPresets {
    const val DEFAULT_ID = "scarlet"
    val all: List<Preset>       // scarlet, crimson, eclipse, silver — genuinely different curves & red protection params
    val default: Preset
    fun byId(id: String): Preset
}

object PresetJson {
    fun encodePresets(presets: List<Preset>): String
    fun decodePresets(json: String): List<Preset>  // returns empty list on malformed input
    fun encodePreset(preset: Preset): String
    fun decodePreset(json: String): Preset?
}

class PresetRepository(context: Context, fileName: String = "crimson_presets.json") {
    fun loadAll(): List<Preset>            // built-ins + stored custom
    fun saveCustom(preset: Preset): Boolean // stores with builtIn=false
    fun deleteCustom(id: String): Boolean
    fun newCustomId(): String
}

class Histogram(val r: FloatArray, val g: FloatArray, val b: FloatArray, val luma: FloatArray) {
    companion object { const val BINS = 64; fun empty(): Histogram } // arrays length BINS, normalized so max == 1
    fun dataFor(channel: CurveChannel): FloatArray
}

object HistogramBuilder {
    fun fromBitmap(bitmap: Bitmap): Histogram
    fun fromArgbPixels(pixels: IntArray): Histogram
}

object BitmapColorFilter {
    fun applyCpu(src: Bitmap, params: ColorParams, intensity: Float, maxDimension: Int = 720): Bitmap
    fun applyGpu(src: Bitmap, params: ColorParams, intensity: Float, lut: ByteArray = LutBuilder.build(params)): Bitmap
}
```

### GL helpers (`com.crimsonlens.color.gl`, GLES 3.0)
```kotlin
class EglCore {
    fun init(): Boolean
    fun isInitialized(): Boolean
    fun createWindowSurface(surface: Surface): EGLSurface
    fun createPbufferSurface(width: Int, height: Int): EGLSurface
    fun makeCurrent(surface: EGLSurface): Boolean
    fun setPresentationTimeNanos(surface: EGLSurface, nanos: Long)
    fun swapBuffers(surface: EGLSurface): Boolean
    fun releaseSurface(surface: EGLSurface)
    fun release()
}

enum class CropMode { FILL, FIT }

class LiveFrameFilter {
    fun init(): Boolean
    fun createInputOesTexture(): Int
    fun createLutTexture(): Int
    fun uploadLut(lutTexId: Int, lut: ByteArray, size: Int = LutBuilder.LUT_SIZE)
    fun drawOesToCurrentTarget(texId: Int, lutTexId: Int, texMatrix: FloatArray, intensity: Float,
        viewportW: Int, viewportH: Int, frameW: Int, frameH: Int, rotationDeg: Int = 0,
        mirrorX: Boolean = false, cropMode: CropMode = CropMode.FILL)
    fun draw2dToCurrentTarget(texId: Int, lutTexId: Int, texMatrix: FloatArray, intensity: Float,
        viewportW: Int, viewportH: Int, frameW: Int, frameH: Int, rotationDeg: Int = 0,
        mirrorX: Boolean = false, cropMode: CropMode = CropMode.FILL)
    fun release()
}
```
- `LiveFrameFilter.draw*` assumes an EGL context current on the calling thread and a current surface whose size is given.
- Shader pipeline: premultiplied/unpremultiplied handling; sample the 3D LUT (GL_RGBA8 3D texture, linear filter, clamp); output `mix(input, lut(input), clamp(intensity))`.
- OES shader uses `#extension GL_OES_EGL_image_external_essl3 : require` and `samplerExternalOES`.
- `rotationDeg` is applied in GL on top of the SurfaceTexture matrix; `mirrorX` flips horizontally; `CropMode.FILL` center-crops to fill viewport, `FIT` letterboxes.

## shared-ui contract

Theme & helpers (`com.crimsonlens.ui.theme`):
```kotlin
object CrimsonColors { Background, Surface, SurfaceAlt, SurfaceHigh, Outline, OutlineSoft,
    TextPrimary, TextSecondary, TextTertiary, Accent, AccentMuted, OnAccent, Danger, Good, Warn : Color }
object CrimsonType { Display, Title, Section, Body, Label, Numeric, Mono : TextStyle }
@Composable fun CrimsonTheme(content: @Composable () -> Unit)
```
Components (`com.crimsonlens.ui.components`):
```kotlin
fun formatPercent(value: Float, digits: Int = 0): String
fun formatSigned(value: Float, digits: Int = 2): String
enum class CalloutTone { INFO, GOOD, WARN, DANGER }
@Composable fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier)
@Composable fun TopBar(title: String, onBack: (() -> Unit)? = null, subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {}, modifier: Modifier = Modifier)
@Composable fun SectionHeader(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null)
@Composable fun CrimsonSlider(value: Float, onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, enabled: Boolean = true,
    accent: Color = CrimsonColors.Accent, onValueChangeFinished: (() -> Unit)? = null)
@Composable fun LabeledSlider(label: String, value: Float, onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier,
    valueText: (Float) -> String = { formatPercent(it) }, enabled: Boolean = true,
    accent: Color = CrimsonColors.Accent, onValueChangeFinished: (() -> Unit)? = null)
@Composable fun CrimsonButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    primary: Boolean = false, danger: Boolean = false, enabled: Boolean = true)
@Composable fun CrimsonIconButton(contentDescription: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit)
@Composable fun CrimsonSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true)
@Composable fun StatusDot(color: Color, label: String, modifier: Modifier = Modifier)
@Composable fun SettingRow(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier)
@Composable fun InfoCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit)
@Composable fun PresetCard(preset: Preset, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier)
@Composable fun PresetRow(presets: List<Preset>, selectedId: String, onSelect: (Preset) -> Unit, modifier: Modifier = Modifier)
@Composable fun CrimsonDialog(title: String, message: String, confirmText: String = "确定",
    dismissText: String = "取消", onConfirm: () -> Unit, onDismiss: () -> Unit, destructive: Boolean = false)
@Composable fun TextInputDialog(title: String, initialText: String = "", label: String = "名称",
    confirmText: String = "确定", onConfirm: (String) -> Unit, onDismiss: () -> Unit)
@Composable fun SeverityCallout(text: String, tone: CalloutTone, modifier: Modifier = Modifier)
```
Tune (`com.crimsonlens.ui.tune`):
```kotlin
class CurveEditState(initial: ColorParams) {
    var params: ColorParams; var channel: CurveChannel
    val canUndo: Boolean; val canRedo: Boolean; val dirty: Boolean
    fun load(params: ColorParams); fun setChannel(channel: CurveChannel)
    fun updateCurveLive(spec: CurveSpec); fun updateRedProtectionLive(p: RedProtectionParams)
    fun setIntensityLive(v: Float); fun commit(); fun undo(); fun redo(); fun reset(); fun markSaved()
}
@Composable fun CurveChannelTabs(selected: CurveChannel, onSelect: (CurveChannel) -> Unit, modifier: Modifier = Modifier)
@Composable fun CurveEditor(curve: CurveSpec, channel: CurveChannel, histogram: Histogram?,
    onCurveChange: (CurveSpec) -> Unit, onEditCommit: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true)
@Composable fun TuneScaffold(presetName: String, state: CurveEditState, histogram: Histogram?,
    presets: List<Preset>, currentPresetId: String, onBack: () -> Unit, onSave: () -> Unit,
    onSaveAsNew: (String) -> Unit, onSelectPreset: (Preset) -> Unit,
    compareActive: Boolean, onCompareToggle: (Boolean) -> Unit,
    preview: @Composable (Modifier, Boolean) -> Unit, modifier: Modifier = Modifier,
    presetsUnavailable: Boolean = false)
```

## App contracts

### screen-filter (package `com.crimsonlens.screen`)
Structure: `MainActivity` (Compose nav: Home/Preset/Settings/About), `ServiceController` (singleton object holding app-wide `ScreenFilterUiState`: running, paused, error, lastFrameStats; service updates it via StateFlow), `ScreenFilterService` (foreground service, MediaProjection + VirtualDisplay + EglCore + LiveFrameFilter + overlay View), `OverlayController` / `OverlayView` (full-screen TYPE_APPLICATION_OVERLAY added via WindowManager; receives filtered output Surface via a SurfaceView? — SEE BELOW), `ShizukuController` (binder status, request/ensure permission, `IPhoneWindowManager` / window settings on newer Shizuku), `Prefs` (SharedPreferences), `BootReceiver`, `OverlayGeometry` (window manager layout params), `ScreenFilterEngine` (OpenGL renderer: VirtualDisplay surface → SurfaceTexture → filter → overlay Surface).
Important feasibility design (documented, not faked): MediaProjection captures the screen INCLUDING the app's own overlay → recursion. Mitigation used: on API 34+ use `MediaProjectionConfig.createConfigForUserConsent...`? No — real mitigation: overlay window added with `FLAG_NOT_TOUCHABLE` renders the filtered frame; recursion is avoided as follows: the VirtualDisplay surface is an ImageReader/Surface from a dedicated Surface with `setSecure(true)` NOT possible for VirtualDisplay. Actual practical approach widely used: render filtered output to an overlay `SurfaceView`; the captured stream includes the overlay → recursion. To break it we add the overlay's SurfaceView with `setSecure(true)`? Not allowed for virtual display content. Provide a "recursion guard": when the virtual display captures frames, the overlay's SurfaceView is temporarily set invisible? That shows black flashes. The accepted design (and what many shader apps do): capture the display via VirtualDisplay with `flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`, render to a SurfaceTexture, but hide the overlay from capture by using `SurfaceView` in a separate window with `WindowManager.LayoutParams.FLAG_SECURE`? FLAG_SECURE prevents screen capture of that window — yes, FLAG_SECURE on the overlay window prevents MediaProjection from capturing it (on most devices), so the captured stream contains only underlying content, and the filtered output drawn in the secure overlay is not re-captured. Mention: on devices where FLAG_SECURE doesn't exclude from MediaProjection, fall back to capture-exclude hint / warning; provide "隐藏悬浮层" in overlay. Must not claim guaranteed. Implement overlay with FLAG_SECURE + FLAG_NOT_TOUCHABLE (+ NOT_FOCUSABLE, LAYOUT_IN_SCREEN, NO_LIMITS). Additionally the overlay SurfaceView should use setZOrderMediaOverlay(false) and be placed via WindowManager full-screen.
Screen capture flow: MediaProjectionManager.createScreenCaptureIntent() → activity result → ScreenFilterService.start with resultCode/data → service calls startForeground with FGS type mediaProjection before getMediaProjection → VirtualDisplay (displayMetrics width/height/density, flags AUTO_MIRROR) with surface from an `ImageReader`-less approach: create a `SurfaceTexture` backed by an offscreen EGL pbuffer? Simplest GL pipeline: EglCore pbuffer context on render thread; create SurfaceTexture(texId) with `detachFromGLContext` + `attachToGLContext`? Use SurfaceTexture(texId) on the GL context directly (must be current); `Surface(surfaceTexture)`; VirtualDisplay output = that Surface. Each frame: updateTexImage, drawOesToCurrentTarget into an EGLSurface window created from the overlay's SurfaceView Surface via EglCore.createWindowSurface(overlaySurface), swapBuffers. Render thread with Choreographer or onFrameAvailable → requestRender. Frame pacing: render on frame available signal (or 60fps Choreographer if no signal). Handle display rotation/resolution changes (onDisplayChanged / onConfigurationChanged → recreate VirtualDisplay/surface). Pause/resume: pause = stop rendering and clear overlay (or draw last frame), resume = continue; stop = stopForeground + release virtual display/projection/Egl/overlay. Error paths: user denies capture, Shizuku not authorized (effect still works without Shizuku if overlay permission granted; Shizuku is optional enhancement for injecting overlay into other users/secure windows? Honestly: overlay via SYSTEM_ALERT_WINDOW works without Shizuku on normal devices; with Shizuku we can try to add overlay with trusted/private flags or keep service alive / detect DRM. Design: base effect requires overlay permission + MediaProjection consent; Shizuku optional for (a) starting overlay from background/keeping process, (b) querying display info. Home screen shows Shizuku status + "授权 Shizuku" button (Shizuku.requestPermission(REQUEST_CODE)), "检测权限" state machine: NOT_RUNNING / PERMISSION_NEEDED / AUTHORIZED / DENIED / UNAVAILABLE; also provide Shizuku "Authorize via ADB" hint text only when not available. Shizuku provider + api dependency already in manifest/build; use rikka.shizuku.Shizuku.addRequestPermissionResultListener and Shizuku.addBinderReceivedListener/DeadListener, Shizuku.pingBinder(), Shizuku.checkSelfPermission(), Shizuku.shouldShowRequestPermissionRationale().
Overlay control: small floating control window (draggable, touchable) with pause/resume toggle, stop button, preset previous/next or current preset name, collapse; separate WindowManager.LayoutParams TYPE_APPLICATION_OVERLAY small window. "低干扰" style: 48dp circular dark pill, semi-transparent, auto fade opacity? Keep simple draggable orbital pill with three actions and collapse to a tiny dot. Overlay settings in Prefs: enabled, opacity, corner position, showOnFirstStart. The overlay must survive activity finish.
ScreenFilterUiState fields (in ServiceController): isRunning, isPaused, error: String?, captureAllowed? etc; MainActivity collects state to render buttons (Start/Stop/Pause) and status. Start flow in UI: check overlay permission (Settings.ACTION_MANAGE_OVERLAY_PERMISSION) and notification permission (POST_NOTIFICATIONS on 33+); click "开始滤镜" → launch MediaProjection consent → on RESULT_OK start service via ContextCompat.startForegroundService; handle SecurityException/FGS restrictions (Android 14 requires projection consent per session; startForeground before getMediaProjection). On API 34+, MediaProjection.Callback#onStop handles user stopping capture → service stops cleanly. Also `MediaProjection` requires registering Callback before createVirtualDisplay.
Preset selection: PresetRepository; preset screen shows list with preset cards + preset detail with curves? Provide PresetScreen with PresetRow + detail info of params (curve mini previews? use simple description + red protection summary + "设为默认" + custom presets can be deleted). Also a full curve "调色" screen? Screen app could include Curve tuning too using TuneScaffold with preview = live-ish preview? Simpler: preset detail screen shows curves visualization (non-editable) and red-protection values; editing is camera's job? Requirement applies globally to apps ("曲线调色界面" per the two apps' features). Screen app should have a "调色" / preset editor too: use TuneScaffold with preview showing a static test image rendered through BitmapColorFilter (gradient + color swatches) — this is a real preview of the preset on a test chart, and saved presets become available to the screen filter live (service reads selected preset when starting / live update via ServiceController.updatePreset?). To scope work: include TuneScreen in screen app with generated test chart Bitmap preview (GPU/Cpu filtered via BitmapColorFilter.applyGpu or applyCpu) and histogram from the same chart; saving updates repository and if service running, service applies new params (pass current params via ServiceController with @Volatile + StateFlow; render thread reads latest preset params and rebuilds LUT when changed). This satisfies "调色界面" in both apps and makes controls real.
Settings screen: boot-start switch (BootReceiver checks pref & overlay permission & notification; can't get MediaProjection consent at boot on 34+, so boot-start only auto-starts service? honest: on boot cannot start without capture consent on Android 14+; implement boot-start as: when enabled, BootReceiver starts a foreground "ready" notification prompting to open app & start? Simpler honest: boot start option is available only when user enables; BootReceiver checks isEnabled and starts service only if it can (it can't capture without consent) → instead launch MainActivity from boot? Background activity start restricted. Implement: on boot, if enabled, post a notification "点击启动屏幕滤镜" via NotificationManager (channel), tapping opens MainActivity. Document this limitation. Actually requirement says "开机自动启动（仅在系统允许且用户明确开启时）" — this implementation is honest: notification to start. Show info text in settings.)
Performance: render at display native resolution capped at e.g. 1080p? Use display resolution; FPS counter shown in overlay control? Optional; include a "性能/质量" setting: renderScale (1.0/0.75/0.5) affecting VirtualDisplay size. Include simple perf stats in settings/home (fps, frame ms) from render thread.
About/help screen: explain setup steps, Shizuku, DRM/secure-window limitation (DRM-protected video/secure windows may show black), constraints (no touch through the overlay if touchable control overlay covers small area only), privacy.

### crimson-camera (package `com.crimsonlens.camera`)
CameraX 1.5.3 with `Preview`, `ImageCapture`, `VideoCapture` (Recorder), `CameraSelector` front/back switching; in-app GL preview pipeline using `PreviewView`? To apply real-time filter: use `CameraX Preview` with a custom `Preview.SurfaceProvider` receiving a `Surface` → EGL: create Preview's Surface from `SurfaceTexture` on our EGL context → `setOnFrameAvailableListener` → updateTexImage → LiveFrameFilter.drawOesToCurrentTarget to an overlay SurfaceView's EGL window surface (or `TextureView`? Use `SurfaceView` overlay with our own EGL window). Simplest robust: Composur `AndroidView` with `SurfaceView`; get its `SurfaceHolder` `surfaceCreated` → EglCore.createWindowSurface(holder.surface); CameraX Preview.setSurfaceProvider { request -> request.provideSurface(previewSurfaceTextureSurface, executor) { } } where previewSurface is Surface from SurfaceTexture(OES texId). Render thread draws each frame to the window surface with rotation/mirror/crop. Note: `provideSurface(surface, executor, resultListener)` in CameraX 1.5.3 signature? `SurfaceRequest.provideSurface(Surface, Executor, Consumer<SurfaceRequest.Result>)`. Use `request.getResolution()` for frame dimensions.
Photo capture: ImageCapture.takePicture with OutputFileOptions(MediaStore) (JPEG) → then post-process file: decode bitmap with BitmapFactory (respect EXIF rotation via ExifInterface? add dependency? apache commons? Use `BitmapFactory` + ExifInterface from androidx.exifinterface:exifinterface:1.4.1 — need to add dependency to crimson-camera build.gradle; or handle rotation by reading `ExifInterface` requires dependency. Simpler: ImageCapture with `setTargetRotation` handles rotation in JPEG EXIF; when decoding with BitmapFactory it doesn't rotate. So add `androidx.exifinterface:exifinterface:1.4.1` dependency in crimson-camera build.gradle and rotate bitmap accordingly, then apply `BitmapColorFilter.applyCpu(bitmap, params, intensity, maxDimension = 4096 or original size? maxDimension param spreads downscale if larger; pass maxDimension = max(w,h) to keep size)` then save JPEG to MediaStore Pictures/CrimsonLens with quality setting, and delete original temp file. Report result to UI (capture in progress state, thumbnail preview of last photo in UI via state). Alternatively use CameraX `ImageCapture` In-memory capture (takePicture(executor, OnImageCapturedCallback)) → bitmap available in memory (JPEG byte array) → decode+rotate+filter+save. Use in-memory: `imageCapture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() { onCaptureSuccess(imageProxy) { val buffer = imageProxy.planes[0].buffer; bytes... ; imageProxy.close() } })`; this avoids temp files. Need rotation: imageProxy.imageInfo.rotationDegrees? CameraX ImageProxy has `imageInfo.rotationDegrees`. Rotate bitmap accordingly (`Matrix.postRotate`) before filtering. Check `takePicture` overload exists in CameraX 1.5 (yes OnImageCapturedCallback).
Video capture: CameraX `VideoCapture` + `Recorder` (VideoCapture.Builder(recorder).setVideoFrameRate / setQualitySelector). To record filtered video: Use CameraX `VideoCapture` with `Recorder` to write MP4 to MediaStore → CameraX records unfiltered frames. To apply filter truly, need GL + MediaCodec encoder with `EGL_RECORDABLE_ANDROID` surface input: create encoder input Surface → EglCore.createWindowSurface(encoderSurface) (EglCore requests RECORDABLE_ANDROID) → drawOes filtered to encoder surface each frame + `setPresentationTimeNanos` + swapBuffers; audio via MediaRecorder/AudioRecord? Building full muxer (MediaMuxer) with audio (AudioRecord + AAC encoder) is significant. Alternative CameraX VideoCapture with `VideoCapture.Builder.setMirrorMode`... CameraX doesn't provide a filter hook for VideoCapture output Surface. Options: (A) Record video via CameraX Recorder to unfiltered temp MP4, then transcode with MediaCodec decoder→GL filter→encoder + mux original audio track (copy audio from temp via MediaExtractor/MediaMuxer) into final filtered MP4. If audio track copy possible: MediaExtractor reads both video & audio tracks; muxer adds audio track from extractor samples unchanged and video samples filtered re-encoded with new format. Sync timestamps: use video samples PTS from extractor, audio from extractor; works if both copied start at 0 with consistent timestamps (should). Transcode progress UI + cancel. This is simpler to implement reliably than live GL encoding with AudioRecord, but needs decode→GL→encode pipeline: MediaCodec decoder (video) outputs to Surface? To filter decoder output: decode to `SurfaceTexture` input? Configure decoder with output Surface = Surface from SurfaceTexture(OES) in our EGL context; then render OES→filter→encoder input window EGL surface; encoder output ByteBuffer → MediaMuxer. Synchronize with presentation times from extractor samples (`extractor.getSampleTime()`), feed encoder via EGL presentation time then drain encoded frames. Complex but doable (~300 lines) + muxing audio copy. Alternative capture directly: Live camera pipeline already renders filtered frames to preview window surface; add encoder Surface and render same draw call to both; audio via MediaRecorder? Can't mux raw audio without encoder... Use MediaRecorder with `setVideoSource(Surface)`? MediaRecorder can take a persistent Surface and mux audio itself: create MediaRecorder configured with audio source MIC, output MP4 to file descriptor (MediaStore), `prepare()`, then `getSurface()` → EglCore.createWindowSurface(recorder.surface) → our render thread draws filtered camera frames into recorder surface with presentation times. This avoids manual muxing entirely! Set video source to SURFACE: `MediaRecorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)`, `setOutputFormat(MPEG_4)`, `setVideoEncoder(H264)`, `setVideoSize`, `setVideoFrameRate(30)`, `setVideoEncodingBitRate`, audio source MIC, audio encoder AAC, output file. Then pass Surface from `recorder.surface`. This is the classic approach and works on API 26+; Camera2 still controls camera via CameraX Preview/ImageCapture, so while recording we can draw filtered frames into recorder surface from same OES texture (but camera preview surface provider provides frames at one resolution; MediaRecorder expects frames rendered to its Surface at set video size; EGL window surface for MediaRecorder surface gives buffer size = recorder video size? We can query via eglQuerySurface EGLEGL_WIDTH/HEIGHT; use setVideoSize = preview resolution e.g. 1280x720 chosen from preview request resolution; LiveFrameFilter draw handles viewport size from EGL). Timeline sync handled by EGL presentation timestamps: use `SurfaceTexture.getTimestamp()` from camera frames (ns) for setPresentationTimeNanos? MediaRecorder expects realtime nano timestamps? For MediaRecorder surface input, presentation timestamps should be in nanoseconds (system monotonic) — using frame timestamp from SurfaceTexture (which is camera sensor time maybe from different timebase) — safer to use System.nanoTime() at draw time. Audio timestamps handled by MediaRecorder's MIC source; A/V sync is approximate but usually OK with System.nanoTime. Start/stop recording: for MediaRecorder with surface input, must start recorder before first frame drawn; our render loop draws to preview and recorder surfaces when recording.
Concern: camera frames from SurfaceTexture have fixed resolution; EGL window surface created from MediaRecorder surface — size as configured in recorder setVideoSize (e.g. 1080x1920 or 1920x1080 matching orientation; setVideoSize expects encoded size and orientation can be set with setOrientationHint(90)). Set orientation hint based on device orientation at start.
Front camera mirror: preview mirrored when front, but recorded video for front camera typically un-mirrored (or mirrored?). Choose preview mirror for front, recorded non-mirrored, documented. Photo also non-mirrored (EXIF rotation applied). Good.
Audio permission: RECORD_AUDIO runtime permission (manifest already has). Settings has "录像时录音" toggle (default true) → if disabled, MediaRecorder without audio; if audio enabled but permission missing, request permission when starting video; honest UI.
Photo/video quality settings: Prefs: photoQuality (JPEG quality 90/95/100 or "高"), videoResolution (1080p/720p), videoFps (30/60 if supported by camera? MediaRecorder setVideoFrameRate from setting; if camera doesn't support, it may fail → catch & report; also determine supported sizes via CameraCharacteristics/StreamConfigurationMap to pick safe size; or use preview resolution from SurfaceRequest (CameraX selects). Use CameraX ImageAnalysis? Not needed. Choose video size: query `context.getSystemService(CameraManager)` for camera id (front/back), StreamConfigurationMap.getOutputSizes(MediaRecorder::class.java) sorted choose closest to target; set recorder.setVideoSize(w,h) (and orientation hint). Frame rate: use CameraX Preview frame rate? CameraX doesn't let set preview fps easily; MediaRecorder.setVideoFrameRate sets encoder frame rate; camera preview may output 30fps default. Setting 60 would duplicate frames; honest approach: remove 60fps option unless camera supports; simpler: videoFps options 30 only? Requirement says "视频分辨率 / 帧率"; offer 30fps and 60fps where camera supports `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES` contains 60 — but CameraX preview stream fps is chosen by CameraX (default 30). To keep honest without deep Camera2: implement frame-rate setting as "目标编码帧率" 30/60 with note "实际预览帧率由 CameraX 决定"; better: use Camera2 directly? Too much. Decide: provide videoFps 30/60 selection with note in UI; set MediaRecorder.setVideoFrameRate accordingly, and camera output via CameraX likely 30 so effective content 30. That's questionable honesty. Alternative: drop fps selection, show "录像帧率：由设备/预览流决定（通常 30fps）" info row + no control. Requirement "高分辨率 / 帧率" listed among video functions... Could implement using Camera2 to control fps? Adding CameraX-only, I'd include "帧率 30 / 60（需要设备支持，否则自动回退 30）" and detect support via CameraCharacteristics AE FPS ranges; when 60 selected but unsupported, show disabled option with subtitle "本机不支持 60fps". CameraX still 30 though. Hmm. Let me allow 30/60 with honest caption: "编码帧率上限；实际采集帧率取决于设备". Keep.
Switch camera: stop recording/clear pipeline, rebind Preview+ImageCapture with other selector. Torch (flash) toggle? Optional; can include torch on back camera via CameraControl.enableTorch if hasFlashUnit. Not required; skip or include simple button. Keep required features solid.
UI screens: CameraScreen (preview overlay via SurfaceView in AndroidView, right/bottom controls: preset row horizontal, touch shutter button, record button, switch camera, gallery/last thumbnail?, preset name; tune button opens TuneScreen; settings icon), TuneScreen using TuneScaffold with preview = live camera preview (same SurfaceView host!) — tricky: SurfaceView can't be shared across two composition locations while switching screens; simpler: TuneScreen preview shows frozen last captured frame? Requirement: "中间区域是曲线图、直方图与实时画面预览". So tuning needs live preview. Implementation approach: keep a single camera screen composable with mode state (capture mode / tune mode); the preview SurfaceView (AndroidView) stays mounted in both layouts — i.e. one CameraScreen composable renders the preview SurfaceView at a position determined by mode: if tuning, use TuneScaffold's preview slot... TuneScaffold takes a preview composable slot, so we can pass { modifier, showOriginal -> AndroidView(modifier, factory = { SurfaceView with the shared CameraPreviewController attach }) } — when switching between capture screen and TuneScaffold, the AndroidView is recreated (surface destroyed/recreated) but controller can attach to new SurfaceHolder; preview brief interruption acceptable, or keep camera screen and TuneScreen as same composable with preview composable reused? Compose's AndroidView factory recreation on move is okay (CameraX surface request re-provided? CameraX provides SurfaceRequest again when new surface provider set). Simpler: CameraScreen owns CameraController; in tune mode, we call TuneScaffold(preview = { modifier, showOriginal -> CameraPreviewSurface(modifier, controller, showOriginal) }) and in capture mode CameraPreviewSurface(...). Same composable function but different location → AndroidView state keyed by position? Could use `movableContentOf`? Use `remember { movableContentOf { ... } }` to move preview without recreating? movableContentOf only moves within composition; use it for preview composable. Nice but risky. Simpler and robust: two screens with separate PreviewView? PreviewView can apply our own filter via SurfaceProvider — same approach; recreating surface when navigating is OK (CameraX re-requests surface). Let's make a `CameraPreviewHost` composable: `AndroidView(factory = { SurfaceView(...) }, update = ...)`, each instance creates its own EGL pipeline? Better single CameraController manages camera + preview: it creates EGL context on a render thread and one SurfaceTexture for camera preview; when a new SurfaceView holder appears it creates EGL window surface for it and starts drawing there; when holder destroyed, releases window surface; CameraX surface provider provided once (Surface from SurfaceTexture) and continues delivering frames even if no window (drop frames). So navigating screens doesn't disturb CameraX; just window swapping. Good design: CameraController holds EglCore + render thread; `attachPreview(surfaceHolder)` / `detachPreview(holder)`; preview surface view is plain SurfaceView with holders callbacks. Also `showOriginal` for compare → LiveFrameFilter intensity 0 vs current. Render thread reads `@Volatile previewParams` (params from current preset/custom edits) and `showOriginal` flag, LUT rebuilt when params change (hash compare).
TuneScreen in camera: use TuneScaffold with preview slot `AndroidView(...SurfaceView attached to controller...)`, histogram = histogram computed from last captured still? Requirement histogram in tune screen — compute histogram from captured preview frame? We can grab a camera frame periodically into bitmap via texture? Simpler: compute histogram from last photo or default synthetic gradient? Real-time histogram ideal: use `PixelCopy` from SurfaceView? We can render camera OES texture to pbuffer and glReadPixels (small 128x128) on render thread periodically (every ~0.5s) → build histogram from pixels via HistogramBuilder.fromArgbPixels; expose StateFlow<Histogram>. That's real and cheap. Implement in CameraController render thread: when histogram requested, every N frames read back a 96x96 pbuffer (EglCore.createPbufferSurface(96,64))... need separate EGL surface & framebuffer; simplest: create pbuffer, make current, drawOes filtered? Histogram should reflect original camera or filtered? Usually reflect image being graded (pre-filter or post-filter). Use unfiltered capture for histogram of input? Use filtered? For curves editor feedback, show histogram of camera input (as Lightroom) — actually histogram of tonality helps; choose input (unfiltered) histogram? The editor overlays on current channel's curve; either acceptable; use current preview output? I'd use input camera frame histogram (stable) — document. Hmm, using filtered histogram means it changes with curve (like "output"), could be also useful. Choose raw camera input (no filter) so histogram doesn't feed back weirdly with curves. Implementation: drawOesToCurrentTarget with intensity 0 (or a method drawRaw?) LiveFrameFilter has no raw method; draw with intensity 0 gives mix(input,lut,0) = input → good. Read pixels glReadPixels RGBA → convert to ARGB int array → HistogramBuilder.fromArgbPixels; throttle to 2 Hz. Ensure makeCurrent back to window surface after.
Settings screen (camera): photo quality, video resolution/fps, audio recording, default filter (preset list), default red protection params? Requirement "默认红色保护参数" — maybe options in settings to restore defaults? Provide "默认红色保护参数" section with sliders persisted to prefs for new presets? Honestly: default red protection params applied when creating a fresh curve preset and when starting app without saved current filter: include sliders (enabled, hueRange, tolerance, minSat, redBoost, nonRedDesat, feather) saved in Prefs as `defaultRedProtection`; when user resets tune state, use these defaults; also used by "新建预设". Save path/media management: show save path label "相册/Pictures/CrimsonLens 与 Movies/CrimsonLens", count of media? Provide "打开相册" button launching intent? and info. Preset management: list custom presets with delete (and built-in non-deletable), tap to select/edit.
Photos/videos saved via MediaStore: photos → MediaStore.Images.Media.EXTERNAL_CONTENT_URI with RELATIVE_PATH "Pictures/CrimsonLens" (API 29+) ; videos → MediaStore.Video.Media with RELATIVE_PATH "Movies/CrimsonLens" (API 29+) using file via MediaRecorder.setOutputFile(ParcelFileDescriptor) — MediaRecorder.setOutputFile(FileDescriptor) available: use `contentResolver.openFileDescriptor(uri, "rw")` → `recorder.setOutputFile(pfd.fileDescriptor)`; must keep pfd open until stop. minSdk 26 → for API 26-28, MediaStore RELATIVE_PATH unsupported: write to Environment.getExternalStoragePublicDirectory(DIRECTORY_PICTURES)/CrimsonLens + WRITE_EXTERNAL_STORAGE permission (maxSdkVersion 28 in manifest; add to manifest camera app!) and MediaScannerConnection.scanFile. Need add permission in crimson-camera manifest: WRITE_EXTERNAL_STORAGE maxSdkVersion 28. Since I wrote manifests already, apps agent should update manifests if needed.
Permissions flow: camera permission request on start (rememberLauncherForActivityResult RequestPermission); if denied show explanation + button to open app settings; mic permission requested when recording video with audio, or at settings toggle. No storage permission needed 29+.
Lifecycle: pause/resume camera in ON_RESUME/ON_STOP? Use LifecycleOwner from LocalLifecycleOwner; CameraController.bind/unbind in DisposableEffect; handle camera unavailable (CameraX bind exception) → error state; handle rotation via CameraX targetRotation and GL rotation from Display rotation when drawing preview (SurfaceTexture doesn't include rotation; use SurfaceRequest? CameraX provides cameraInfo.sensorRotationDegrees and display rotation to compute rotation for preview). Compute preview rotation: for back camera rotation = (sensorOrientation - displayRotation*sign?) standard: `rotation = when(displayRotation) { 0 -> sensor; 90 -> sensor? }`. CameraX handles preview automatically in PreviewView; with custom SurfaceProvider we need compute: display rotation d (0,90,180,270); back: (sensor - d + 360) % 360? Formula: for back camera, rotationDeg = (sensorOrientation - displayDegrees + 360) % 360; for front: (sensorOrientation + displayDegrees) % 360; where displayDegrees = rotation*90 with rotation Surface.ROTATION_0/90/180/270. Mirror X for front preview = true. Also frame aspect ratio crop (FILL). This formula commonly used. Validate via gear? Can't test locally; rely on typical. Also CameraX's `PreviewView` does scaling; we're doing our own. Provide fallback: orientation handling logic documented and testable.
ImageCapture target rotation set to display rotation at capture time via `imageCapture.targetRotation = display.rotation`.
Video orientation: MediaRecorder.setOrientationHint(rotationDeg computed: back = (sensor - d + 360)%360? For video file orientation hint is clockwise rotation needed to display correctly: typically back camera: (sensorOrientation + displayRotationDegrees)?? Standard formula for MediaRecorder orientation hint: `if (front) (sensorOrientation + displayRotationDegrees) % 360 else (sensorOrientation - displayRotationDegrees + 360) % 360` — hmm. For back: sensor 90, display 0 → hint 90 (typical portrait video needs 90). Yes formula back: (sensor - 0 +360)%360 = 90. Good. Landscape display 90: (90-90)=0. OK. For front camera hint = (sensor + displayDegrees) % 360 = 90+0=90; mirror not applied in file.
Recording with MediaRecorder needs camera to keep running: CameraX Preview continues. Draw loop: on frame available, draw to preview surface and (if recording) to recorder surface; also histogram readback occasionally.
Time budget: This is substantial. Guide the camera agent to implement robustly, prioritize working compile + core features, mark any honestly unsupported items in docs.
