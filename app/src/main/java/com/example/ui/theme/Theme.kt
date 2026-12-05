package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color

@Immutable
data class KhataSemanticColors(
    val receivable: Color,
    val receivableContainer: Color,
    val onReceivable: Color,
    val payable: Color,
    val payableContainer: Color,
    val onPayable: Color,
    val accent: Color,
    val accentContainer: Color,
    val elevatedSurface: Color,
    val warning: Color,
    val warningContainer: Color,
    val hairline: Color,
    val frostedBar: Color,
    val isDark: Boolean
) {
    // Clear fintech semantic aliases for incoming (green) and outgoing (red) flows
    val success: Color get() = receivable
    val successContainer: Color get() = receivableContainer
    val onSuccess: Color get() = onReceivable
    val danger: Color get() = payable
    val dangerContainer: Color get() = payableContainer
    val onDanger: Color get() = onPayable
}

// ============================================================================
// SEMANTIC COLOR SETS (NAVY & PLATINUM + MIDNIGHT EMERALD)
// ============================================================================

internal val NavyLightSemanticColors = KhataSemanticColors(
    receivable = SemanticLightSuccess,
    receivableContainer = SemanticLightSuccessContainer,
    onReceivable = SemanticLightOnSuccess,
    payable = SemanticLightDanger,
    payableContainer = SemanticLightDangerContainer,
    onPayable = SemanticLightOnDanger,
    accent = NavyLightAccent,
    accentContainer = NavyLightAccentContainer,
    elevatedSurface = NavyLightSurface,
    warning = SemanticLightWarning,
    warningContainer = SemanticLightWarningContainer,
    hairline = NavyLightBorder,
    frostedBar = NavyLightSurface,
    isDark = false
)

internal val NavyDarkSemanticColors = KhataSemanticColors(
    receivable = SemanticDarkSuccess,
    receivableContainer = SemanticDarkSuccessContainer,
    onReceivable = SemanticDarkOnSuccess,
    payable = SemanticDarkDanger,
    payableContainer = SemanticDarkDangerContainer,
    onPayable = SemanticDarkOnDanger,
    accent = NavyDarkAccent,
    accentContainer = NavyDarkAccentContainer,
    elevatedSurface = NavyDarkElevatedSurface,
    warning = SemanticDarkWarning,
    warningContainer = SemanticDarkWarningContainer,
    hairline = NavyDarkBorder,
    frostedBar = NavyDarkSurface,
    isDark = true
)

internal val EmeraldLightSemanticColors = KhataSemanticColors(
    receivable = SemanticLightSuccess,
    receivableContainer = SemanticLightSuccessContainer,
    onReceivable = SemanticLightOnSuccess,
    payable = SemanticLightDanger,
    payableContainer = SemanticLightDangerContainer,
    onPayable = SemanticLightOnDanger,
    accent = EmeraldLightAccent,
    accentContainer = EmeraldLightAccentContainer,
    elevatedSurface = EmeraldLightSurface,
    warning = EmeraldLightAccent,
    warningContainer = EmeraldLightAccentContainer,
    hairline = EmeraldLightBorder,
    frostedBar = EmeraldLightSurface,
    isDark = false
)

internal val EmeraldDarkSemanticColors = KhataSemanticColors(
    receivable = SemanticDarkSuccess,
    receivableContainer = SemanticDarkSuccessContainer,
    onReceivable = SemanticDarkOnSuccess,
    payable = SemanticDarkDanger,
    payableContainer = SemanticDarkDangerContainer,
    onPayable = SemanticDarkOnDanger,
    accent = EmeraldDarkAccent,
    accentContainer = EmeraldDarkAccentContainer,
    elevatedSurface = EmeraldDarkElevatedSurface,
    warning = EmeraldDarkAccent,
    warningContainer = EmeraldDarkAccentContainer,
    hairline = EmeraldDarkBorder,
    frostedBar = EmeraldDarkSurface,
    isDark = true
)

