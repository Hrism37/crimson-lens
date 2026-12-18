package com.crimsonlens.color

import android.graphics.Bitmap
import android.opengl.GLES30
import android.util.Log
import com.crimsonlens.color.gl.CropMode
import com.crimsonlens.color.gl.EglCore
import com.crimsonlens.color.gl.LiveFrameFilter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Applies a [ColorParams] look to a still bitmap, either on the CPU (fast enough for
 * thumbnails/exports) or through the GLES 3.0 pipeline used for live frames.
 */
object BitmapColorFilter {
    private const val TAG = "BitmapColorFilter"

    private val IDENTITY_MATRIX = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    /**
     * Filters [src] on the CPU, returning a brand-new ARGB_8888 bitmap. If the longer side of
     * the source exceeds [maxDimension] the image is proportionally downscaled first (the
     * pipeline is evaluated on the downscaled pixels). Alpha is preserved. The input bitmap is
     * never modified, and recycled / hardware bitmaps never crash.
     */
    fun applyCpu(src: Bitmap, params: ColorParams, intensity: Float, maxDimension: Int = 720): Bitmap {
        val readable = readableCopy(src)
        if (readable == null) {
            return blankBitmap(src)
        }
        val w = readable.width
        val h = readable.height
        if (w <= 0 || h <= 0) return blankBitmap(src)

        val limit = if (maxDimension > 0) maxDimension else max(w, h)
        val scaled: Bitmap = if (w > limit || h > limit) {
            val scale = limit.toFloat() / max(w, h).toFloat()
            val nw = max(1, (w * scale).roundToInt())
            val nh = max(1, (h * scale).roundToInt())
            try {
                Bitmap.createScaledBitmap(readable, nw, nh, true)
            } catch (e: Exception) {
                Log.w(TAG, "createScaledBitmap failed: ${e.message}")
                readable
            }
        } else {
            readable
        }
        val sw = scaled.width
        val sh = scaled.height
        if (sw <= 0 || sh <= 0) return blankBitmap(src)

        val pixels = IntArray(sw * sh)
        scaled.getPixels(pixels, 0, sw, 0, 0, sw, sh)

        val t = clampIntensity(intensity)
        val out = IntArray(pixels.size)
        if (t <= 0f) {
            System.arraycopy(pixels, 0, out, 0, pixels.size)
        } else {
            val pipeline = ColorPipeline(params)
            for (i in pixels.indices) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = ((p shr 16) and 0xFF) / 255f
                val g = ((p shr 8) and 0xFF) / 255f
                val b = (p and 0xFF) / 255f
                val filtered = pipeline.apply(r, g, b)
                val rr = toChannel(r + (filtered[0] - r) * t)
                val gg = toChannel(g + (filtered[1] - g) * t)
                val bb = toChannel(b + (filtered[2] - b) * t)
                out[i] = (a shl 24) or (rr shl 16) or (gg shl 8) or bb
            }
        }
        return Bitmap.createBitmap(out, sw, sh, Bitmap.Config.ARGB_8888)
    }

    /**
     * Filters [src] on the GPU: uploads the bitmap as GL_TEXTURE_2D, renders the 3D-LUT shader
     * into an offscreen pbuffer and reads the result back into a new ARGB_8888 bitmap of the
     * same size. Falls back to [applyCpu] when EGL/GL initialization fails or when the drawing
     * produces a GL error, so it never crashes the caller.
     */
    fun applyGpu(
        src: Bitmap,
        params: ColorParams,
        intensity: Float,
        lut: ByteArray = LutBuilder.build(params)
    ): Bitmap {
        val readable = readableCopy(src)
        if (readable == null) return blankBitmap(src)
        val w = readable.width
        val h = readable.height
        if (w <= 0 || h <= 0) return blankBitmap(src)

        val pixels = IntArray(w * h)
        readable.getPixels(pixels, 0, w, 0, 0, w, h)
        // Row 0 of the bitmap becomes texture row v = 0 (GLUtils.texImage2D convention).
        // glReadPixels later returns framebuffer row 0 first, so the two vertical flips cancel
        // and the result is upright without any explicit Y flip.
        val rgba = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (p in pixels) {
            rgba.put(((p shr 16) and 0xFF).toByte())
            rgba.put(((p shr 8) and 0xFF).toByte())
            rgba.put((p and 0xFF).toByte())
            rgba.put(((p ushr 24) and 0xFF).toByte())
        }
        rgba.position(0)

        val n = LutBuilder.LUT_SIZE
        val expectedLutBytes = n * n * n * 4
        val lutBytes = if (lut.size >= expectedLutBytes) lut else LutBuilder.build(params)

        val egl = EglCore()
        var surface: android.opengl.EGLSurface? = null
        var filter: LiveFrameFilter? = null
        var textureIds: IntArray? = null
        try {
            if (!egl.init()) {
                Log.w(TAG, "applyGpu: EGL init failed, falling back to CPU")
                return applyCpu(src, params, intensity, max(w, h))
            }
            surface = egl.createPbufferSurface(w, h)
            if (surface == null) {
                Log.w(TAG, "applyGpu: pbuffer creation failed, falling back to CPU")
                return applyCpu(src, params, intensity, max(w, h))
            }
            if (!egl.makeCurrent(surface)) {
                Log.w(TAG, "applyGpu: makeCurrent failed, falling back to CPU")
                return applyCpu(src, params, intensity, max(w, h))
            }
            // Drop GL errors left over from any previous user of this context (bounded).
            var drained = 0
            while (drained < 16 && GLES30.glGetError() != GLES30.GL_NO_ERROR) {
                drained++
            }

            val ids = IntArray(2)
            GLES30.glGenTextures(2, ids, 0)
            textureIds = ids
            val inputTex = ids[0]
            val lutTex = ids[1]
            if (inputTex == 0 || lutTex == 0) {
                Log.w(TAG, "applyGpu: texture creation failed, falling back to CPU")
                return applyCpu(src, params, intensity, max(w, h))
            }

            // Source image texture.
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTex)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, rgba
            )
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

            val f = LiveFrameFilter()
            if (!f.init()) {
                Log.w(TAG, "applyGpu: shader init failed, falling back to CPU")
                return applyCpu(src, params, intensity, max(w, h))
            }
            filter = f

            // lutTex was allocated above (RGBA8 3D target); uploadLut sets its 3D parameters.
            f.uploadLut(lutTex, lutBytes, n)

            f.draw2dToCurrentTarget(
                texId = inputTex,
                lutTexId = lutTex,
                texMatrix = IDENTITY_MATRIX,
                intensity = intensity,
                viewportW = w,
                viewportH = h,
                frameW = w,
                frameH = h,
                rotationDeg = 0,
                mirrorX = false,
                cropMode = CropMode.FIT
            )

            val out = IntArray(w * h)
            val readBuffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)
            GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, readBuffer)
            val error = GLES30.glGetError()
            if (error != GLES30.GL_NO_ERROR) {
                Log.w(TAG, "applyGpu: GL error 0x${Integer.toHexString(error)}, falling back to CPU")
                return applyCpu(src, params, intensity, max(w, h))
            }
            readBuffer.position(0)
            for (i in out.indices) {
                val r = readBuffer.get().toInt() and 0xFF
                val g = readBuffer.get().toInt() and 0xFF
                val b = readBuffer.get().toInt() and 0xFF
                val a = readBuffer.get().toInt() and 0xFF
                out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            Log.w(TAG, "applyGpu failed: ${e.message}")
            return applyCpu(src, params, intensity, max(w, h))
        } finally {
            val ids = textureIds
            if (ids != null) {
                try {
                    GLES30.glDeleteTextures(ids.size, ids, 0)
                } catch (e: Exception) {
                    Log.w(TAG, "glDeleteTextures failed: ${e.message}")
                }
            }
            try {
                filter?.release()
            } catch (e: Exception) {
                Log.w(TAG, "LiveFrameFilter.release failed: ${e.message}")
            }
            egl.releaseSurface(surface)
            egl.release()
        }
    }

    /**
     * Returns an ARGB_8888 bitmap that can be read with getPixels: [src] itself when it is
     * already ARGB_8888 and usable, otherwise a software copy. Hardware bitmaps are copied.
     * Returns null for recycled bitmaps or on failure; callers produce a blank result then.
     */
    private fun readableCopy(src: Bitmap): Bitmap? {
        return try {
            if (src.isRecycled) return null
            if (src.config == Bitmap.Config.ARGB_8888) {
                src
            } else {
                src.copy(Bitmap.Config.ARGB_8888, false)
            }
        } catch (e: Exception) {
            try {
                src.copy(Bitmap.Config.ARGB_8888, false)
            } catch (e2: Exception) {
                Log.w(TAG, "bitmap is not readable: ${e2.message}")
                null
            }
        }
    }

    /** A transparent bitmap with the same dimensions as [src] (1×1 if they are unusable). */
    private fun blankBitmap(src: Bitmap): Bitmap {
        val w = try {
            src.width
        } catch (e: Exception) {
            0
        }
        val h = try {
            src.height
        } catch (e: Exception) {
            0
        }
        if (w <= 0 || h <= 0) return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        return try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
    }

    private fun clampIntensity(intensity: Float): Float =
        if (intensity.isNaN()) 0f else intensity.coerceIn(0f, 1f)

    private fun toChannel(v: Float): Int {
        val c = if (v.isNaN()) 0f else v.coerceIn(0f, 1f)
        return (c * 255f + 0.5f).toInt().coerceIn(0, 255)
    }
}
