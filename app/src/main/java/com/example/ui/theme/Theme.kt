package com.example.ui.theme

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

val LocalAeroPalette = staticCompositionLocalOf { aeroPaletteFor(AeroThemeId.OBSIDIAN_CYAN) }

object AeroTheme {
    val palette: AeroPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalAeroPalette.current
}

/**
 * Lightweight SharedPreferences mirror so secondary Activities (like CinemaPlayerActivity)
 * immediately pick up the active AeroDL theme without waiting on DataStore cold read.
 */
object AeroThemePrefs {
    private const val PREFS_NAME = "aerodl_theme_mirror"
    private const val KEY_THEME_ID = "active_theme_id"

    fun save(context: Context, themeId: AeroThemeId) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_ID, themeId.name)
            .apply()
    }

    fun load(context: Context): AeroThemeId {
        val raw = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME_ID, AeroThemeId.OBSIDIAN_CYAN.name)
        return AeroThemeId.fromId(raw)
    }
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
    themeId: AeroThemeId = AeroThemeId.OBSIDIAN_CYAN,
    content: @Composable () -> Unit
) {
    val palette = aeroPaletteFor(themeId)
    val colorScheme = darkColorScheme(
        primary = palette.primary,
        onPrimary = palette.onAccent,
        primaryContainer = palette.elevated,
        onPrimaryContainer = palette.primaryBright,
        secondary = palette.secondary,
        onSecondary = palette.textPrimary,
        secondaryContainer = palette.elevated,
        onSecondaryContainer = palette.textPrimary,
        tertiary = palette.success,
        onTertiary = palette.onAccent,
        background = palette.base,
        onBackground = palette.textPrimary,
        surface = palette.deep,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.surface,
        onSurfaceVariant = palette.textSecondary,
        surfaceContainerLowest = palette.base,
        surfaceContainerLow = palette.deep,
        surfaceContainer = palette.surface,
        surfaceContainerHigh = palette.elevated,
        surfaceContainerHighest = palette.glassFillStrong,
        outline = palette.glassBorderTop,
        outlineVariant = palette.glassBorderBottom,
        error = palette.error,
        onError = palette.onAccent
    )

    CompositionLocalProvider(LocalAeroPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AeroTypography,
            shapes = AeroShapes,
            content = content
        )
    }
}
