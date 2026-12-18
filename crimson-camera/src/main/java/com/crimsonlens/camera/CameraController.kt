package com.crimsonlens.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.crimsonlens.color.BitmapColorFilter
import com.crimsonlens.color.ColorParams
import com.crimsonlens.color.Histogram
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class LensFacing { BACK, FRONT }

sealed interface CameraEvent {
    data class Message(val text: String) : CameraEvent
    data class Error(val text: String) : CameraEvent
}

data class CameraUiState(
    val isBound: Boolean = false,
    val lensFacing: LensFacing = LensFacing.BACK,
    val hasFlash: Boolean = false,
    val torchOn: Boolean = false,
    val bindError: String? = null,
    val isRecording: Boolean = false,
    val recordingElapsedSeconds: Long = 0L,
    val isCapturingPhoto: Boolean = false,
    val lastPhoto: Bitmap? = null,
    val histogram: Histogram = Histogram.empty(),
    val hasBackCamera: Boolean = true,
    val hasFrontCamera: Boolean = true,
    val supports720p: Boolean = true,
    val supports1080p: Boolean = true,
    val supports60fps: Boolean = true,
    val capabilitiesKnown: Boolean = false
)

internal data class VideoConfig(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int,
    val rotationHint: Int,
    val targetWidth: Int,
    val targetHeight: Int
)

/**
 * Owns CameraX (Preview + ImageCapture) and coordinates with [GlRenderer] for the filtered
 * preview, filtered photos, filtered MediaRecorder video, and the tune-screen histogram.
 *
 * The instance is bound to the Activity lifecycle via [bind]; [release] must be called when the
 * hosting composition is disposed.
 */
