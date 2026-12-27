package com.sh1vvy.companion

import androidx.compose.runtime.Composable
import app.cash.paparazzi.Paparazzi

/** Paparazzi renders without MainActivity, so give every picture the same root theme the app has. */
internal fun Paparazzi.hearth(name: String? = null, composable: @Composable () -> Unit) =
    snapshot(name) { HearthTheme(composable) }
