package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Core Obsidian Palette (kept as static fallbacks for compatibility)
val ObsidianBase = Color(0xFF05080F)
val ObsidianDeep = Color(0xFF090E1A)
val ObsidianSurface = Color(0xFF0F1625)
val ObsidianElevated = Color(0xFF151E32)

// Glass Tints & Borders
val GlassFill = Color(0xCC11192B)
val GlassFillStrong = Color(0xE6141E33)
val GlassFillSubtle = Color(0x88101829)
val GlassBorderTop = Color(0x38FFFFFF)
val GlassBorderBottom = Color(0x0DFFFFFF)
val GlassHighlight = Color(0x14FFFFFF)

// Flagship Accents
val CyanPrimary = Color(0xFF22D3EE)
val CyanBright = Color(0xFF67E8F9)
val CyanGlow = Color(0x3322D3EE)
val VioletSecondary = Color(0xFF818CF8)
val VioletGlow = Color(0x33818CF8)
val EmeraldSuccess = Color(0xFF34D399)
val EmeraldGlow = Color(0x2E34D399)
val AmberWarning = Color(0xFFFBBF24)
val CoralError = Color(0xFFF87171)

// Typography Colors
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val TextMuted = Color(0xFF64748B)
val TextOnAccent = Color(0xFF03151B)

/**
 * 5 persisted flagship Cinema Aura themes for AeroDL.
 */
enum class AeroThemeId(
    val label: String,
    val subtitle: String,
    val swatchHex: Long,
    val secondarySwatchHex: Long,
    val canvasHex: Long
) {
    OBSIDIAN_CYAN(
        label = "Obsidian Cyan",
        subtitle = "Deep navy glass & electric cyan",
        swatchHex = 0xFF22D3EE,
        secondarySwatchHex = 0xFF818CF8,
        canvasHex = 0xFF05080F
    ),
    CRIMSON_THEATER(
        label = "Crimson Theater",
        subtitle = "IMAX velvet dark & cinema crimson",
        swatchHex = 0xFFFF3B5C,
        secondarySwatchHex = 0xFFF59E0B,
        canvasHex = 0xFF0A0507
    ),
    EMERALD_CYBER(
        label = "Emerald Cyber",
        subtitle = "Tactical dark & laser emerald",
        swatchHex = 0xFF10B981,
        secondarySwatchHex = 0xFF22D3EE,
        canvasHex = 0xFF040A08
    ),
    ROYAL_AMETHYST(
        label = "Royal Amethyst",
        subtitle = "Midnight plum & luminous violet",
        swatchHex = 0xFFA855F7,
        secondarySwatchHex = 0xFF38BDF8,
        canvasHex = 0xFF07040E
    ),
    AMOLED_STEALTH(
        label = "AMOLED Stealth",
        subtitle = "True #000000 OLED & crisp ice blue",
        swatchHex = 0xFF38BDF8,
        secondarySwatchHex = 0xFFCBD5E1,
        canvasHex = 0xFF000000
    );

    companion object {
        fun fromId(raw: String?): AeroThemeId =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OBSIDIAN_CYAN
    }
}

data class AeroPalette(
    val id: AeroThemeId,
    val base: Color,
    val deep: Color,
    val surface: Color,
    val elevated: Color,
    val glassFill: Color,
    val glassFillStrong: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
    val primary: Color,
    val primaryBright: Color,
    val primaryGlow: Color,
    val secondary: Color,
    val secondaryGlow: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val success: Color = EmeraldSuccess,
    val warning: Color = AmberWarning,
    val error: Color = CoralError
)

