package com.sh1vvy.companion

import androidx.compose.ui.graphics.Color

/**
 * The avatar's lamplight and the standby ink, on black. Anything not listed here is an unlit pixel.
 * The face keeps its own warm glow; the clock, line and listening embers follow the Hearth [Scheme].
 */
object Palette {
    val Light = Color(0xFFFFEBD6)
    val Glow = Color(0xFFFFB987)
    val Shade = Color(0xFF7A3E2A)
    val Blush = Color(0xFFFF7F6E)
    val Time = Scheme.onSurface
    val Line = Scheme.onSurfaceVariant
    /** The voice being heard: embers on the bottom edge, hottest at the crest, ash where unlit. */
    val Ember = Scheme.primary
    val EmberCore = Color(0xFFFFDCC2)
    val Ash = Color(0xFF3A1B0D)
}
