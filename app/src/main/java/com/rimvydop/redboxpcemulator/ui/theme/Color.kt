package com.rimvydop.redboxpcemulator.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

// ============================================================================
// RedBox v2.0.0 — Theme Packs 1 & 2, Custom Icon Sets & Reactive Design Tokens
// ============================================================================

enum class RedBoxThemePack(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val badge: String,
    val previewPrimary: Color,
    val previewSecondary: Color,
    val previewBgDark: Color,
    val previewBgLight: Color,
    val iconKey: String
) {
    DEFAULT(
        id = "default",
        displayName = "Default",
        subtitle = "Obsidian & Crimson",
        badge = "Classic",
        previewPrimary = Color(0xFFFF2A42),
        previewSecondary = Color(0xFF00E5FF),
        previewBgDark = Color(0xFF080A0F),
        previewBgLight = Color(0xFFF5F7FB),
        iconKey = "classic_pc"
    ),
    LIQUID_GLASS(
        id = "liquid_glass",
        displayName = "Liquid Glass",
        subtitle = "iOS Frosted Crystal & Sapphire",
        badge = "v2.0",
        previewPrimary = Color(0xFF0A84FF),
        previewSecondary = Color(0xFF64D2FF),
        previewBgDark = Color(0xFF070B14),
        previewBgLight = Color(0xFFEFF4FC),
        iconKey = "crystal_glass"
    ),
    // Theme Pack 1
    WINTER(
        id = "winter",
        displayName = "Winter",
        subtitle = "Glacial Frost & Ice",
        badge = "Pack 1",
        previewPrimary = Color(0xFF38BDF8),
        previewSecondary = Color(0xFF818CF8),
        previewBgDark = Color(0xFF060D17),
        previewBgLight = Color(0xFFEFF7FF),
        iconKey = "frost_snowflake"
    ),
    HALLOWEEN(
        id = "halloween",
        displayName = "Halloween",
        subtitle = "Pumpkin & Midnight Violet",
        badge = "Pack 1",
        previewPrimary = Color(0xFFFF6D00),
        previewSecondary = Color(0xFFC084FC),
        previewBgDark = Color(0xFF0C0812),
        previewBgLight = Color(0xFFFBF6F2),
        iconKey = "flame_night"
    ),
    AUTUMN(
        id = "autumn",
        displayName = "Autumn",
        subtitle = "Maple Amber & Harvest",
        badge = "Pack 1",
        previewPrimary = Color(0xFFE85D2A),
        previewSecondary = Color(0xFFF5B041),
        previewBgDark = Color(0xFF0F0A07),
        previewBgLight = Color(0xFFFBF6F0),
        iconKey = "maple_forest"
    ),
    SUMMER(
        id = "summer",
        displayName = "Summer",
        subtitle = "Sunlit Coral & Lagoon",
        badge = "Pack 1",
        previewPrimary = Color(0xFFFF5E5B),
        previewSecondary = Color(0xFF00D2B8),
        previewBgDark = Color(0xFF071114),
        previewBgLight = Color(0xFFFFFDF6),
        iconKey = "sun_lagoon"
    ),
    // Theme Pack 2 (New Themes + Custom Icon Sets!)
    CYBERPUNK(
        id = "cyberpunk",
        displayName = "Cyberpunk Neon",
        subtitle = "Electric Magenta & Acid Cyan",
        badge = "Pack 2",
        previewPrimary = Color(0xFFFF2E97),
        previewSecondary = Color(0xFF00F5D4),
        previewBgDark = Color(0xFF090612),
        previewBgLight = Color(0xFFFDF2F9),
        iconKey = "cyber_bolt"
    ),
    EMERALD_PRO(
        id = "emerald_pro",
        displayName = "Emerald Matrix",
        subtitle = "Terminal Green & Mint Steel",
        badge = "Pack 2",
        previewPrimary = Color(0xFF10B981),
        previewSecondary = Color(0xFF34D399),
        previewBgDark = Color(0xFF050E0A),
        previewBgLight = Color(0xFFF0FDF7),
        iconKey = "matrix_terminal"
    ),
    ROSE_GOLD(
        id = "rose_gold",
        displayName = "Rose Gold",
        subtitle = "Velvet Blush & Champagne",
        badge = "Pack 2",
        previewPrimary = Color(0xFFE8799B),
        previewSecondary = Color(0xFFF4C078),
        previewBgDark = Color(0xFF110A0E),
        previewBgLight = Color(0xFFFFF5F8),
        iconKey = "rose_diamond"
    ),
    MIDNIGHT_AMOLED(
        id = "midnight_amoled",
        displayName = "Midnight OLED",
        subtitle = "True Pitch Black & Cobalt",
        badge = "Pack 2",
        previewPrimary = Color(0xFF3B82F6),
        previewSecondary = Color(0xFF38BDF8),
        previewBgDark = Color(0xFF000000),
        previewBgLight = Color(0xFFF2F6FF),
        iconKey = "oled_moon"
    );

    val isPack2: Boolean
        get() = badge == "Pack 2"

    companion object {
        fun fromId(id: String?): RedBoxThemePack =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DEFAULT
    }
}

