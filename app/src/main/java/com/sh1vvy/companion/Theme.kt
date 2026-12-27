package com.sh1vvy.companion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material 3 Expressive colour roles, dark only. Tonal-spot scheme from the lamplight seed `#FFB987`
 * ([Palette.Glow]) via material-color-utilities, with every background role pinned to true black so the
 * AMOLED stays unlit. Containers sit on black as warm, dim tonal surfaces; nothing here is a light theme.
 *
 * The avatar, clock and listening dots keep [Palette]; these roles are for cards, buttons, chips and sheets.
 */
object Scheme {
    val primary = Color(0xFFF4BB93)
    val onPrimary = Color(0xFF5D3719)
    val primaryContainer = Color(0xFF724929)
    val onPrimaryContainer = Color(0xFFFFDDC7)
    val secondary = Color(0xFFE4BFA7)
    val onSecondary = Color(0xFF543B29)
    val secondaryContainer = Color(0xFF4E3625)
    val onSecondaryContainer = Color(0xFFDCB8A0)
    val tertiary = Color(0xFFFFF9E9)
    val onTertiary = Color(0xFF686028)
    val tertiaryContainer = Color(0xFFF8ECA6)
    val onTertiaryContainer = Color(0xFF5F5721)
    val error = Color(0xFFF97758)
    val onError = Color(0xFF450900)
    val errorContainer = Color(0xFF85230A)
    val onErrorContainer = Color(0xFFFF9B82)

    /** True black: the standby face, every screen's background. Never tint it. */
    val background = Color.Black
    val onBackground = Color(0xFFF7E1D4)
    val surface = Color.Black
    val surfaceDim = Color.Black
    val surfaceBright = Color(0xFF362A21)
    val surfaceContainerLowest = Color.Black
    val surfaceContainerLow = Color(0xFF1A120C)
    val surfaceContainer = Color(0xFF211811)
    val surfaceContainerHigh = Color(0xFF281D17)
    val surfaceContainerHighest = Color(0xFF2F231B)
    val onSurface = Color(0xFFF7E1D4)
    val onSurfaceVariant = Color(0xFFBBA79B)
    val outline = Color(0xFF837267)
    val outlineVariant = Color(0xFF53453C)
    val inverseSurface = Color(0xFFFFF8F5)
    val inverseOnSurface = Color(0xFF5D534E)
    val inversePrimary = Color(0xFF815535)
    val scrim = Color.Black

    /** M3 state layers: overlay [onSurface] (or the content colour) at these alphas. */
    const val HOVER = 0.08f
    const val FOCUS = 0.10f
    const val PRESSED = 0.10f
    const val DRAGGED = 0.16f
    /** Disabled content and container alphas. */
    const val DISABLED_CONTENT = 0.38f
    const val DISABLED_CONTAINER = 0.12f
}

/** The Material 3 Expressive corner scale. Large and up is the Expressive look: cards at 28dp, sheets at 32dp+. */
object Corner {
    val none = 0.dp
    val extraSmall = 4.dp
    val small = 8.dp
    val medium = 12.dp
    val large = 16.dp
    val largeIncreased = 20.dp
    val extraLarge = 28.dp
    val extraLargeIncreased = 32.dp
    val extraExtraLarge = 48.dp
}

object Shapes {
    val none: Shape = RectangleShape
    val extraSmall = RoundedCornerShape(Corner.extraSmall)
    val small = RoundedCornerShape(Corner.small)
    val medium = RoundedCornerShape(Corner.medium)
    val large = RoundedCornerShape(Corner.large)
    val largeIncreased = RoundedCornerShape(Corner.largeIncreased)
    val extraLarge = RoundedCornerShape(Corner.extraLarge)
    val extraLargeIncreased = RoundedCornerShape(Corner.extraLargeIncreased)
    val extraExtraLarge = RoundedCornerShape(Corner.extraExtraLarge)
    val full: Shape = CircleShape

    /** Card on the rail / stage. */
    val card = extraLarge
    /** Bottom or side sheet (Customize, journal). */
    val sheet = extraLargeIncreased
    /** Chips and small toggles. */
    val chip = small
}

/**
 * Expressive shape morph for buttons: a round pill at rest that squares off to [pressedCorner] while held,
 * on a fast spatial spring. Returns a shape to pass to `clip`/`background`/`border`.
 */
@Composable
fun pressMorph(pressed: Boolean, height: Dp, pressedCorner: Dp = Corner.medium): Shape {
    val corner by animateDpAsState(if (pressed) pressedCorner else height / 2, Motion.fastSpatial(), label = "pressMorph")
    return RoundedCornerShape(corner)
}

/**
 * Material 3 Expressive motion. Spatial springs (position, size, shape) overshoot a little; effects springs
 * (alpha, colour) never do. Keep motion inside its own bounds and off the idle face: at rest the screen still
 * runs at about 12 fps, and burn-in drift stays slow and linear.
 */
object Motion {
    fun <T> fastSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.6f, stiffness = 800f)
    fun <T> defaultSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)
    fun <T> slowSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 200f)
    fun <T> fastEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 3800f)
    fun <T> defaultEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)
    fun <T> slowEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 800f)

    /** Easing for the rare place a duration is needed (a timed fade, a progress ring). */
    val emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val emphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val emphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}
