package com.crimsonlens.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType

/** Large screen heading (22sp semibold) with an optional supporting line. */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Text(text = title, style = CrimsonType.Display, color = CrimsonColors.TextPrimary)
        if (subtitle != null && subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = CrimsonType.Body,
                color = CrimsonColors.TextSecondary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/** 56dp top bar with optional back chevron, title/subtitle column, actions and a hairline divider. */
@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth().background(CrimsonColors.Background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                CrimsonIconButton(contentDescription = "返回", onClick = onBack) {
                    BackChevronGlyph()
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = CrimsonType.Title,
                    color = CrimsonColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null && subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = CrimsonType.Label.copy(fontSize = 11.sp, lineHeight = 14.sp),
                        color = CrimsonColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
                content = actions
            )
            Spacer(Modifier.width(8.dp))
        }
        HorizontalDivider(thickness = 1.dp, color = CrimsonColors.OutlineSoft)
    }
}

/** Small spaced section header (12sp medium, uppercase) with an optional trailing action slot. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text.uppercase(),
            style = CrimsonType.Section,
            color = CrimsonColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        if (action != null) {
            action()
        }
    }
}

/**
 * Flat button with a thin 1dp outline.
 * [primary] fills with the restrained crimson accent; [danger] uses the distinct danger color.
 */
@Composable
fun CrimsonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(8.dp)
    val container = when {
        danger && primary -> CrimsonColors.Danger
        danger -> CrimsonColors.SurfaceHigh
        primary -> CrimsonColors.Accent
        else -> CrimsonColors.SurfaceHigh
    }
    val contentColor = when {
        danger && primary -> Color(0xFF190A0B)
        danger -> CrimsonColors.Danger
        primary -> CrimsonColors.OnAccent
        else -> CrimsonColors.TextPrimary
    }
    val borderColor = when {
        danger && primary -> CrimsonColors.Danger
        danger -> CrimsonColors.Danger.copy(alpha = 0.55f)
        primary -> CrimsonColors.Accent
        else -> CrimsonColors.Outline
    }
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(shape)
            .background(container)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = CrimsonType.Body.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 44dp+ touch-target icon button. [content] draws its own glyph (Canvas or Text). */
@Composable
fun CrimsonIconButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val desc = contentDescription
    Box(
        modifier = modifier
            .size(44.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) CrimsonColors.Accent.copy(alpha = 0.16f) else Color.Transparent)
            .semantics { this.contentDescription = desc }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/** Dark Material3 switch tuned to the palette. */
@Composable
fun CrimsonSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = CrimsonColors.OnAccent,
            checkedTrackColor = CrimsonColors.Accent,
            checkedBorderColor = CrimsonColors.Accent,
            uncheckedThumbColor = CrimsonColors.TextSecondary,
            uncheckedTrackColor = CrimsonColors.SurfaceHigh,
            uncheckedBorderColor = CrimsonColors.Outline,
            disabledCheckedThumbColor = CrimsonColors.OnAccent.copy(alpha = 0.6f),
            disabledCheckedTrackColor = CrimsonColors.Accent.copy(alpha = 0.4f),
            disabledCheckedBorderColor = CrimsonColors.Accent.copy(alpha = 0.4f),
            disabledUncheckedThumbColor = CrimsonColors.TextTertiary.copy(alpha = 0.6f),
            disabledUncheckedTrackColor = CrimsonColors.SurfaceHigh.copy(alpha = 0.5f),
            disabledUncheckedBorderColor = CrimsonColors.Outline.copy(alpha = 0.5f)
        )
    )
}

/** Small status dot + label (e.g. camera / engine connection state). */
@Composable
fun StatusDot(color: Color, label: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(8.dp)) {
            drawCircle(color = color)
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = CrimsonType.Label,
            color = CrimsonColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Settings row: title + optional subtitle, optional trailing slot, clickable when [onClick] != null.
 * Full-width, min height 56dp, internal 16dp horizontal padding, hairline divider underneath.
 */
@Composable
fun SettingRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val click = onClick
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = CrimsonType.Body, color = CrimsonColors.TextPrimary)
                if (subtitle != null && subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = CrimsonType.Label,
                        color = CrimsonColors.TextSecondary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
        }
        HorizontalDivider(thickness = 1.dp, color = CrimsonColors.OutlineSoft)
    }
}

/** Flat information card: SurfaceAlt fill, 1dp outline, 10dp radius, 14dp padding. */
@Composable
fun InfoCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CrimsonColors.SurfaceAlt)
            .border(1.dp, CrimsonColors.Outline, shape)
            .padding(14.dp),
        content = content
    )
}

enum class CalloutTone { INFO, GOOD, WARN, DANGER }

/** Inline severity message: tinted fill, thin tinted outline and a 3dp tone bar on the left. */
@Composable
fun SeverityCallout(text: String, tone: CalloutTone, modifier: Modifier = Modifier) {
    val toneColor = when (tone) {
        CalloutTone.INFO -> CrimsonColors.TextSecondary
        CalloutTone.GOOD -> CrimsonColors.Good
        CalloutTone.WARN -> CrimsonColors.Warn
        CalloutTone.DANGER -> CrimsonColors.Danger
    }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(shape)
            .background(toneColor.copy(alpha = 0.08f))
            .border(1.dp, toneColor.copy(alpha = 0.35f), shape)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(toneColor)
        )
        Text(
            text = text,
            style = CrimsonType.Body.copy(fontSize = 13.sp, lineHeight = 19.sp),
            color = CrimsonColors.TextPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

/** Canvas-drawn back chevron used by [TopBar]. */
@Composable
private fun BackChevronGlyph() {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.64f, h * 0.22f)
            lineTo(w * 0.36f, h * 0.5f)
            lineTo(w * 0.64f, h * 0.78f)
        }
        drawPath(
            path = path,
            color = CrimsonColors.TextPrimary,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