@Immutable
data class RedBoxThemeIconSet(
    val emblem: ImageVector,
    val home: ImageVector,
    val vms: ImageVector,
    val market: ImageVector,
    val files: ImageVector,
    val settings: ImageVector,
    val styleLabel: String
)

fun redBoxThemeIconsFor(pack: RedBoxThemePack): RedBoxThemeIconSet = when (pack) {
    RedBoxThemePack.CYBERPUNK -> RedBoxThemeIconSet(
        emblem = Icons.Filled.Bolt,
        home = Icons.Filled.Dashboard,
        vms = Icons.Filled.DeveloperBoard,
        market = Icons.Filled.Explore,
        files = Icons.Filled.Inventory2,
        settings = Icons.Filled.Tune,
        styleLabel = "Cyber Neon Icons"
    )
    RedBoxThemePack.EMERALD_PRO -> RedBoxThemeIconSet(
        emblem = Icons.Filled.Terminal,
        home = Icons.Filled.Terminal,
        vms = Icons.Filled.Memory,
        market = Icons.Filled.RocketLaunch,
        files = Icons.Filled.Storage,
        settings = Icons.Filled.Tune,
        styleLabel = "Matrix Console Icons"
    )
    RedBoxThemePack.ROSE_GOLD -> RedBoxThemeIconSet(
        emblem = Icons.Filled.Diamond,
        home = Icons.Filled.Spa,
        vms = Icons.Filled.DesktopWindows,
        market = Icons.Filled.ShoppingBag,
        files = Icons.Filled.Inventory2,
        settings = Icons.Filled.AutoAwesome,
        styleLabel = "Luxe Studio Icons"
    )
    RedBoxThemePack.MIDNIGHT_AMOLED -> RedBoxThemeIconSet(
        emblem = Icons.Filled.NightsStay,
        home = Icons.Filled.Dashboard,
        vms = Icons.Filled.DesktopWindows,
        market = Icons.Filled.Explore,
        files = Icons.Filled.Storage,
        settings = Icons.Filled.Tune,
        styleLabel = "OLED Minimal Icons"
    )
    RedBoxThemePack.LIQUID_GLASS -> RedBoxThemeIconSet(
        emblem = Icons.Filled.BlurOn,
        home = Icons.Filled.Home,
        vms = Icons.Filled.DesktopWindows,
        market = Icons.Filled.Storefront,
        files = Icons.Filled.FolderOpen,
        settings = Icons.Filled.Settings,
        styleLabel = "Liquid Glass Icons"
    )
    RedBoxThemePack.WINTER -> RedBoxThemeIconSet(
        emblem = Icons.Filled.AcUnit,
        home = Icons.Filled.Home,
        vms = Icons.Filled.Computer,
        market = Icons.Filled.Storefront,
        files = Icons.Filled.FolderOpen,
        settings = Icons.Filled.Settings,
        styleLabel = "Frost Icons"
    )
    RedBoxThemePack.HALLOWEEN -> RedBoxThemeIconSet(
        emblem = Icons.Filled.LocalFireDepartment,
        home = Icons.Filled.Home,
        vms = Icons.Filled.Computer,
        market = Icons.Filled.Storefront,
        files = Icons.Filled.FolderOpen,
        settings = Icons.Filled.Settings,
        styleLabel = "Midnight Icons"
    )
    RedBoxThemePack.AUTUMN -> RedBoxThemeIconSet(
        emblem = Icons.Filled.Park,
        home = Icons.Filled.Home,
        vms = Icons.Filled.Computer,
        market = Icons.Filled.Storefront,
        files = Icons.Filled.FolderOpen,
        settings = Icons.Filled.Settings,
        styleLabel = "Harvest Icons"
    )
    RedBoxThemePack.SUMMER -> RedBoxThemeIconSet(
        emblem = Icons.Filled.WbSunny,
        home = Icons.Filled.Home,
        vms = Icons.Filled.Computer,
        market = Icons.Filled.Storefront,
        files = Icons.Filled.FolderOpen,
        settings = Icons.Filled.Settings,
        styleLabel = "Lagoon Icons"
    )
    RedBoxThemePack.DEFAULT -> RedBoxThemeIconSet(
        emblem = Icons.Filled.Computer,
        home = Icons.Filled.Home,
        vms = Icons.Filled.Computer,
        market = Icons.Filled.Storefront,
        files = Icons.Filled.FolderOpen,
        settings = Icons.Filled.Settings,
        styleLabel = "Classic RedBox Icons"
    )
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

        RedBoxThemePack.LIQUID_GLASS -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFF0A84FF),
                crimsonGlow = Color(0x380A84FF),
                crimsonDark = Color(0xFF0055B8),
                crimsonContainer = Color(0xFF102847),
                onCrimsonContainer = Color(0xFFD6EAFF),
                background = Color(0xFF060911),
                surface = Color(0xCC111929),
                surfaceElevated = Color(0xCC1A253A),
                surfaceGlass = Color(0xB8162033),
                surfaceGlassBorder = Color(0x48E8F4FF),
                cardBg = Color(0xC2131C2D),
                cardBorder = Color(0x38D8ECFF),
                chipBg = Color(0x24FFFFFF),
                chipBorder = Color(0x30FFFFFF),
                divider = Color(0x22FFFFFF),
                iconBoxBg = Color(0x26FFFFFF),
                terminalBg = Color(0xFF090E18),
                terminalText = Color(0xFFE0F0FF),
                bottomBarBg = Color(0xBD121A2B),
                statusOnline = Color(0xFF30D158),
                statusOnlineGlow = Color(0x3330D158),
                statusStandby = Color(0xFF8E9DB5),
                statusWarning = Color(0xFFFFD60A),
                cyan = Color(0xFF64D2FF),
                cyanGlow = Color(0x3364D2FF),
                purple = Color(0xFFBF5AF2),
                blue = Color(0xFF0A84FF),
                amber = Color(0xFFFF9F0A),
                textPrimary = Color(0xFFF7FAFF),
                textSecondary = Color(0xFFA7B8D0),
                textMuted = Color(0xFF70839E),
                heroGradientColors = listOf(Color(0xFF142A4E), Color(0xFF0F1B30), Color(0xFF090E19)),
                heroRunningGradientColors = listOf(Color(0xFF0E352A), Color(0xFF102033), Color(0xFF090E19)),
                accentGradientColors = listOf(Color(0xFF0A84FF), Color(0xFF64D2FF)),
                glassBorderColors = listOf(Color(0x78FFFFFF), Color(0x2664D2FF), Color(0x480A84FF))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFF007AFF),
                crimsonGlow = Color(0x26007AFF),
                crimsonDark = Color(0xFF0055CC),
                crimsonContainer = Color(0xFFDCEEFF),
                onCrimsonContainer = Color(0xFF00285E),
                background = Color(0xFFEEF3FA),
                surface = Color(0xDEFFFFFF),
                surfaceElevated = Color(0xE6F6F9FF),
                surfaceGlass = Color(0xD6FFFFFF),
                surfaceGlassBorder = Color(0xB8FFFFFF),
                cardBg = Color(0xE0FFFFFF),
                cardBorder = Color(0x558FA8C8),
                chipBg = Color(0xD8EEF4FC),
                chipBorder = Color(0x447B96B8),
                divider = Color(0x241B2B45),
                iconBoxBg = Color(0xFFE6EFFA),
                terminalBg = Color(0xFFE8F0FA),
                terminalText = Color(0xFF0F1D32),
                bottomBarBg = Color(0xCCFFFFFF),
                statusOnline = Color(0xFF28CD41),
                statusOnlineGlow = Color(0x2828CD41),
                statusStandby = Color(0xFF6E7D94),
                statusWarning = Color(0xFFFF9500),
                cyan = Color(0xFF0091C2),
                cyanGlow = Color(0x240091C2),
                purple = Color(0xFFAF52DE),
                blue = Color(0xFF007AFF),
                amber = Color(0xFFFF9500),
                textPrimary = Color(0xFF0D1522),
                textSecondary = Color(0xFF45546B),
                textMuted = Color(0xFF72829A),
                heroGradientColors = listOf(Color(0xFFD9ECFF), Color(0xFFF0F7FF), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFD4F8DF), Color(0xFFECF8FF), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFF007AFF), Color(0xFF32ADE6)),
                glassBorderColors = listOf(Color(0xE6FFFFFF), Color(0x44007AFF), Color(0x66FFFFFF))
            )
        }

        // ====================================================================
        // THEME PACK 2 (v2.0.0) — Themes + Custom Icon Sets
        // ====================================================================
        RedBoxThemePack.CYBERPUNK -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFFFF2E97),
                crimsonGlow = Color(0x38FF2E97),
                crimsonDark = Color(0xFFB51763),
                crimsonContainer = Color(0xFF3D0C26),
                onCrimsonContainer = Color(0xFFFFD6EC),
                background = Color(0xFF090612),
                surface = Color(0xFF130D24),
                surfaceElevated = Color(0xFF1D1536),
                surfaceGlass = Color(0xCC16102A),
                surfaceGlassBorder = Color(0x4000F5D4),
                cardBg = Color(0xFF150F28),
                cardBorder = Color(0x33FF2E97),
                chipBg = Color(0x2400F5D4),
                chipBorder = Color(0x2EFF2E97),
                divider = Color(0x2200F5D4),
                iconBoxBg = Color(0xFF1D1436),
                terminalBg = Color(0xFF07040F),
                terminalText = Color(0xFFE6FFF9),
                bottomBarBg = Color(0xEC110B20),
                statusOnline = Color(0xFF00F5D4),
                statusOnlineGlow = Color(0x3600F5D4),
                statusStandby = Color(0xFF7B6F99),
                statusWarning = Color(0xFFFFD166),
                cyan = Color(0xFF00F5D4),
                cyanGlow = Color(0x3300F5D4),
                purple = Color(0xFFC77DFF),
                blue = Color(0xFF4CC9F0),
                amber = Color(0xFFFFD166),
                textPrimary = Color(0xFFFAF5FF),
                textSecondary = Color(0xFFB8A9D9),
                textMuted = Color(0xFF7D6FA3),
                heroGradientColors = listOf(Color(0xFF3F0D35), Color(0xFF170E2E), Color(0xFF090612)),
                heroRunningGradientColors = listOf(Color(0xFF0A3634), Color(0xFF170E2E), Color(0xFF090612)),
                accentGradientColors = listOf(Color(0xFFFF2E97), Color(0xFF00F5D4)),
                glassBorderColors = listOf(Color(0x78FF2E97), Color(0x24FFFFFF), Color(0x6600F5D4))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFFD9167A),
                crimsonGlow = Color(0x24D9167A),
                crimsonDark = Color(0xFF9F0D58),
                crimsonContainer = Color(0xFFFFD9EC),
                onCrimsonContainer = Color(0xFF470426),
                background = Color(0xFFFDF2F9),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFF7E4F1),
                surfaceGlass = Color(0xE8FFFFFF),
                surfaceGlassBorder = Color(0x33D9167A),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x26D9167A),
                chipBg = Color(0xFFF8E6F3),
                chipBorder = Color(0x26D9167A),
                divider = Color(0x1C3B1033),
                iconBoxBg = Color(0xFFF9E6F3),
                terminalBg = Color(0xFFF4E8F5),
                terminalText = Color(0xFF280E2E),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF00A896),
                statusOnlineGlow = Color(0x2600A896),
                statusStandby = Color(0xFF7A6A87),
                statusWarning = Color(0xFFD97706),
                cyan = Color(0xFF008B8B),
                cyanGlow = Color(0x24008B8B),
                purple = Color(0xFF7B2CBF),
                blue = Color(0xFF0077B6),
                amber = Color(0xFFD97706),
                textPrimary = Color(0xFF1F0E29),
                textSecondary = Color(0xFF5D466E),
                textMuted = Color(0xFF887299),
                heroGradientColors = listOf(Color(0xFFFFD8EE), Color(0xFFFDF0F8), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFD0FAF3), Color(0xFFF2FCFA), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFFD9167A), Color(0xFF00A896)),
                glassBorderColors = listOf(Color(0x66D9167A), Color(0x22FFFFFF), Color(0x5500A896))
            )
        }

        RedBoxThemePack.EMERALD_PRO -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFF10B981),
                crimsonGlow = Color(0x3610B981),
                crimsonDark = Color(0xFF047857),
                crimsonContainer = Color(0xFF083425),
                onCrimsonContainer = Color(0xFFD1FAE5),
                background = Color(0xFF050E0A),
                surface = Color(0xFF0B1A13),
                surfaceElevated = Color(0xFF12271D),
                surfaceGlass = Color(0xCC0D1F17),
                surfaceGlassBorder = Color(0x3834D399),
                cardBg = Color(0xFF0D1E16),
                cardBorder = Color(0x2A34D399),
                chipBg = Color(0x2034D399),
                chipBorder = Color(0x2434D399),
                divider = Color(0x1E34D399),
                iconBoxBg = Color(0xFF12261C),
                terminalBg = Color(0xFF040A07),
                terminalText = Color(0xFFD1FAE5),
                bottomBarBg = Color(0xF00A1711),
                statusOnline = Color(0xFF34D399),
                statusOnlineGlow = Color(0x3634D399),
                statusStandby = Color(0xFF5E7A6C),
                statusWarning = Color(0xFFFBBF24),
                cyan = Color(0xFF2DD4BF),
                cyanGlow = Color(0x332DD4BF),
                purple = Color(0xFF818CF8),
                blue = Color(0xFF38BDF8),
                amber = Color(0xFFFBBF24),
                textPrimary = Color(0xFFECFDF5),
                textSecondary = Color(0xFF93BFA9),
                textMuted = Color(0xFF5E8773),
                heroGradientColors = listOf(Color(0xFF0B3A29), Color(0xFF0D1E17), Color(0xFF050E0A)),
                heroRunningGradientColors = listOf(Color(0xFF0E4732), Color(0xFF0D1E17), Color(0xFF050E0A)),
                accentGradientColors = listOf(Color(0xFF10B981), Color(0xFF2DD4BF)),
                glassBorderColors = listOf(Color(0x6610B981), Color(0x22FFFFFF), Color(0x552DD4BF))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFF059669),
                crimsonGlow = Color(0x24059669),
                crimsonDark = Color(0xFF047857),
                crimsonContainer = Color(0xFFD1FAE5),
                onCrimsonContainer = Color(0xFF064E3B),
                background = Color(0xFFF0FDF7),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFDCFCEB),
                surfaceGlass = Color(0xE8FFFFFF),
                surfaceGlassBorder = Color(0x2E059669),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x24059669),
                chipBg = Color(0xFFE2FAEE),
                chipBorder = Color(0x24059669),
                divider = Color(0x1A064E3B),
                iconBoxBg = Color(0xFFE2FAEE),
                terminalBg = Color(0xFFE4F7ED),
                terminalText = Color(0xFF063B2B),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF059669),
                statusOnlineGlow = Color(0x24059669),
                statusStandby = Color(0xFF5B7367),
                statusWarning = Color(0xFFD97706),
                cyan = Color(0xFF0D9488),
                cyanGlow = Color(0x240D9488),
                purple = Color(0xFF4F46E5),
                blue = Color(0xFF0284C7),
                amber = Color(0xFFD97706),
                textPrimary = Color(0xFF07261C),
                textSecondary = Color(0xFF3B6353),
                textMuted = Color(0xFF688D7E),
                heroGradientColors = listOf(Color(0xFFCCFBEF), Color(0xFFECFDF5), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFBBF7D0), Color(0xFFECFDF5), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFF059669), Color(0xFF14B8A6)),
                glassBorderColors = listOf(Color(0x55059669), Color(0x1A064E3B), Color(0x4414B8A6))
            )
        }

        RedBoxThemePack.ROSE_GOLD -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFFE8799B),
                crimsonGlow = Color(0x36E8799B),
                crimsonDark = Color(0xFFBE4D71),
                crimsonContainer = Color(0xFF3E1927),
                onCrimsonContainer = Color(0xFFFFE2EC),
                background = Color(0xFF110A0E),
                surface = Color(0xFF1B1117),
                surfaceElevated = Color(0xFF281A22),
                surfaceGlass = Color(0xCC21141C),
                surfaceGlassBorder = Color(0x3AF4C078),
                cardBg = Color(0xFF1F131A),
                cardBorder = Color(0x2EE8799B),
                chipBg = Color(0x22F4C078),
                chipBorder = Color(0x28E8799B),
                divider = Color(0x20F4C078),
                iconBoxBg = Color(0xFF271820),
                terminalBg = Color(0xFF0D070A),
                terminalText = Color(0xFFFFEDF2),
                bottomBarBg = Color(0xF0180F14),
                statusOnline = Color(0xFF5EEAD4),
                statusOnlineGlow = Color(0x335EEAD4),
                statusStandby = Color(0xFF8A717D),
                statusWarning = Color(0xFFF4C078),
                cyan = Color(0xFFF4C078),
                cyanGlow = Color(0x33F4C078),
                purple = Color(0xFFF0ABFC),
                blue = Color(0xFF93C5FD),
                amber = Color(0xFFF4C078),
                textPrimary = Color(0xFFFFF5F8),
                textSecondary = Color(0xFFCBB1BC),
                textMuted = Color(0xFF917582),
                heroGradientColors = listOf(Color(0xFF421D2D), Color(0xFF21141B), Color(0xFF110A0E)),
                heroRunningGradientColors = listOf(Color(0xFF183630), Color(0xFF21141B), Color(0xFF110A0E)),
                accentGradientColors = listOf(Color(0xFFE8799B), Color(0xFFF4C078)),
                glassBorderColors = listOf(Color(0x70E8799B), Color(0x24FFFFFF), Color(0x55F4C078))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFFC2466F),
                crimsonGlow = Color(0x24C2466F),
                crimsonDark = Color(0xFF992C51),
                crimsonContainer = Color(0xFFFFE0EA),
                onCrimsonContainer = Color(0xFF4A0E24),
                background = Color(0xFFFFF5F8),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFFCE8EF),
                surfaceGlass = Color(0xE8FFFFFF),
                surfaceGlassBorder = Color(0x30C2466F),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x24C2466F),
                chipBg = Color(0xFFFBE9EF),
                chipBorder = Color(0x24C2466F),
                divider = Color(0x1C4A192C),
                iconBoxBg = Color(0xFFFCEBF1),
                terminalBg = Color(0xFFFAF0F3),
                terminalText = Color(0xFF331420),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF0D9488),
                statusOnlineGlow = Color(0x240D9488),
                statusStandby = Color(0xFF826D76),
                statusWarning = Color(0xFFC27803),
                cyan = Color(0xFFB47824),
                cyanGlow = Color(0x24B47824),
                purple = Color(0xFF9333EA),
                blue = Color(0xFF2563EB),
                amber = Color(0xFFC27803),
                textPrimary = Color(0xFF2B111C),
                textSecondary = Color(0xFF6B4B59),
                textMuted = Color(0xFF967584),
                heroGradientColors = listOf(Color(0xFFFFDFE9), Color(0xFFFFF3F7), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFCCFBF1), Color(0xFFF0FDFA), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFFC2466F), Color(0xFFD99A4E)),
                glassBorderColors = listOf(Color(0x55C2466F), Color(0x22FFFFFF), Color(0x44D99A4E))
            )
        }

        RedBoxThemePack.MIDNIGHT_AMOLED -> if (darkTheme) {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = true,
                crimson = Color(0xFF3B82F6),
                crimsonGlow = Color(0x383B82F6),
                crimsonDark = Color(0xFF1D4ED8),
                crimsonContainer = Color(0xFF0E2347),
                onCrimsonContainer = Color(0xFFDBEAFE),
                background = Color(0xFF000000),
                surface = Color(0xFF0A0D14),
                surfaceElevated = Color(0xFF121826),
                surfaceGlass = Color(0xCC0A0E17),
                surfaceGlassBorder = Color(0x363B82F6),
                cardBg = Color(0xFF0A0E16),
                cardBorder = Color(0x2A3B82F6),
                chipBg = Color(0x1E3B82F6),
                chipBorder = Color(0x243B82F6),
                divider = Color(0x1F3B82F6),
                iconBoxBg = Color(0xFF101624),
                terminalBg = Color(0xFF000000),
                terminalText = Color(0xFFDBEAFE),
                bottomBarBg = Color(0xF505070C),
                statusOnline = Color(0xFF22C55E),
                statusOnlineGlow = Color(0x3322C55E),
                statusStandby = Color(0xFF64748B),
                statusWarning = Color(0xFFF59E0B),
                cyan = Color(0xFF38BDF8),
                cyanGlow = Color(0x3338BDF8),
                purple = Color(0xFF818CF8),
                blue = Color(0xFF60A5FA),
                amber = Color(0xFFF59E0B),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFF94A3B8),
                textMuted = Color(0xFF64748B),
                heroGradientColors = listOf(Color(0xFF0E2244), Color(0xFF070C17), Color(0xFF000000)),
                heroRunningGradientColors = listOf(Color(0xFF092B1C), Color(0xFF070C17), Color(0xFF000000)),
                accentGradientColors = listOf(Color(0xFF3B82F6), Color(0xFF38BDF8)),
                glassBorderColors = listOf(Color(0x663B82F6), Color(0x20FFFFFF), Color(0x4438BDF8))
            )
        } else {
            RedBoxColorPalette(
                themePack = themePack,
                isDark = false,
                crimson = Color(0xFF2563EB),
                crimsonGlow = Color(0x242563EB),
                crimsonDark = Color(0xFF1D4ED8),
                crimsonContainer = Color(0xFFDBEAFE),
                onCrimsonContainer = Color(0xFF1E3A8A),
                background = Color(0xFFF2F6FF),
                surface = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFE4ECFF),
                surfaceGlass = Color(0xE8FFFFFF),
                surfaceGlassBorder = Color(0x2C2563EB),
                cardBg = Color(0xFFFFFFFF),
                cardBorder = Color(0x222563EB),
                chipBg = Color(0xFFE7EEFF),
                chipBorder = Color(0x222563EB),
                divider = Color(0x1A1E3A8A),
                iconBoxBg = Color(0xFFE8EFFF),
                terminalBg = Color(0xFFE7EEFA),
                terminalText = Color(0xFF0F172A),
                bottomBarBg = Color(0xFAFFFFFF),
                statusOnline = Color(0xFF16A34A),
                statusOnlineGlow = Color(0x2416A34A),
                statusStandby = Color(0xFF64748B),
                statusWarning = Color(0xFFD97706),
                cyan = Color(0xFF0284C7),
                cyanGlow = Color(0x240284C7),
                purple = Color(0xFF4F46E5),
                blue = Color(0xFF2563EB),
                amber = Color(0xFFD97706),
                textPrimary = Color(0xFF0F172A),
                textSecondary = Color(0xFF475569),
                textMuted = Color(0xFF64748B),
                heroGradientColors = listOf(Color(0xFFDBEAFE), Color(0xFFEFF6FF), Color(0xFFFFFFFF)),
                heroRunningGradientColors = listOf(Color(0xFFDCFCE7), Color(0xFFF0FDF4), Color(0xFFFFFFFF)),
                accentGradientColors = listOf(Color(0xFF2563EB), Color(0xFF0EA5E9)),
                glassBorderColors = listOf(Color(0x552563EB), Color(0x1A1E3A8A), Color(0x440EA5E9))
            )
        }
    }
}

