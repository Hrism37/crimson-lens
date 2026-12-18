package com.crimsonlens.ui.components

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Formats a 0..1 fraction as a percentage, e.g. 0.85f -> "85%".
 * With [digits] > 0, 0.1234f -> "12.3%" (digits = 1).
 */
fun formatPercent(value: Float, digits: Int = 0): String {
    if (!value.isFinite()) return "--"
    val pct = value * 100f
    return if (digits <= 0) {
        "${pct.roundToInt()}%"
    } else {
        String.format(Locale.US, "%.${digits.coerceAtMost(6)}f%%", pct)
    }
}

/** Formats a signed decimal, e.g. 0.35f -> "+0.35", -0.2f -> "-0.20". */
fun formatSigned(value: Float, digits: Int = 2): String {
    if (!value.isFinite()) return "--"
    val d = digits.coerceIn(0, 6)
    return String.format(Locale.US, "%+.${d}f", value)
}
