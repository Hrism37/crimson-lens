package com.crimsonlens.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * CrimsonLens palette: professional imaging software on a near-black chrome.
 * Red is reserved for primary controls / selected state / the active curve.
 */
object CrimsonColors {
    val Background: Color = Color(0xFF0A0A0B)
    val Surface: Color = Color(0xFF141518)
    val SurfaceAlt: Color = Color(0xFF1C1D21)
    val SurfaceHigh: Color = Color(0xFF24262B)

    val Outline: Color = Color(0xFF2C2E33)
    val OutlineSoft: Color = Color(0xFF1F2126)

    val TextPrimary: Color = Color(0xFFECEEF1)
    val TextSecondary: Color = Color(0xFF9AA1AA)
    val TextTertiary: Color = Color(0xFF6B717A)

    val Accent: Color = Color(0xFFC4232F)
    val AccentMuted: Color = Color(0xFF7C1B22)
    val OnAccent: Color = Color(0xFFF7F7F8)

    val Danger: Color = Color(0xFFFF5A5F)
    val Good: Color = Color(0xFF45B36B)
    val Warn: Color = Color(0xFFD9A441)
}

/** Type scale. Colors are intentionally left unspecified so text inherits context. */
object CrimsonType {
    val Display: TextStyle = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp
    )

    val Title: TextStyle = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    )

    val Section: TextStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.2.sp
    )

    val Body: TextStyle = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    )

    val Label: TextStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.1.sp
    )

    /** Numeric readouts: 16sp, tabular figures. */
    val Numeric: TextStyle = TextStyle(
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    )

    val Mono: TextStyle = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum"
    )
}

@Composable
fun CrimsonTheme(content: @Composable () -> Unit) {
    val colorScheme = darkColorScheme(
        primary = CrimsonColors.Accent,
        onPrimary = CrimsonColors.OnAccent,
        primaryContainer = CrimsonColors.AccentMuted,
        onPrimaryContainer = CrimsonColors.TextPrimary,
        secondary = CrimsonColors.TextSecondary,
        onSecondary = CrimsonColors.Background,
        secondaryContainer = CrimsonColors.SurfaceHigh,
        onSecondaryContainer = CrimsonColors.TextPrimary,
        tertiary = CrimsonColors.Accent,
        onTertiary = CrimsonColors.OnAccent,
        background = CrimsonColors.Background,
        onBackground = CrimsonColors.TextPrimary,
        surface = CrimsonColors.Surface,
        onSurface = CrimsonColors.TextPrimary,
        surfaceVariant = CrimsonColors.SurfaceAlt,
        onSurfaceVariant = CrimsonColors.TextSecondary,
        outline = CrimsonColors.Outline,
        outlineVariant = CrimsonColors.OutlineSoft,
        error = CrimsonColors.Danger,
        onError = Color(0xFF1A0B0C),
        errorContainer = CrimsonColors.AccentMuted,
        onErrorContainer = CrimsonColors.TextPrimary
    )

    val typography = Typography(
        titleLarge = CrimsonType.Display,
        titleMedium = CrimsonType.Title,
        bodyLarge = CrimsonType.Body,
        bodyMedium = CrimsonType.Body,
        bodySmall = CrimsonType.Label,
        labelLarge = CrimsonType.Body,
        labelMedium = CrimsonType.Label,
        labelSmall = CrimsonType.Label
    )

    MaterialTheme(colorScheme = colorScheme, typography = typography) {
        CompositionLocalProvider(LocalContentColor provides CrimsonColors.TextPrimary) {
            content()
        }
    }
}
