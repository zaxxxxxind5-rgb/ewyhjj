package com.example.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/**
 * Unified adaptive Liquid Glass palette supplied by [NyvoraTheme].
 * Every glass surface, button, dock, dialog, chip, and text element reads from this
 * palette so Dark Glass, Light Glass, and System Adaptive Glass stay crisp and harmonious.
 */
@Immutable
data class NyvoraGlassPalette(
    val isDark: Boolean,
    val background: Color,
    val surfaceNav: Color,
    val surfaceCard: Color,
    val surfaceSecondary: Color,
    val surfaceFloating: Color,
    val surfaceDialog: Color,
    val surfacePill: Color,
    val tintPrimary: Color,
    val border: Color,
    val borderBright: Color,
    val highlightTop: Color,
    val highlightSoft: Color,
    val rimCyan: Color,
    val rimViolet: Color,
    val innerShadow: Color,
    val outerShadow: Color,
    val bottomEdgeMist: Color,
    val dialogScrim: Color,
    val inputFocusedBg: Color,
    val inputUnfocusedBg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val sky: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val error: Color,
    val errorSoft: Color
)

val DarkLiquidGlassPalette = NyvoraGlassPalette(
    isDark = true,
    background = NyvoraBackground,
    surfaceNav = Color(0x88071326),
    surfaceCard = NyvoraGlassSurface,
    surfaceSecondary = NyvoraGlassSurfaceSoft,
    surfaceFloating = NyvoraGlassFloating,
    surfaceDialog = NyvoraGlassDialog,
    surfacePill = Color(0x700A1930),
    tintPrimary = NyvoraGlassTintBlue,
    border = Color(0x94FFFFFF),
    borderBright = Color(0xD6FFFFFF),
    highlightTop = NyvoraGlassHighlight.copy(alpha = 0.30f),
    highlightSoft = NyvoraGlassHighlightSoft.copy(alpha = 0.14f),
    rimCyan = NyvoraGlassRimCyan,
    rimViolet = NyvoraGlassRimViolet,
    innerShadow = NyvoraGlassInnerShadow,
    outerShadow = Color(0x5201050D),
    bottomEdgeMist = Color(0x38060D1A),
    dialogScrim = Color(0x7A040A16),
    inputFocusedBg = Color(0x66071224),
    inputUnfocusedBg = Color(0x4709162B),
    textPrimary = NyvoraTextPrimary,
    textSecondary = NyvoraTextSecondary,
    textTertiary = NyvoraTextTertiary,
    accent = NyvoraGlassAccent,
    sky = NyvoraSky,
    success = NyvoraSuccess,
    successSoft = NyvoraSuccessSoft,
    warning = NyvoraWarning,
    warningSoft = NyvoraWarningSoft,
    error = NyvoraError,
    errorSoft = NyvoraErrorSoft
)

val LightLiquidGlassPalette = NyvoraGlassPalette(
    isDark = false,
    background = NyvoraLightBackground,
    surfaceNav = Color(0xD6F8FBFF),
    surfaceCard = NyvoraLightGlassSurface,
    surfaceSecondary = NyvoraLightGlassSurfaceSoft,
    surfaceFloating = NyvoraLightGlassFloating,
    surfaceDialog = NyvoraLightGlassDialog,
    surfacePill = Color(0xD0EEF5FF),
    tintPrimary = Color(0xE01D4ED8),
    border = Color(0xC893B4DC),
    borderBright = Color(0xF5FFFFFF),
    highlightTop = NyvoraLightGlassHighlight.copy(alpha = 0.80f),
    highlightSoft = NyvoraLightGlassHighlight.copy(alpha = 0.34f),
    rimCyan = NyvoraLightGlassRimBlue,
    rimViolet = NyvoraLightGlassRimViolet,
    innerShadow = NyvoraLightGlassInnerShadow,
    outerShadow = Color(0x280B1D3A),
    bottomEdgeMist = Color(0x26EBF3FE),
    dialogScrim = Color(0x4D0F1E36),
    inputFocusedBg = Color(0xE8FFFFFF),
    inputUnfocusedBg = Color(0xCCFFFFFF),
    textPrimary = NyvoraLightTextPrimary,
    textSecondary = NyvoraLightTextSecondary,
    textTertiary = NyvoraLightTextTertiary,
    accent = NyvoraLightAccent,
    sky = NyvoraLightSky,
    success = NyvoraLightSuccess,
    successSoft = NyvoraLightSuccessSoft,
    warning = NyvoraLightWarning,
    warningSoft = NyvoraLightWarningSoft,
    error = NyvoraLightError,
    errorSoft = NyvoraLightErrorSoft
)

