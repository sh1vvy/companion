package com.sh1vvy.companion

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlaysTest {

    @Test fun sheetSquaresOffOnceOpen() {
        assertEquals(Corner.extraLargeIncreased, sheetCorner(0f))
        assertEquals(0.dp, sheetCorner(1f))
        assertEquals(0.dp, sheetCorner(1.08f))
        assertEquals(Corner.extraLargeIncreased, sheetCorner(-0.1f))
        assertTrue(sheetCorner(.25f) > sheetCorner(.75f))
    }

    @Test fun scrimIsTrueBlack() = assertEquals(androidx.compose.ui.graphics.Color.Black, Scheme.scrim)
}
