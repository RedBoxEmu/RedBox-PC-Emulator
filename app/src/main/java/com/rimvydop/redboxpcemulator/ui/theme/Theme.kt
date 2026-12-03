package com.rimvydop.redboxpcemulator.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun redBoxMaterialColorScheme(palette: RedBoxColorPalette): ColorScheme {
    return if (palette.isDark) {
        darkColorScheme(
            primary = palette.crimson,
            onPrimary = Color.White,
            primaryContainer = palette.crimsonContainer,
            onPrimaryContainer = palette.onCrimsonContainer,
            secondary = palette.cyan,
            onSecondary = Color(0xFF002229),
            tertiary = palette.purple,
            onTertiary = Color.White,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.cardBorder,
            outlineVariant = palette.divider
        )
    } else {
        lightColorScheme(
            primary = palette.crimson,
            onPrimary = Color.White,
            primaryContainer = palette.crimsonContainer,
            onPrimaryContainer = palette.onCrimsonContainer,
            secondary = palette.cyan,
            onSecondary = Color.White,
            tertiary = palette.purple,
            onTertiary = Color.White,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.cardBorder,
            outlineVariant = palette.divider
        )
    }
}

@Composable
fun RedBoxPCEmulatorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themePack: RedBoxThemePack = RedBoxThemePack.DEFAULT,
    updateSystemBars: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = redBoxPaletteFor(themePack = themePack, darkTheme = darkTheme)
    val colorScheme = redBoxMaterialColorScheme(palette)

    val view = LocalView.current
    if (updateSystemBars && !view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalRedBoxColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
