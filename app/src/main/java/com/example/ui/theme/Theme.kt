package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class GlassStudioPalette(
    val isDark: Boolean,
    val bgTop: Color,
    val bgBottom: Color,
    val cardFill: Color,
    val cardFillStrong: Color,
    val cardBorder: Color,
    val subtleDivider: Color,
    val warningBg: Color,
    val warningFg: Color
)

val LocalGlassPalette = staticCompositionLocalOf {
    GlassStudioPalette(
        isDark = true,
        bgTop = DarkBgTop,
        bgBottom = DarkBgBottom,
        cardFill = DarkSurfaceGlass,
        cardFillStrong = DarkSurfaceGlassStrong,
        cardBorder = DarkBorderGlass,
        subtleDivider = DarkBorderGlassSoft,
        warningBg = DarkWarningBg,
        warningFg = DarkWarningFg
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    tertiary = DarkTertiary,
    background = DarkBgBottom,
    onBackground = DarkTextPrimary,
    surface = DarkSurfaceGlassStrong,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceGlass,
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkBorderGlass,
    outlineVariant = DarkBorderGlassSoft
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    tertiary = LightTertiary,
    background = LightBgBottom,
    onBackground = LightTextPrimary,
    surface = LightSurfaceGlassStrong,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceGlass,
    onSurfaceVariant = LightTextSecondary,
    outline = LightBorderGlassSoft,
    outlineVariant = LightBorderGlassSoft
)

@Composable
fun LiquidClockTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val glassPalette = if (darkTheme) {
        GlassStudioPalette(
            isDark = true,
            bgTop = DarkBgTop,
            bgBottom = DarkBgBottom,
            cardFill = DarkSurfaceGlass,
            cardFillStrong = DarkSurfaceGlassStrong,
            cardBorder = DarkBorderGlass,
            subtleDivider = DarkBorderGlassSoft,
            warningBg = DarkWarningBg,
            warningFg = DarkWarningFg
        )
    } else {
        GlassStudioPalette(
            isDark = false,
            bgTop = LightBgTop,
            bgBottom = LightBgBottom,
            cardFill = LightSurfaceGlass,
            cardFillStrong = LightSurfaceGlassStrong,
            cardBorder = LightBorderGlass,
            subtleDivider = LightBorderGlassSoft,
            warningBg = LightWarningBg,
            warningFg = LightWarningFg
        )
    }

    CompositionLocalProvider(LocalGlassPalette provides glassPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
