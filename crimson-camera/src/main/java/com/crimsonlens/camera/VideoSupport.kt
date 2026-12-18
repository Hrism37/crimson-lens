package com.crimsonlens.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaRecorder
import android.util.Size
import kotlin.math.abs

/**
 * Video recording capabilities read from CameraManager. "Sizes" are the output sizes that the
 * platform's MediaRecorder accepts as a Surface video source; nothing here is guessed.
 */
data class VideoCapabilities(
    val backSizes: List<Size> = emptyList(),
    val frontSizes: List<Size> = emptyList(),
    val backMaxFps: Int = 0,
    val frontMaxFps: Int = 0
) {
    fun sizesFor(front: Boolean): List<Size> = if (front) frontSizes else backSizes

    fun supports60For(front: Boolean): Boolean = (if (front) frontMaxFps else backMaxFps) >= 60

    val supports720p: Boolean
        get() = hasSize(backSizes, 1280, 720) || hasSize(frontSizes, 1280, 720)

    val supports1080p: Boolean
        get() = hasSize(backSizes, 1920, 1080) || hasSize(frontSizes, 1920, 1080)

    val supports60fps: Boolean
        get() = backMaxFps >= 60 || frontMaxFps >= 60

    private fun hasSize(list: List<Size>, w: Int, h: Int): Boolean =
        list.any { it.width == w && it.height == h }
}

/** Queries CameraManager characteristics off the main thread. */
internal object VideoSupport {
    /**
     * Returns null when the camera service could not be queried at all; callers then keep the
     * conservative "assume supported" defaults and let MediaRecorder report real errors.
     */
    fun query(context: Context): VideoCapabilities? {
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
            val ids = manager.cameraIdList
            if (ids.isEmpty()) return null
            val back = ArrayList<Size>()
            val front = ArrayList<Size>()
            var backFps = 0
            var frontFps = 0
            for (id in ids) {
                val chars = try {
                    manager.getCameraCharacteristics(id)
                } catch (e: Exception) {
                    null
                } ?: continue
                val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
                val map = try {
                    chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                } catch (e: Exception) {
                    null
                } ?: continue
                val sizes = try {
                    map.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
                } catch (e: Exception) {
                    emptyList()
                }
                val ranges = try {
                    chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                } catch (e: Exception) {
                    null
                }
                val maxFps = ranges?.maxOfOrNull { it.upper } ?: 0
                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    front.addAll(sizes)
                    frontFps = maxOf(frontFps, maxFps)
                } else if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    back.addAll(sizes)
                    backFps = maxOf(backFps, maxFps)
                }
            }
            VideoCapabilities(
                backSizes = back,
                frontSizes = front,
                backMaxFps = backFps,
                frontMaxFps = frontFps
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Picks the size closest to [targetWidth]×[targetHeight]. Exact match wins; otherwise the
     * nearest 16:9 size by area is used, falling back to any aspect when no 16:9 size exists.
     * Returned sizes are normalised to landscape (width >= height).
     */
    fun pickVideoSize(sizes: List<Size>, targetWidth: Int, targetHeight: Int): Size {
        val normalised = sizes.mapNotNull { s ->
            val w = maxOf(s.width, s.height)
            val h = minOf(s.width, s.height)
            if (w > 0 && h > 0) Size(w, h) else null
        }
        if (normalised.isEmpty()) return Size(targetWidth, targetHeight)
        normalised.firstOrNull { it.width == targetWidth && it.height == targetHeight }?.let { return it }
        val targetArea = targetWidth.toLong() * targetHeight.toLong()
        val wide = normalised.filter { isWidescreen(it.width, it.height) }
        val pool = if (wide.isNotEmpty()) wide else normalised
        val best = pool.minByOrNull { abs(it.width.toLong() * it.height.toLong() - targetArea) }
        return best ?: Size(targetWidth, targetHeight)
    }

    fun isWidescreen(width: Int, height: Int): Boolean {
        if (height <= 0) return false
        return abs(width.toFloat() / height.toFloat() - 16f / 9f) <= 0.06f
    }
}