class CameraController(
    context: Context,
    private val prefs: Prefs,
    initialParams: ColorParams = ColorParams()
) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val photoExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "CrimsonPhoto") }

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<CameraEvent>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<CameraEvent> = _events.asSharedFlow()

    private val renderer = GlRenderer(initialParams) { histogram ->
        _state.update { it.copy(histogram = histogram) }
    }

    @Volatile
    private var currentParams: ColorParams = initialParams

    @Volatile
    private var showOriginal: Boolean = false

    @Volatile
    private var displayRotationDegrees: Int = 0

    @Volatile
    private var sensorOrientation: Int = 90

    @Volatile
    private var currentFacing: LensFacing = LensFacing.BACK

    private var displayRotationApplied = false
    private var targetRotation: Int = Surface.ROTATION_0

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var lifecycleOwner: LifecycleOwner? = null
    private var released = false

    private var capturing = false
    private var startingRecording = false
    private var stoppingRecording = false
    private var recordingRecorder: MediaRecorder? = null
    private var recordingOutput: MediaStoreHelper.VideoOutput? = null
    private var recordingJob: Job? = null
    private var recordingStartMs = 0L
    private var capabilities: VideoCapabilities? = null

    init {
        scope.launch {
            val caps = withContext(Dispatchers.IO) { VideoSupport.query(appContext) }
            if (caps != null) {
                capabilities = caps
                _state.update {
                    it.copy(
                        supports720p = caps.supports720p,
                        supports1080p = caps.supports1080p,
                        supports60fps = caps.supports60fps,
                        capabilitiesKnown = true
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Configuration
    // ---------------------------------------------------------------------------------------

    fun setParams(params: ColorParams) {
        currentParams = params
        renderer.setParams(params)
        renderer.setPreviewIntensity(if (showOriginal) 0f else params.intensity)
    }

    fun setShowOriginal(show: Boolean) {
        showOriginal = show
        renderer.setPreviewIntensity(if (show) 0f else currentParams.intensity)
    }

    /** [degrees] is the display rotation clockwise from the natural orientation (0/90/180/270). */
    fun setDisplayRotation(degrees: Int) {
        val normalized = ((degrees % 360) + 360) % 360
        if (displayRotationApplied && normalized == displayRotationDegrees) return
        displayRotationApplied = true
        displayRotationDegrees = normalized
        targetRotation = degreesToSurfaceRotation(normalized)
        mainHandler.post {
            val capture = imageCapture
            if (capture != null) {
                try {
                    capture.targetRotation = targetRotation
                } catch (_: Exception) {
                }
            }
        }
        updateRendererTransform()
    }

    private fun updateRendererTransform() {
        renderer.setRotation(computeCaptureRotation(), currentFacing == LensFacing.FRONT)
    }

    /**
     * Rotation (clockwise degrees) that turns sensor-natural frames upright for the current
     * display orientation. Back camera: sensor - display; front camera: sensor + display
     * (the front preview is additionally mirrored horizontally).
     */
    private fun computeCaptureRotation(): Int {
        val sensor = sensorOrientation
        val display = displayRotationDegrees
        return if (currentFacing == LensFacing.FRONT) {
            (sensor + display) % 360
        } else {
            (sensor - display + 360) % 360
        }
    }

    private fun degreesToSurfaceRotation(degrees: Int): Int = when (degrees) {
        90 -> Surface.ROTATION_90
        180 -> Surface.ROTATION_180
        270 -> Surface.ROTATION_270
        else -> Surface.ROTATION_0
    }

    // ---------------------------------------------------------------------------------------
    // Binding
    // ---------------------------------------------------------------------------------------

    fun bind(owner: LifecycleOwner) {
        if (released) return
        lifecycleOwner = owner
        val existing = cameraProvider
        if (existing != null) {
            startWithProvider(existing)
            return
        }
        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener({
            try {
                val provider = future.get()
                if (released) return@addListener
                cameraProvider = provider
                startWithProvider(provider)
            } catch (e: Exception) {
                setBindError("相机初始化失败：${e.localizedMessage ?: "未知错误"}")
            }
        }, mainExecutor)
    }

    private fun startWithProvider(provider: ProcessCameraProvider) {
        try {
            _state.update {
                it.copy(
                    hasBackCamera = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA),
                    hasFrontCamera = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                )
            }
        } catch (_: Exception) {
        }
        renderer.initialize { ok ->
            if (released) return@initialize
            if (ok) {
                val facing = if (currentFacing == LensFacing.FRONT && !_state.value.hasFrontCamera) {
                    LensFacing.BACK
                } else {
                    currentFacing
                }
                bindCamera(facing, allowFallback = true)
            } else {
                setBindError("图形渲染初始化失败，无法启动相机预览")
            }
        }
    }

    private fun setBindError(message: String) {
        _state.update { it.copy(isBound = false, bindError = message) }
    }

    /** Rebinds after a failure reported through [CameraUiState.bindError]. */
    fun retryBinding() {
        if (released) return
        if (_state.value.isRecording) return
        _state.update { it.copy(bindError = null) }
        val provider = cameraProvider
        if (provider == null) {
            lifecycleOwner?.let { bind(it) }
            return
        }
        renderer.initialize { ok ->
            if (released) return@initialize
            if (ok) {
                bindCamera(currentFacing, allowFallback = true)
            } else {
                setBindError("图形渲染初始化失败，无法启动相机预览")
            }
        }
    }

    private fun bindCamera(facing: LensFacing, allowFallback: Boolean) {
        if (released) return
        val provider = cameraProvider ?: return
        val owner = lifecycleOwner ?: return
        if (_state.value.isRecording) return
        currentFacing = facing
        _state.update { it.copy(lensFacing = facing, torchOn = false, bindError = null, isBound = false) }

        try {
            provider.unbindAll()
        } catch (_: Exception) {
        }
        camera = null
        imageCapture = null

        val selector = CameraSelector.Builder()
            .requireLensFacing(if (facing == LensFacing.FRONT) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK)
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .build()
            )
            .setTargetRotation(targetRotation)
            .build()

        preview.setSurfaceProvider { request ->
            val resolution: Size = request.resolution
            renderer.setInputSize(resolution.width, resolution.height)
            renderer.newInputSurface { surface ->
                if (surface == null) {
                    try {
                        request.willNotProvideSurface()
                    } catch (_: Exception) {
                    }
                } else {
                    try {
                        request.provideSurface(surface, mainExecutor) { _ ->
                            try {
                                surface.release()
                            } catch (_: Exception) {
                            }
                        }
                    } catch (_: Exception) {
                        try {
                            surface.release()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

        val capture = ImageCapture.Builder()
            .setTargetRotation(targetRotation)
            .build()

        try {
            val boundCamera = provider.bindToLifecycle(owner, selector, preview, capture)
            camera = boundCamera
            imageCapture = capture
            sensorOrientation = boundCamera.cameraInfo.sensorRotationDegrees
            currentFacing = facing
            updateRendererTransform()
            _state.update {
                it.copy(
                    isBound = true,
                    lensFacing = facing,
                    hasFlash = boundCamera.cameraInfo.hasFlashUnit(),
                    bindError = null,
                    torchOn = false
                )
            }
        } catch (e: IllegalArgumentException) {
            if (allowFallback) {
                val other = if (facing == LensFacing.BACK) LensFacing.FRONT else LensFacing.BACK
                val otherSelector = if (other == LensFacing.FRONT) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                val otherAvailable = try {
                    provider.hasCamera(otherSelector)
                } catch (_: Exception) {
                    false
                }
                if (otherAvailable) {
                    bindCamera(other, allowFallback = false)
                    return
                }
            }
            setBindError("相机启动失败：未找到可用的摄像头或该摄像头正被占用")
        } catch (e: Exception) {
            setBindError("相机启动失败：${e.localizedMessage ?: "未知错误"}")
        }
    }

    fun switchCamera() {
        if (released) return
        val s = _state.value
        if (s.isRecording || s.isCapturingPhoto || capturing || startingRecording) return
        if (!s.isBound) return
        val next = if (currentFacing == LensFacing.BACK) LensFacing.FRONT else LensFacing.BACK
        if (next == LensFacing.FRONT && !s.hasFrontCamera) {
            emitMessage("未检测到前置摄像头")
            return
        }
        if (next == LensFacing.BACK && !s.hasBackCamera) {
            emitMessage("未检测到后置摄像头")
            return
        }
        bindCamera(next, allowFallback = true)
    }

    // ---------------------------------------------------------------------------------------
    // Preview / tune support
    // ---------------------------------------------------------------------------------------

    fun attachPreview(surface: Surface, width: Int, height: Int) {
        renderer.attachPreviewWindow(surface, width, height)
    }

    fun detachPreview(surface: Surface) {
        renderer.detachPreviewWindow(surface)
    }

    fun setHistogramEnabled(enabled: Boolean) {
        renderer.setHistogramEnabled(enabled)
        if (!enabled) {
            _state.update { it.copy(histogram = Histogram.empty()) }
        }
    }

    fun toggleTorch() {
        if (released) return
        val cam = camera ?: return
        val s = _state.value
        if (!s.isBound || !s.hasFlash || currentFacing != LensFacing.BACK) return
        if (s.isRecording) return
        val target = !s.torchOn
        try {
            val future = cam.cameraControl.enableTorch(target)
            future.addListener({
                try {
                    future.get()
                    _state.update { it.copy(torchOn = target) }
                } catch (e: Exception) {
                    emitError("无法切换闪光灯：${e.localizedMessage ?: "设备不支持"}")
                }
            }, mainExecutor)
        } catch (e: Exception) {
            emitError("无法切换闪光灯")
        }
    }

    fun setLinearZoom(zoom: Float) {
        val cam = camera ?: return
        try {
            cam.cameraControl.setLinearZoom(zoom.coerceIn(0f, 1f))
        } catch (_: Exception) {
        }
    }

    /** Called from the Activity's onStop: stop recording gracefully and turn the torch off. */
    fun onHostStopped() {
        if (_state.value.isRecording) stopRecording()
        _state.update { it.copy(torchOn = false) }
    }

    // ---------------------------------------------------------------------------------------
    // Photo capture
    // ---------------------------------------------------------------------------------------

    fun takePhoto() {
        if (released) return
        val s = _state.value
        if (!s.isBound) {
            emitError("相机尚未就绪，请稍后再试")
            return
        }
        if (s.isRecording) {
            emitMessage("录制中无法拍照")
            return
        }
        if (capturing) return
        val capture = imageCapture
        if (capture == null) {
            emitError("相机尚未就绪，请稍后再试")
            return
        }
        capturing = true
        _state.update { it.copy(isCapturingPhoto = true) }
        val params = currentParams
        val quality = prefs.photoQuality
        try {
            capture.takePicture(mainExecutor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val payload: Pair<ByteArray, Int>? = try {
                        val buffer = image.planes[0].buffer
                        val data = ByteArray(buffer.remaining())
                        buffer.get(data)
                        data to image.imageInfo.rotationDegrees
                    } catch (e: Exception) {
                        null
                    } finally {
                        try {
                            image.close()
                        } catch (_: Exception) {
                        }
                    }
                    if (payload == null) {
                        finishCapture()
                        emitError("拍照失败：无法读取相机图像")
                        return
                    }
                    try {
                        photoExecutor.execute {
                            processPhoto(payload.first, payload.second, params, quality)
                        }
                    } catch (e: Exception) {
                        finishCapture()
                        emitError("拍照失败：应用正在关闭")
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    finishCapture()
                    emitError("拍照失败：${exception.message ?: "未知错误"}")
                }
            })
        } catch (e: Exception) {
            finishCapture()
            emitError("拍照失败：${e.localizedMessage ?: "未知错误"}")
        }
    }

    private fun finishCapture() {
        capturing = false
        _state.update { it.copy(isCapturingPhoto = false) }
    }

    private fun processPhoto(bytes: ByteArray, rotationDegrees: Int, params: ColorParams, quality: Int) {
        var decoded: Bitmap? = null
        var rotated: Bitmap? = null
        var filtered: Bitmap? = null
        try {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalStateException("无法解码照片")
            decoded = bmp
            rotated = rotateBitmap(bmp, rotationDegrees)
            val rotatedBitmap = rotated
            val maxDimension = maxOf(rotatedBitmap.width, rotatedBitmap.height)
            val result = BitmapColorFilter.applyCpu(rotatedBitmap, params, params.intensity, maxDimension)
            filtered = result
            MediaStoreHelper.saveJpeg(appContext, result, quality)
            val preview = createPreviewBitmap(result, PREVIEW_MAX_DIMENSION)
            mainHandler.post {
                capturing = false
                if (!released) {
                    publishThumbnail(preview)
                } else {
                    try {
                        if (!preview.isRecycled) preview.recycle()
                    } catch (_: Throwable) {
                    }
                }
                _events.tryEmit(CameraEvent.Message("已保存到相册/Pictures/CrimsonLens"))
            }
        } catch (t: Throwable) {
            Log.w(TAG, "processPhoto failed", t)
            mainHandler.post {
                capturing = false
                if (!released) _state.update { it.copy(isCapturingPhoto = false) }
                _events.tryEmit(CameraEvent.Error("照片保存失败：${t.message ?: "未知错误"}"))
            }
        } finally {
            val seen = ArrayList<Bitmap>(3)
            for (b in listOfNotNull(decoded, rotated, filtered)) {
                if (seen.none { it === b }) seen.add(b)
            }
            for (b in seen) {
                try {
                    if (!b.isRecycled) b.recycle()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        if (normalized == 0) return source
        val matrix = Matrix()
        matrix.postRotate(normalized.toFloat())
        return try {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } catch (t: Throwable) {
            Log.w(TAG, "rotateBitmap failed", t)
            source
        }
    }

    /** Downscaled copy that is safe to keep in the UI state; never returns [source] itself. */
    private fun createPreviewBitmap(source: Bitmap, maxDimension: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) throw IllegalStateException("无效的照片尺寸")
        val longest = maxOf(w, h)
        val scale = minOf(1f, maxDimension.toFloat() / longest.toFloat())
        val dstW = maxOf(1, (w * scale).roundToInt())
        val dstH = maxOf(1, (h * scale).roundToInt())
        if (dstW == w && dstH == h) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw IllegalStateException("无法创建预览图")
        }
        return try {
            Bitmap.createScaledBitmap(source, dstW, dstH, true)
        } catch (t: Throwable) {
            source.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw IllegalStateException("无法创建预览图", t)
        }
    }

    /** Publishes a new thumbnail and recycles the previous one once the UI has swapped. */
    private fun publishThumbnail(preview: Bitmap) {
        val previous = _state.value.lastPhoto
        _state.update { it.copy(isCapturingPhoto = false, lastPhoto = preview) }
        if (previous != null && previous !== preview) {
            mainHandler.postDelayed({
                try {
                    if (!previous.isRecycled) previous.recycle()
                } catch (_: Throwable) {
                }
            }, THUMBNAIL_RECYCLE_DELAY_MS)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Video recording
    // ---------------------------------------------------------------------------------------

    /**
     * Starts a filtered recording. [audioEnabled] should already account for the RECORD_AUDIO
     * permission; if it is true while the permission is missing the recording is silently made
     * silent as a last-resort safeguard (the UI asks the user first).
     */
    fun startRecording(audioEnabled: Boolean) {
        if (released) return
        val s = _state.value
        if (s.isRecording || startingRecording) return
        if (!s.isBound) {
            emitError("相机尚未就绪，请稍后再试")
            return
        }
        if (capturing) {
            emitMessage("正在保存照片，请稍后再录像")
            return
        }
        startingRecording = true
        val facing = currentFacing
        val wantsAudio = audioEnabled && hasAudioPermission()
        val config = resolveVideoConfig(facing)
        if (config == null) {
            startingRecording = false
            emitError("无法获取可用的视频录制规格")
            return
        }
        val output = try {
            MediaStoreHelper.createVideoOutput(appContext, newVideoFileName())
        } catch (e: Exception) {
            startingRecording = false
            emitError("无法创建视频文件：${e.localizedMessage ?: "存储不可用"}")
            return
        }
        val recorder = try {
            buildRecorder(output, config, wantsAudio)
        } catch (e: Exception) {
            startingRecording = false
            try {
                output.pfd.close()
            } catch (_: Exception) {
            }
            MediaStoreHelper.abortVideoOutput(appContext, output)
            emitError("无法初始化录像器：${e.localizedMessage ?: "未知错误"}")
            return
        }
        recordingOutput = output
        recordingRecorder = recorder
        if (config.width != config.targetWidth || config.height != config.targetHeight) {
            emitMessage("当前摄像头不支持所选分辨率，已使用 ${config.width}×${config.height} 录制")
        }
        if (audioEnabled && !wantsAudio) {
            emitMessage("未授予麦克风权限，将录制无声视频")
        }
        renderer.attachRecorder(recorder.surface, config.width, config.height) { ok ->
            if (released) {
                startingRecording = false
                cleanupFailedRecording()
                return@attachRecorder
            }
            if (!ok) {
                startingRecording = false
                cleanupFailedRecording()
                emitError("无法启动视频编码器")
                return@attachRecorder
            }
            try {
                recorder.start()
                renderer.setRecorderActive(true)
                recordingStartMs = SystemClock.elapsedRealtime()
                _state.update { it.copy(isRecording = true, recordingElapsedSeconds = 0L) }
                startingRecording = false
                recordingJob?.cancel()
                recordingJob = scope.launch {
                    while (isActive) {
                        val elapsed = (SystemClock.elapsedRealtime() - recordingStartMs) / 1000L
                        _state.update { it.copy(recordingElapsedSeconds = elapsed) }
                        delay(200L)
                    }
                }
            } catch (e: Exception) {
                startingRecording = false
                cleanupFailedRecording()
                emitError("无法开始录像：${e.localizedMessage ?: "未知错误"}")
            }
        }
    }

    fun stopRecording() {
        if (released) return
        if (!_state.value.isRecording) return
        if (stoppingRecording) return
        stoppingRecording = true
        recordingJob?.cancel()
        recordingJob = null
        renderer.detachRecorder {
            stoppingRecording = false
            val recorder = recordingRecorder
            val output = recordingOutput
            recordingRecorder = null
            recordingOutput = null
            if (recorder == null) {
                if (output != null) {
                    try {
                        output.pfd.close()
                    } catch (_: Exception) {
                    }
                    MediaStoreHelper.abortVideoOutput(appContext, output)
                }
                _state.update { it.copy(isRecording = false, recordingElapsedSeconds = 0L) }
                return@detachRecorder
            }
            var ok = false
            try {
                recorder.stop()
                ok = true
            } catch (e: Exception) {
                ok = false
            }
            try {
                recorder.reset()
            } catch (_: Exception) {
            }
            try {
                recorder.release()
            } catch (_: Exception) {
            }
            if (output != null) {
                try {
                    output.pfd.close()
                } catch (_: Exception) {
                }
                MediaStoreHelper.finalizeVideoOutput(appContext, output, ok)
            }
            _state.update { it.copy(isRecording = false, recordingElapsedSeconds = 0L) }
            if (ok) {
                emitMessage("视频已保存到相册/Movies/CrimsonLens")
            } else {
                emitError("录制时间过短或录制失败，未保存视频")
            }
        }
    }

    private fun cleanupFailedRecording() {
        recordingJob?.cancel()
        recordingJob = null
        val recorder = recordingRecorder
        recordingRecorder = null
        val output = recordingOutput
        recordingOutput = null
        stoppingRecording = false
        if (recorder != null) {
            try {
                recorder.reset()
            } catch (_: Exception) {
            }
            try {
                recorder.release()
            } catch (_: Exception) {
            }
        }
        if (output != null) {
            try {
                output.pfd.close()
            } catch (_: Exception) {
            }
            MediaStoreHelper.abortVideoOutput(appContext, output)
        }
        renderer.detachRecorder(null)
        _state.update { it.copy(isRecording = false, recordingElapsedSeconds = 0L) }
    }

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun resolveVideoConfig(facing: LensFacing): VideoConfig? {
        val isFront = facing == LensFacing.FRONT
        val want720 = prefs.videoResolution == Prefs.RES_720P
        val targetW = if (want720) 1280 else 1920
        val targetH = if (want720) 720 else 1080
        val caps = capabilities
        val chosen = if (caps != null) {
            val sizes = caps.sizesFor(isFront)
            if (sizes.isEmpty()) Size(targetW, targetH) else VideoSupport.pickVideoSize(sizes, targetW, targetH)
        } else {
            Size(targetW, targetH)
        }
        val width = maxOf(chosen.width, chosen.height)
        val height = minOf(chosen.width, chosen.height)
        if (width <= 0 || height <= 0) return null
        val want60 = prefs.videoFps >= 60
        val fps = if (want60 && (caps?.supports60For(isFront) ?: false)) 60 else 30
        val baseBitrate = if (height >= 1080) 12_000_000 else 6_000_000
        val bitrate = if (fps >= 60) baseBitrate * 3 / 2 else baseBitrate
        return VideoConfig(
            width = width,
            height = height,
            fps = fps,
            bitrate = bitrate,
            rotationHint = computeCaptureRotation(),
            targetWidth = targetW,
            targetHeight = targetH
        )
    }

    @Suppress("DEPRECATION")
    private fun buildRecorder(output: MediaStoreHelper.VideoOutput, config: VideoConfig, audio: Boolean): MediaRecorder {
        val recorder: MediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            MediaRecorder()
        }
        try {
            if (audio) recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            recorder.setVideoSize(config.width, config.height)
            recorder.setVideoFrameRate(config.fps)
            recorder.setVideoEncodingBitRate(config.bitrate)
            if (audio) {
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioSamplingRate(44_100)
                recorder.setAudioEncodingBitRate(128_000)
            }
            recorder.setOrientationHint(config.rotationHint)
            recorder.setOutputFile(output.pfd.fileDescriptor)
            recorder.prepare()
            return recorder
        } catch (e: Exception) {
            try {
                recorder.release()
            } catch (_: Throwable) {
            }
            throw e
        }
    }

    private fun newVideoFileName(): String =
        "CRIMSON_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"

    // ---------------------------------------------------------------------------------------
    // Cleanup
    // ---------------------------------------------------------------------------------------

    fun release() {
        if (released) return
        if (_state.value.isRecording) stopRecording()
        released = true
        recordingJob?.cancel()
        recordingJob = null
        stoppingRecording = false
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        camera = null
        imageCapture = null
        lifecycleOwner = null
        renderer.release()
        scope.cancel()
        photoExecutor.shutdown()
        val oldThumbnail = _state.value.lastPhoto
        _state.update {
            it.copy(
                isBound = false,
                isRecording = false,
                isCapturingPhoto = false,
                torchOn = false,
                lastPhoto = null
            )
        }
        if (oldThumbnail != null) {
            try {
                if (!oldThumbnail.isRecycled) oldThumbnail.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    private fun emitMessage(text: String) {
        _events.tryEmit(CameraEvent.Message(text))
    }

    private fun emitError(text: String) {
        _events.tryEmit(CameraEvent.Error(text))
    }

    private companion object {
        const val TAG = "CrimsonCamera"
        const val PREVIEW_MAX_DIMENSION = 1080
        const val THUMBNAIL_RECYCLE_DELAY_MS = 1200L
    }
}