fun aeroPaletteFor(themeId: AeroThemeId): AeroPalette = when (themeId) {
    AeroThemeId.OBSIDIAN_CYAN -> AeroPalette(
        id = themeId,
        base = Color(0xFF05080F),
        deep = Color(0xFF090E1A),
        surface = Color(0xFF0F1625),
        elevated = Color(0xFF151E32),
        glassFill = Color(0xCC11192B),
        glassFillStrong = Color(0xE6141E33),
        glassBorderTop = Color(0x47BAE6FD),
        glassBorderBottom = Color(0x12FFFFFF),
        primary = Color(0xFF22D3EE),
        primaryBright = Color(0xFF67E8F9),
        primaryGlow = Color(0x3822D3EE),
        secondary = Color(0xFF818CF8),
        secondaryGlow = Color(0x33818CF8),
        onAccent = Color(0xFF03151B),
        textPrimary = Color(0xFFF1F5F9),
        textSecondary = Color(0xFF94A3B8),
        textMuted = Color(0xFF64748B)
    )

    AeroThemeId.CRIMSON_THEATER -> AeroPalette(
        id = themeId,
        base = Color(0xFF0A0507),
        deep = Color(0xFF14090D),
        surface = Color(0xFF1B0E14),
        elevated = Color(0xFF26141C),
        glassFill = Color(0xCC1B0D14),
        glassFillStrong = Color(0xEB231119),
        glassBorderTop = Color(0x4AFECDD3),
        glassBorderBottom = Color(0x12FFFFFF),
        primary = Color(0xFFFF3B5C),
        primaryBright = Color(0xFFFB7185),
        primaryGlow = Color(0x38FF3B5C),
        secondary = Color(0xFFF59E0B),
        secondaryGlow = Color(0x30F59E0B),
        onAccent = Color(0xFFFFFFFF),
        textPrimary = Color(0xFFFDF2F4),
        textSecondary = Color(0xFFC0A3AB),
        textMuted = Color(0xFF876B73)
    )

    AeroThemeId.EMERALD_CYBER -> AeroPalette(
        id = themeId,
        base = Color(0xFF040A08),
        deep = Color(0xFF081410),
        surface = Color(0xFF0D1D17),
        elevated = Color(0xFF132920),
        glassFill = Color(0xCC0C1C16),
        glassFillStrong = Color(0xEB10241C),
        glassBorderTop = Color(0x4AA7F3D0),
        glassBorderBottom = Color(0x12FFFFFF),
        primary = Color(0xFF10B981),
        primaryBright = Color(0xFF34D399),
        primaryGlow = Color(0x3810B981),
        secondary = Color(0xFF22D3EE),
        secondaryGlow = Color(0x3022D3EE),
        onAccent = Color(0xFF02160F),
        textPrimary = Color(0xFFECFDF5),
        textSecondary = Color(0xFF91B8A7),
        textMuted = Color(0xFF5D8071)
    )

    AeroThemeId.ROYAL_AMETHYST -> AeroPalette(
        id = themeId,
        base = Color(0xFF07040E),
        deep = Color(0xFF10091E),
        surface = Color(0xFF160E29),
        elevated = Color(0xFF21163A),
        glassFill = Color(0xCC160D28),
        glassFillStrong = Color(0xEB1D1234),
        glassBorderTop = Color(0x4CE9D5FF),
        glassBorderBottom = Color(0x12FFFFFF),
        primary = Color(0xFFA855F7),
        primaryBright = Color(0xFFC084FC),
        primaryGlow = Color(0x3AA855F7),
        secondary = Color(0xFF38BDF8),
        secondaryGlow = Color(0x3038BDF8),
        onAccent = Color(0xFFFFFFFF),
        textPrimary = Color(0xFFF5F3FF),
        textSecondary = Color(0xFFB4A7CE),
        textMuted = Color(0xFF7B6E99)
    )

    AeroThemeId.AMOLED_STEALTH -> AeroPalette(
        id = themeId,
        base = Color(0xFF000000),
        deep = Color(0xFF000000),
        surface = Color(0xFF0A0A0D),
        elevated = Color(0xFF121218),
        glassFill = Color(0xD90A0A0E),
        glassFillStrong = Color(0xF00F0F14),
        glassBorderTop = Color(0x40E2E8F0),
        glassBorderBottom = Color(0x14FFFFFF),
        primary = Color(0xFF38BDF8),
        primaryBright = Color(0xFF7DD3FC),
        primaryGlow = Color(0x2838BDF8),
        secondary = Color(0xFFCBD5E1),
        secondaryGlow = Color(0x1ECBD5E1),
        onAccent = Color(0xFF020B12),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFF94A3B8),
        textMuted = Color(0xFF64748B)
    )
}
