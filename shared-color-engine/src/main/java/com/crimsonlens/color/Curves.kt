package com.crimsonlens.color

import kotlinx.serialization.Serializable

/** One control point of a tone curve. Both coordinates live in the unit square [0, 1]. */
@Serializable
data class CurvePoint(val x: Float, val y: Float)

/** A tone curve defined by its control points. Coordinates are normalized to [0, 1]. */
@Serializable
data class CurveSpec(val points: List<CurvePoint>)

enum class CurveChannel(val label: String) {
    MASTER("RGB"),
    RED("R"),
    GREEN("G"),
    BLUE("B")
}

/**
 * Monotone cubic Hermite (PCHIP / Fritsch–Carlson) curve math.
 *
 * All public operations are pure, never throw on malformed input, and return a canonical
 * curve: points sorted by x, clamped to [0, 1], with fixed endpoints at x = 0 and x = 1 and
 * at least 0.01 between neighbouring x coordinates.
 */
object Curves {
    const val MAX_POINTS = 17

    private const val MIN_GAP = 0.01f

    // addPoint() clamps into this range so the new point is guaranteed to survive sanitize()
    // (0.01f minus float rounding can dip below MIN_GAP near the endpoints).
    private const val ADD_MIN_X = 0.02f
    private const val ADD_MAX_X = 0.98f

