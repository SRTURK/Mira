package com.mira.capture

/** Approximate the illuminant on the Planckian locus, then neutralize its sensor RGB.
 * Internal channel order is R, G-even, B, G-odd. Camera2 requests use RGGB.
 */
internal fun sensorGains(kelvin: Int, matrix: FloatArray?): FloatArray {
    val t = 1000.0 / kelvin.coerceIn(2300, 10000)
    val x = if (kelvin <= 4000)
        ((-0.2661239 * t - 0.2343589) * t + 0.8776956) * t + 0.179910
    else
        ((-3.0258469 * t + 2.1070379) * t + 0.2226347) * t + 0.240390
    val y = if (kelvin <= 4000)
        ((-0.9549476 * x - 1.37418593) * x + 2.09137015) * x - 0.16748867
    else
        ((3.081758 * x - 5.8733867) * x + 3.75112997) * x - 0.37001483
    if (matrix != null) {
        fun response(i: Int) = matrix[i] * x + matrix[i + 1] * y + matrix[i + 2] * (1.0 - x - y)
        val r = response(0)
        val g = response(3)
        val b = response(6)
        if (r > 0 && b > 0 && g > 0 && (r + g + b).isFinite()) {
            return floatArrayOf((g / r).toFloat().coerceIn(1f, 6f), 1f,
                (g / b).toFloat().coerceIn(1f, 6f), 1f)
        }
    }
    // Some cameras omit calibration. Keep the fallback monotonic around daylight.
    val warmth = kelvin.coerceIn(2300, 10000) / 5200f
    return floatArrayOf(1f + warmth, 1f, 1f + 0.8f / warmth, 1f)
}
