package com.sh1vvy.companion

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The androidx Material 3 theme must hand library components exactly the Hearth tokens, starting with unlit black. */
class HearthThemeTest {
    @Test fun libraryBackgroundsStayTrueBlack() {
        with(HearthColors) { listOf(background, surface, surfaceDim, surfaceContainerLowest, scrim) }
            .forEach { assertEquals(Color.Black, it) }
    }

    @Test fun libraryRolesComeFromHearthTokens() {
        assertEquals(Scheme.primary, HearthColors.primary)
        assertEquals(Scheme.surfaceContainer, HearthColors.surfaceContainer)
        assertEquals(Scheme.onSurface, HearthColors.onSurface)
        assertSame(Type.bodyLarge, HearthTypography.bodyLarge)
        assertSame(Shapes.extraLarge, HearthShapes.extraLarge)
    }

    @Test fun libraryTypeIsGoogleSansFlex() {
        with(HearthTypography) { listOf(titleLarge, bodyLarge, labelLarge) }
            .forEach { assertEquals(GoogleSansFlex, it.fontFamily) }
        with(HearthTypography) { listOf(displayLarge, headlineMedium) }
            .forEach { assertEquals(GoogleSansFlexDisplay, it.fontFamily) }
    }
}
