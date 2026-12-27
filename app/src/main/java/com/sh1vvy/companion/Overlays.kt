package com.sh1vvy.companion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

/** How far a sheet travels while it rises, as a share of its height. Small, so it feels calm rather than thrown. */
internal const val SHEET_TRAVEL = 0.16f

/** The black scrim that settles over standby behind a rising sheet (M3 scrim is 32%; true black needs more to read). */
internal const val SHEET_SCRIM = 0.6f

/** Full-screen Customize and journal panes keep their existing enter and exit durations. */
@Composable
internal fun ExpressiveSheet(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, modifier, enter = EnterTransition.None, exit = ExitTransition.None) {
        val rise by transition.animateFloat(
            transitionSpec = {
                if (targetState == EnterExitState.Visible) tween(220) else tween(320)
            },
            label = "sheetRise",
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        SheetFrame(rise, content = content)
    }
}

/** One frame of a sheet moving from 0 (gone) to 1 (open). Stateless, so pictures can show it halfway. */
@Composable
internal fun SheetFrame(rise: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val r = rise.coerceIn(0f, 1f)
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = SHEET_SCRIM * r }.background(Scheme.scrim))
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationY = (1f - r) * size.height * SHEET_TRAVEL
                alpha = r
                val corner = sheetCorner(r).toPx()
                shape = RoundedCornerShape(topStart = corner, topEnd = corner)
                clip = corner > 0f
            },
        ) { content() }
    }
}

/** Top corner radius for a sheet at [rise]: extra-large-increased while moving, square once it fills the screen. */
internal fun sheetCorner(rise: Float): Dp = Corner.extraLargeIncreased * (1f - rise.coerceIn(0f, 1f))
