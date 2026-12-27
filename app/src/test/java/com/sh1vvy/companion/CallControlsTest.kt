package com.sh1vvy.companion

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.sh1vvy.companion.standby.CallSymbol
import com.sh1vvy.companion.standby.RingCallColors
import com.sh1vvy.companion.standby.morphedRadius
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verification of M3 Expressive ring/call/connect icons, shape morphing, and contrast roles. */
class CallControlsTest {
    private fun contrast(fg: Color, bg: Color): Float {
        val a = fg.compositeOver(bg).luminance()
        val b = bg.luminance()
        val hi = maxOf(a, b)
        val lo = minOf(a, b)
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun everyCallSymbolPathParsesCleanly() {
        for (symbol in CallSymbol.entries) {
            val nodes = PathParser().parsePathString(symbol.d).toNodes()
            assertTrue("symbol ${symbol.name} must produce vector nodes", nodes.isNotEmpty())
        }
    }

    @Test fun expressiveShapeMorphSoftensCornerOnPress() {
        assertEquals(42.dp, morphedRadius(pressed = false, restingDp = 42.dp, pressedDp = 24.dp))
        assertEquals(24.dp, morphedRadius(pressed = true, restingDp = 42.dp, pressedDp = 24.dp))
    }

    @Test fun expressiveButtonAndBadgeRolesMaintainReadableContrast() {
        assertTrue("Answer primary button contrast", contrast(RingCallColors.OnPrimary, RingCallColors.Primary) >= 7f)
        assertTrue("Decline error button contrast", contrast(RingCallColors.OnError, RingCallColors.Error) >= 3.8f)
        assertTrue("End tonal button contrast", contrast(RingCallColors.OnErrorContainer, RingCallColors.ErrorContainer) >= 6f)
        assertTrue("Status pill contrast", contrast(RingCallColors.OnSecondaryContainer, RingCallColors.SurfaceContainer) >= 10f)
        assertTrue("Timer chip contrast", contrast(RingCallColors.OnSecondaryContainer, RingCallColors.SurfaceContainerLow) >= 11f)
        assertTrue("Camera live tonal chip contrast", contrast(RingCallColors.OnTertiaryContainer, RingCallColors.TertiaryContainer) >= 7f)
        assertTrue("Connect card heading contrast", contrast(RingCallColors.OnSurface, RingCallColors.SurfaceContainerLow) >= 12f)
        assertTrue("Connect card body contrast", contrast(RingCallColors.OnSurfaceVariant, RingCallColors.SurfaceContainerLow) >= 7f)
    }
}
