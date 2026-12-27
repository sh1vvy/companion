package com.sh1vvy.companion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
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
    Box(
        modifier.heightIn(min = 48.dp)
            .actionSurface(
                fill = if (enabled) tone.fill else Scheme.onSurface.copy(alpha = Scheme.DISABLED_CONTAINER),
                outline = if (enabled && tone == ButtonTone.Outlined) Scheme.outline else null,
                enabled = enabled, onClick = onClick,
            ).padding(horizontal = inset, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text, maxLines = 1,
            style = style.copy(
                color = if (enabled) tone.ink else Scheme.onSurface.copy(alpha = Scheme.DISABLED_CONTENT),
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            ),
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

/** The containing row owns the switch semantics and the full touch target. */
@Composable
internal fun SwitchIndicator(on: Boolean, ink: Color) {
    val position = animateFloatAsState(if (on) 1f else 0f, spring(0.85f, 750f), label = "switch")
    Canvas(Modifier.size(36.dp, 22.dp)) {
        val radius = size.height / 2
        val fraction = position.value.coerceIn(0f, 1f)
        val progress = if (layoutDirection == LayoutDirection.Rtl) 1f - fraction else fraction
        val thumb = Offset(radius + progress * (size.width - size.height), radius)
        val corners = CornerRadius(radius)
        if (on) drawRoundRect(ink, cornerRadius = corners)
        else drawRoundRect(ink, cornerRadius = corners, style = Stroke(1.5.dp.toPx()))
        drawCircle(if (on) Scheme.surface else ink, (5.5f + 3 * fraction).dp.toPx(), thumb)
    }
}