val RedBoxThemeIcons: RedBoxThemeIconSet
    @Composable @ReadOnlyComposable get() = redBoxThemeIconsFor(LocalRedBoxColors.current.themePack)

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

// v2.0.0 iOS-style Liquid Glass Specular & Pill Tokens
val RedBoxLiquidGlassSpecularBrush: Brush
    @Composable @ReadOnlyComposable get() = if (LocalRedBoxColors.current.isDark) {
        Brush.verticalGradient(
            listOf(
                Color(0x36FFFFFF),
                Color(0x10FFFFFF),
                Color(0x04000000),
                Color(0x14FFFFFF)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0xE6FFFFFF),
                Color(0x88FFFFFF),
                Color(0x38D6E4F5),
                Color(0xAAFFFFFF)
            )
        )
    }

val RedBoxLiquidGlassRimBrush: Brush
    @Composable @ReadOnlyComposable get() = if (LocalRedBoxColors.current.isDark) {
        Brush.verticalGradient(
            listOf(
                Color(0x70FFFFFF),
                Color(0x24FFFFFF),
                Color(0x3864D2FF)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0xFFFFFFFF),
                Color(0x558FA8C8),
                Color(0xB8FFFFFF)
            )
        )
    }

// Legacy backward-compatibility tokens
val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)
val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)
