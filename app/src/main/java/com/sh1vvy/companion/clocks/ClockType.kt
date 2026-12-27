package com.sh1vvy.companion.clocks

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.sh1vvy.companion.R

/**
 * Inter Tight for words and numerals, Space Grotesk for labels: sharp, not rounded (shivvy, 27 Dec). Both SIL OFL
 * 1.1 from github.com/google/fonts (`ofl/intertight`, `ofl/spacegrotesk`), licences in `assets/licenses/`. Shipped
 * as static instances cut from the variable files with `tools/clock-font-instances.sh`, so phones and Paparazzi
 * draw the same letters with no runtime variation.
 */
internal val InterTight = FontFamily(
    Font(R.font.inter_tight_extralight, FontWeight.ExtraLight),
    Font(R.font.inter_tight_light, FontWeight.Light),
    Font(R.font.inter_tight_medium, FontWeight.Medium),
    Font(R.font.inter_tight_semibold, FontWeight.SemiBold),
    Font(R.font.inter_tight_extrabold, FontWeight.ExtraBold),
    Font(R.font.inter_tight_black, FontWeight.Black),
)

internal val SpaceGrotesk = FontFamily(
    Font(R.font.space_grotesk_regular, FontWeight.Normal),
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
)

/** Cap heights as a share of the font size, from each font's OS/2 table: digits stand this tall. */
internal const val INTER_CAP = 1490f / 2048f
internal const val GROTESK_CAP = 0.70f

/**
 * The gallery's colours: lavender-white on true black, violet for the avatar and quiet tones, and one red that's
 * kept for what matters (the next thing, the analog pivot). Night uses a single dim violet and no red at all.
 */
internal object ClockInk {
    val ink = Color(0xFFEDE9FF)
    val dim = Color(0xFF8E86B4)
    val low = Color(0xFF4F477A)
    val lilac = Color(0xFFB9AEFF)
    val red = Color(0xFFEB0028)
    val hair = Color(0x24B9AEFF)
    val pill = Color(0x47EDE9FF)
    val night = Color(0xFF3B3370)
    val nightLow = Color(0xFF2F2856)
}
