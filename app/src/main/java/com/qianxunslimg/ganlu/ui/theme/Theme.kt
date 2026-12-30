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

// Editorial minimalist light palette (crisp paper surface, crisp ink typography)
private val GanluLightColors = lightColorScheme(
    primary = Color(0xFF1A5CFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEAF0FF),
    onPrimaryContainer = Color(0xFF1240B5),
    secondary = Color(0xFF0A9F77),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6F8F2),
    onSecondaryContainer = Color(0xFF06634A),
    tertiary = Color(0xFFD97706),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF0D0F12),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0D0F12),
    surfaceVariant = Color(0xFFECEEF2),
    onSurfaceVariant = Color(0xFF68707D),
    outline = Color(0xFFE3E6EC),
    outlineVariant = Color(0xFFEBEEF3),
    error = Color(0xFFE5484D),
    errorContainer = Color(0xFFFFE5E5),
    onErrorContainer = Color(0xFFB3261E)
)

// True OLED obsidian dark palette (pure black canvas + neutral graphite elevation, zero muddy blue tint)
private val GanluDarkColors = darkColorScheme(
    primary = Color(0xFF6EA8FF),
    onPrimary = Color(0xFF06152E),
    primaryContainer = Color(0xFF182233),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF042016),
    secondaryContainer = Color(0xFF11241D),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = Color(0xFFF59E0B),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF5F6F8),
    surface = Color(0xFF111215),
    onSurface = Color(0xFFF5F6F8),
    surfaceVariant = Color(0xFF1B1D22),
    onSurfaceVariant = Color(0xFF8C929E),
    outline = Color(0xFF23262D),
    outlineVariant = Color(0xFF17191E),
    error = Color(0xFFFF6B6B),
    errorContainer = Color(0xFF2E1517),
    onErrorContainer = Color(0xFFFFD6D6)
)

private val GanluTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp),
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
