package com.crimsonlens.color

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Parameters of the red-protection / red-boost stage. All values are in the documented ranges. */
@Serializable
data class RedProtectionParams(
    val enabled: Boolean = true,
    val hueCenterDeg: Float = 0f,
    val hueRangeDeg: Float = 32f,        // half-width of the fully protected hue range
    val hueToleranceDeg: Float = 24f,    // extra transition band outside hueRange
    val minSaturation: Float = 0.30f,
    val redBoost: Float = 0.25f,         // saturation multiplier offset, -0.5..1.0
    val nonRedDesaturation: Float = 0.9f,// 0..1
    val feather: Float = 0.25f           // 0..1 saturation transition feathering
)

/** Complete per-pixel color pipeline description. */
@Serializable
data class ColorParams(
    val master: CurveSpec = Curves.linear(),
    val red: CurveSpec = Curves.linear(),
    val green: CurveSpec = Curves.linear(),
    val blue: CurveSpec = Curves.linear(),
    val redProtection: RedProtectionParams = RedProtectionParams(),
    val intensity: Float = 1f
)

private const val LUMA_R = 0.2126f
private const val LUMA_G = 0.7152f
private const val LUMA_B = 0.0722f

private const val CHROMA_EPS = 1e-6f

/**
 * Pure color math on normalized sRGB components (0..1 floating point).
 *
 * Pipeline order for each pixel:
 *  1. Red protection: non-red areas are desaturated toward Rec.709 luma; red areas get their
 *     HSV saturation multiplied by (1 + redBoost), keeping hue and value.
 *  2. Per-channel curves (R / G / B).
 *  3. Master curve applied to every channel.
 * The intensity blend is NOT part of [applyPipeline] / the LUT; use [applyWithIntensity].
 */
object ColorMath {
    fun clamp01(v: Float): Float = if (v.isNaN()) 0f else v.coerceIn(0f, 1f)

    /**
     * GLSL-style smoothstep. Supports reversed edges (edge0 > edge1): the result is then 1
     * below edge1 and 0 above edge0. When edge0 == edge1 a hard step is used.
     */
    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val e0 = if (edge0.isNaN()) 0f else edge0
        val e1 = if (edge1.isNaN()) 0f else edge1
        val t: Float = when {
            e1 > e0 -> clamp01((x - e0) / (e1 - e0))
            e1 < e0 -> clamp01((e0 - x) / (e0 - e1))
            else -> if (x >= e0) 1f else 0f
        }
        return t * t * (3f - 2f * t)
    }

    /** Shortest angular distance between two hues in degrees, 0..180, handling the 0/360 wrap. */
    fun circularHueDistanceDeg(a: Float, b: Float): Float {
        if (!a.isFinite() || !b.isFinite()) return 0f
        var d = abs(a - b) % 360f
        if (d > 180f) d = 360f - d
        return if (d.isFinite()) d.coerceIn(0f, 180f) else 0f
    }

    /**
     * Returns the red mask for the pixel, 0..1. A pixel is "red" when its hue lies within
     * [hueCenterDeg] ± [RedProtectionParams.hueRangeDeg] (feathered over hueToleranceDeg)
     * AND its saturation is above minSaturation (feathered by feather).
     * Always 0 when protection is disabled.
     */
    fun redMask(r: Float, g: Float, b: Float, p: RedProtectionParams): Float {
        if (!p.enabled) return 0f
        val rr = clamp01(r)
        val gg = clamp01(g)
        val bb = clamp01(b)
        val maxC = max(rr, max(gg, bb))
        val minC = min(rr, min(gg, bb))
        val chroma = maxC - minC
        if (chroma <= CHROMA_EPS) return 0f
        val sat = if (maxC > CHROMA_EPS) chroma / maxC else 0f
        if (sat <= 0f) return 0f

        val hue = hueDegrees(rr, gg, bb, maxC, chroma)
        val range = if (p.hueRangeDeg.isFinite()) p.hueRangeDeg.coerceIn(0f, 180f) else 0f
        val tolerance = if (p.hueToleranceDeg.isFinite()) p.hueToleranceDeg.coerceIn(0f, 180f) else 0f
        val dist = circularHueDistanceDeg(hue, p.hueCenterDeg)
        // 1 inside hueRange, falling smoothly to 0 across the tolerance band.
        val hueMask = 1f - smoothstep(range, range + tolerance, dist)

        val minSat = if (p.minSaturation.isFinite()) clamp01(p.minSaturation) else 0f
        val feather = if (p.feather.isFinite()) clamp01(p.feather) else 0f
        val band = minSat * feather
        val satMask = if (band <= 1e-6f) {
            if (sat >= minSat) 1f else 0f
        } else {
            smoothstep(minSat - band, minSat + band, sat)
        }
        return clamp01(hueMask * satMask)
    }

    /**
     * Runs the full pixel pipeline (red protection + channel curves + master curve) on a
     * normalized sRGB pixel. Does NOT apply [ColorParams.intensity]. Returns 3 floats in [0,1].
     */
    fun applyPipeline(r: Float, g: Float, b: Float, params: ColorParams): FloatArray =
        ColorPipeline(params).apply(r, g, b)

    /**
     * Same as [applyPipeline] but linearly blends the original (clamped) pixel with the
     * filtered result by [intensity] clamped to 0..1.
     */
    fun applyWithIntensity(
        r: Float,
        g: Float,
        b: Float,
        params: ColorParams,
        intensity: Float
    ): FloatArray {
        val out = ColorPipeline(params).apply(r, g, b)
        val t = clamp01(intensity)
        if (t >= 1f) return out
        val or = clamp01(r)
        val og = clamp01(g)
        val ob = clamp01(b)
        return floatArrayOf(
            or + (out[0] - or) * t,
            og + (out[1] - og) * t,
            ob + (out[2] - ob) * t
        )
    }

    /** Standard HSV hue in degrees from sRGB components. Caller guarantees chroma > 0. */
    private fun hueDegrees(r: Float, g: Float, b: Float, maxC: Float, chroma: Float): Float {
        var h: Float
        when (maxC) {
            r -> {
                h = 60f * (((g - b) / chroma) % 6f)
            }
            g -> {
                h = 60f * (((b - r) / chroma) + 2f)
            }
            else -> {
                h = 60f * (((r - g) / chroma) + 4f)
            }
        }
        if (h < 0f) h += 360f
        if (h >= 360f) h %= 360f
        return h
    }

}

