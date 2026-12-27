package com.sh1vvy.companion

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Google Sans Flex, the Material 3 Expressive face (SIL OFL 1.1, no reserved font names; licence and trademark
 * note in `assets/licenses/`). Shipped as static instances cut from the official variable file by
 * `tools/font-instances.sh`, so every phone and every Paparazzi picture draws the same letters: nothing here
 * depends on the device applying variation axes at runtime, and nine 130 KB files weigh a third of the one 3.9 MB
 * variable file they replace.
 *
 * Text is set at the 18pt optical size with a little of Flex's own rounding (`ROND` 50), the warmth that tells
 * Hearth's type apart from a phone whose system font is plain Google Sans.
 */
internal val GoogleSansFlex = FontFamily(
    Font(R.font.google_sans_flex_regular, FontWeight.Normal),
    Font(R.font.google_sans_flex_medium, FontWeight.Medium),
    Font(R.font.google_sans_flex_semibold, FontWeight.SemiBold),
    Font(R.font.google_sans_flex_bold, FontWeight.Bold),
)

/** Big words and numbers (display and headline roles): the 48pt optical size, fully rounded. */
internal val GoogleSansFlexDisplay = FontFamily(
    Font(R.font.google_sans_flex_display_regular, FontWeight.Normal),
    Font(R.font.google_sans_flex_display_medium, FontWeight.Medium),
    Font(R.font.google_sans_flex_display_semibold, FontWeight.SemiBold),
    Font(R.font.google_sans_flex_display_bold, FontWeight.Bold),
)

/**
 * The standby clock: the 144pt optical size, fully rounded and narrowed to [CLOCK_WIDTH]% on Flex's `wdth` axis,
 * like the soft digits of a bedside alarm clock. Narrow enough that large text can't push a digit off screen.
 */
internal val GoogleSansFlexClock = FontFamily(Font(R.font.google_sans_flex_clock, FontWeight.Normal))

/** Percent of normal width baked into [GoogleSansFlexClock]. */
internal const val CLOCK_WIDTH = 85f

/**
 * The Material 3 type scale in Google Sans Flex (display and headline roles in [GoogleSansFlexDisplay]), plus the Expressive "emphasized" set (one weight step up)
 * for the line that matters most on a screen. Colour is left unset: pick a [Scheme] role at the call site.
 */
object Type {
    private fun style(size: Int, line: Int, weight: Int, tracking: Double = 0.0, family: FontFamily = GoogleSansFlex) = TextStyle(
        fontFamily = family, fontWeight = FontWeight(weight),
        fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.em,
    )

    private const val REGULAR = 400
    private const val MEDIUM = 500
    private const val STRONG = 600

    val displayLarge = style(57, 64, REGULAR, -0.004, family = GoogleSansFlexDisplay)
    val displayMedium = style(45, 52, REGULAR, family = GoogleSansFlexDisplay)
    val displaySmall = style(36, 44, REGULAR, family = GoogleSansFlexDisplay)
    val headlineLarge = style(32, 40, REGULAR, family = GoogleSansFlexDisplay)
    val headlineMedium = style(28, 36, REGULAR, family = GoogleSansFlexDisplay)
    val headlineSmall = style(24, 32, REGULAR, family = GoogleSansFlexDisplay)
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

/**
 * Inter Tight, the words face: big, sharp, nothing rounded (SIL OFL 1.1, no reserved font names; licence in
 * `assets/licenses/`). Static instances cut from the google/fonts variable file by `tools/word-fonts.sh`.
 */
internal val InterTight = FontFamily(
    Font(R.font.inter_tight_light, FontWeight.Light),
    Font(R.font.inter_tight_regular, FontWeight.Normal),
    Font(R.font.inter_tight_medium, FontWeight.Medium),
    Font(R.font.inter_tight_semibold, FontWeight.SemiBold),
)

/** Space Grotesk, for the small labels beside the words (SIL OFL 1.1, no reserved font names). */
internal val SpaceGrotesk = FontFamily(
    Font(R.font.space_grotesk_regular, FontWeight.Normal),
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
)
