package com.sh1vvy.companion.cards

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sh1vvy.companion.GoogleSansFlex
import com.sh1vvy.companion.Scheme

/*
 * Material 3 Expressive pieces for Customize and the journal page: tonal colour roles over true black, the expressive
 * shape scale, an emphasised type scale, springy contained motion. Built on foundation only, like the rest of the app.
 */

/** The one place these screens take their typeface from: the theme's Google Sans Flex. */
internal val ExpressiveFamily: FontFamily = GoogleSansFlex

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
    val HeadlineEmphasized = base.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.02).em)
    val TitleEmphasized = base.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em)
    val TitleMedium = base.copy(fontSize = 22.sp, lineHeight = 30.sp)
    val LabelEmphasized = base.copy(color = Roles.Primary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.01.em)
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

/** The M3 switch: the thumb grows as it turns on and shows a check; pressing swells it. */
@Composable
internal fun M3Switch(on: Boolean, source: MutableInteractionSource) {
    val pressed by source.collectIsPressedAsState()
    val at by animateFloatAsState(if (on) 1f else 0f, Springs.fastSpatial(), label = "thumbAt")
    val thumb by animateDpAsState(
        when { pressed -> SWITCH_THUMB_PRESSED; on -> SWITCH_THUMB_ON; else -> SWITCH_THUMB_OFF }, Springs.fastSpatial(), label = "thumb",
    )
    val track by animateColorAsState(if (on) Roles.Primary else Roles.SurfaceContainerHighest, Springs.defaultEffect(), label = "track")
    val edge by animateColorAsState(if (on) Roles.Primary else Roles.Outline, Springs.defaultEffect(), label = "edge")
    val ink by animateColorAsState(if (on) Roles.OnPrimary else Roles.Outline, Springs.defaultEffect(), label = "thumbInk")
    val check by animateFloatAsState(if (on) 1f else 0f, Springs.fastEffect(), label = "check")
    Box(
        Modifier.size(SWITCH_W, SWITCH_H).background(track, CircleShape).border(2.dp, edge, CircleShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.offset {
                // Thumb centre slides from the left slot to the right slot; its size changes around that centre.
                val centre = (SWITCH_H / 2) + (SWITCH_W - SWITCH_H) * at
                IntOffset((centre - thumb / 2).roundToPx(), 0)
            }.size(thumb).background(ink, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (check > 0f) CheckMark(Roles.Primary.copy(alpha = check), Modifier.size(14.dp))
        }
    }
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

/** An M3 button: full round at rest, morphing squarer while pressed, on a quick spring. */
@Composable
internal fun M3Button(
    text: String, kind: ButtonKind, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed && enabled) Shapes.Medium else BUTTON_H / 2, Springs.fastSpatial(), label = "corner")
    val shape = RoundedCornerShape(corner)
    val (fill, ink) = when {
        !enabled && kind != ButtonKind.Text && kind != ButtonKind.Outlined -> Roles.Disabled to Roles.OnDisabled
        !enabled -> Color.Transparent to Roles.OnDisabled
        kind == ButtonKind.Filled -> Roles.Primary to Roles.OnPrimary
        kind == ButtonKind.Tonal -> Roles.SecondaryContainer to Roles.OnSecondaryContainer
        kind == ButtonKind.Outlined -> Color.Transparent to Roles.OnSurface
        else -> Color.Transparent to Roles.Primary
    }
    val fillAnim by animateColorAsState(fill, Springs.defaultEffect(), label = "fill")
    val inkAnim by animateColorAsState(ink, Springs.defaultEffect(), label = "ink")
    Box(
        modifier.heightIn(min = BUTTON_H).clip(shape).background(fillAnim)
            .then(if (kind == ButtonKind.Outlined) Modifier.border(1.dp, if (enabled) Roles.Outline else Roles.Disabled, shape) else Modifier)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (kind == ButtonKind.Text) 12.dp else 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { BasicText(text, style = M3Type.Label.copy(color = inkAnim, textAlign = TextAlign.Center)) }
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

@Composable
private fun ChoiceButton(
    on: Boolean, text: String, vertical: Boolean, first: Boolean, last: Boolean, mark: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val outer = BUTTON_H / 2
    val inner = if (pressed) Shapes.Small / 2 else Shapes.Small
    // Leading edge, trailing edge: full on the group's ends, small between neighbours, full all round once chosen.
    val lead by animateDpAsState(if (on || first) outer else inner, Springs.fastSpatial(), label = "lead")
    val trail by animateDpAsState(if (on || last) outer else inner, Springs.fastSpatial(), label = "trail")
    val shape = if (vertical) RoundedCornerShape(lead, lead, trail, trail) else RoundedCornerShape(lead, trail, trail, lead)
    val fill by animateColorAsState(if (on) Roles.Primary else Roles.SurfaceContainerHighest, Springs.defaultEffect(), label = "fill")
    val ink by animateColorAsState(if (on) Roles.OnPrimary else Roles.OnSurface, Springs.defaultEffect(), label = "ink")
    Row(
        modifier.heightIn(min = BUTTON_H).clip(shape).background(fill)
            .selectable(on, source, null, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = if (vertical) 8.dp else 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on && mark) {
            CheckMark(ink, Modifier.padding(end = 6.dp).size(16.dp))
        }
        BasicText(text, style = M3Type.Label.copy(color = ink, textAlign = TextAlign.Center))
    }
}

/** A thin rule in the container, between sub-parts of one section. */
@Composable
internal fun ItemDivider(modifier: Modifier = Modifier) {
    Box(modifier.padding(vertical = 8.dp).fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(Roles.OutlineVariant))
}

internal val BUTTON_H: Dp = 48.dp
private val CONNECTED_GAP = 2.dp
private val SWITCH_W = 52.dp
private val SWITCH_H = 32.dp
private val SWITCH_THUMB_OFF = 16.dp
private val SWITCH_THUMB_ON = 24.dp
private val SWITCH_THUMB_PRESSED = 28.dp