    /** Identity curve: (0,0) → (1,1). */
    fun linear(): CurveSpec = CurveSpec(listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f)))

    /**
     * Normalizes an arbitrary point list into a valid curve:
     *  - non-finite coordinates are replaced (x → 0.5, y → 0.5) and everything is clamped
     *  - points are sorted by x, the first point's x becomes 0, the last point's x becomes 1
     *    (their y values are preserved)
     *  - interior points closer than 0.01 to the previously kept point or to x = 1 are dropped
     *  - at most [MAX_POINTS] points are kept
     *  - an empty spec yields [linear], a single point yields a flat curve
     */
    fun sanitize(spec: CurveSpec): CurveSpec {
        val raw = spec.points
        if (raw.isEmpty()) return linear()
        val pts = raw
            .map { CurvePoint(safe01(it.x), safe01(it.y)) }
            .sortedBy { it.x }
        if (pts.size == 1) {
            val y = pts[0].y
            return CurveSpec(listOf(CurvePoint(0f, y), CurvePoint(1f, y)))
        }
        val firstY = pts.first().y
        val lastY = pts.last().y
        val interior = ArrayList<CurvePoint>(MAX_POINTS)
        var lastX = 0f
        for (i in 1 until pts.size - 1) {
            val p = pts[i]
            if (p.x - lastX >= MIN_GAP && 1f - p.x >= MIN_GAP) {
                interior.add(CurvePoint(p.x, p.y))
                lastX = p.x
                if (interior.size >= MAX_POINTS - 2) break
            }
        }
        val out = ArrayList<CurvePoint>(interior.size + 2)
        out.add(CurvePoint(0f, firstY))
        out.addAll(interior)
        out.add(CurvePoint(1f, lastY))
        return CurveSpec(out)
    }

    /** Evaluates the curve at [x] using monotone cubic Hermite interpolation; result is in [0, 1]. */
    fun evaluate(spec: CurveSpec, x: Float): Float = PreparedCurve.from(spec).eval(x)

    /**
     * Samples the curve at [size] evenly spaced positions x = i / (size - 1).
     * Returns an empty array when [size] <= 0.
     */
    fun sample(spec: CurveSpec, size: Int = 256): FloatArray {
        if (size <= 0) return FloatArray(0)
        val prepared = PreparedCurve.from(spec)
        val out = FloatArray(size)
        if (size == 1) {
            out[0] = prepared.eval(0f)
            return out
        }
        val denom = (size - 1).toFloat()
        for (i in 0 until size) {
            out[i] = prepared.eval(i / denom)
        }
        return out
    }

    /**
     * Adds a point at ([x], [y]) clamped into the unit square. Returns the sanitized curve
     * unchanged once it already holds [MAX_POINTS] points.
     */
    fun addPoint(spec: CurveSpec, x: Float, y: Float): CurveSpec {
        val base = sanitize(spec)
        if (base.points.size >= MAX_POINTS) return base
        val cx = if (x.isFinite()) x.coerceIn(ADD_MIN_X, ADD_MAX_X) else 0.5f
        val cy = safe01(y)
        val list = ArrayList<CurvePoint>(base.points.size + 1)
        list.addAll(base.points)
        list.add(CurvePoint(cx, cy))
        return sanitize(CurveSpec(list))
    }

    /**
     * Removes the point at [index]. The first and the last point (x = 0 and x = 1) can never be
     * removed; out-of-range indices leave the curve untouched.
     */
    fun removePoint(spec: CurveSpec, index: Int): CurveSpec {
        val base = sanitize(spec)
        val pts = base.points
        if (index <= 0 || index >= pts.size - 1) return base
        val list = ArrayList<CurvePoint>(pts.size - 1)
        for (i in pts.indices) {
            if (i != index) list.add(pts[i])
        }
        return sanitize(CurveSpec(list))
    }

    /**
     * Moves the point at [index] to ([x], [y]).
     * Endpoint x stays fixed at 0 / 1; an interior point's x is constrained to at least 0.01
     * away from its neighbours; y is clamped into [0, 1]. Invalid indices leave the curve alone.
     */
    fun movePoint(spec: CurveSpec, index: Int, x: Float, y: Float): CurveSpec {
        val base = sanitize(spec)
        val pts = base.points
        if (index !in pts.indices) return base
        val cy = safe01(y)
        val cx: Float = when {
            index == 0 -> 0f
            index == pts.size - 1 -> 1f
            else -> {
                // Extra 1e-5 margin so float rounding cannot leave a gap marginally under
                // MIN_GAP, which would make the next sanitize() drop the dragged point.
                val margin = 1e-5f
                val lo = pts[index - 1].x + MIN_GAP + margin
                val hi = pts[index + 1].x - MIN_GAP - margin
                val requested = if (x.isFinite()) x else pts[index].x
                if (lo <= hi) requested.coerceIn(lo, hi) else (pts[index - 1].x + pts[index + 1].x) * 0.5f
            }
        }
        val list = ArrayList<CurvePoint>(pts.size)
        for (i in pts.indices) {
            list.add(if (i == index) CurvePoint(cx, cy) else pts[i])
        }
        return CurveSpec(list)
    }

    /** Index of the point closest to ([x], [y]) by Euclidean distance in the unit square. */
    fun nearestIndex(spec: CurveSpec, x: Float, y: Float): Int {
        val pts = sanitize(spec).points
        val qx = if (x.isFinite()) x else 0f
        val qy = if (y.isFinite()) y else 0f
        var best = 0
        var bestDist = Float.MAX_VALUE
        for (i in pts.indices) {
            val dx = pts[i].x - qx
            val dy = pts[i].y - qy
            val d = dx * dx + dy * dy
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    private fun safe01(v: Float, fallback: Float = 0.5f): Float =
        if (v.isFinite()) v.coerceIn(0f, 1f) else fallback
}

/**
 * Sanitized curve with precomputed PCHIP slopes. Used by the per-pixel pipeline so that
 * evaluating a curve does not re-sort or re-allocate anything. Internal on purpose.
 */
internal class PreparedCurve private constructor(
    private val xs: FloatArray,
    private val ys: FloatArray,
    private val slopes: FloatArray
) {
    fun eval(x: Float): Float {
        val n = xs.size
        if (n < 2) return if (n == 1) ys[0] else 0f
        val cx = if (x.isFinite()) x.coerceIn(0f, 1f) else 0f
        if (cx <= xs[0]) return ys[0]
        if (cx >= xs[n - 1]) return ys[n - 1]

        // Binary search for the segment [lo, hi] containing cx.
        var lo = 0
        var hi = n - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (xs[mid] <= cx) lo = mid else hi = mid
        }
        val i = lo
        val h = xs[i + 1] - xs[i]
        if (h <= 0f) return ys[i]

        val t = ((cx - xs[i]) / h).coerceIn(0f, 1f)
        val t2 = t * t
        val t3 = t2 * t
        val h00 = 2f * t3 - 3f * t2 + 1f
        val h10 = t3 - 2f * t2 + t
        val h01 = -2f * t3 + 3f * t2
        val h11 = t3 - t2
        val y = h00 * ys[i] + h10 * h * slopes[i] + h01 * ys[i + 1] + h11 * h * slopes[i + 1]
        if (!y.isFinite()) return ys[i]
        return y.coerceIn(0f, 1f)
    }

    companion object {
        fun from(spec: CurveSpec): PreparedCurve {
            val pts = Curves.sanitize(spec).points
            val n = pts.size
            val xs = FloatArray(n) { pts[it].x }
            val ys = FloatArray(n) { pts[it].y }
            val m = FloatArray(n)
            if (n == 2) {
                val d = (ys[1] - ys[0]) / (xs[1] - xs[0])
                m[0] = d
                m[1] = d
            } else if (n > 2) {
                val h = FloatArray(n - 1) { xs[it + 1] - xs[it] }
                val delta = FloatArray(n - 1) { (ys[it + 1] - ys[it]) / h[it] }
                // Interior slopes: weighted harmonic mean of the adjacent secant slopes
                // (Fritsch–Carlson). Zero at local extrema prevents overshoot.
                for (i in 1 until n - 1) {
                    val d0 = delta[i - 1]
                    val d1 = delta[i]
                    if (d0 == 0f || d1 == 0f || (d0 > 0f) != (d1 > 0f)) {
                        m[i] = 0f
                    } else {
                        val w1 = 2f * h[i] + h[i - 1]
                        val w2 = h[i] + 2f * h[i - 1]
                        m[i] = (w1 + w2) / (w1 / d0 + w2 / d1)
                    }
                }
                // Endpoint slopes: one-sided three-point estimate, limited so the first/last
                // segment remains monotone.
                m[0] = endpointSlope(h[0], h[1], delta[0], delta[1])
                m[n - 1] = endpointSlope(h[n - 2], h[n - 3], delta[n - 2], delta[n - 3])
            }
            return PreparedCurve(xs, ys, m)
        }

        private fun endpointSlope(h0: Float, h1: Float, d0: Float, d1: Float): Float {
            var m = ((2f * h0 + h1) * d0 - h0 * d1) / (h0 + h1)
            if (m == 0f || (m > 0f) != (d0 > 0f)) {
                m = 0f
            } else if ((d0 > 0f) != (d1 > 0f) && kotlin.math.abs(m) > 3f * kotlin.math.abs(d0)) {
                m = 3f * d0
            }
            return m
        }
    }
}
