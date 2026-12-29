package com.example.cinema

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AeroThemeId
import com.example.ui.theme.InterFont
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.LocalAeroPalette
import com.example.ui.theme.SpaceGroteskFont
import com.example.ui.theme.aeroPaletteFor

data class LiquidCinemaColors(
    val accent: Color,
    val secondaryAccent: Color,
    val hubBgStart: Color,
    val hubBgMid: Color,
    val hubBgEnd: Color,
    val glassSurface: Color,
    val glassElevated: Color,
    val glassBorder: Color,
    val glassTopHighlight: Color,
    val glassBottomEdge: Color,
    val ambientGlow: Color,
    val title: Color,
    val subtitle: Color,
    val onAccent: Color,
    val boostWarning: Color = Color(0xFFFFB020),
    val boostOverdrive: Color = Color(0xFFFF3B5C),
    val oledCanvas: Color = Color(0xFF000000)
)

val LocalCinemaColors = staticCompositionLocalOf {
    LiquidCinemaColors(
        accent = Color(0xFF22D3EE),
        secondaryAccent = Color(0xFF818CF8),
        hubBgStart = Color(0xFF090E1A),
        hubBgMid = Color(0xFF05080F),
        hubBgEnd = Color(0xFF020409),
        glassSurface = Color(0xA611192B),
        glassElevated = Color(0xE6141E33),
        glassBorder = Color(0x38FFFFFF),
        glassTopHighlight = Color(0x47BAE6FD),
        glassBottomEdge = Color(0x12FFFFFF),
        ambientGlow = Color(0x3822D3EE),
        title = Color(0xFFF1F5F9),
        subtitle = Color(0xFF94A3B8),
        onAccent = Color(0xFF03151B)
    )
}

private val CinemaTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.4).sp
    ),
    titleMedium = TextStyle(
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.6.sp
    )
)

@Composable
fun AeroCinemaTheme(
    themeId: AeroThemeId = AeroThemeId.OBSIDIAN_CYAN,
    content: @Composable () -> Unit
) {
    val aero = aeroPaletteFor(themeId)
    val cinemaColors = LiquidCinemaColors(
        accent = aero.primary,
        secondaryAccent = aero.secondary,
        hubBgStart = aero.deep,
        hubBgMid = aero.base,
        hubBgEnd = Color(0xFF000000),
        glassSurface = aero.glassFill,
        glassElevated = aero.glassFillStrong,
        glassBorder = aero.glassBorderTop.copy(alpha = 0.34f),
        glassTopHighlight = aero.glassBorderTop,
        glassBottomEdge = aero.glassBorderBottom,
        ambientGlow = aero.primaryGlow,
        title = aero.textPrimary,
        subtitle = aero.textSecondary,
        onAccent = aero.onAccent,
        boostWarning = aero.warning,
        boostOverdrive = aero.error,
        oledCanvas = Color(0xFF000000)
    )

    val colorScheme = darkColorScheme(
        primary = aero.primary,
        onPrimary = aero.onAccent,
        secondary = aero.secondary,
        onSecondary = aero.textPrimary,
        background = aero.base,
        onBackground = aero.textPrimary,
        surface = aero.glassFillStrong,
        onSurface = aero.textPrimary,
        surfaceVariant = aero.surface,
        onSurfaceVariant = aero.textSecondary,
        outline = aero.glassBorderTop
    )

    CompositionLocalProvider(
        LocalAeroPalette provides aero,
        LocalCinemaColors provides cinemaColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CinemaTypography,
            content = content
        )
    }
}
