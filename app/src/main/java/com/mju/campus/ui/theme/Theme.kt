package com.mju.campus.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = MjuBlue,
    onPrimary = Color.White,
    primaryContainer = MjuBlueContainer,
    onPrimaryContainer = Color(0xFF003A70),
    secondary = LiquidColors.Indigo,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E4FF),
    onSecondaryContainer = Color(0xFF1D1A4A),
    tertiary = LiquidColors.Purple,
    background = Color(0xFFF2F5FB),
    onBackground = Color(0xFF16181D),
    surface = Color(0xFFFDFDFF),
    onSurface = Color(0xFF16181D),
    surfaceVariant = Color(0xFFE9EEF8),
    onSurfaceVariant = Color(0xFF60646C),
    outline = Color(0xFFB8C1D1),
    outlineVariant = Color(0xFFDDE3EE),
    error = LiquidColors.Red
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6CB8FF),
    onPrimary = Color(0xFF002B4D),
    primaryContainer = Color(0xFF004A80),
    onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFFB9B5FF),
    onSecondary = Color(0xFF211C52),
    tertiary = Color(0xFFE6A8FF),
    background = Color(0xFF070A11),
    onBackground = Color(0xFFF2F3F7),
    surface = Color(0xFF141821),
    onSurface = Color(0xFFF2F3F7),
    surfaceVariant = Color(0xFF1E2430),
    onSurfaceVariant = Color(0xFFA7ADBA),
    outline = Color(0xFF3E4654),
    outlineVariant = Color(0xFF262D39),
    error = Color(0xFFFF6961)
)

@Composable
fun MjuCampusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = MjuTypography,
        content = content
    )
}
