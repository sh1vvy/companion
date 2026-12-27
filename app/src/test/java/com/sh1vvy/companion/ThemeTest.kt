package com.sh1vvy.companion

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun backgroundsStayTrueBlack() {
        listOf(Scheme.background, Scheme.surface, Scheme.surfaceDim, Scheme.surfaceContainerLowest, Scheme.scrim)
            .forEach { assertEquals(Color.Black, it) }
    }

    @Test fun contentRolesAreReadableOnTheirContainers() {
        val pairs = listOf(
            Scheme.onPrimary to Scheme.primary,
            Scheme.onPrimaryContainer to Scheme.primaryContainer,
            Scheme.onSecondary to Scheme.secondary,
            Scheme.onSecondaryContainer to Scheme.secondaryContainer,
            Scheme.onTertiary to Scheme.tertiary,
            Scheme.onTertiaryContainer to Scheme.tertiaryContainer,
            Scheme.onErrorContainer to Scheme.errorContainer,
            Scheme.onSurface to Scheme.surface,
            Scheme.onSurface to Scheme.surfaceContainerHighest,
            Scheme.onSurfaceVariant to Scheme.surfaceContainerHigh,
        )
        pairs.forEach { (fg, bg) -> assertTrue("$fg on $bg", contrast(fg, bg) >= 4.5f) }
    }

    @Test fun cornersGrowWithTheScale() {
        val scale = listOf(Corner.none, Corner.extraSmall, Corner.small, Corner.medium, Corner.large,
            Corner.largeIncreased, Corner.extraLarge, Corner.extraLargeIncreased, Corner.extraExtraLarge)
        assertEquals(scale.sorted(), scale)
        assertSame(Shapes.extraLarge, Shapes.card)
    }

    @Test fun everyScreenGetsGoogleSansFlex() {
        assertSame(GoogleSansFlex, InstrumentSans)
        listOf(Type.displayLarge, Type.titleMedium, Type.bodyLarge, Type.labelSmall, Type.headlineSmallEmphasized)
            .forEach { assertSame(GoogleSansFlex, it.fontFamily) }
    }

    @Test fun emphasizedIsHeavier() {
        val pairs = listOf(Type.displayLarge to Type.displayLargeEmphasized, Type.titleMedium to Type.titleMediumEmphasized,
            Type.bodyLarge to Type.bodyLargeEmphasized, Type.labelLarge to Type.labelLargeEmphasized)
        pairs.forEach { (base, strong) ->
            assertTrue(strong.fontWeight!!.weight > (base.fontWeight ?: FontWeight.Normal).weight)
            assertEquals(base.fontSize, strong.fontSize)
        }
    }
}