val LocalNyvoraDarkTheme = staticCompositionLocalOf { true }
val LocalNyvoraGlassPalette = staticCompositionLocalOf { DarkLiquidGlassPalette }
val LocalNyvoraReducedMotion = staticCompositionLocalOf { false }

/** Shorthand accessor for the active Liquid Glass palette inside any Composable. */
object NyvoraGlassTokens {
    val palette: NyvoraGlassPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalNyvoraGlassPalette.current
}

private val NyvoraDarkColorScheme = darkColorScheme(
    primary = NyvoraGlassTintBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0x661E3A8A),
    onPrimaryContainer = Color(0xFFEFF6FF),
    secondary = NyvoraSky,
    onSecondary = Color.White,
    secondaryContainer = Color(0x660C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = NyvoraGlassAccent,
    onTertiary = Color(0xFF071122),
    background = NyvoraBackground,
    onBackground = NyvoraTextPrimary,
    surface = NyvoraGlassSurface,
    onSurface = NyvoraTextPrimary,
    surfaceVariant = NyvoraGlassSurfaceSoft,
    onSurfaceVariant = NyvoraTextSecondary,
    surfaceContainerLow = NyvoraGlassSurfaceSoft,
    surfaceContainer = NyvoraGlassSurface,
    surfaceContainerHigh = NyvoraGlassSurfaceDense,
    surfaceContainerHighest = NyvoraGlassDialog,
    outline = NyvoraGlassBorder,
    outlineVariant = Color(0x57FFFFFF),
    error = NyvoraError,
    onError = Color.White,
    errorContainer = NyvoraErrorSoft,
    onErrorContainer = Color(0xFFFEE2E2)
)

private val NyvoraLightColorScheme = lightColorScheme(
    primary = NyvoraBlueDark,
    onPrimary = Color.White,
    primaryContainer = NyvoraBlueSoft,
    onPrimaryContainer = NyvoraDarkInk,
    secondary = NyvoraLightSky,
    onSecondary = Color.White,
    secondaryContainer = NyvoraSkySoft,
    onSecondaryContainer = NyvoraDarkInk,
    tertiary = NyvoraLightAccent,
    onTertiary = Color.White,
    background = NyvoraLightBackground,
    onBackground = NyvoraLightTextPrimary,
    surface = NyvoraLightGlassSurface,
    onSurface = NyvoraLightTextPrimary,
    surfaceVariant = NyvoraLightGlassSurfaceSoft,
    onSurfaceVariant = NyvoraLightTextSecondary,
    surfaceContainerLow = NyvoraLightGlassSurfaceSoft,
    surfaceContainer = NyvoraLightGlassSurface,
    surfaceContainerHigh = NyvoraLightGlassSurfaceDense,
    surfaceContainerHighest = NyvoraLightGlassDialog,
    outline = Color(0xA66086B8),
    outlineVariant = Color(0x6693B4DC),
    error = NyvoraLightError,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

val NyvoraShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f
        }.getOrDefault(false)
    }
}

@Composable
fun NyvoraTheme(
    themeMode: String = "dark",
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode.lowercase()) {
        "light" -> false
        "system" -> systemDark
        else -> true
    }
    val palette = if (useDark) DarkLiquidGlassPalette else LightLiquidGlassPalette
    val reducedMotion = rememberReducedMotionEnabled()

    // Dynamically match system status bar & navigation bar icon contrast to Light/Dark Glass
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(
        LocalNyvoraDarkTheme provides useDark,
        LocalNyvoraGlassPalette provides palette,
        LocalNyvoraReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = if (useDark) NyvoraDarkColorScheme else NyvoraLightColorScheme,
            typography = NyvoraTypography,
            shapes = NyvoraShapes,
            content = content
        )
    }
}