// ============================================================================
// MATERIAL 3 COLOR SCHEMES
// ============================================================================

internal val NavyLightColorScheme = lightColorScheme(
    primary = NavyLightPrimary,
    onPrimary = NavyLightOnPrimary,
    primaryContainer = NavyLightPrimaryContainer,
    onPrimaryContainer = NavyLightOnPrimaryContainer,
    secondary = NavyLightSecondary,
    onSecondary = NavyLightOnSecondary,
    secondaryContainer = NavyLightSecondaryContainer,
    onSecondaryContainer = NavyLightOnSecondaryContainer,
    tertiary = NavyLightAccent,
    onTertiary = NavyLightOnAccent,
    tertiaryContainer = NavyLightAccentContainer,
    onTertiaryContainer = NavyLightMainText,
    background = NavyLightBackground,
    onBackground = NavyLightMainText,
    surface = NavyLightSurface,
    onSurface = NavyLightMainText,
    surfaceVariant = NavyLightElevatedSurface,
    onSurfaceVariant = NavyLightSecondaryText,
    surfaceContainerLowest = NavyLightSurface,
    surfaceContainerLow = NavyLightSurface,
    surfaceContainer = NavyLightElevatedSurface,
    surfaceContainerHigh = NavyLightSurface,
    surfaceContainerHighest = NavyLightElevatedSurface,
    outline = NavyLightBorder,
    outlineVariant = NavyLightBorder,
    error = SemanticLightDanger,
    onError = SemanticLightOnDanger,
    errorContainer = SemanticLightDangerContainer,
    onErrorContainer = SemanticLightOnDangerContainer
)

internal val NavyDarkColorScheme = darkColorScheme(
    primary = NavyDarkPrimary,
    onPrimary = NavyDarkOnPrimary,
    primaryContainer = NavyDarkPrimaryContainer,
    onPrimaryContainer = NavyDarkOnPrimaryContainer,
    secondary = NavyDarkSecondary,
    onSecondary = NavyDarkOnSecondary,
    secondaryContainer = NavyDarkSecondaryContainer,
    onSecondaryContainer = NavyDarkOnSecondaryContainer,
    tertiary = NavyDarkAccent,
    onTertiary = NavyDarkOnAccent,
    tertiaryContainer = NavyDarkAccentContainer,
    onTertiaryContainer = NavyDarkMainText,
    background = NavyDarkBackground,
    onBackground = NavyDarkMainText,
    surface = NavyDarkSurface,
    onSurface = NavyDarkMainText,
    surfaceVariant = NavyDarkElevatedSurface,
    onSurfaceVariant = NavyDarkSecondaryText,
    surfaceContainerLowest = NavyDarkBackground,
    surfaceContainerLow = NavyDarkSurface,
    surfaceContainer = NavyDarkSurface,
    surfaceContainerHigh = NavyDarkElevatedSurface,
    surfaceContainerHighest = NavyDarkElevatedSurface,
    outline = NavyDarkBorder,
    outlineVariant = NavyDarkBorder,
    error = SemanticDarkDanger,
    onError = SemanticDarkOnDanger,
    errorContainer = SemanticDarkDangerContainer,
    onErrorContainer = SemanticDarkOnDangerContainer
)

