package com.sh1vvy.companion.cards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sh1vvy.companion.clocks.InterTight
import com.sh1vvy.companion.clocks.GeistMono
import com.sh1vvy.companion.Scheme

/*
 * Material 3 Expressive pieces for Customize and the journal page: tonal colour roles over true black, the expressive
 * shape scale, an emphasised type scale, springy contained motion. Switches, buttons, the connected group and dividers
 * are the real androidx Material 3 Expressive components; the roles here colour them.
 */

/** The one place these screens take their typeface from: the same family as the gallery. */
internal val ExpressiveFamily: FontFamily = InterTight

/** The Hearth [Scheme] roles these screens use. Surface stays unlit black; containers are low, warm and small. */
internal object Roles {
    val Primary = Scheme.primary
    val OnPrimary = Scheme.onPrimary
    val SecondaryContainer = Scheme.secondaryContainer
    val OnSecondaryContainer = Scheme.onSecondaryContainer
    val Surface = Scheme.surface
    val SurfaceContainer = Scheme.surfaceContainer
    val SurfaceContainerHigh = Scheme.surfaceContainerHigh
    val SurfaceContainerHighest = Scheme.surfaceContainerHighest
    val OnSurface = Scheme.onSurface
    val OnSurfaceVariant = Scheme.onSurfaceVariant
    val Outline = Scheme.outline
    val OutlineVariant = Scheme.outlineVariant
    val Disabled = Scheme.onSurface.copy(alpha = Scheme.DISABLED_CONTAINER)
    val OnDisabled = Scheme.onSurface.copy(alpha = Scheme.DISABLED_CONTENT)
    val Cursor = Scheme.primary
}

/** The expressive shape scale: large and extra-large corners, full for buttons and chosen things. */
internal object Shapes {
    val Small = 8.dp
    val Medium = 12.dp
    val LargeIncreased = 20.dp
    val ExtraLarge = 28.dp
}

/** Expressive springs: spatial ones overshoot a touch, effect ones (colour, alpha) settle without bounce. */
internal object Springs {
    fun <T> fastSpatial() = spring<T>(dampingRatio = 0.6f, stiffness = 800f)
    fun <T> fastEffect() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 3800f)
    fun <T> defaultEffect() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1600f)
}

/** Emphasised type scale, sized for a phone across the room. */
internal object M3Type {
    private val base = TextStyle(color = Roles.OnSurface, fontFamily = ExpressiveFamily)
    val HeadlineEmphasized = base.copy(fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.045).em)
    val TitleEmphasized = base.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em)
    val TitleMedium = base.copy(fontSize = 22.sp, lineHeight = 30.sp)
    val LabelEmphasized = base.copy(fontFamily = GeistMono, color = Roles.Primary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.01.em)
    val BodyLarge = base.copy(fontSize = 18.sp, lineHeight = 24.sp)
    val Body = base.copy(fontSize = 18.sp, lineHeight = 27.sp)
    val Supporting = base.copy(color = Roles.OnSurfaceVariant, fontSize = 15.sp, lineHeight = 21.sp)
    val Label = base.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
}

internal const val LARGE_TEXT_SCALE = 1.2f

@Composable
internal fun largeText() = LocalDensity.current.fontScale > LARGE_TEXT_SCALE

/** A section: an emphasised label in the primary tone over one extra-large tonal container. */
@Composable
internal fun Section(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.padding(top = 24.dp)) {
        if (title != null) {
            BasicText(title, Modifier.padding(start = 20.dp, bottom = 10.dp).semantics { heading() }, style = M3Type.LabelEmphasized)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Shapes.ExtraLarge)).background(Roles.SurfaceContainer)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            content = content,
        )
    }
}

/** A list item with an M3 switch at its end; the whole item toggles. Supporting text sits under the label. */
@Composable
internal fun SwitchItem(
    label: String, on: Boolean, modifier: Modifier = Modifier, supporting: String? = null, onChange: (Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().heightIn(min = if (supporting == null) 56.dp else 72.dp)
            .toggleable(on, source, null, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            BasicText(label, style = M3Type.BodyLarge)
            if (supporting != null) BasicText(supporting, Modifier.padding(top = 2.dp), style = M3Type.Supporting)
        }
        M3Switch(on, source)
    }
}

/**
 * The real Material 3 switch: the thumb grows as it turns on and shows a check; pressing swells it. The item row owns
 * the toggle semantics and touch target and shares [source] so the press still reaches the thumb.
 */
@Composable
internal fun M3Switch(on: Boolean, source: MutableInteractionSource) {
    Switch(
        checked = on, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics {}, interactionSource = source,
        thumbContent = if (on) { { CheckMark(Roles.Primary, Modifier.size(SwitchDefaults.IconSize)) } } else null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Roles.OnPrimary, checkedTrackColor = Roles.Primary, checkedBorderColor = Roles.Primary,
            uncheckedThumbColor = Roles.Outline, uncheckedTrackColor = Roles.SurfaceContainerHighest, uncheckedBorderColor = Roles.Outline,
        ),
    )
}