/**
 * Pre-serialized form of [ColorParams] (sanitized curves with slopes precomputed) used for
 * per-pixel / per-LUT-grid evaluation without re-allocating on every call. Internal.
 */
internal class ColorPipeline(params: ColorParams) {
    private val master = PreparedCurve.from(params.master)
    private val red = PreparedCurve.from(params.red)
    private val green = PreparedCurve.from(params.green)
    private val blue = PreparedCurve.from(params.blue)
    private val protection = params.redProtection

    fun apply(r: Float, g: Float, b: Float): FloatArray {
        var rr = ColorMath.clamp01(r)
        var gg = ColorMath.clamp01(g)
        var bb = ColorMath.clamp01(b)

        if (protection.enabled) {
            val mask = ColorMath.redMask(rr, gg, bb, protection)
            // Non-red areas (mask ~ 0) are pulled toward Rec.709 luma; red areas (mask ~ 1)
            // keep their colour.
            val desat = (1f - mask) * ColorMath.clamp01(protection.nonRedDesaturation)
            if (desat > 0f) {
                val luma = LUMA_R * rr + LUMA_G * gg + LUMA_B * bb
                rr += (luma - rr) * desat
                gg += (luma - gg) * desat
                bb += (luma - bb) * desat
            }
            if (mask > 0f && protection.redBoost != 0f) {
                val boosted = scaleSaturation(rr, gg, bb, protection.redBoost, mask)
                rr = boosted[0]
                gg = boosted[1]
                bb = boosted[2]
            }
        }

        // Per-channel curves.
        rr = red.eval(rr)
        gg = green.eval(gg)
        bb = blue.eval(bb)

        // Master curve on every channel.
        rr = master.eval(rr)
        gg = master.eval(gg)
        bb = master.eval(bb)

        return floatArrayOf(ColorMath.clamp01(rr), ColorMath.clamp01(gg), ColorMath.clamp01(bb))
    }

    private fun scaleSaturation(r: Float, g: Float, b: Float, boost: Float, mask: Float): FloatArray {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val chroma = maxC - minC
        if (chroma <= CHROMA_EPS || maxC <= CHROMA_EPS) return floatArrayOf(r, g, b)
        val sat = chroma / maxC
        val newSat = (sat * (1f + boost * mask)).coerceIn(0f, 1f)
        if (abs(newSat - sat) <= 1e-7f) return floatArrayOf(r, g, b)
        val k = newSat / sat
        return floatArrayOf(
            ColorMath.clamp01(maxC - (maxC - r) * k),
            ColorMath.clamp01(maxC - (maxC - g) * k),
            ColorMath.clamp01(maxC - (maxC - b) * k)
        )
    }
}
