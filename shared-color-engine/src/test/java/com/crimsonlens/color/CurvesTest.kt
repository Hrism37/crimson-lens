package com.crimsonlens.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CurvesTest {
    private val eps = 1e-4f

    // ---- linear curve ----

    @Test
    fun linearCurveIsIdentity() {
        val spec = Curves.linear()
        assertEquals(2, spec.points.size)
        val p0 = spec.points[0]
        val p1 = spec.points[1]
        assertEquals(0f, p0.x, 0f)
        assertEquals(0f, p0.y, 0f)
        assertEquals(1f, p1.x, 0f)
        assertEquals(1f, p1.y, 0f)
        for (i in 0..20) {
            val x = i / 20f
            assertEquals(x, Curves.evaluate(spec, x), eps)
        }
    }

    @Test
    fun sampleReturnsRequestedSizeAndEndpoints() {
        val spec = Curves.linear()
        val s = Curves.sample(spec, 129)
        assertEquals(129, s.size)
        assertEquals(0f, s[0], eps)
        assertEquals(1f, s[128], eps)
        // Linear curve sampled on a grid stays linear.
        for (i in s.indices) {
            assertEquals(i / 128f, s[i], eps)
        }
        assertEquals(0, Curves.sample(spec, 0).size)
        assertEquals(1, Curves.sample(spec, 1).size)
        assertEquals(256, Curves.sample(spec).size)
    }

    @Test
    fun evaluateClampsOutOfRangeInputs() {
        val spec = CurveSpec(listOf(CurvePoint(0f, 0.2f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 0.9f)))
        assertEquals(0.2f, Curves.evaluate(spec, -1f), eps)
        assertEquals(0.2f, Curves.evaluate(spec, -0.0001f), eps)
        assertEquals(0.9f, Curves.evaluate(spec, 1.5f), eps)
        assertEquals(0.9f, Curves.evaluate(spec, 1f), eps)
    }

    @Test
    fun evaluateIsRobustToNonFiniteInput() {
        val spec = Curves.linear()
        val values = floatArrayOf(Curves.evaluate(spec, Float.NaN), Curves.evaluate(spec, Float.POSITIVE_INFINITY), Curves.evaluate(spec, Float.NEGATIVE_INFINITY))
        for (v in values) {
            assertTrue(v.isFinite())
            assertTrue(v in 0f..1f)
        }
    }

    // ---- monotone interpolation ----

    @Test
    fun monotoneDataProducesMonotoneCurveWithoutOvershoot() {
        val spec = CurveSpec(listOf(
            CurvePoint(0f, 0f),
            CurvePoint(0.1f, 0.5f),
            CurvePoint(0.2f, 0.55f),
            CurvePoint(0.6f, 0.6f),
            CurvePoint(1f, 1f)
        ))
        val s = Curves.sample(spec, 512)
        for (i in 1 until s.size) {
            assertTrue("curve decreased at $i: ${s[i - 1]} -> ${s[i]}", s[i] >= s[i - 1] - 1e-6f)
        }
        for (v in s) {
            assertTrue("value out of range: $v", v in 0f..1f)
        }
        // Steep rise on the first segment must not overshoot above the next control point's y.
        val midway = Curves.evaluate(spec, 0.05f)
        assertTrue(midway > 0.05f && midway < 0.55f)
    }

    @Test
    fun decreasingDataStaysWithinControlPointBounds() {
        val spec = CurveSpec(listOf(
            CurvePoint(0f, 1f),
            CurvePoint(0.3f, 0.8f),
            CurvePoint(0.6f, 0.75f),
            CurvePoint(1f, 0f)
        ))
        val s = Curves.sample(spec, 256)
        for (i in 1 until s.size) {
            assertTrue(s[i] <= s[i - 1] + 1e-6f)
        }
        for (v in s) {
            assertTrue(v in 0f..1f)
        }
    }

    @Test
    fun curvePassesThroughItsControlPoints() {
        val pts = listOf(CurvePoint(0f, 0f), CurvePoint(0.25f, 0.22f), CurvePoint(0.5f, 0.52f), CurvePoint(0.75f, 0.79f), CurvePoint(1f, 1f))
        val spec = CurveSpec(pts)
        for (p in pts) {
            assertEquals(p.y, Curves.evaluate(spec, p.x), eps)
        }
    }

    // ---- addPoint ----

    @Test
    fun addPointInsertsPoint() {
        val base = Curves.linear()
        val added = Curves.addPoint(base, 0.5f, 0.7f)
        assertEquals(3, added.points.size)
        assertEquals(0.5f, added.points[1].x, eps)
        assertEquals(0.7f, added.points[1].y, eps)
        assertEquals(0.7f, Curves.evaluate(added, 0.5f), eps)
    }

    @Test
    fun addPointClampsCoordinates() {
        val base = Curves.linear()
        val right = Curves.addPoint(base, 5f, 0.5f)
        val rightPoint = right.points[right.points.size - 2]
        assertTrue(rightPoint.x <= 0.98f + eps)
        assertTrue(rightPoint.x > 0.9f)

        val left = Curves.addPoint(base, -5f, 0.5f)
        assertTrue(left.points[1].x >= 0.02f - eps)
        assertTrue(left.points[1].x < 0.1f)

        val top = Curves.addPoint(base, 0.5f, 9f)
        assertEquals(1f, top.points[1].y, 0f)
        val bottom = Curves.addPoint(base, 0.5f, -9f)
        assertEquals(0f, bottom.points[1].y, 0f)
    }

    @Test
    fun addPointRespectsMaxPoints() {
        var spec = Curves.linear()
        for (i in 1..20) {
            val x = i / 21f
            spec = Curves.addPoint(spec, x, x)
        }
        assertEquals(Curves.MAX_POINTS, spec.points.size)
        // Subsequent adds are a no-op that keeps the curve valid.
        val again = Curves.addPoint(spec, 0.5f, 0.2f)
        assertEquals(Curves.MAX_POINTS, again.points.size)
        assertValid(again)
    }

    @Test
    fun addPointNeverProducesInvalidCurve() {
        val base = CurveSpec(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 1f)))
        val specs = listOf(
            Curves.addPoint(base, 0.5f, 0.2f),
            Curves.addPoint(base, Float.NaN, Float.NaN),
            Curves.addPoint(base, 0.495f, 0.8f),
            Curves.addPoint(base, 0.01f, 0.1f)
        )
        for (s in specs) {
            assertValid(s)
            assertTrue(s.points.size <= Curves.MAX_POINTS)
        }
    }

    // ---- removePoint ----

    @Test
    fun removePointNeverRemovesEndpoints() {
        val three = CurveSpec(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.75f), CurvePoint(1f, 1f)))
        val keepFirst = Curves.removePoint(three, 0)
        assertEquals(3, keepFirst.points.size)
        assertEquals(0f, keepFirst.points[0].x, 0f)

        val keepLast = Curves.removePoint(three, 2)
        assertEquals(3, keepLast.points.size)
        assertEquals(1f, keepLast.points[2].x, 0f)

        val removed = Curves.removePoint(three, 1)
        assertEquals(2, removed.points.size)
        assertEquals(0f, removed.points[0].x, 0f)
        assertEquals(1f, removed.points[1].x, 0f)
        assertEquals(0.5f, Curves.evaluate(removed, 0.5f), eps)
    }

    @Test
    fun removePointIgnoresInvalidIndex() {
        val three = CurveSpec(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.75f), CurvePoint(1f, 1f)))
        assertEquals(three, Curves.removePoint(three, -1))
        assertEquals(three, Curves.removePoint(three, 3))
        assertEquals(three, Curves.removePoint(three, 100))
    }

    // ---- movePoint ----

    @Test
    fun movePointKeepsEndpointXFixed() {
        val three = CurveSpec(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 1f)))
        val movedFirst = Curves.movePoint(three, 0, 0.4f, 0.6f)
        assertEquals(0f, movedFirst.points[0].x, 0f)
        assertEquals(0.6f, movedFirst.points[0].y, eps)

        val movedLast = Curves.movePoint(three, 2, 0.1f, 0.2f)
        assertEquals(1f, movedLast.points[2].x, 0f)
        assertEquals(0.2f, movedLast.points[2].y, eps)
    }

    @Test
    fun movePointConstrainsInteriorXBetweenNeighbours() {
        val three = CurveSpec(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 1f)))
        val right = Curves.movePoint(three, 1, 5f, 0.3f)
        assertEquals(0.99f, right.points[1].x, 1e-4f)
        assertEquals(0.3f, right.points[1].y, eps)

        val left = Curves.movePoint(three, 1, -5f, 0.3f)
        assertEquals(0.01f, left.points[1].x, 1e-4f)

        val five = CurveSpec(listOf(
            CurvePoint(0f, 0f), CurvePoint(0.2f, 0.2f), CurvePoint(0.5f, 0.5f),
            CurvePoint(0.8f, 0.8f), CurvePoint(1f, 1f)
        ))
        // Moving the middle point onto its right neighbour keeps a 0.01 gap.
        val squeezed = Curves.movePoint(five, 2, 0.79f, 0.5f)
        assertTrue(squeezed.points[2].x <= squeezed.points[3].x - 0.01f + 1e-5f)
        // Moving the second point onto its left neighbour keeps a 0.01 gap.
        val squeezedLeft = Curves.movePoint(five, 1, 0.01f, 0.5f)
        assertTrue(squeezedLeft.points[1].x >= squeezedLeft.points[0].x + 0.01f - 1e-5f)
        assertValid(right)
        assertValid(left)
        assertValid(squeezed)
    }

    @Test
    fun movePointClampsYAndIgnoresInvalidIndex() {
        val three = CurveSpec(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 1f)))
        val high = Curves.movePoint(three, 1, 0.5f, 10f)
        assertEquals(1f, high.points[1].y, 0f)
        val low = Curves.movePoint(three, 1, 0.5f, -10f)
        assertEquals(0f, low.points[1].y, 0f)
        assertEquals(three, Curves.movePoint(three, 5, 0.2f, 0.2f))
        assertEquals(three, Curves.movePoint(three, -1, 0.2f, 0.2f))
    }

    // ---- nearestIndex ----

    @Test
    fun nearestIndexUsesEuclideanDistance() {
        val linear = Curves.linear()
        assertEquals(0, Curves.nearestIndex(linear, 0.02f, 0.02f))
        assertEquals(1, Curves.nearestIndex(linear, 0.98f, 0.97f))

        val three = CurveSpec(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.9f), CurvePoint(1f, 1f)))
        assertEquals(1, Curves.nearestIndex(three, 0.48f, 0.85f))
        assertEquals(0, Curves.nearestIndex(three, 0.1f, 0.05f))
        assertEquals(2, Curves.nearestIndex(three, 0.95f, 0.8f))
    }

    @Test
    fun nearestIndexHandlesMalformedQuery() {
        val spec = Curves.linear()
        val idx = Curves.nearestIndex(spec, Float.NaN, Float.POSITIVE_INFINITY)
        assertTrue(idx in 0 until spec.points.size)
    }

    // ---- sanitize ----

    @Test
    fun sanitizeEmptyAndSinglePoint() {
        val empty = Curves.sanitize(CurveSpec(emptyList()))
        assertEquals(Curves.linear(), empty)

        val single = Curves.sanitize(CurveSpec(listOf(CurvePoint(0.3f, 0.7f))))
        assertEquals(2, single.points.size)
        assertEquals(0f, single.points[0].x, 0f)
        assertEquals(0.7f, single.points[0].y, eps)
        assertEquals(1f, single.points[1].x, 0f)
        assertEquals(0.7f, single.points[1].y, eps)
    }

    @Test
    fun sanitizeSortsAndFixesEndpoints() {
        val malformed = CurveSpec(listOf(
            CurvePoint(0.8f, 0.2f),
            CurvePoint(0.2f, 0.4f),
            CurvePoint(0.5f, 0.9f),
            CurvePoint(0.9f, 0.7f)
        ))
        val clean = Curves.sanitize(malformed)
        assertEquals(4, clean.points.size)
        assertEquals(listOf(0f, 0.5f, 0.8f, 1f), clean.points.map { it.x })
        assertEquals(listOf(0.4f, 0.9f, 0.2f, 0.7f), clean.points.map { it.y })
        assertValid(clean)
    }

    @Test
    fun sanitizeClampsCoordinates() {
        val malformed = CurveSpec(listOf(
            CurvePoint(-2f, -1f),
            CurvePoint(0.5f, 2f),
            CurvePoint(3f, 0.5f)
        ))
        val clean = Curves.sanitize(malformed)
        for (p in clean.points) {
            assertTrue(p.x in 0f..1f)
            assertTrue(p.y in 0f..1f)
        }
        assertEquals(0f, clean.points[0].x, 0f)
        assertEquals(0f, clean.points[0].y, 0f)
        assertEquals(1f, clean.points[clean.points.size - 1].x, 0f)
        assertEquals(0.5f, clean.points[clean.points.size - 1].y, eps)
        assertValid(clean)
    }

    @Test
    fun sanitizeDeduplicatesCloseX() {
        val malformed = CurveSpec(listOf(
            CurvePoint(0f, 0f),
            CurvePoint(0.5f, 0.2f),
            CurvePoint(0.5f, 0.8f),
            CurvePoint(0.505f, 0.9f),
            CurvePoint(0.9f, 0.4f),
            CurvePoint(0.995f, 0.6f),
            CurvePoint(1f, 1f)
        ))
        val clean = Curves.sanitize(malformed)
        assertValid(clean)
        for (i in 1 until clean.points.size) {
            assertTrue(
                "gap too small at $i: ${clean.points[i - 1].x} -> ${clean.points[i].x}",
                clean.points[i].x - clean.points[i - 1].x >= 0.01f - 1e-5f
            )
        }
        // 0.505f and 0.995f are too close to their kept predecessors.
        assertFalse(clean.points.any { abs(it.x - 0.505f) < 1e-6f })
        assertFalse(clean.points.any { abs(it.x - 0.995f) < 1e-6f })
    }

    @Test
    fun sanitizeHandlesNonFiniteAndLimitsPointCount() {
        val malformed = ArrayList<CurvePoint>()
        for (i in 0 until 40) {
            val x = when (i % 4) {
                0 -> Float.NaN
                1 -> Float.POSITIVE_INFINITY
                2 -> i / 40f
                else -> -i.toFloat()
            }
            val y = when (i % 3) {
                0 -> Float.NaN
                1 -> Float.NEGATIVE_INFINITY
                else -> i / 40f
            }
            malformed.add(CurvePoint(x, y))
        }
        val clean = Curves.sanitize(CurveSpec(malformed))
        assertValid(clean)
        assertTrue(clean.points.size <= Curves.MAX_POINTS)
        val v = Curves.evaluate(clean, 0.37f)
        assertTrue(v.isFinite() && v in 0f..1f)
    }

    @Test
    fun sanitizeIsIdempotent() {
        val malformed = CurveSpec(listOf(
            CurvePoint(0.7f, 0.8f),
            CurvePoint(0.1f, 0.2f),
            CurvePoint(0.1f, 0.3f),
            CurvePoint(Float.NaN, 0.5f),
            CurvePoint(2f, 0.9f)
        ))
        val once = Curves.sanitize(malformed)
        val twice = Curves.sanitize(once)
        assertEquals(once, twice)
    }

    private fun assertValid(spec: CurveSpec) {
        val pts = spec.points
        assertTrue("needs at least 2 points", pts.size >= 2)
        assertTrue("too many points: ${pts.size}", pts.size <= Curves.MAX_POINTS)
        assertEquals(0f, pts.first().x, 0f)
        assertEquals(1f, pts.last().x, 0f)
        for (i in pts.indices) {
            val p = pts[i]
            assertTrue(p.x.isFinite() && p.y.isFinite())
            assertTrue(p.x in 0f..1f)
            assertTrue(p.y in 0f..1f)
            if (i > 0) {
                assertTrue(
                    "x not increasing at $i: ${pts[i - 1].x} -> ${p.x}",
                    p.x - pts[i - 1].x >= 0.01f - 1e-5f
                )
            }
        }
    }
}
