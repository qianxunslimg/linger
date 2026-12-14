package com.qianxunslimg.ganlu.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Soft minimalist light palette (clean high-contrast modern mobile aesthetic)
private val GanluLightColors = lightColorScheme(
    primary = Color(0xFF105DE4),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8F0FF),
    onPrimaryContainer = Color(0xFF0A3A99),
    secondary = Color(0xFF008568),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6F7F1),
    onSecondaryContainer = Color(0xFF065F46),
    tertiary = Color(0xFFAA6014),
    background = Color(0xFFF4F6F9),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFEDF1F7),
    onSurfaceVariant = Color(0xFF5F6B7F),
    outline = Color(0xFFE5E9F0),
    outlineVariant = Color(0xFFEEF1F6),
    error = Color(0xFFEF4444),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFFB91C1C)
)

// Refined calm dark palette (automatically applied when system is in dark mode)
private val GanluDarkColors = darkColorScheme(
    primary = Color(0xFF80B0FF),
    onPrimary = Color(0xFF041736),
    primaryContainer = Color(0xFF172844),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF032117),
    secondaryContainer = Color(0xFF102A22),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = Color(0xFFFBBF24),
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFF3F4F6),
    surface = Color(0xFF141821),
    onSurface = Color(0xFFF3F4F6),
    surfaceVariant = Color(0xFF1E2430),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF232A38),
    outlineVariant = Color(0xFF1C222E),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF3B181C),
    onErrorContainer = Color(0xFFFECACA)
)

private val GanluTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

val LocalGanluDark = staticCompositionLocalOf { false }

@Composable
fun GanluTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalGanluDark provides darkTheme) {
        MaterialTheme(
            colorScheme = if (darkTheme) GanluDarkColors else GanluLightColors,
            typography = GanluTypography,
            content = content
        )
    }
}
