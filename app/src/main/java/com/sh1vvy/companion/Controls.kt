package com.sh1vvy.companion

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class ButtonTone(val fill: Color, val ink: Color) {
    Filled(Scheme.primary, Scheme.onPrimary),
    Tonal(Scheme.secondaryContainer, Scheme.onSecondaryContainer),
    Outlined(Color.Transparent, Scheme.onSurface),
}

/** Hearth's pill buttons, as the real Material 3 Expressive buttons: shape morphs on press, Hearth colours kept. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ActionButton(
    text: String,
    tone: ButtonTone,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: TextStyle = TextStyle(fontFamily = GoogleSansFlex, fontSize = 16.sp, lineHeight = 22.sp),
    inset: Dp = 20.dp,
    onClick: () -> Unit,
) {
    val colors = ButtonDefaults.buttonColors(
        containerColor = tone.fill, contentColor = tone.ink,
        disabledContainerColor = if (tone == ButtonTone.Outlined) Color.Transparent else Scheme.onSurface.copy(alpha = Scheme.DISABLED_CONTAINER),
        disabledContentColor = Scheme.onSurface.copy(alpha = Scheme.DISABLED_CONTENT),
    )
    val padding = PaddingValues(horizontal = inset, vertical = 10.dp)
    val sized = modifier.heightIn(min = 48.dp)
    val label: @Composable RowScope.() -> Unit = {
        Text(
            text, maxLines = 1,
            style = style.copy(color = LocalContentColor.current, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
        )
    }
    when (tone) {
        ButtonTone.Outlined -> OutlinedButton(
            onClick, ButtonDefaults.shapes(), sized, enabled, colors = colors,
            border = if (enabled) BorderStroke(1.dp, Scheme.outline) else null, contentPadding = padding, content = label,
        )
        ButtonTone.Tonal -> FilledTonalButton(
            onClick, ButtonDefaults.shapes(), sized, enabled, colors = colors, contentPadding = padding, content = label,
        )
        ButtonTone.Filled -> Button(
            onClick, ButtonDefaults.shapes(), sized, enabled, colors = colors, contentPadding = padding, content = label,
        )
    }
}

// Keep the hit area fixed while the surface changes shape.
@Composable
internal fun Modifier.actionSurface(
    label: String? = null,
    fill: Color = Color.Transparent,
    outline: Color? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val amount by animateFloatAsState(
        if (pressed && enabled) 1f else 0f, spring(0.76f, 850f), label = "button press",
    )
    val corner by animateFloatAsState(if (selected) 32f else 50f, spring(0.8f, 600f), label = "button shape")
    val shape = RoundedCornerShape((corner - amount * 20).toInt().coerceIn(8, 50))
    return clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
        .graphicsLayer { scaleX = 1f - amount * 0.04f; scaleY = scaleX }
        .background(fill, shape)
        .then(if (outline != null) Modifier.border(1.dp, outline, shape) else Modifier)
        .background(Scheme.onSurface.copy(alpha = Scheme.PRESSED * amount.coerceIn(0f, 1f)), shape)
}

/**
 * The real Material 3 switch, drawn in one ink so it dims and drifts with the face. On the standby face it is scaled to
 * the old 36 x 22 dp footprint so it lights no more of the panel than before. The containing row owns the switch
 * semantics and the full touch target, so this one is display-only.
 */
@Composable
internal fun SwitchIndicator(on: Boolean, ink: Color) {
    Box(Modifier.size(36.dp, 22.dp), contentAlignment = Alignment.Center) {
        Switch(
            checked = on, onCheckedChange = null,
            modifier = Modifier.requiredSize(52.dp, 32.dp)
                .graphicsLayer { scaleX = STANDBY_SWITCH_SCALE; scaleY = STANDBY_SWITCH_SCALE }
                .clearAndSetSemantics {},
            colors = SwitchDefaults.colors(
                checkedThumbColor = Scheme.surface, checkedTrackColor = ink, checkedBorderColor = ink,
                uncheckedThumbColor = ink, uncheckedTrackColor = Color.Transparent, uncheckedBorderColor = ink,
            ),
        )
    }
}

private const val STANDBY_SWITCH_SCALE = 36f / 52f
