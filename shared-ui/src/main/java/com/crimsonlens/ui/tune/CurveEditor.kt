package com.crimsonlens.ui.tune

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.crimsonlens.color.CurveChannel
import com.crimsonlens.color.CurveSpec
import com.crimsonlens.color.Curves
import com.crimsonlens.color.Histogram
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType
import kotlinx.coroutines.withTimeoutOrNull

/** Curve stroke color per channel: master near-white, R/G/B channel colors. */
internal fun channelCurveColor(channel: CurveChannel): Color = when (channel) {
    CurveChannel.MASTER -> Color(0xFFF2F3F5)
    CurveChannel.RED -> Color(0xFFE5484D)
    CurveChannel.GREEN -> Color(0xFF58B87D)
    CurveChannel.BLUE -> Color(0xFF5A8FE8)
}

private const val PLOT_INSET_DP = 6
private const val HIT_RADIUS_DP = 26
private const val LONG_PRESS_MS = 450L
private const val SAMPLE_COUNT = 160

/**
 * Near-square curve editing surface (aspect 1:1).
 *
 * - drag an anchor to move it; touch empty plot area to add and drag a new anchor
 * - tap an anchor to select it; long-press (>450ms, no significant movement) an interior
 *   anchor to delete it
 * - the faint dashed diagonal is the identity reference; the channel's histogram sits behind
 *
 * The gesture reads its working curve locally and communicates through [rememberUpdatedState]
 * callbacks, so recomposition while dragging never cancels the gesture.
 */
