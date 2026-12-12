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

private val LightCareVaultColorScheme = lightColorScheme(
    primary = VaultEmerald,
    onPrimary = Color.White,
    primaryContainer = VaultEmeraldSoftLight,
    onPrimaryContainer = VaultTealDeep,
    secondary = VaultTealDeep,
    onSecondary = Color.White,
    secondaryContainer = VaultTealSoftLight,
    onSecondaryContainer = VaultTealDeep,
    tertiary = CategoryDiagnosticAccent,
    onTertiary = Color.White,
    tertiaryContainer = CategoryDiagnosticTintLight,
    onTertiaryContainer = CategoryDiagnosticAccent,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightBackground,
    surfaceContainerLow = LightSurfaceVariant,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightOutline,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = AlertRed,
    onError = Color.White,
    errorContainer = AlertRedSoftLight,
    onErrorContainer = AlertRed
)

private val DarkCareVaultColorScheme = darkColorScheme(
    primary = VaultEmerald,
    onPrimary = Color.White,
    primaryContainer = VaultEmeraldSoftDark,
    onPrimaryContainer = Color(0xFF6EE7B7),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF062925),
    secondaryContainer = VaultTealSoftDark,
    onSecondaryContainer = Color(0xFF99F6E4),
    tertiary = Color(0xFF818CF8),
    onTertiary = Color(0xFF141538),
    tertiaryContainer = CategoryDiagnosticTintDark,
    onTertiaryContainer = Color(0xFFC7D2FE),
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkSurfaceVariant,
    surfaceContainerLow = Color(0xFF1E1E20),
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkOutline,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = Color(0xFFF87171),
    onError = Color(0xFF3F0D0D),
    errorContainer = AlertRedSoftDark,
    onErrorContainer = Color(0xFFFCA5A5)
)

val CareVaultShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CareVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkCareVaultColorScheme else LightCareVaultColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = CareVaultTypography,
        shapes = CareVaultShapes,
        content = content
    )
}
