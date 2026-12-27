package com.sh1vvy.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test

/**
 * Proof that Google Sans Flex is what draws: each bundled instance beside the platform's own sans-serif.
 * The single-storey "y" tail, the flat-topped "t" and Flex's rounded terminals tell them apart.
 */
class TypePictures {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(
            screenWidth = 2340, screenHeight = 1080, xdpi = 402, ydpi = 402, density = Density(420),
            orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
        ),
        theme = "android:Theme.Material.NoActionBar",
    )

    @Test fun specimen() {
        val sample = "Sunday, 27 Dec  ·  Hey Muse on  ·  23°  ·  0123456789"
        fun line(family: FontFamily, weight: FontWeight, size: Int, color: androidx.compose.ui.graphics.Color = Scheme.onSurface) =
            TextStyle(fontFamily = family, fontWeight = weight, fontSize = size.sp, lineHeight = (size * 1.3f).sp, color = color)
        paparazzi.snapshot {
            Column(
                Modifier.fillMaxSize().background(Scheme.background).padding(horizontal = 40.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    BasicText("16:40", style = line(GoogleSansFlexClock, FontWeight.Normal, 96))
                    Column {
                        BasicText("Display 48pt, rounded", style = line(GoogleSansFlexDisplay, FontWeight.Medium, 30))
                        BasicText("Hearth  23°  Mostly sunny", style = line(GoogleSansFlexDisplay, FontWeight.Bold, 30, Scheme.primary))
                    }
                }
                listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).forEach {
                    BasicText("Flex ${it.weight}  $sample", style = line(GoogleSansFlex, it, 17))
                }
                BasicText("Platform sans-serif  $sample", style = line(FontFamily.SansSerif, FontWeight.Normal, 17, Scheme.onSurfaceVariant))
            }
        }
    }
}
