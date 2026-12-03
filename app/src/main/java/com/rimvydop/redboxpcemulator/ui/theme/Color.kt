package com.rimvydop.redboxpcemulator.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ============================================================================
// RedBox v1.3.0 — Theme Pack 1 & Reactive Dark / Light Design Tokens
// ============================================================================

enum class RedBoxThemePack(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val badge: String,
    val previewPrimary: Color,
    val previewSecondary: Color,
    val previewBgDark: Color,
    val previewBgLight: Color
) {
    DEFAULT(
        id = "default",
        displayName = "Default",
        subtitle = "Obsidian & Crimson",
        badge = "Classic",
        previewPrimary = Color(0xFFFF2A42),
        previewSecondary = Color(0xFF00E5FF),
        previewBgDark = Color(0xFF080A0F),
        previewBgLight = Color(0xFFF5F7FB)
    ),
    WINTER(
        id = "winter",
        displayName = "Winter",
        subtitle = "Glacial Frost & Ice",
        badge = "Pack 1",
        previewPrimary = Color(0xFF38BDF8),
        previewSecondary = Color(0xFF818CF8),
        previewBgDark = Color(0xFF060D17),
        previewBgLight = Color(0xFFEFF7FF)
    ),
    HALLOWEEN(
        id = "halloween",
        displayName = "Halloween",
        subtitle = "Pumpkin & Midnight Violet",
        badge = "Pack 1",
        previewPrimary = Color(0xFFFF6D00),
        previewSecondary = Color(0xFFC084FC),
        previewBgDark = Color(0xFF0C0812),
        previewBgLight = Color(0xFFFBF6F2)
    ),
    AUTUMN(
        id = "autumn",
        displayName = "Autumn",
        subtitle = "Maple Amber & Harvest",
        badge = "Pack 1",
        previewPrimary = Color(0xFFE85D2A),
        previewSecondary = Color(0xFFF5B041),
        previewBgDark = Color(0xFF0F0A07),
        previewBgLight = Color(0xFFFBF6F0)
    ),
    SUMMER(
        id = "summer",
        displayName = "Summer",
        subtitle = "Sunlit Coral & Lagoon",
        badge = "Pack 1",
        previewPrimary = Color(0xFFFF5E5B),
        previewSecondary = Color(0xFF00D2B8),
        previewBgDark = Color(0xFF071114),
        previewBgLight = Color(0xFFFFFDF6)
    );

    companion object {
        fun fromId(id: String?): RedBoxThemePack =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DEFAULT
    }
}

@Immutable
data class RedBoxColorPalette(
    val themePack: RedBoxThemePack,
    val isDark: Boolean,
    val crimson: Color,
    val crimsonGlow: Color,
    val crimsonDark: Color,
    val crimsonContainer: Color,
    val onCrimsonContainer: Color,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceGlass: Color,
    val surfaceGlassBorder: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val chipBg: Color,
    val chipBorder: Color,
    val divider: Color,
    val iconBoxBg: Color,
    val terminalBg: Color,
    val terminalText: Color,
    val bottomBarBg: Color,
    val statusOnline: Color,
    val statusOnlineGlow: Color,
    val statusStandby: Color,
    val statusWarning: Color,
    val cyan: Color,
    val cyanGlow: Color,
    val purple: Color,
    val blue: Color,
    val amber: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val heroGradientColors: List<Color>,
    val heroRunningGradientColors: List<Color>,
    val accentGradientColors: List<Color>,
    val glassBorderColors: List<Color>
)

