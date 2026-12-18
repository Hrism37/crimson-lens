package com.crimsonlens.color

/**
 * Builds a 3D color lookup table for the shader pipeline.
 *
 * Layout: [LUT_SIZE]^3 RGBA8 entries, R varies fastest, then G, then B:
 * `index = ((b * N + g) * N + r) * 4`. Entry (r, g, b) holds the pipeline result evaluated at
 * the normalized grid point (r/(N-1), g/(N-1), b/(N-1)) with alpha 255.
 * Intensity is NOT baked into the LUT; the shader blends by uIntensity.
 */
object LutBuilder {
    const val LUT_SIZE = 33

    fun build(params: ColorParams): ByteArray {
        val n = LUT_SIZE
        val pipeline = ColorPipeline(params)
        val out = ByteArray(n * n * n * 4)
        val denom = (n - 1).toFloat()
        var idx = 0
        for (b in 0 until n) {
            val bf = b / denom
            for (g in 0 until n) {
                val gf = g / denom
                for (r in 0 until n) {
                    val c = pipeline.apply(r / denom, gf, bf)
                    out[idx] = toByte(c[0])
                    out[idx + 1] = toByte(c[1])
                    out[idx + 2] = toByte(c[2])
                    out[idx + 3] = 0xFF.toByte()
                    idx += 4
                }
            }
        }
        return out
    }

    private fun toByte(v: Float): Byte {
        val c = if (v.isNaN()) 0f else v.coerceIn(0f, 1f)
        return (c * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
    }
}
