package com.recoveredfitness.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Original palette for this app: deep teal as the brand colour and a warm amber accent for the cursor and highlights.
 * Contrast pairs were chosen to meet WCAG AA (4.5:1) for body text; see docs/design/design-system.md for the measured ratios.
 */
object Palette {
    val Teal700 = Color(0xFF0B5C63); val Teal200 = Color(0xFF7FD4DB); val Teal900 = Color(0xFF00363B)
    val Amber600 = Color(0xFFB45F06); val Amber200 = Color(0xFFF2C07A)
    val Ink = Color(0xFF14202A); val Paper = Color(0xFFF7F9FA); val Surface = Color(0xFFFFFFFF); val SurfaceVariant = Color(0xFFE4EBEE)
    val NightPaper = Color(0xFF0F161B); val NightSurface = Color(0xFF182229); val NightSurfaceVariant = Color(0xFF26343D); val NightInk = Color(0xFFE8EEF1)
    val Error = Color(0xFFB3261E); val NightError = Color(0xFFFFB4AB)
}

private val Light = lightColorScheme(
    primary = Palette.Teal700, onPrimary = Color.White, primaryContainer = Palette.Teal200, onPrimaryContainer = Palette.Teal900,
    secondary = Palette.Amber600, onSecondary = Color.White, background = Palette.Paper, onBackground = Palette.Ink,
    surface = Palette.Surface, onSurface = Palette.Ink, surfaceVariant = Palette.SurfaceVariant, onSurfaceVariant = Color(0xFF3C4A53), error = Palette.Error)

private val Dark = darkColorScheme(
    primary = Palette.Teal200, onPrimary = Palette.Teal900, primaryContainer = Palette.Teal700, onPrimaryContainer = Color.White,
    secondary = Palette.Amber200, onSecondary = Color(0xFF3A2000), background = Palette.NightPaper, onBackground = Palette.NightInk,
    surface = Palette.NightSurface, onSurface = Palette.NightInk, surfaceVariant = Palette.NightSurfaceVariant, onSurfaceVariant = Color(0xFFB9C6CE), error = Palette.NightError)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
