package com.crimsonlens.color

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 64-bin color histogram. Each channel array has length [BINS] and is normalized so that its
 * maximum equals 1 (all-zero arrays for empty input).
 */
class Histogram(
    val r: FloatArray,
    val g: FloatArray,
    val b: FloatArray,
    val luma: FloatArray
) {
    companion object {
        const val BINS = 64

        fun empty(): Histogram = Histogram(
            FloatArray(BINS),
            FloatArray(BINS),
            FloatArray(BINS),
            FloatArray(BINS)
        )
    }

    fun dataFor(channel: CurveChannel): FloatArray = when (channel) {
        CurveChannel.MASTER -> luma
        CurveChannel.RED -> r
        CurveChannel.GREEN -> g
        CurveChannel.BLUE -> b
    }
}

/** Builds normalized 64-bin histograms, skipping (nearly) transparent pixels. */
object HistogramBuilder {
    // Upper bound on the number of pixels inspected for one histogram.
    private const val MAX_SAMPLES = 120_000
    private const val MIN_ALPHA = 8

    fun fromBitmap(bitmap: Bitmap): Histogram {
        val w: Int
        val h: Int
        try {
            w = bitmap.width
            h = bitmap.height
        } catch (e: Exception) {
            return Histogram.empty()
        }
        if (w <= 0 || h <= 0) return Histogram.empty()
        val total = w.toLong() * h.toLong()
        return try {
            if (total <= MAX_SAMPLES) {
                // Hardware bitmaps refuse getPixels(); copy them into a software bitmap first.
                val readable = softwareCopy(bitmap)
                if (readable == null) {
                    Histogram.empty()
                } else {
                    val pixels = IntArray(w * h)
                    readable.getPixels(pixels, 0, w, 0, 0, w, h)
                    fromArgbPixels(pixels)
                }
            } else {
                // Subsample a regular grid so huge bitmaps stay cheap.
                val readable = softwareCopy(bitmap) ?: return Histogram.empty()
                val counts = newCounts()
                val stride = max(1, ceil(sqrt(total.toDouble() / MAX_SAMPLES)).toInt())
                var y = 0
                while (y < h) {
                    var x = 0
                    while (x < w) {
                        accumulate(counts, readable.getPixel(x, y))
                        x += stride
                    }
                    y += stride
                }
                normalize(counts)
            }
        } catch (e: Exception) {
            Histogram.empty()
        }
    }

    /** Returns [bitmap] itself when it is readable, or a software ARGB_8888 copy; null on failure. */
    private fun softwareCopy(bitmap: Bitmap): Bitmap? {
        return try {
            if (bitmap.isRecycled) return null
            if (bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                bitmap
            }
        } catch (e: Exception) {
            try {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } catch (e2: Exception) {
                null
            }
        }
    }

    fun fromArgbPixels(pixels: IntArray): Histogram {
        val counts = newCounts()
        for (p in pixels) {
            accumulate(counts, p)
        }
        return normalize(counts)
    }

    private fun newCounts(): Array<FloatArray> =
        Array(4) { FloatArray(Histogram.BINS) }

    private fun accumulate(counts: Array<FloatArray>, argb: Int) {
        val a = (argb ushr 24) and 0xFF
        if (a < MIN_ALPHA) return
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        counts[0][bin(r)] += 1f
        counts[1][bin(g)] += 1f
        counts[2][bin(b)] += 1f
        counts[3][bin(luma)] += 1f
    }

    private fun bin(v: Float): Int {
        val i = (v * Histogram.BINS).toInt()
        return i.coerceIn(0, Histogram.BINS - 1)
    }

    private fun normalize(counts: Array<FloatArray>): Histogram {
        for (c in counts) {
            var maxV = 0f
            for (v in c) {
                if (v > maxV) maxV = v
            }
            if (maxV > 0f) {
                for (i in c.indices) c[i] = c[i] / maxV
            }
        }
        return Histogram(counts[0], counts[1], counts[2], counts[3])
    }
}
