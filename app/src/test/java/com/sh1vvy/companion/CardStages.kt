package com.sh1vvy.companion

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import com.sh1vvy.companion.cards.Card
import com.sh1vvy.companion.cards.CardStage
import com.sh1vvy.companion.cards.WordScreen
import com.sh1vvy.companion.cards.museFor
import java.time.ZonedDateTime

/** A card on standby, as [com.sh1vvy.companion.standby.StandbyScreen] sets it up. */
@Composable
fun cardStage(
    card: Card, at: ZonedDateTime, h24: Boolean = false, compact: Float = 1f, ink: Float = 0.92f,
    modifier: Modifier = Modifier, active: Boolean = true, page: Int = 0,
): CardStage {
    val tall = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    val time = if (h24) "%02d:%02d".format(at.hour, at.minute) else "${(at.hour + 11) % 12 + 1}:%02d".format(at.minute)
    return CardStage({ compact }, muse = museFor(card, at, tall)) {
        WordScreen(card, at, 0L, h24, time, reveal = { compact }, ink = { ink }, modifier = modifier, active = active, page = page)
    }
}
