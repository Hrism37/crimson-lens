package com.crimsonlens.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM tests for [ColorMath], [LutBuilder] and [HistogramBuilder.fromArgbPixels].
 * No Android framework classes are referenced here.
 */
class ColorMathTest {

    private val eps = 1e-4f

    // ---------------------------------------------------------------------------------------------
    // clamp01 / smoothstep / circularHueDistanceDeg
    // ---------------------------------------------------------------------------------------------

    @Test
    fun clamp01HandlesRangeAndNaN() {
        assertEquals(0f, ColorMath.clamp01(-1f), 0f)
        assertEquals(0f, ColorMath.clamp01(0f), 0f)
        assertEquals(0.25f, ColorMath.clamp01(0.25f), 0f)
        assertEquals(1f, ColorMath.clamp01(1f), 0f)
        assertEquals(1f, ColorMath.clamp01(2f), 0f)
        assertEquals(0f, ColorMath.clamp01(Float.NaN), 0f)
    }

    @Test
    fun smoothstepFollowsGlslDefinition() {
        assertEquals(0f, ColorMath.smoothstep(0f, 1f, -1f), 0f)
        assertEquals(0f, ColorMath.smoothstep(0f, 1f, 0f), 0f)
        assertEquals(0.5f, ColorMath.smoothstep(0f, 1f, 0.5f), eps)
        assertEquals(1f, ColorMath.smoothstep(0f, 1f, 1f), 0f)
        assertEquals(1f, ColorMath.smoothstep(0f, 1f, 2f), 0f)
        // Symmetric around the midpoint and monotone on [0, 1].
        assertEquals(
            ColorMath.smoothstep(0f, 1f, 0.25f),
            1f - ColorMath.smoothstep(0f, 1f, 0.75f),
            eps
        )
        assertEquals(0.15625f, ColorMath.smoothstep(0f, 1f, 0.25f), eps)
        var previous = 0f
        for (i in 0..100) {
            val v = ColorMath.smoothstep(0f, 1f, i / 100f)
            assertTrue("smoothstep must be monotone", v >= previous - 1e-6f)
            previous = v
        }
        // Degenerate edges behave like a step.
        assertEquals(1f, ColorMath.smoothstep(0.5f, 0.5f, 0.6f), 0f)
        assertEquals(0f, ColorMath.smoothstep(0.5f, 0.5f, 0.4f), 0f)
    }

    @Test
    fun smoothstepSupportsReversedEdges() {
        assertEquals(1f, ColorMath.smoothstep(1f, 0f, 0f), eps)
        assertEquals(0f, ColorMath.smoothstep(1f, 0f, 1f), eps)
        assertEquals(0.5f, ColorMath.smoothstep(1f, 0f, 0.5f), eps)
        // Reversed edges mirror the forward ramp.
        assertEquals(
            ColorMath.smoothstep(0f, 1f, 0.75f),
            ColorMath.smoothstep(1f, 0f, 0.25f),
            eps
        )
        assertEquals(
            ColorMath.smoothstep(0.2f, 0.7f, 0.3f),
            ColorMath.smoothstep(0.7f, 0.2f, 0.6f),
            eps
        )
        assertEquals(0f, ColorMath.smoothstep(1f, 0f, 2f), 0f)
        assertEquals(1f, ColorMath.smoothstep(1f, 0f, -1f), 0f)
    }