internal val EmeraldLightColorScheme = lightColorScheme(
    primary = EmeraldLightPrimary,
    onPrimary = EmeraldLightOnPrimary,
    primaryContainer = EmeraldLightPrimaryContainer,
    onPrimaryContainer = EmeraldLightOnPrimaryContainer,
    secondary = EmeraldLightSecondary,
    onSecondary = EmeraldLightOnSecondary,
    secondaryContainer = EmeraldLightSecondaryContainer,
    onSecondaryContainer = EmeraldLightOnSecondaryContainer,
    tertiary = EmeraldLightAccent,
    onTertiary = EmeraldLightOnAccent,
    tertiaryContainer = EmeraldLightAccentContainer,
    onTertiaryContainer = EmeraldLightMainText,
    background = EmeraldLightBackground,
    onBackground = EmeraldLightMainText,
    surface = EmeraldLightSurface,
    onSurface = EmeraldLightMainText,
    surfaceVariant = EmeraldLightElevatedSurface,
    onSurfaceVariant = EmeraldLightSecondaryText,
    surfaceContainerLowest = EmeraldLightSurface,
    surfaceContainerLow = EmeraldLightSurface,
    surfaceContainer = EmeraldLightElevatedSurface,
    surfaceContainerHigh = EmeraldLightSurface,
    surfaceContainerHighest = EmeraldLightElevatedSurface,
    outline = EmeraldLightBorder,
    outlineVariant = EmeraldLightBorder,
    error = SemanticLightDanger,
    onError = SemanticLightOnDanger,
    errorContainer = SemanticLightDangerContainer,
    onErrorContainer = SemanticLightOnDangerContainer
)

internal val EmeraldDarkColorScheme = darkColorScheme(
    primary = EmeraldDarkPrimary,
    onPrimary = EmeraldDarkOnPrimary,
    primaryContainer = EmeraldDarkPrimaryContainer,
    onPrimaryContainer = EmeraldDarkOnPrimaryContainer,
    secondary = EmeraldDarkSecondary,
    onSecondary = EmeraldDarkOnSecondary,
    secondaryContainer = EmeraldDarkSecondaryContainer,
    onSecondaryContainer = EmeraldDarkOnSecondaryContainer,
    tertiary = EmeraldDarkAccent,
    onTertiary = EmeraldDarkOnAccent,
    tertiaryContainer = EmeraldDarkAccentContainer,
    onTertiaryContainer = EmeraldDarkMainText,
    background = EmeraldDarkBackground,
    onBackground = EmeraldDarkMainText,
    surface = EmeraldDarkSurface,
    onSurface = EmeraldDarkMainText,
    surfaceVariant = EmeraldDarkElevatedSurface,
    onSurfaceVariant = EmeraldDarkSecondaryText,
    surfaceContainerLowest = EmeraldDarkBackground,
    surfaceContainerLow = EmeraldDarkSurface,
    surfaceContainer = EmeraldDarkSurface,
    surfaceContainerHigh = EmeraldDarkElevatedSurface,
    surfaceContainerHighest = EmeraldDarkElevatedSurface,
    outline = EmeraldDarkBorder,
    outlineVariant = EmeraldDarkBorder,
    error = SemanticDarkDanger,
    onError = SemanticDarkOnDanger,
    errorContainer = SemanticDarkDangerContainer,
    onErrorContainer = SemanticDarkOnDangerContainer
)

val LocalKhataColors = staticCompositionLocalOf { NavyLightSemanticColors }

val KhataShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

fun resolveColorScheme(palette: AppColorPalette, darkTheme: Boolean): ColorScheme =
    when (palette) {
        AppColorPalette.NAVY_PLATINUM -> if (darkTheme) NavyDarkColorScheme else NavyLightColorScheme
        AppColorPalette.MIDNIGHT_EMERALD -> if (darkTheme) EmeraldDarkColorScheme else EmeraldLightColorScheme
    }

fun resolveSemanticColors(palette: AppColorPalette, darkTheme: Boolean): KhataSemanticColors =
    when (palette) {
        AppColorPalette.NAVY_PLATINUM -> if (darkTheme) NavyDarkSemanticColors else NavyLightSemanticColors
        AppColorPalette.MIDNIGHT_EMERALD -> if (darkTheme) EmeraldDarkSemanticColors else EmeraldLightSemanticColors
    }

@Composable
fun HappyPharmacyKhataTheme(
    palette: AppColorPalette = AppColorPalette.NAVY_PLATINUM,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = resolveColorScheme(palette, darkTheme)
    val semanticColors = resolveSemanticColors(palette, darkTheme)

    CompositionLocalProvider(LocalKhataColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = KhataShapes,
            content = content
        )
    }
}
