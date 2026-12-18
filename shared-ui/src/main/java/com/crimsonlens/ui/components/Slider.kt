package com.crimsonlens.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType

/**
 * Material3 slider restyled: inactive track = Outline (#2C2F35), active track and thumb = accent,
 * no tick marks, generous 48dp touch height.
 */
@Composable
fun CrimsonSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = CrimsonColors.Accent,
    onValueChangeFinished: (() -> Unit)? = null
) {
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.4f),
        enabled = enabled,
        valueRange = valueRange,
        steps = 0,
        onValueChangeFinished = onValueChangeFinished,
        colors = SliderDefaults.colors(
            thumbColor = accent,
            activeTrackColor = accent,
            inactiveTrackColor = CrimsonColors.Outline,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
            disabledThumbColor = CrimsonColors.TextTertiary,
            disabledActiveTrackColor = CrimsonColors.Outline,
            disabledInactiveTrackColor = CrimsonColors.OutlineSoft,
            disabledActiveTickColor = Color.Transparent,
            disabledInactiveTickColor = Color.Transparent
        )
    )
}

/** Label + tabular value readout on top of a [CrimsonSlider]. */
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    valueText: (Float) -> String = { formatPercent(it) },
    enabled: Boolean = true,
    accent: Color = CrimsonColors.Accent,
    onValueChangeFinished: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp)
            .alpha(if (enabled) 1f else 0.55f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = CrimsonType.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                color = CrimsonColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valueText(value),
                style = CrimsonType.Numeric.copy(fontSize = 14.sp),
                color = if (enabled) CrimsonColors.TextPrimary else CrimsonColors.TextSecondary,
                maxLines = 1
            )
        }
        CrimsonSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier,
            enabled = enabled,
            accent = accent,
            onValueChangeFinished = onValueChangeFinished
        )
    }
}