fun redBoxPaletteFor(
    themePack: RedBoxThemePack,
    darkTheme: Boolean
): RedBoxColorPalette {
    return when (themePack) {
        RedBoxThemePack.DEFAULT -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFFFF2A42),
                crimsonGlow = Color(0x33FF2A42),
                crimsonDark = Color(0xFF9E1022),
                crimsonContainer = Color(0xFF421018),
                onCrimsonContainer = Color(0xFFFFDAD9),
                background = Color(0xFF080A0F),
                surface = Color(0xFF10141D),
                surfaceElevated = Color(0xFF181E2B),
                surfaceGlass = Color(0xCC131824),
                surfaceGlassBorder = Color(0x2EFFFFFF),
                cardBg = Color(0xFF131824),
                cardBorder = Color(0x26FFFFFF),
                chipBg = Color(0x1EFFFFFF),
                chipBorder = Color(0x18FFFFFF),
                divider = Color(0x1AFFFFFF),
                iconBoxBg = Color(0xFF161B26),
                terminalBg = Color(0xFF0B0E14),
                terminalText = Color(0xFFD4E2F5),
                bottomBarBg = Color(0xF210141D),
                statusOnline = Color(0xFF00E676),
                statusOnlineGlow = Color(0x3300E676),
                statusStandby = Color(0xFF6B7B93),
                statusWarning = Color(0xFFFFB300),
                cyan = Color(0xFF00E5FF),
                cyanGlow = Color(0x3300E5FF),
                purple = Color(0xFFB388FF),
                blue = Color(0xFF2979FF),
                amber = Color(0xFFFF9100),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFF9EAABF),
                textMuted = Color(0xFF6A778D),
                heroGradientColors = listOf(Color(0xFF381017), Color(0xFF131722), Color(0xFF0A0D13)),
                heroRunningGradientColors = listOf(Color(0xFF0F2B1F), Color(0xFF131722), Color(0xFF0A0D13)),
                accentGradientColors = listOf(Color(0xFFFF2A42), Color(0xFFFF5268)),
                glassBorderColors = listOf(Color(0x66FF2A42), Color(0x1AFFFFFF), Color(0x332979FF))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFFD7192B),
                crimsonGlow = Color(0x24D7192B),
                crimsonDark = Color(0xFF9A0E1C),
                crimsonContainer = Color(0xFFFFE0E2),
                onCrimsonContainer = Color(0xFF4A0710),
                background = Color(0xFFF5F7FB),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFEBEEF5),
                surfaceGlass = Color(0xE6FFFFFF),
                surfaceGlassBorder = Color(0x22141A29),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x1C141A29),
                chipBg = Color(0xFFECEFF6),
                chipBorder = Color(0x1E141A29),
                divider = Color(0x17141A29),
                iconBoxBg = Color(0xFFEDF0F7),
                terminalBg = Color(0xFFEAF0F7),
                terminalText = Color(0xFF1B2434),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF0E9F57),
                statusOnlineGlow = Color(0x240E9F57),
                statusStandby = Color(0xFF6B7487),
                statusWarning = Color(0xFFD97706),
                cyan = Color(0xFF007C91),
                cyanGlow = Color(0x22007C91),
                purple = Color(0xFF6D28D9),
                blue = Color(0xFF1D4ED8),
                amber = Color(0xFFD97706),
                textPrimary = Color(0xFF121622),
                textSecondary = Color(0xFF4E586B),
                textMuted = Color(0xFF727D91),
                heroGradientColors = listOf(Color(0xFFFFE7EA), Color(0xFFF8F9FD), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFDCFCE7), Color(0xFFF2FBF5), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFFD7192B), Color(0xFFFF4D5E)),
                glassBorderColors = listOf(Color(0x4AD7192B), Color(0x18141A29), Color(0x331D4ED8))
            )
        }

        RedBoxThemePack.WINTER -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFF38BDF8),
                crimsonGlow = Color(0x3338BDF8),
                crimsonDark = Color(0xFF0284C7),
                crimsonContainer = Color(0xFF0F2D4A),
                onCrimsonContainer = Color(0xFFD9F2FF),
                background = Color(0xFF060D17),
                surface = Color(0xFF0D1829),
                surfaceElevated = Color(0xFF16253D),
                surfaceGlass = Color(0xCC0F1D31),
                surfaceGlassBorder = Color(0x3393C5FD),
                cardBg = Color(0xFF101E33),
                cardBorder = Color(0x2A93C5FD),
                chipBg = Color(0x2293C5FD),
                chipBorder = Color(0x2093C5FD),
                divider = Color(0x1F93C5FD),
                iconBoxBg = Color(0xFF14243B),
                terminalBg = Color(0xFF07111F),
                terminalText = Color(0xFFD6EEFF),
                bottomBarBg = Color(0xF20D1829),
                statusOnline = Color(0xFF34D399),
                statusOnlineGlow = Color(0x3334D399),
                statusStandby = Color(0xFF64748B),
                statusWarning = Color(0xFFFBBF24),
                cyan = Color(0xFF7DD3FC),
                cyanGlow = Color(0x337DD3FC),
                purple = Color(0xFFA5B4FC),
                blue = Color(0xFF60A5FA),
                amber = Color(0xFF67E8F9),
                textPrimary = Color(0xFFF1F7FF),
                textSecondary = Color(0xFF9BB4D0),
                textMuted = Color(0xFF627A96),
                heroGradientColors = listOf(Color(0xFF0E355C), Color(0xFF0F1F36), Color(0xFF08111E)),
                heroRunningGradientColors = listOf(Color(0xFF0E3543), Color(0xFF0F1F36), Color(0xFF08111E)),
                accentGradientColors = listOf(Color(0xFF38BDF8), Color(0xFF818CF8)),
                glassBorderColors = listOf(Color(0x6638BDF8), Color(0x22E0F2FE), Color(0x44818CF8))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFF0284C7),
                crimsonGlow = Color(0x240284C7),
                crimsonDark = Color(0xFF0369A1),
                crimsonContainer = Color(0xFFD8F1FF),
                onCrimsonContainer = Color(0xFF082F49),
                background = Color(0xFFEFF7FF),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFE1EFFC),
                surfaceGlass = Color(0xE6FFFFFF),
                surfaceGlassBorder = Color(0x260284C7),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x220284C7),
                chipBg = Color(0xFFE5F2FE),
                chipBorder = Color(0x220284C7),
                divider = Color(0x1A0C4A6E),
                iconBoxBg = Color(0xFFE5F2FE),
                terminalBg = Color(0xFFE2F0FC),
                terminalText = Color(0xFF0C2D48),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF0D9488),
                statusOnlineGlow = Color(0x240D9488),
                statusStandby = Color(0xFF64748B),
                statusWarning = Color(0xFFD97706),
                cyan = Color(0xFF0E7490),
                cyanGlow = Color(0x220E7490),
                purple = Color(0xFF4F46E5),
                blue = Color(0xFF0284C7),
                amber = Color(0xFF0369A1),
                textPrimary = Color(0xFF0B1F33),
                textSecondary = Color(0xFF425D78),
                textMuted = Color(0xFF6D86A0),
                heroGradientColors = listOf(Color(0xFFD8F0FF), Color(0xFFECF6FF), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFCCFBF1), Color(0xFFECFEFF), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFF0284C7), Color(0xFF38BDF8)),
                glassBorderColors = listOf(Color(0x550284C7), Color(0x180C4A6E), Color(0x444F46E5))
            )
        }

        RedBoxThemePack.HALLOWEEN -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFFFF6D00),
                crimsonGlow = Color(0x33FF6D00),
                crimsonDark = Color(0xFFC43E00),
                crimsonContainer = Color(0xFF401B06),
                onCrimsonContainer = Color(0xFFFFE2CC),
                background = Color(0xFF0C0812),
                surface = Color(0xFF161021),
                surfaceElevated = Color(0xFF221933),
                surfaceGlass = Color(0xCC1A1326),
                surfaceGlassBorder = Color(0x33C084FC),
                cardBg = Color(0xFF1A1326),
                cardBorder = Color(0x28C084FC),
                chipBg = Color(0x22C084FC),
                chipBorder = Color(0x20C084FC),
                divider = Color(0x1EC084FC),
                iconBoxBg = Color(0xFF211730),
                terminalBg = Color(0xFF0E0916),
                terminalText = Color(0xFFF3E4FF),
                bottomBarBg = Color(0xF2161021),
                statusOnline = Color(0xFF76FF03),
                statusOnlineGlow = Color(0x3376FF03),
                statusStandby = Color(0xFF7E6B96),
                statusWarning = Color(0xFFFFAB00),
                cyan = Color(0xFFC084FC),
                cyanGlow = Color(0x33C084FC),
                purple = Color(0xFFD8B4FE),
                blue = Color(0xFFA855F7),
                amber = Color(0xFFFFAB00),
                textPrimary = Color(0xFFFAF5FF),
                textSecondary = Color(0xFFB7A6CC),
                textMuted = Color(0xFF7E6E94),
                heroGradientColors = listOf(Color(0xFF471C08), Color(0xFF1E1330), Color(0xFF100A19)),
                heroRunningGradientColors = listOf(Color(0xFF193216), Color(0xFF1E1330), Color(0xFF100A19)),
                accentGradientColors = listOf(Color(0xFFFF6D00), Color(0xFFA855F7)),
                glassBorderColors = listOf(Color(0x77FF6D00), Color(0x22FFFFFF), Color(0x55C084FC))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFFE65100),
                crimsonGlow = Color(0x24E65100),
                crimsonDark = Color(0xFFBF360C),
                crimsonContainer = Color(0xFFFFE2CC),
                onCrimsonContainer = Color(0xFF4A1800),
                background = Color(0xFFFBF6F2),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFF3EAE3),
                surfaceGlass = Color(0xE6FFFFFF),
                surfaceGlassBorder = Color(0x267E22CE),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x22E65100),
                chipBg = Color(0xFFF5ECE6),
                chipBorder = Color(0x227E22CE),
                divider = Color(0x1A3B175E),
                iconBoxBg = Color(0xFFF4EAF7),
                terminalBg = Color(0xFFF2EAF8),
                terminalText = Color(0xFF28143B),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF2E7D32),
                statusOnlineGlow = Color(0x242E7D32),
                statusStandby = Color(0xFF756880),
                statusWarning = Color(0xFFD97706),
                cyan = Color(0xFF7E22CE),
                cyanGlow = Color(0x227E22CE),
                purple = Color(0xFF7E22CE),
                blue = Color(0xFF6B21A8),
                amber = Color(0xFFEA580C),
                textPrimary = Color(0xFF1F122B),
                textSecondary = Color(0xFF5B4A6B),
                textMuted = Color(0xFF837391),
                heroGradientColors = listOf(Color(0xFFFFE4CC), Color(0xFFF6ECFF), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFE2F7DF), Color(0xFFF6ECFF), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFFE65100), Color(0xFF9333EA)),
                glassBorderColors = listOf(Color(0x55E65100), Color(0x183B175E), Color(0x447E22CE))
            )
        }

        RedBoxThemePack.AUTUMN -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFFE85D2A),
                crimsonGlow = Color(0x33E85D2A),
                crimsonDark = Color(0xFFA83B14),
                crimsonContainer = Color(0xFF3E190C),
                onCrimsonContainer = Color(0xFFFFDFD2),
                background = Color(0xFF0F0A07),
                surface = Color(0xFF1A120D),
                surfaceElevated = Color(0xFF271C14),
                surfaceGlass = Color(0xCC211610),
                surfaceGlassBorder = Color(0x33F5B041),
                cardBg = Color(0xFF201610),
                cardBorder = Color(0x28F5B041),
                chipBg = Color(0x22F5B041),
                chipBorder = Color(0x1EF5B041),
                divider = Color(0x1EF5B041),
                iconBoxBg = Color(0xFF291D15),
                terminalBg = Color(0xFF120C08),
                terminalText = Color(0xFFF7E7D5),
                bottomBarBg = Color(0xF21A120D),
                statusOnline = Color(0xFF4ADE80),
                statusOnlineGlow = Color(0x334ADE80),
                statusStandby = Color(0xFF8C7362),
                statusWarning = Color(0xFFF5B041),
                cyan = Color(0xFFF5B041),
                cyanGlow = Color(0x33F5B041),
                purple = Color(0xFFD98880),
                blue = Color(0xFFE67E22),
                amber = Color(0xFFF39C12),
                textPrimary = Color(0xFFFCF6F0),
                textSecondary = Color(0xFFC5B1A0),
                textMuted = Color(0xFF8C7767),
                heroGradientColors = listOf(Color(0xFF4A1E0E), Color(0xFF24170F), Color(0xFF130C08)),
                heroRunningGradientColors = listOf(Color(0xFF1D331B), Color(0xFF24170F), Color(0xFF130C08)),
                accentGradientColors = listOf(Color(0xFFE85D2A), Color(0xFFF5B041)),
                glassBorderColors = listOf(Color(0x66E85D2A), Color(0x22FFF3E0), Color(0x44F5B041))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFFC84619),
                crimsonGlow = Color(0x24C84619),
                crimsonDark = Color(0xFF96300E),
                crimsonContainer = Color(0xFFFDE0D2),
                onCrimsonContainer = Color(0xFF451404),
                background = Color(0xFFFBF6F0),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFF3E8DC),
                surfaceGlass = Color(0xE6FFFFFF),
                surfaceGlassBorder = Color(0x28C84619),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x22A85A26),
                chipBg = Color(0xFFF5EBE0),
                chipBorder = Color(0x22A85A26),
                divider = Color(0x1A5C381E),
                iconBoxBg = Color(0xFFF5EAE0),
                terminalBg = Color(0xFFF4EAE0),
                terminalText = Color(0xFF2F1D12),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF15803D),
                statusOnlineGlow = Color(0x2415803D),
                statusStandby = Color(0xFF857161),
                statusWarning = Color(0xFFB45309),
                cyan = Color(0xFFB45309),
                cyanGlow = Color(0x22B45309),
                purple = Color(0xFF9F1239),
                blue = Color(0xFFC2410C),
                amber = Color(0xFFD97706),
                textPrimary = Color(0xFF26170E),
                textSecondary = Color(0xFF664E3E),
                textMuted = Color(0xFF8E7665),
                heroGradientColors = listOf(Color(0xFFFCE2D0), Color(0xFFFAF0E4), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFDCFCE7), Color(0xFFFAF0E4), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFFC84619), Color(0xFFD97706)),
                glassBorderColors = listOf(Color(0x55C84619), Color(0x185C381E), Color(0x44D97706))
            )
        }

        RedBoxThemePack.SUMMER -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFFFF5E5B),
                crimsonGlow = Color(0x33FF5E5B),
                crimsonDark = Color(0xFFD8313A),
                crimsonContainer = Color(0xFF42171B),
                onCrimsonContainer = Color(0xFFFFDFDD),
                background = Color(0xFF071114),
                surface = Color(0xFF0E1D22),
                surfaceElevated = Color(0xFF162C33),
                surfaceGlass = Color(0xCC11242B),
                surfaceGlassBorder = Color(0x3300D2B8),
                cardBg = Color(0xFF11242B),
                cardBorder = Color(0x2800D2B8),
                chipBg = Color(0x2200D2B8),
                chipBorder = Color(0x1E00D2B8),
                divider = Color(0x1E00D2B8),
                iconBoxBg = Color(0xFF152B33),
                terminalBg = Color(0xFF091519),
                terminalText = Color(0xFFD7F7F2),
                bottomBarBg = Color(0xF20E1D22),
                statusOnline = Color(0xFF00E699),
                statusOnlineGlow = Color(0x3300E699),
                statusStandby = Color(0xFF64828B),
                statusWarning = Color(0xFFFFC048),
                cyan = Color(0xFF00D2B8),
                cyanGlow = Color(0x3300D2B8),
                purple = Color(0xFFFF9F43),
                blue = Color(0xFF00B4D8),
                amber = Color(0xFFFFC048),
                textPrimary = Color(0xFFF3FCFA),
                textSecondary = Color(0xFF9AC0C4),
                textMuted = Color(0xFF65888D),
                heroGradientColors = listOf(Color(0xFF421B20), Color(0xFF122930), Color(0xFF09161A)),
                heroRunningGradientColors = listOf(Color(0xFF0D3830), Color(0xFF122930), Color(0xFF09161A)),
                accentGradientColors = listOf(Color(0xFFFF5E5B), Color(0xFFFF9F43)),
                glassBorderColors = listOf(Color(0x66FF5E5B), Color(0x22FFFFFF), Color(0x4400D2B8))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFFE03E42),
                crimsonGlow = Color(0x24E03E42),
                crimsonDark = Color(0xFFB8242A),
                crimsonContainer = Color(0xFFFFDFDC),
                onCrimsonContainer = Color(0xFF4A0C0F),
                background = Color(0xFFFFFDF6),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFEDF6F5),
                surfaceGlass = Color(0xE6FFFFFF),
                surfaceGlassBorder = Color(0x2600897B),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x2200897B),
                chipBg = Color(0xFFEDF6F5),
                chipBorder = Color(0x2200897B),
                divider = Color(0x1A0F4C4C),
                iconBoxBg = Color(0xFFEDF6F5),
                terminalBg = Color(0xFFEBF5F4),
                terminalText = Color(0xFF103034),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF0D9488),
                statusOnlineGlow = Color(0x240D9488),
                statusStandby = Color(0xFF637B7F),
                statusWarning = Color(0xFFD97706),
                cyan = Color(0xFF00897B),
                cyanGlow = Color(0x2200897B),
                purple = Color(0xFFEA580C),
                blue = Color(0xFF0284C7),
                amber = Color(0xFFD97706),
                textPrimary = Color(0xFF102428),
                textSecondary = Color(0xFF456166),
                textMuted = Color(0xFF708B90),
                heroGradientColors = listOf(Color(0xFFFFE3D6), Color(0xFFE5F8F4), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFCCFBF1), Color(0xFFE5F8F4), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFFE03E42), Color(0xFFFF8A5B)),
                glassBorderColors = listOf(Color(0x55E03E42), Color(0x180F4C4C), Color(0x4400897B))
            )
        }
    }
}

