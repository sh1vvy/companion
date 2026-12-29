package com.sh1vvy.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.Form
import com.sh1vvy.companion.face.Seat
import com.sh1vvy.companion.face.drawMuse
import com.sh1vvy.companion.face.rememberCharacters
import androidx.compose.foundation.Canvas
import com.sh1vvy.companion.face.Expression
import com.sh1vvy.companion.face.Presence
import org.junit.Rule
import org.junit.Test

class AvatarPictures {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(
            screenWidth = 960, screenHeight = 540, xdpi = 240, ydpi = 240, density = Density(240),
            orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
        ),
        theme = "android:Theme.Material.NoActionBar",
        useDeviceResolution = true,
    )

    @Test fun reel() {
        for (expression in Expression.entries) {
            paparazzi.hearth(expression.name) { AvatarPair(expression, .24) }
        }
    }

    @Test fun motion() {
        paparazzi.hearth("waveBack") { AvatarPair(Expression.Celebrating, .67) }
        paparazzi.hearth("asleep") { AvatarPair(Expression.Sleepy, 2.8) }
        paparazzi.hearth("exhale") { AvatarPair(Expression.Idle, 4.5) }
    }

    @Test fun forms() {
        for (form in Form.entries) paparazzi.hearth("form$form") {
            Avatar({ FacePose(seconds = 2.1) }, -2.2f, Modifier.fillMaxSize().background(Color.Black), form = form, seat = { Seat(center, 82f * density) })
        }
        for (turned in listOf(.3f, .6f)) paparazzi.hearth("turning$turned") {
            val chars = rememberCharacters()
            Canvas(Modifier.fillMaxSize().background(Color.Black)) {
                drawMuse(chars, FacePose(seconds = 2.1), Seat(center, 82f * density), density, -2.2f, Form.Sun, Form.Cloud, turned)
            }
        }
    }

    @Composable
    private fun AvatarPair(expression: Expression, time: Double) {
        Row(
            Modifier.fillMaxSize().background(Color.Black),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(expression, seconds = { time })
            Avatar(expression, presence = Presence.Small, seconds = { time })
        }
    }
}