/** A Material Symbols-style check, drawn so nothing extra is bundled. */
@Composable
internal fun CheckMark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val path = Path().apply {
            moveTo(w * 0.16f, w * 0.52f)
            lineTo(w * 0.40f, w * 0.75f)
            lineTo(w * 0.86f, w * 0.27f)
        }
        drawPath(path, color, style = Stroke(width = w * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

internal enum class ButtonKind { Filled, Tonal, Outlined, Text }

/** The real Material 3 Expressive buttons: full round at rest, morphing squarer while pressed, in the Customize roles. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun M3Button(
    text: String, kind: ButtonKind, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit,
) {
    val (fill, ink) = when (kind) {
        ButtonKind.Filled -> Roles.Primary to Roles.OnPrimary
        ButtonKind.Tonal -> Roles.SecondaryContainer to Roles.OnSecondaryContainer
        ButtonKind.Outlined -> Color.Transparent to Roles.OnSurface
        ButtonKind.Text -> Color.Transparent to Roles.Primary
    }
    val colors = ButtonDefaults.buttonColors(
        containerColor = fill, contentColor = ink,
        disabledContainerColor = if (kind == ButtonKind.Filled || kind == ButtonKind.Tonal) Roles.Disabled else Color.Transparent,
        disabledContentColor = Roles.OnDisabled,
    )
    val sized = modifier.heightIn(min = BUTTON_H)
    val padding = PaddingValues(horizontal = if (kind == ButtonKind.Text) 12.dp else 24.dp, vertical = 12.dp)
    val label: @Composable RowScope.() -> Unit = {
        Text(text, style = M3Type.Label.copy(color = LocalContentColor.current, textAlign = TextAlign.Center))
    }
    val shapes = ButtonDefaults.shapes()
    when (kind) {
        ButtonKind.Filled -> Button(onClick, shapes, sized, enabled, colors = colors, contentPadding = padding, content = label)
        ButtonKind.Tonal -> FilledTonalButton(onClick, shapes, sized, enabled, colors = colors, contentPadding = padding, content = label)
        ButtonKind.Outlined -> OutlinedButton(
            onClick, shapes, sized, enabled, colors = colors,
            border = BorderStroke(1.dp, if (enabled) Roles.Outline else Roles.Disabled), contentPadding = padding, content = label,
        )
        ButtonKind.Text -> TextButton(onClick, shapes, sized, enabled, colors = colors, contentPadding = padding, content = label)
    }
}

/**
 * A connected button group: one choice of a few. Neighbours share small inner corners; the chosen one morphs to full
 * round and fills with the primary tone. Stacks vertically when large text would clip three or more.
 */
@Composable
internal fun <T> ConnectedChoices(
    options: List<T>, chosen: T, label: @Composable (T) -> String, modifier: Modifier = Modifier, onChoose: (T) -> Unit,
) {
    val stack = largeText() && options.size > 2
    // The check needs room: only pairs, or stacked rows, have it to spare.
    val mark = stack || options.size <= 2
    val item: @Composable (Int, T, Modifier) -> Unit = { index, option, itemModifier ->
        val first = index == 0
        val last = index == options.lastIndex
        ChoiceButton(option == chosen, label(option), stack, first, last, mark, itemModifier) { onChoose(option) }
    }
    if (stack) {
        Column(modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(CONNECTED_GAP)) {
            options.forEachIndexed { i, option -> item(i, option, Modifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(CONNECTED_GAP)) {
            options.forEachIndexed { i, option -> item(i, option, Modifier.weight(1f)) }
        }
    }
}

/**
 * One member of the group, as the real Material 3 Expressive [ToggleButton] with the library's connected-group shapes.
 * It keeps radio semantics for TalkBack.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChoiceButton(
    on: Boolean, text: String, vertical: Boolean, first: Boolean, last: Boolean, mark: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val shapes = when {
        // Stacked for large text: the same connected rule turned on its side, full round once chosen.
        vertical -> {
            fun column(inner: Dp) = RoundedCornerShape(
                topStart = if (first) BUTTON_H / 2 else inner, topEnd = if (first) BUTTON_H / 2 else inner,
                bottomEnd = if (last) BUTTON_H / 2 else inner, bottomStart = if (last) BUTTON_H / 2 else inner,
            )
            ToggleButtonShapes(column(Shapes.Small), column(Shapes.Small / 2), RoundedCornerShape(BUTTON_H / 2))
        }
        first -> ButtonGroupDefaults.connectedLeadingButtonShapes()
        last -> ButtonGroupDefaults.connectedTrailingButtonShapes()
        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
    }
    // The group is a radio group to TalkBack, as before: one node per choice, selected or not, that chooses on click.
    Box(
        modifier.clearAndSetSemantics {
            role = Role.RadioButton; selected = on; this.text = AnnotatedString(text)
            onClick { onClick(); true }
        },
    ) {
    ToggleButton(
        checked = on, onCheckedChange = { onClick() },
        modifier = Modifier.fillMaxWidth().heightIn(min = BUTTON_H),
        shapes = shapes,
        colors = ToggleButtonDefaults.colors(
            containerColor = Roles.SurfaceContainerHighest, contentColor = Roles.OnSurface,
            checkedContainerColor = Roles.Primary, checkedContentColor = Roles.OnPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = if (vertical) 8.dp else 4.dp),
    ) {
        if (on && mark) {
            CheckMark(LocalContentColor.current, Modifier.padding(end = 6.dp).size(16.dp))
        }
        Text(text, style = M3Type.Label.copy(color = LocalContentColor.current, textAlign = TextAlign.Center))
    }
    }
}

/** A thin rule in the container, between sub-parts of one section. */
@Composable
internal fun ItemDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier.padding(vertical = 8.dp), color = Roles.OutlineVariant)
}

internal val BUTTON_H: Dp = 48.dp
private val CONNECTED_GAP = 2.dp
