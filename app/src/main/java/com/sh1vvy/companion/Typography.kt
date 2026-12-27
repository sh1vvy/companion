package com.sh1vvy.companion

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Google Sans Flex, the Material 3 Expressive face. One unmodified variable file from the official
 * google/fonts repo (`ofl/googlesansflex`, SIL OFL 1.1, licence and trademark note in `assets/licenses/`).
 * Each weight is the same file with its `wght` axis set, so any weight costs no extra space.
 */
@OptIn(ExperimentalTextApi::class)
private fun flex(weight: Int) = Font(
    R.font.google_sans_flex,
    weight = FontWeight(weight),
    style = FontStyle.Normal,
    variationSettings = FontVariation.Settings(FontWeight(weight), FontStyle.Normal),
)

internal val GoogleSansFlex = FontFamily(flex(300), flex(400), flex(500), flex(600), flex(700), flex(800))

/**
 * Google Sans Flex narrowed on its own `wdth` axis for the big standby clock, where the default width runs
 * wider than the old face did and can push digits past the screen edge at large text sizes.
 */
@OptIn(ExperimentalTextApi::class)
internal val GoogleSansFlexClock = FontFamily(
    Font(
        R.font.google_sans_flex, weight = FontWeight.Normal, style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400), FontVariation.width(CLOCK_WIDTH)),
    ),
)

/** Percent of normal width for [GoogleSansFlexClock]. */
internal const val CLOCK_WIDTH = 88f

/**
 * Old name kept so every screen picks up Google Sans Flex without touching it.
 * New code should say [GoogleSansFlex] or use a [Type] role.
 */
internal val InstrumentSans = GoogleSansFlex

/**
 * The Material 3 type scale in Google Sans Flex, plus the Expressive "emphasized" set (one weight step up)
 * for the line that matters most on a screen. Colour is left unset: pick a [Scheme] role at the call site.
 */
object Type {
    private fun style(size: Int, line: Int, weight: Int, tracking: Double = 0.0) = TextStyle(
        fontFamily = GoogleSansFlex, fontWeight = FontWeight(weight),
        fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.em,
    )

    private const val REGULAR = 400
    private const val MEDIUM = 500
    private const val STRONG = 600

    val displayLarge = style(57, 64, REGULAR, -0.004)
    val displayMedium = style(45, 52, REGULAR)
    val displaySmall = style(36, 44, REGULAR)
    val headlineLarge = style(32, 40, REGULAR)
    val headlineMedium = style(28, 36, REGULAR)
    val headlineSmall = style(24, 32, REGULAR)
    val titleLarge = style(22, 28, REGULAR)
    val titleMedium = style(16, 24, MEDIUM, 0.009)
    val titleSmall = style(14, 20, MEDIUM, 0.007)
    val bodyLarge = style(16, 24, REGULAR, 0.031)
    val bodyMedium = style(14, 20, REGULAR, 0.018)
    val bodySmall = style(12, 16, REGULAR, 0.033)
    val labelLarge = style(14, 20, MEDIUM, 0.007)
    val labelMedium = style(12, 16, MEDIUM, 0.042)
    val labelSmall = style(11, 16, MEDIUM, 0.045)

    val displayLargeEmphasized = displayLarge.copy(fontWeight = FontWeight(MEDIUM))
    val displayMediumEmphasized = displayMedium.copy(fontWeight = FontWeight(MEDIUM))
    val displaySmallEmphasized = displaySmall.copy(fontWeight = FontWeight(MEDIUM))
    val headlineLargeEmphasized = headlineLarge.copy(fontWeight = FontWeight(MEDIUM))
    val headlineMediumEmphasized = headlineMedium.copy(fontWeight = FontWeight(MEDIUM))
    val headlineSmallEmphasized = headlineSmall.copy(fontWeight = FontWeight(MEDIUM))
    val titleLargeEmphasized = titleLarge.copy(fontWeight = FontWeight(MEDIUM))
    val titleMediumEmphasized = titleMedium.copy(fontWeight = FontWeight(STRONG))
    val titleSmallEmphasized = titleSmall.copy(fontWeight = FontWeight(STRONG))
    val bodyLargeEmphasized = bodyLarge.copy(fontWeight = FontWeight(MEDIUM))
    val bodyMediumEmphasized = bodyMedium.copy(fontWeight = FontWeight(MEDIUM))
    val bodySmallEmphasized = bodySmall.copy(fontWeight = FontWeight(MEDIUM))
    val labelLargeEmphasized = labelLarge.copy(fontWeight = FontWeight(STRONG))
    val labelMediumEmphasized = labelMedium.copy(fontWeight = FontWeight(STRONG))
    val labelSmallEmphasized = labelSmall.copy(fontWeight = FontWeight(STRONG))
}