    @Test
    fun circularHueDistanceWrapsAround360() {
        assertEquals(1f, ColorMath.circularHueDistanceDeg(359.5f, 0.5f), eps)
        assertEquals(1f, ColorMath.circularHueDistanceDeg(0.5f, 359.5f), eps)
        assertEquals(0f, ColorMath.circularHueDistanceDeg(0f, 360f), eps)
        assertEquals(0f, ColorMath.circularHueDistanceDeg(720f, 0f), eps)
        assertEquals(0f, ColorMath.circularHueDistanceDeg(90f, 90f), eps)
        assertEquals(20f, ColorMath.circularHueDistanceDeg(350f, 10f), eps)
        assertEquals(20f, ColorMath.circularHueDistanceDeg(-10f, 10f), eps)
        assertEquals(180f, ColorMath.circularHueDistanceDeg(0f, 180f), eps)
        assertEquals(180f, ColorMath.circularHueDistanceDeg(10f, 190f), eps)
        assertEquals(90f, ColorMath.circularHueDistanceDeg(0f, 90f), eps)
        assertEquals(90f, ColorMath.circularHueDistanceDeg(0f, 270f), eps)
        // Symmetric, and never outside [0, 180] for arbitrary (even out-of-range) hues.
        for (a in -360..720 step 37) {
            for (b in -360..720 step 53) {
                val d = ColorMath.circularHueDistanceDeg(a.toFloat(), b.toFloat())
                assertTrue("distance $d out of range for $a/$b", d >= 0f && d <= 180f)
                assertEquals(d, ColorMath.circularHueDistanceDeg(b.toFloat(), a.toFloat()), eps)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // redMask
    // ---------------------------------------------------------------------------------------------

    private fun protection(
        enabled: Boolean = true,
        hueCenterDeg: Float = 0f,
        hueRangeDeg: Float = 32f,
        hueToleranceDeg: Float = 24f,
        minSaturation: Float = 0.3f,
        redBoost: Float = 0.25f,
        nonRedDesaturation: Float = 0.9f,
        feather: Float = 0.25f
    ) = RedProtectionParams(
        enabled = enabled,
        hueCenterDeg = hueCenterDeg,
        hueRangeDeg = hueRangeDeg,
        hueToleranceDeg = hueToleranceDeg,
        minSaturation = minSaturation,
        redBoost = redBoost,
        nonRedDesaturation = nonRedDesaturation,
        feather = feather
    )

    @Test
    fun redMaskIsZeroWhenDisabled() {
        val p = protection(enabled = false)
        assertEquals(0f, ColorMath.redMask(1f, 0f, 0f, p), 0f)
        assertEquals(0f, ColorMath.redMask(1f, 0.1f, 0.1f, p), 0f)
        assertEquals(0f, ColorMath.redMask(0.9f, 0.2f, 0.3f, p), 0f)
    }

    @Test
    fun redMaskDetectsRedsIncludingHueWraparound() {
        val p = protection()
        // Pure red: hue 0, saturation 1.
        assertEquals(1f, ColorMath.redMask(1f, 0f, 0f, p), eps)
        assertEquals(1f, ColorMath.redMask(1f, 0.2f, 0.2f, p), eps)
        // Core red at hue 30 deg (inside hueRangeDeg) is fully protected.
        assertEquals(1f, ColorMath.redMask(1f, 0.5f, 0f, p), eps)
        // Hue ~349.8 deg (1, 0, 0.17) lies within hueRange of 0 after wrapping around 360.
        assertTrue(ColorMath.redMask(1f, 0f, 0.17f, p) > 0.9f)
        // Hue ~10.2 deg (1, 0.17, 0) sits just past the 360 wrap and stays protected.
        assertTrue(ColorMath.redMask(1f, 0.17f, 0f, p) > 0.9f)

        // A different hue centre makes pure red far away.
        val shifted = protection(hueCenterDeg = 180f)
        assertEquals(0f, ColorMath.redMask(1f, 0f, 0f, shifted), eps)

        // Mid gray has no chroma; black has no saturation; blue/green are far from red.
        assertEquals(0f, ColorMath.redMask(0.5f, 0.5f, 0.5f, p), eps)
        assertEquals(0f, ColorMath.redMask(0f, 0f, 0f, p), eps)
        assertEquals(0f, ColorMath.redMask(0f, 0f, 1f, p), eps)
        assertEquals(0f, ColorMath.redMask(0f, 1f, 0f, p), eps)
        assertEquals(0f, ColorMath.redMask(0.1f, 0.9f, 0.1f, p), eps)
    }

    @Test
    fun redMaskFeathersHueAndSaturation() {
        val p = protection()
        val result = ColorMath.redMask(1f, 0.75f, 0f, p)
        assertTrue("expected partial mask, got $result", result > 0.05f && result < 0.95f)

        // Saturation exactly at minSaturation sits at the centre of the feather band.
        val satEdge = ColorMath.redMask(0.4f, 0.28f, 0.28f, p)
        assertEquals(0.5f, satEdge, eps)

        // Saturation 0.1 (low): firmly below minSaturation - feather/2 band.
        assertEquals(0f, ColorMath.redMask(0.4f, 0.36f, 0.36f, p), eps)

        // Wider tolerance feathers over a wider hue span.
        val narrow = protection(hueToleranceDeg = 2f)
        assertEquals(0f, ColorMath.redMask(1f, 0.75f, 0f, narrow), eps)
    }

    // ---------------------------------------------------------------------------------------------
    // applyPipeline
    // ---------------------------------------------------------------------------------------------

    private fun linearWithProtection(p: RedProtectionParams) = ColorParams(redProtection = p)

    @Test
    fun linearCurvesWithProtectionDisabledAreIdentity() {
        val params = ColorParams(redProtection = RedProtectionParams(enabled = false))
        val colors = listOf(
            floatArrayOf(0.2f, 0.4f, 0.6f),
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, 0f, 1f),
            floatArrayOf(0.5f, 0.5f, 0.5f),
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(1f, 1f, 1f)
        )
        for (c in colors) {
            val out = ColorMath.applyPipeline(c[0], c[1], c[2], params)
            assertEquals(3, out.size)
            for (i in 0..2) {
                assertEquals(c[i], out[i], eps)
            }
        }
    }

    @Test
    fun nonRedPixelsAreDesaturatedTowardRec709Luma() {
        val params = linearWithProtection(
            RedProtectionParams(
                enabled = true,
                hueCenterDeg = 0f,
                hueRangeDeg = 32f,
                hueToleranceDeg = 24f,
                minSaturation = 0.3f,
                redBoost = 0f,
                nonRedDesaturation = 1f,
                feather = 0.25f
            )
        )
        val r = 0.1f
        val g = 0.2f
        val b = 0.9f
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val out = ColorMath.applyPipeline(r, g, b, params)
        assertEquals(luma, out[0], eps)
        assertEquals(luma, out[1], eps)
        assertEquals(luma, out[2], eps)

        // Red-ish pixels keep their colour.
        val red = ColorMath.applyPipeline(0.9f, 0.1f, 0.1f, params)
        assertEquals(0.9f, red[0], eps)
        assertEquals(0.1f, red[1], eps)
        assertEquals(0.1f, red[2], eps)

        // Neutral gray stays neutral.
        val gray = ColorMath.applyPipeline(0.5f, 0.5f, 0.5f, params)
        assertEquals(0.5f, gray[0], eps)
        assertEquals(0.5f, gray[1], eps)
        assertEquals(0.5f, gray[2], eps)
    }

    @Test
    fun partialNonRedDesaturationBlendsWithLuma() {
        val params = linearWithProtection(
            RedProtectionParams(enabled = true, redBoost = 0f, nonRedDesaturation = 0.5f)
        )
        val r = 0.1f
        val g = 0.2f
        val b = 0.9f
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val out = ColorMath.applyPipeline(r, g, b, params)
        assertEquals(r + (luma - r) * 0.5f, out[0], eps)
        assertEquals(g + (luma - g) * 0.5f, out[1], eps)
        assertEquals(b + (luma - b) * 0.5f, out[2], eps)
    }

    @Test
    fun redBoostIncreasesSaturationWhileKeepingHueAndValue() {
        val params = linearWithProtection(
            RedProtectionParams(
                enabled = true,
                hueCenterDeg = 0f,
                hueRangeDeg = 32f,
                hueToleranceDeg = 24f,
                minSaturation = 0.3f,
                redBoost = 0.5f,
                nonRedDesaturation = 1f,
                feather = 0.25f
            )
        )
        val r = 0.8f
        val g = 0.2f
        val b = 0.2f
        val out = ColorMath.applyPipeline(r, g, b, params)
        // Value (max channel) is preserved.
        assertEquals(0.8f, maxOf(out[0], out[1], out[2]), 1e-3f)
        // Hue is preserved (both remain pure red, i.e. green == blue and hue 0).
        assertEquals(out[1], out[2], eps)
        assertEquals(0f, hueDeg(out[0], out[1], out[2]), 0.5f)
        // Saturation grows: 0.75 * 1.5 clamps to 1.0 -> (0.8, 0.0, 0.0).
        assertTrue(saturation(out) > saturation(floatArrayOf(r, g, b)) + 1e-3f)
        assertEquals(0.8f, out[0], eps)
        assertEquals(0f, out[1], eps)
        assertEquals(0f, out[2], eps)
    }

    @Test
    fun negativeRedBoostRestrainsRed() {
        val params = linearWithProtection(
            RedProtectionParams(enabled = true, redBoost = -0.5f, nonRedDesaturation = 1f)
        )
        val out = ColorMath.applyPipeline(0.8f, 0.2f, 0.2f, params)
        // Value preserved, saturation 0.75 * 0.5 = 0.375 -> min channel 0.8 - 0.6 * 0.5 = 0.5.
        assertEquals(0.8f, maxOf(out[0], out[1], out[2]), 1e-3f)
        assertEquals(0.5f, out[1], eps)
        assertEquals(0.5f, out[2], eps)
        assertTrue(saturation(out) < saturation(floatArrayOf(0.8f, 0.2f, 0.2f)))
        assertEquals(0f, hueDeg(out[0], out[1], out[2]), 0.5f)
    }

    @Test
    fun channelCurvesAreAppliedBeforeMasterCurve() {
        val params = ColorParams(
            master = CurveSpec(
                listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.25f),
                    CurvePoint(1f, 1f)
                )
            ),
            red = CurveSpec(
                listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.6f),
                    CurvePoint(1f, 1f)
                )
            ),
            green = CurveSpec(
                listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.4f),
                    CurvePoint(1f, 1f)
                )
            ),
            blue = Curves.linear(),
            redProtection = RedProtectionParams(enabled = false)
        )
        val input = 0.5f
        val out = ColorMath.applyPipeline(input, input, input, params)
        val expectedR = Curves.evaluate(params.master, Curves.evaluate(params.red, input))
        val expectedG = Curves.evaluate(params.master, Curves.evaluate(params.green, input))
        val expectedB = Curves.evaluate(params.master, Curves.evaluate(params.blue, input))
        assertEquals(expectedR, out[0], eps)
        assertEquals(expectedG, out[1], eps)
        assertEquals(expectedB, out[2], eps)
        assertTrue("red lifts more than green", out[0] > out[1])
    }

    // ---------------------------------------------------------------------------------------------
    // applyWithIntensity
    // ---------------------------------------------------------------------------------------------

    @Test
    fun applyWithIntensityBlendsOriginalAndFiltered() {
        val params = ColorParams(
            master = CurveSpec(
                listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.5f, 0.25f),
                    CurvePoint(1f, 1f)
                )
            ),
            redProtection = RedProtectionParams(enabled = true, redBoost = 0.4f)
        )
        val r = 0.7f
        val g = 0.3f
        val b = 0.3f
        val filtered = ColorMath.applyPipeline(r, g, b, params)

        val zero = ColorMath.applyWithIntensity(r, g, b, params, 0f)
        assertEquals(r, zero[0], eps)
        assertEquals(g, zero[1], eps)
        assertEquals(b, zero[2], eps)

        val one = ColorMath.applyWithIntensity(r, g, b, params, 1f)
        assertEquals(filtered[0], one[0], eps)
        assertEquals(filtered[1], one[1], eps)
        assertEquals(filtered[2], one[2], eps)

        val half = ColorMath.applyWithIntensity(r, g, b, params, 0.5f)
        assertEquals(r + (filtered[0] - r) * 0.5f, half[0], eps)
        assertEquals(g + (filtered[1] - g) * 0.5f, half[1], eps)
        assertEquals(b + (filtered[2] - b) * 0.5f, half[2], eps)

        // Intensity is clamped to [0, 1]; NaN degrades to 0 (identity).
        val above = ColorMath.applyWithIntensity(r, g, b, params, 2f)
        assertEquals(filtered[0], above[0], eps)
        val below = ColorMath.applyWithIntensity(r, g, b, params, -1f)
        assertEquals(r, below[0], eps)
        val nan = ColorMath.applyWithIntensity(r, g, b, params, Float.NaN)
        assertEquals(r, nan[0], eps)
    }

    // ---------------------------------------------------------------------------------------------
    // LutBuilder
    // ---------------------------------------------------------------------------------------------

    @Test
    fun lutHasExpectedSizeAndOpaqueAlpha() {
        val lut = LutBuilder.build(BuiltInPresets.default.params)
        val n = LutBuilder.LUT_SIZE
        assertEquals(33, n)
        assertEquals(n * n * n * 4, lut.size)
        for (i in 3 until lut.size step 4) {
            assertEquals("alpha entry ${(i - 3) / 4}", 255, lut[i].toInt() and 0xFF)
        }
    }

    @Test
    fun lutEntriesMatchPipelineAtGridPoints() {
        val params = BuiltInPresets.byId("crimson").params
        val n = LutBuilder.LUT_SIZE
        val lut = LutBuilder.build(params)
        val gridPoints = listOf(
            intArrayOf(0, 0, 0),
            intArrayOf(16, 8, 24),
            intArrayOf(8, 8, 8),
            intArrayOf(32, 32, 32),
            intArrayOf(10, 20, 5)
        )
        val denom = (n - 1).toFloat()
        for (p in gridPoints) {
            val r = p[0] / denom
            val g = p[1] / denom
            val b = p[2] / denom
            val expected = ColorMath.applyPipeline(r, g, b, params)
            val idx = ((p[2] * n + p[1]) * n + p[0]) * 4
            for (c in 0..2) {
                val actual = (lut[idx + c].toInt() and 0xFF) / 255f
                assertEquals(
                    "channel $c at grid point (${p[0]},${p[1]},${p[2]})",
                    expected[c],
                    actual,
                    1f / 255f + 1e-4f
                )
            }
        }
    }

    @Test
    fun lutIsIndependentOfIntensityField() {
        val base = BuiltInPresets.default.params
        val full = LutBuilder.build(base.copy(intensity = 1f))
        val low = LutBuilder.build(base.copy(intensity = 0.25f))
        assertArrayEquals(full, low)
    }

    // ---------------------------------------------------------------------------------------------
    // HistogramBuilder.fromArgbPixels
    // ---------------------------------------------------------------------------------------------

    @Test
    fun histogramFromArgbPixelsNormalizesAndClassifies() {
        val pixels = IntArray(256)
        for (i in 0 until 128) pixels[i] = 0xFFFF0000.toInt() // opaque red
        for (i in 128 until 256) pixels[i] = 0xFF00FF00.toInt() // opaque green
        val h = HistogramBuilder.fromArgbPixels(pixels)
        assertEquals(64, h.r.size)
        assertEquals(64, h.g.size)
        assertEquals(64, h.b.size)
        assertEquals(64, h.luma.size)

        // Red channel: 128 pixels at 255 (bin 63) and 128 at 0 (bin 0) -> both normalize to 1.
        assertEquals(1f, h.r[63], eps)
        assertEquals(1f, h.r[0], eps)
        assertEquals(0f, h.r[10], 0f)
        assertEquals(1f, h.g[63], eps)
        assertEquals(1f, h.g[0], eps)
        // Blue channel is always 0: only bin 0 is populated.
        assertEquals(1f, h.b[0], eps)
        for (i in 1 until 64) assertEquals(0f, h.b[i], 0f)

        // Rec.709 luma: red -> 0.2126 -> bin 13 (13.6 * 64), green -> 0.7152 -> bin 45.
        assertEquals(1f, h.luma[13], eps)
        assertEquals(1f, h.luma[45], eps)
        assertEquals(1f, h.luma.maxOrNull() ?: 0f, 0f)

        // Every bin is in [0, 1].
        for (i in 0 until 64) {
            assertTrue(h.r[i] in 0f..1f)
            assertTrue(h.g[i] in 0f..1f)
            assertTrue(h.b[i] in 0f..1f)
            assertTrue(h.luma[i] in 0f..1f)
        }

        // dataFor selects the matching channel.
        assertArrayEquals(h.r, h.dataFor(CurveChannel.RED), 0f)
        assertArrayEquals(h.g, h.dataFor(CurveChannel.GREEN), 0f)
        assertArrayEquals(h.b, h.dataFor(CurveChannel.BLUE), 0f)
        assertArrayEquals(h.luma, h.dataFor(CurveChannel.MASTER), 0f)
    }

    @Test
    fun histogramSkipsTransparentPixels() {
        val pixels = intArrayOf(
            0x00FF0000, // alpha 0: skipped
            0x07FF0000, // alpha 7 (< 8): skipped
            0xFF0000FF.toInt(), // opaque blue
            0xFF0000FF.toInt() // opaque blue
        )
        val h = HistogramBuilder.fromArgbPixels(pixels)
        assertEquals(0f, h.r[63], 0f) // transparent red pixels were skipped
        assertEquals(1f, h.b[63], eps)
        assertEquals(1f, h.b.maxOrNull() ?: 0f, 0f)
        assertEquals(1f, h.luma.maxOrNull() ?: 0f, 0f)

        // An empty histogram (all pixels transparent or zero-length input) is all zeros.
        val empty = HistogramBuilder.fromArgbPixels(intArrayOf(0, 0x00FFFFFF, 0x07000000))
        for (v in empty.r) assertEquals(0f, v, 0f)
        for (v in empty.g) assertEquals(0f, v, 0f)
        for (v in empty.b) assertEquals(0f, v, 0f)
        for (v in empty.luma) assertEquals(0f, v, 0f)

        val zeroLength = HistogramBuilder.fromArgbPixels(IntArray(0))
        for (v in zeroLength.r) assertEquals(0f, v, 0f)
        for (v in zeroLength.luma) assertEquals(0f, v, 0f)

        // Histogram.empty() is all zeros as well.
        val fromEmpty = Histogram.empty()
        for (v in fromEmpty.r) assertEquals(0f, v, 0f)
        for (v in fromEmpty.g) assertEquals(0f, v, 0f)
        for (v in fromEmpty.b) assertEquals(0f, v, 0f)
        for (v in fromEmpty.luma) assertEquals(0f, v, 0f)
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers for colour-space assertions
    // ---------------------------------------------------------------------------------------------

    private fun saturation(rgb: FloatArray): Float {
        val mx = max(rgb[0], max(rgb[1], rgb[2]))
        val mn = min(rgb[0], min(rgb[1], rgb[2]))
        return if (mx <= 0f) 0f else (mx - mn) / mx
    }

    private fun hueDeg(r: Float, g: Float, b: Float): Float {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val c = mx - mn
        if (c <= 0f) return 0f
        var h = when (mx) {
            r -> ((g - b) / c).let { if (it < 0f) it + 6f else it }
            g -> (b - r) / c + 2f
            else -> (r - g) / c + 4f
        }
        h *= 60f
        if (h < 0f) h += 360f
        return h
    }
}
