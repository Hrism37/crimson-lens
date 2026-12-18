package com.crimsonlens.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.crimsonlens.color.ColorMath
import com.crimsonlens.color.ColorParams
import com.crimsonlens.color.Preset
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType

/** Applies the preset's pipeline to a base color and blends by intensity. */
private fun simulatedColor(r: Float, g: Float, b: Float, params: ColorParams): Color {
    val out = ColorMath.applyPipeline(r, g, b, params)
    val t = params.intensity.coerceIn(0f, 1f)
    fun mix(orig: Float, v: Float): Float = (orig + (v.coerceIn(0f, 1f) - orig) * t).coerceIn(0f, 1f)
    return Color(mix(r, out[0]), mix(g, out[1]), mix(b, out[2]), 1f)
}

/**
 * Fixed 116 x 84dp preset tile. Selected = 1.5dp crimson outline + crimson dot.
 * A small strip previews how the preset treats dark red, mid gray and light gray.
 */
@Composable
fun PresetCard(
    preset: Preset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    val swatches = remember(preset.params) {
        listOf(
            simulatedColor(0.42f, 0.07f, 0.07f, preset.params),
            simulatedColor(0.50f, 0.50f, 0.50f, preset.params),
            simulatedColor(0.88f, 0.88f, 0.88f, preset.params)
        )
    }
    Column(
        modifier = modifier
            .width(116.dp)
            .height(84.dp)
            .clip(shape)
            .background(if (selected) CrimsonColors.SurfaceHigh else CrimsonColors.SurfaceAlt)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) CrimsonColors.Accent else CrimsonColors.Outline,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
        ) {
            val gap = 3.dp.toPx()
            val seg = ((size.width - 2f * gap) / 3f).coerceAtLeast(1f)
            val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            val h = size.height
            swatches.forEachIndexed { i, color ->
                drawRoundRect(
                    color = color,
                    topLeft = Offset(i * (seg + gap), 0f),
                    size = Size(seg, h),
                    cornerRadius = radius
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = preset.name,
                style = CrimsonType.Label.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
                color = CrimsonColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(CrimsonColors.Accent)
                )
            }
        }
    }
}

/** Horizontal preset chooser: LazyRow with 10dp spacing and 16dp content padding. */
@Composable
fun PresetRow(
    presets: List<Preset>,
    selectedId: String,
    onSelect: (Preset) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(presets, key = { it.id }) { preset ->
            PresetCard(
                preset = preset,
                selected = preset.id == selectedId,
                onClick = { onSelect(preset) }
            )
        }
    }
}
