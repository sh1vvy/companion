package com.sh1vvy.companion

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.material3.Shapes as M3Shapes

/**
 * The real androidx Material 3 Expressive theme, fed from the Hearth tokens in [Scheme], [Type] and [Shapes].
 * Dark only: every background and surface role stays true black so the AMOLED stays unlit. Library components
 * (buttons, cards, chips, sliders, sheets) read their colours, type and corners from here.
 */
internal val HearthColors = darkColorScheme(
    primary = Scheme.primary,
    onPrimary = Scheme.onPrimary,
    primaryContainer = Scheme.primaryContainer,
    onPrimaryContainer = Scheme.onPrimaryContainer,
    inversePrimary = Scheme.inversePrimary,
    secondary = Scheme.secondary,
    onSecondary = Scheme.onSecondary,
    secondaryContainer = Scheme.secondaryContainer,
    onSecondaryContainer = Scheme.onSecondaryContainer,
    tertiary = Scheme.tertiary,
    onTertiary = Scheme.onTertiary,
    tertiaryContainer = Scheme.tertiaryContainer,
    onTertiaryContainer = Scheme.onTertiaryContainer,
    background = Scheme.background,
    onBackground = Scheme.onBackground,
    surface = Scheme.surface,
    onSurface = Scheme.onSurface,
    surfaceVariant = Scheme.surfaceContainerHighest,
    onSurfaceVariant = Scheme.onSurfaceVariant,
    surfaceTint = Scheme.primary,
    inverseSurface = Scheme.inverseSurface,
    inverseOnSurface = Scheme.inverseOnSurface,
    error = Scheme.error,
    onError = Scheme.onError,
    errorContainer = Scheme.errorContainer,
    onErrorContainer = Scheme.onErrorContainer,
    outline = Scheme.outline,
    outlineVariant = Scheme.outlineVariant,
    scrim = Scheme.scrim,
    surfaceBright = Scheme.surfaceBright,
    surfaceContainer = Scheme.surfaceContainer,
    surfaceContainerHigh = Scheme.surfaceContainerHigh,
    surfaceContainerHighest = Scheme.surfaceContainerHighest,
    surfaceContainerLow = Scheme.surfaceContainerLow,
    surfaceContainerLowest = Scheme.surfaceContainerLowest,
    surfaceDim = Scheme.surfaceDim,
)

internal val HearthTypography = Typography(
    displayLarge = Type.displayLarge, displayMedium = Type.displayMedium, displaySmall = Type.displaySmall,
    headlineLarge = Type.headlineLarge, headlineMedium = Type.headlineMedium, headlineSmall = Type.headlineSmall,
    titleLarge = Type.titleLarge, titleMedium = Type.titleMedium, titleSmall = Type.titleSmall,
    bodyLarge = Type.bodyLarge, bodyMedium = Type.bodyMedium, bodySmall = Type.bodySmall,
    labelLarge = Type.labelLarge, labelMedium = Type.labelMedium, labelSmall = Type.labelSmall,
)

internal val HearthShapes = M3Shapes(
    extraSmall = Shapes.extraSmall,
    small = Shapes.small,
    medium = Shapes.medium,
    large = Shapes.large,
    extraLarge = Shapes.extraLarge,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HearthTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = HearthColors,
        motionScheme = MotionScheme.expressive(),
        shapes = HearthShapes,
        typography = HearthTypography,
        content = content,
    )
}
