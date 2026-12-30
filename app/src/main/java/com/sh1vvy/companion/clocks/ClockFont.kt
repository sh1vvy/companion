package com.sh1vvy.companion.clocks

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.sh1vvy.companion.GoogleSansFlexClock
import com.sh1vvy.companion.R

/**
 * What the time is set in: at home both ways up, at bedtime, and small in the corner of a card or a call. Only the
 * time. Everything Muse says and shows stays in Inter Tight, so the app keeps one voice whichever clock it wears.
 *
 * All are SIL OFL 1.1, licences in `assets/licenses/`.
 *
 * @param id stored in preferences; never rename one, or the choice is forgotten
 * @param label its name in Customize
 * @param tall how tall its digits stand, as a share of the font size, so every font fills the same room
 * @param tracking space between digits, in em
 */
enum class ClockFont(
    val id: String, val label: String, internal val family: FontFamily, internal val weight: FontWeight,
    internal val tall: Float, internal val tracking: Float,
) {
    /** The app's own. */
    Plain("plain", "Plain", InterTight, FontWeight.Medium, INTER_CAP, -.045f),
    Thin("thin", "Thin", InterTight, FontWeight.ExtraLight, INTER_CAP, -.045f),
    /** Rounded and narrow, like a bedside alarm clock. */
    Soft("soft", "Soft", GoogleSansFlexClock, FontWeight.Normal, .716f, -.01f),
    /** National Park, after the routed wooden signs. */
    Pillow("pillow", "Pillow", FontFamily(Font(R.font.national_park_bold, FontWeight.Bold)), FontWeight.Bold, .7f, -.04f),
    /** Big Shoulders: tall and narrow, like a departures board. */
    Station("station", "Station", FontFamily(Font(R.font.big_shoulders_bold, FontWeight.Bold)), FontWeight.Bold, .8f, .015f),
    /** Instrument Serif. */
    Book("book", "Book", FontFamily(Font(R.font.instrument_serif_regular, FontWeight.Normal)), FontWeight.Normal, .72f, -.02f),
    /** Gloock: hairlines against heavy strokes. */
    Ink("ink", "Ink", FontFamily(Font(R.font.gloock_regular, FontWeight.Normal)), FontWeight.Normal, .75f, -.01f),
    /** The labels' own Geist Mono. */
    Typed("typed", "Typed", GeistMono, FontWeight.Normal, MONO_CAP, -.08f),
    ;

    /** [base] in this font. */
    internal fun style(base: TextStyle) = base.copy(fontFamily = family, fontWeight = weight, letterSpacing = tracking.em)

    /** Multiplies a size chosen for Inter Tight, so the digits stand as tall in this one. */
    internal val scale: Float get() = INTER_CAP / tall

    companion object {
        fun fromId(id: String?): ClockFont = entries.firstOrNull { it.id == id } ?: Plain
    }
}

/** The chosen font, for every place that shows the time. */
internal val LocalClockFont = compositionLocalOf { ClockFont.Plain }