@Composable
fun CurveEditor(
    curve: CurveSpec,
    channel: CurveChannel,
    histogram: Histogram?,
    onCurveChange: (CurveSpec) -> Unit,
    onEditCommit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val safeCurve = remember(curve) { Curves.sanitize(curve) }
    val samples = remember(safeCurve) { Curves.sample(safeCurve, SAMPLE_COUNT) }
    val histogramData = remember(histogram, channel) { histogram?.dataFor(channel) ?: FloatArray(0) }
    val hasHistogram = remember(histogramData) { histogramData.any { it > 0f } }
    val curveColor = channelCurveColor(channel)

    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val latestCurve = rememberUpdatedState(safeCurve)
    val latestOnChange = rememberUpdatedState(onCurveChange)
    val latestOnCommit = rememberUpdatedState(onEditCommit)

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .alpha(if (enabled) 1f else 0.45f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0E0F11))
                .border(1.dp, CrimsonColors.Outline, RoundedCornerShape(8.dp))
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val inset = PLOT_INSET_DP.dp.toPx()
                        val plotW = (size.width - inset * 2f).coerceAtLeast(1f)
                        val plotH = (size.height - inset * 2f).coerceAtLeast(1f)

                        fun toUnit(position: Offset): Offset {
                            val ux = ((position.x - inset) / plotW).coerceIn(0f, 1f)
                            val uy = ((size.height - inset - position.y) / plotH).coerceIn(0f, 1f)
                            return Offset(ux, uy)
                        }

                        fun pointPx(spec: CurveSpec, index: Int): Offset? {
                            val point = spec.points.getOrNull(index) ?: return null
                            return Offset(
                                inset + point.x.coerceIn(0f, 1f) * plotW,
                                size.height - inset - point.y.coerceIn(0f, 1f) * plotH
                            )
                        }

                        val hitRadiusPx = HIT_RADIUS_DP.dp.toPx()
                        val touchSlop = viewConfiguration.touchSlop

                        val base = latestCurve.value
                        var working = base
                        var changed = false

                        val downUnit = toUnit(down.position)
                        val candidate = Curves.nearestIndex(base, downUnit.x, downUnit.y)
                        val candidatePx = pointPx(base, candidate)
                        val hitExisting = candidatePx != null &&
                            (candidatePx - down.position).getDistance() <= hitRadiusPx

                        var dragIndex: Int
                        if (hitExisting) {
                            dragIndex = candidate
                            selectedIndex = candidate
                        } else {
                            val added = Curves.addPoint(base, downUnit.x, downUnit.y)
                            changed = added != base
                            if (changed) {
                                working = added
                                dragIndex = Curves.nearestIndex(added, downUnit.x, downUnit.y)
                                selectedIndex = dragIndex
                                latestOnChange.value(added)
                            } else {
                                // Already at MAX_POINTS and the press hit no anchor.
                                dragIndex = -1
                            }
                        }
                        down.consume()

                        var dragging = false
                        var longPressHandled = false

                        while (true) {
                            val event = if (!dragging && !longPressHandled) {
                                val elapsed = SystemClock.uptimeMillis() - down.uptimeMillis
                                val remaining = (LONG_PRESS_MS - elapsed).coerceAtLeast(1L)
                                withTimeoutOrNull(remaining) { awaitPointerEvent() }
                            } else {
                                awaitPointerEvent()
                            }

                            if (event == null) {
                                // Long press on an interior point deletes it and ends the gesture.
                                val points = working.points
                                if (dragIndex in 1 until points.size - 1) {
                                    val removed = Curves.removePoint(working, dragIndex)
                                    working = removed
                                    changed = true
                                    selectedIndex = null
                                    latestOnChange.value(removed)
                                    break
                                }
                                longPressHandled = true
                                continue
                            }

                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }

                            if (!dragging) {
                                val moved = change.position - down.position
                                if (moved.getDistance() > touchSlop) dragging = true
                            }

                            if (dragging && dragIndex >= 0) {
                                val unit = toUnit(change.position)
                                val movedSpec = Curves.movePoint(working, dragIndex, unit.x, unit.y)
                                working = movedSpec
                                changed = true
                                selectedIndex = dragIndex
                                latestOnChange.value(movedSpec)
                            }
                            change.consume()
                        }

                        if (changed) {
                            latestOnCommit.value()
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val inset = PLOT_INSET_DP.dp.toPx()
                val left = inset
                val right = size.width - inset
                val top = inset
                val bottom = size.height - inset
                val plotW = (right - left).coerceAtLeast(1f)
                val plotH = (bottom - top).coerceAtLeast(1f)
                val hairline = 1.dp.toPx()

                // 4 x 4 low-contrast grid.
                val gridColor = Color(0xFF23262B)
                for (i in 1..3) {
                    val gx = left + plotW * i / 4f
                    drawLine(gridColor, Offset(gx, top), Offset(gx, bottom), hairline)
                    val gy = top + plotH * i / 4f
                    drawLine(gridColor, Offset(left, gy), Offset(right, gy), hairline)
                }

                // Channel histogram behind everything else.
                if (hasHistogram && histogramData.isNotEmpty()) {
                    val bins = histogramData.size
                    val binWidth = plotW / bins
                    val histPath = Path()
                    histPath.moveTo(left, bottom)
                    for (i in 0 until bins) {
                        val value = histogramData[i].coerceIn(0f, 1f)
                        val x0 = left + i * binWidth
                        val y = bottom - plotH * value * 0.92f
                        histPath.lineTo(x0, y)
                        histPath.lineTo(x0 + binWidth, y)
                    }
                    histPath.lineTo(right, bottom)
                    histPath.close()
                    drawPath(histPath, color = curveColor.copy(alpha = 0.28f))
                }

                // Faint dashed identity reference (0,0) -> (1,1).
                val diagonal = Path().apply {
                    moveTo(left, bottom)
                    lineTo(right, top)
                }
                drawPath(
                    path = diagonal,
                    color = Color(0xFF9AA1AA).copy(alpha = 0.30f),
                    style = Stroke(
                        width = hairline,
                        pathEffect = PathEffect.dashPathEffect(
                            intervals = floatArrayOf(4.dp.toPx(), 4.dp.toPx()),
                            phase = 0f
                        )
                    )
                )

                // Current curve from Curves.sample.
                if (samples.isNotEmpty()) {
                    val curvePath = Path()
                    for (i in samples.indices) {
                        val fx = if (samples.size <= 1) 0f else i / (samples.size - 1).toFloat()
                        val x = left + fx * plotW
                        val y = bottom - samples[i].coerceIn(0f, 1f) * plotH
                        if (i == 0) curvePath.moveTo(x, y) else curvePath.lineTo(x, y)
                    }
                    drawPath(
                        path = curvePath,
                        color = curveColor,
                        style = Stroke(
                            width = 1.75.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // Anchor points: light outer ring, dark center; selected is larger + crimson.
                safeCurve.points.forEachIndexed { index, point ->
                    val x = left + point.x.coerceIn(0f, 1f) * plotW
                    val y = bottom - point.y.coerceIn(0f, 1f) * plotH
                    val center = Offset(x, y)
                    val isSelected = selectedIndex == index
                    val outer = (if (isSelected) 7.dp else 5.5.dp).toPx()
                    drawCircle(
                        color = if (isSelected) CrimsonColors.Accent else Color(0xFFF2F3F5),
                        radius = outer,
                        center = center
                    )
                    drawCircle(
                        color = Color(0xFF0E0F11),
                        radius = (outer - 2.dp.toPx()).coerceAtLeast(1f),
                        center = center
                    )
                }
            }
        }

        Text(
            text = "拖动控制点 · 点空白处添加 · 长按删除",
            style = CrimsonType.Label.copy(fontSize = 10.sp, lineHeight = 14.sp),
            color = CrimsonColors.TextSecondary,
            modifier = Modifier.padding(start = 8.dp, top = 6.dp)
        )
    }
}

/** Four equal channel tabs [RGB, R, G, B]; selected tab gets a crimson underline. */
@Composable
fun CurveChannelTabs(
    selected: CurveChannel,
    onSelect: (CurveChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
        ) {
            CurveChannel.values().forEach { channel ->
                val isSelected = channel == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelect(channel) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = channel.label,
                        style = CrimsonType.Body.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isSelected) CrimsonColors.TextPrimary else CrimsonColors.TextSecondary
                    )
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 6.dp)
                                .width(28.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(CrimsonColors.Accent)
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = CrimsonColors.OutlineSoft)
    }
}
