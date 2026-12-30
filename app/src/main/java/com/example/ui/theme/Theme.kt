package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = VaultTealPrimary,
    onPrimary = Color.White,
    primaryContainer = VaultTealContainer,
    onPrimaryContainer = VaultTealOnContainer,
    secondary = VaultNavy,
    onSecondary = Color.White,
    secondaryContainer = VaultSurfaceVariantLight,
    onSecondaryContainer = VaultInkLight,
    tertiary = VaultSlateLight,
    onTertiary = Color.White,
    background = VaultBackgroundLight,
    onBackground = VaultInkLight,
    surface = VaultSurfaceLight,
    onSurface = VaultInkLight,
    surfaceVariant = VaultSurfaceVariantLight,
    onSurfaceVariant = VaultInkMutedLight,
    outline = VaultOutlineLight,
    error = RiskCrimson,
    onError = Color.White,
    errorContainer = RiskCrimsonContainerLight,
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColors = darkColorScheme(
    primary = VaultTealDarkPrimary,
    onPrimary = VaultTealDarkOnPrimary,
    primaryContainer = VaultTealDarkContainer,
    onPrimaryContainer = VaultTealDarkOnContainer,
    secondary = Color(0xFFCBD5E1),
    onSecondary = VaultNavy,
    secondaryContainer = VaultSurfaceVariantDark,
    onSecondaryContainer = VaultInkDark,
    tertiary = Color(0xFF94A3B8),
    onTertiary = VaultNavy,
    background = VaultBackgroundDark,
    onBackground = VaultInkDark,
    surface = VaultSurfaceDark,
    onSurface = VaultInkDark,
    surfaceVariant = VaultSurfaceVariantDark,
    onSurfaceVariant = VaultInkMutedDark,
    outline = VaultOutlineDark,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = RiskCrimsonContainerDark,
    onErrorContainer = Color(0xFFFECACA)
)

val VaultShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PdfPrivacyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        shapes = VaultShapes,
        content = content
    )
}
