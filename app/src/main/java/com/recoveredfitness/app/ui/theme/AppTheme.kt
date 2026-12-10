package com.recoveredfitness.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(
    primary = Color(0xFF07533C), onPrimary = Color.White,
    primaryContainer = Color(0xFFE1EEE3), onPrimaryContainer = Color(0xFF07533C),
    secondary = Color(0xFF733C10), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFBECD4),
    onSecondaryContainer = Color(0xFF733C10),
    background = Color(0xFFF8F9F5), onBackground = Color(0xFF17241E),
    surface = Color.White, onSurface = Color(0xFF17241E),
    surfaceVariant = Color(0xFFEDF2EC), onSurfaceVariant = Color(0xFF495D51),
    outline = Color(0xFF718176), outlineVariant = Color(0xFFCED8CF), error = Color(0xFFA1262D)
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA4E1BC), onPrimary = Color(0xFF10291D),
    primaryContainer = Color(0xFF223B2D), onPrimaryContainer = Color(0xFFA4E1BC),
    secondary = Color(0xFFFFD6A0), onSecondary = Color(0xFF422E1A),
    secondaryContainer = Color(0xFF422E1A), onSecondaryContainer = Color(0xFFFFD6A0),
    background = Color(0xFF101A15), onBackground = Color(0xFFF0F7EF),
    surface = Color(0xFF19271F), onSurface = Color(0xFFF0F7EF),
    surfaceVariant = Color(0xFF1B2C22), onSurfaceVariant = Color(0xFFB5C8B9),
    outline = Color(0xFF82958A), outlineVariant = Color(0xFF354A3D), error = Color(0xFFFFACAA)
)

private val defaults = Typography()
private val focused = Typography(
    headlineLarge = defaults.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1.1).sp),
    headlineMedium = defaults.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
    headlineSmall = defaults.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp),
    titleLarge = defaults.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = defaults.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = defaults.labelLarge.copy(fontWeight = FontWeight.SemiBold)
)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = focused,
        shapes = Shapes(
            small = RoundedCornerShape(9.dp),
            medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(16.dp)
        ),
        content = content
    )
}
