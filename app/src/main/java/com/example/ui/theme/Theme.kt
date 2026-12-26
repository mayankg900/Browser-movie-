package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AeroDarkColorScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = TextOnAccent,
    primaryContainer = ObsidianElevated,
    onPrimaryContainer = CyanBright,
    secondary = VioletSecondary,
    onSecondary = TextPrimary,
    secondaryContainer = ColorTokens.VioletContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = EmeraldSuccess,
    onTertiary = TextOnAccent,
    background = ObsidianBase,
    onBackground = TextPrimary,
    surface = ObsidianDeep,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBase,
    surfaceContainerLow = ObsidianDeep,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianElevated,
    surfaceContainerHighest = GlassFillStrong,
    outline = GlassBorderTop,
    outlineVariant = GlassBorderBottom,
    error = CoralError,
    onError = TextOnAccent
)

private object ColorTokens {
    val VioletContainer = androidx.compose.ui.graphics.Color(0xFF1F2240)
}

val AeroShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AeroDarkColorScheme,
        typography = AeroTypography,
        shapes = AeroShapes,
        content = content
    )
}
