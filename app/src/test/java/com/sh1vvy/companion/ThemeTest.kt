package com.sh1vvy.companion

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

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
        listOf(Type.titleMedium, Type.bodyLarge, Type.labelSmall, Type.titleSmallEmphasized)
            .forEach { assertSame(GoogleSansFlex, it.fontFamily) }
        listOf(Type.displayLarge, Type.displayLargeEmphasized, Type.headlineMedium, Type.headlineSmallEmphasized)
            .forEach { assertSame(GoogleSansFlexDisplay, it.fontFamily) }
    }

    /** Variable axes are baked in, so a phone that ignores variation settings still draws the right letters. */
    @Test fun fontsAreStaticInstances() {
        val fonts = File("src/main/res/font").listFiles()!!.sortedBy { it.name }
        // Nine Google Sans Flex for cards and settings, seven Inter Tight for anything big, one Geist Mono for labels and Muse.
        assertEquals(9, fonts.count { it.name.startsWith("google_sans_flex_") })
        assertEquals(7, fonts.count { it.name.startsWith("inter_tight_") })
        assertEquals(1, fonts.count { it.name.startsWith("geist_mono_") })
        // And one file for each font only the clock can wear.
        val clocks = listOf("instrument_serif", "gloock", "national_park", "big_shoulders")
        clocks.forEach { family -> assertEquals(family, 1, fonts.count { it.name.startsWith("${family}_") }) }
        assertEquals(21, fonts.size)
        // Each family ships its licence.
        (listOf("google_sans_flex", "inter_tight", "geist_mono") + clocks).forEach {
            assertTrue(it, File("src/main/assets/licenses/${it}_OFL.txt").isFile)
        }
        fonts.forEach { file ->
            assertTrue(file.name, file.name.endsWith(".ttf"))
            val tables = tableTags(file.readBytes())
            assertTrue("${file.name} must be static", "fvar" !in tables && "gvar" !in tables)
            assertTrue(file.name, "glyf" in tables)
        }
    }

    private fun tableTags(font: ByteArray): Set<String> {
        val data = ByteBuffer.wrap(font)
        val count = data.getShort(4).toInt()
        return (0 until count).map { String(font, 12 + it * 16, 4, Charsets.US_ASCII) }.toSet()
    }

    @Test fun oneInkOneGreyOneRed() {
        // Warm white and grey, never tinted, and a red that's easy to find on black.
        for (c in listOf(Scheme.onSurface, Scheme.primary, Scheme.onSurfaceVariant, Scheme.outline)) {
            assertTrue("$c", c.red >= c.blue && c.red - c.blue < 0.05f)
        }
        assertTrue(contrast(Scheme.onSurface, Color.Black) >= 15f)
        assertTrue(contrast(Scheme.onSurfaceVariant, Color.Black) >= 7f)
        assertTrue(contrast(Scheme.error, Color.Black) >= 4.5f)
        // Card containers stay barely lit so nothing on standby reads as a bright slab.
        listOf(Scheme.surfaceContainerLow, Scheme.surfaceContainer, Scheme.surfaceContainerHigh)
            .forEach { assertTrue("$it", it.luminance() < 0.015f) }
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
