package com.sh1vvy.companion.clocks

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.sh1vvy.companion.R
import com.sh1vvy.companion.Scheme

/**
 * Inter Tight for words and numerals: sharp, not rounded (shivvy, 27 Dec). SIL OFL
 * 1.1 from github.com/google/fonts (`ofl/intertight`), licences in `assets/licenses/`. Shipped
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

/** For small labels: times, dates, states. SIL OFL 1.1, from github.com/vercel/geist-font. */
internal val GeistMono = FontFamily(Font(R.font.geist_mono_regular, FontWeight.Normal))

/** Cap heights as a share of the font size, from each font's OS/2 table: digits stand this tall. */
internal const val INTER_CAP = 1490f / 2048f
internal const val MONO_CAP = 0.71f

/** The clocks' colours: the app's ink and grey on true black, and the one red for the next thing. */
internal object ClockInk {
    val ink = Scheme.onSurface
    val dim = Scheme.onSurfaceVariant
    val low = Color(0xFF5A5A57)
    val pale = Scheme.primary
    val red = Scheme.error
    val hair = Color(0x24F4F4F1)
    val pill = Color(0x47F4F4F1)
    val night = Color(0xFF3E3E3C)
    val nightLow = Color(0xFF323230)
}
