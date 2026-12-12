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
    tertiaryContainer = Color(0xFF203342), onTertiaryContainer = Color.White,
    primary = Color(0xFFAA391B), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5D9), onPrimaryContainer = Color(0xFFAA391B),
    secondary = Color(0xFF38475B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6EBF1),
    onSecondaryContainer = Color(0xFF38475B),
    background = Color(0xFFFAF9F6), onBackground = Color(0xFF19232C),
    surfaceTint = Color(0xFFAA391B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAF9F6),
    surfaceContainer = Color(0xFFF6F5F0), surfaceContainerHigh = Color(0xFFF4F3EE), surfaceContainerHighest = Color(0xFFF1F0EB),
    surface = Color.White, onSurface = Color(0xFF19232C),
    surfaceVariant = Color(0xFFF1F0EB), onSurfaceVariant = Color(0xFF4A5962),
    outline = Color(0xFF707D85), outlineVariant = Color(0xFFD4D6D3), error = Color(0xFFA1262D)
)

private val Dark = darkColorScheme(
    tertiaryContainer = Color(0xFF273B4B), onTertiaryContainer = Color.White,
    primary = Color(0xFFFFB298), onPrimary = Color(0xFF461808),
    primaryContainer = Color(0xFF562B20), onPrimaryContainer = Color(0xFFFFB298),
    secondary = Color(0xFFBCD1EA), onSecondary = Color(0xFF233448),
    secondaryContainer = Color(0xFF233448), onSecondaryContainer = Color(0xFFBCD1EA),
    background = Color(0xFF131A20), onBackground = Color(0xFFF2F3F3),
    surfaceTint = Color(0xFFFFB298),
    surfaceContainerLowest = Color(0xFF10171D), surfaceContainerLow = Color(0xFF161F26),
    surfaceContainer = Color(0xFF1B252E), surfaceContainerHigh = Color(0xFF222E38), surfaceContainerHighest = Color(0xFF25313B),
    surface = Color(0xFF1B252E), onSurface = Color(0xFFF2F3F3),
    surfaceVariant = Color(0xFF25313B), onSurfaceVariant = Color(0xFFBBC6CF),
    outline = Color(0xFF88949D), outlineVariant = Color(0xFF37434D), error = Color(0xFFFFACAA)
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

// Focus panels keep their deep background in both themes. Actions inside
// them need the corresponding high-contrast palette in both modes.
@Composable
internal fun OnFocusPanel(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    MaterialTheme(colorScheme = colors.copy(
        primary = Dark.primary, onPrimary = Dark.onPrimary,
        secondaryContainer = Light.secondaryContainer, onSecondaryContainer = Light.onSecondaryContainer
    ), content = content)
}