val LocalRedBoxColors = staticCompositionLocalOf {
    redBoxPaletteFor(RedBoxThemePack.DEFAULT, darkTheme = true)
}

// Reactive Composable Design Token Accessors (automatically adapt to Dark/Light & Theme Pack 1)
val RedBoxIsDark: Boolean
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.isDark

val RedBoxCrimson: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.crimson

val RedBoxCrimsonGlow: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.crimsonGlow

val RedBoxCrimsonDark: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.crimsonDark

val RedBoxCrimsonContainer: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.crimsonContainer

val RedBoxBackground: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.background

val RedBoxSurface: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.surface

val RedBoxSurfaceElevated: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.surfaceElevated

val RedBoxSurfaceGlass: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.surfaceGlass

val RedBoxSurfaceGlassBorder: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.surfaceGlassBorder

val RedBoxStatusOnline: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.statusOnline

val RedBoxStatusOnlineGlow: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.statusOnlineGlow

val RedBoxStatusStandby: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.statusStandby

val RedBoxStatusWarning: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.statusWarning

val RedBoxCyan: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.cyan

val RedBoxCyanGlow: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.cyanGlow

val RedBoxPurple: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.purple

val RedBoxBlue: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.blue

val RedBoxAmber: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.amber

val RedBoxTextPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.textPrimary

val RedBoxTextSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.textSecondary

val RedBoxTextMuted: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.textMuted

val RedBoxCardBg: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.cardBg

val RedBoxCardBorder: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.cardBorder

val RedBoxChipBg: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.chipBg

val RedBoxChipBorder: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.chipBorder

val RedBoxDivider: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.divider

val RedBoxIconBoxBg: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.iconBoxBg

val RedBoxTerminalBg: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.terminalBg

val RedBoxTerminalText: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.terminalText

val RedBoxBottomBarBg: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.bottomBarBg

val RedBoxAccentBlue: Color
    @Composable @ReadOnlyComposable get() = LocalRedBoxColors.current.blue

val RedBoxHeroGradient: Brush
    @Composable @ReadOnlyComposable get() = Brush.linearGradient(LocalRedBoxColors.current.heroGradientColors)

val RedBoxHeroRunningGradient: Brush
    @Composable @ReadOnlyComposable get() = Brush.radialGradient(
        colors = LocalRedBoxColors.current.heroRunningGradientColors,
        radius = 900f
    )

val RedBoxHeroRadialGradient: Brush
    @Composable @ReadOnlyComposable get() = Brush.radialGradient(
        colors = LocalRedBoxColors.current.heroGradientColors,
        radius = 900f
    )

val RedBoxCrimsonGradient: Brush
    @Composable @ReadOnlyComposable get() = Brush.horizontalGradient(LocalRedBoxColors.current.accentGradientColors)

val RedBoxGlassBorderGradient: Brush
    @Composable @ReadOnlyComposable get() = Brush.linearGradient(LocalRedBoxColors.current.glassBorderColors)

// Legacy backward-compatibility tokens
val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)
val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)
