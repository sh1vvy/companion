package com.sh1vvy.companion

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.sh1vvy.companion.cards.Low
import com.sh1vvy.companion.standby.CARD_NIGHT_INK
import com.sh1vvy.companion.standby.HearthInk
import com.sh1vvy.companion.standby.HearthLine
import org.junit.Assert.assertTrue
import org.junit.Test

class NightContrastTest {
    private fun contrast(color: Color, opacity: Float): Float {
        val pixel = color.copy(alpha = color.alpha * opacity).compositeOver(Color.Black)
        return (pixel.luminance() + .05f) / .05f
    }

    @Test fun idleOnBlack() {
        // Regression floors for the approved dim palette. Secondary text is below 4.5:1.
        assertTrue(contrast(HearthInk, .6f) >= 6f)
        assertTrue(contrast(HearthLine, .6f) >= 3.7f)
        assertTrue(contrast(Low, CARD_NIGHT_INK) >= 3.3f)
    }
}
