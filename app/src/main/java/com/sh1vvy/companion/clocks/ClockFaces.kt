package com.sh1vvy.companion.clocks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Characters
import com.sh1vvy.companion.face.rememberCharacters
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A few words that take the screen during standby rotation, while the clock waits small in the corner. A
 * placeholder for Muse's word widgets: in the app it carries the home line (the next event, what's playing).
 *
 * @param label what kind of thing it is ("next"), after "Muse ·"
 */
data class RotationWords(val label: String, val headline: String, val detail: String? = null)

/** The fixed words on the faces, from resources so they can be translated. */
data class ClockLabels(
    val its: String = "it’s",
    val next: String = "next",
    val weather: String = "Weather",
    val nextTitle: String = "Next",
    val resting: String = "Muse is resting",
    val alarm: String = "alarm",
    val muse: String = "Muse",
)

@Composable
fun clockLabels() = ClockLabels(
    its = stringResource(R.string.clock_its),
    next = stringResource(R.string.clock_next),
    weather = stringResource(R.string.clock_weather),
    nextTitle = stringResource(R.string.clock_next_title),
    resting = stringResource(R.string.clock_resting),
    alarm = stringResource(R.string.clock_alarm),
    muse = stringResource(R.string.clock_muse),
)

/**
 * One clock face filling a landscape screen, or (as [rotation] rises to 1) the same clock flowing into the
 * top-right corner while [words] take the screen. The clock never leaves: at 1 it's a miniature of itself, same
 * face, same type. Drawn on one canvas in a 1170 × 540 design frame scaled to fit, so every face keeps the
 * proportions shivvy approved. No background: the caller puts it on black and applies drift and dimming.
 *
 * Decorative for accessibility: standby's own semantics (time, line, tap to talk) stay underneath.
 *
 * @param mood the cloud's eyes; null leaves each face its own (Tall glances, StandBy and Night sleep)
 * @param shift the burn-in digit shift in pixels, applied to the clock's digits only
 * @param onAvatar where the visible cloud is, so a tap on it can count as a tap on the face
 */
@Composable
fun ClockScreen(
    face: ClockFace,
    moment: ClockMoment,
    modifier: Modifier = Modifier,
    mood: CloudMood? = null,
    words: RotationWords? = null,
    labels: ClockLabels = clockLabels(),
    rotation: () -> Float = { 0f },
    shift: Offset = Offset.Zero,
    onAvatar: (LayoutCoordinates) -> Unit = {},
) {
    val measurer = rememberTextMeasurer(cacheSize = 48)
    val density = LocalDensity.current
    val chars = rememberCharacters()
    val avatar = remember { mutableStateOf(Rect.Zero) }
    Box(modifier.fillMaxSize().clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxSize()) {
            val u = min(size.width / FRAME_W, size.height / FRAME_H)
            val kit = Kit(measurer, chars, density, u, Offset((size.width - FRAME_W * u) / 2, (size.height - FRAME_H * u) / 2))
            val at = drawClockScreen(kit, face, moment, mood, words, labels, rotation().coerceIn(0f, 1f), shift)
            if (at != avatar.value) avatar.value = at
        }
        // An empty box over the visible cloud, only to report where it is.
        Box(
            Modifier.layout { measurable, _ ->
                val r = avatar.value
                val w = r.width.roundToInt().coerceAtLeast(1)
                val h = r.height.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) { placeable.place(r.left.roundToInt(), r.top.roundToInt()) }
            }.onGloballyPositioned(onAvatar),
        )
    }
}

/** The approved mockup's frame, in design pixels. Every face is laid out in it. */
internal const val FRAME_W = 1170f
internal const val FRAME_H = 540f
/** The corner clock's top-right corner, in design pixels. */
private const val CORNER_RIGHT = 1126f
private const val CORNER_TOP = 40f

/**
 * Measures and places type in design pixels: [u] screen pixels per design pixel, [origin] the frame's top-left.
 * Sizes become text units through the density without the font scale, like the Hearth clock: clocks fit the
 * screen, not the font setting.
 */
internal class Kit(val measurer: TextMeasurer, val chars: Characters, val density: Density, val u: Float, val origin: Offset) {
    /** A character cell's px per dp here: the phone's own on a full screen, smaller in a preview. */
    val cell get() = u * FRAME_W / 936f

    fun at(x: Float, y: Float) = Offset(origin.x + x * u, origin.y + y * u)

    fun style(
        family: FontFamily, weight: FontWeight, size: Float, color: Color,
        tracking: Float = 0f, scaleX: Float = 1f,
    ) = TextStyle(
        fontFamily = family, fontWeight = weight, color = color, letterSpacing = tracking.em,
        fontSize = with(density) { (size * u).coerceAtLeast(0.5f).toDp().toSp() },
        textGeometricTransform = if (scaleX != 1f) TextGeometricTransform(scaleX = scaleX) else null,
        fontFeatureSettings = "tnum",
    )

    /** One line, ellipsized to [maxWidth] design pixels if given. */
    fun line(text: AnnotatedString, style: TextStyle, maxWidth: Float? = null): TextLayoutResult = measurer.measure(
        text, style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1,
        constraints = Constraints(maxWidth = maxWidth?.let { (it * u).toInt().coerceAtLeast(1) } ?: Constraints.Infinity),
    )

    fun line(text: String, style: TextStyle, maxWidth: Float? = null) = line(AnnotatedString(text), style, maxWidth)

    /** Up to [lines] wrapped lines in [width] design pixels. */
    fun block(text: String, style: TextStyle, width: Float, lines: Int): TextLayoutResult = measurer.measure(
        AnnotatedString(text), style, TextOverflow.Ellipsis, softWrap = true, maxLines = lines,
        constraints = Constraints(maxWidth = (width * u).toInt().coerceAtLeast(1)),
    )

    /** Width of a measured line, in design pixels. */
    fun w(layout: TextLayoutResult) = layout.size.width / u
    fun h(layout: TextLayoutResult) = layout.size.height / u

    /** The same frame drawn [scale] times smaller with its top-left at [corner] (screen pixels). */
    fun scaled(scale: Float, corner: Offset) = Kit(measurer, chars, density, u * scale, corner)
}

/** Draws [layout] with its first baseline at ([x], [baseline]); [align] 0 is left, 1 right, 0.5 centred. */
internal fun DrawScope.put(kit: Kit, layout: TextLayoutResult, x: Float, baseline: Float, align: Float = 0f, alpha: Float = 1f) {
    if (alpha <= 0f) return
    val p = kit.at(x, baseline)
    drawText(layout, topLeft = Offset(p.x - layout.size.width * align, p.y - layout.firstBaseline), alpha = alpha.coerceAtMost(1f))
}

private fun Kit.label(text: AnnotatedString, color: Color = ClockInk.dim, maxWidth: Float? = null) =
    line(text, style(GeistMono, FontWeight.Normal, 15f, color, tracking = 0.14f), maxWidth)

private fun Kit.label(text: String, color: Color = ClockInk.dim, maxWidth: Float? = null) =
    label(AnnotatedString(text.uppercase()), color, maxWidth)

/** "SAT 27 DEC", the weekday in full ink. */
private fun dateLabel(m: ClockMoment, tail: String = "") = buildAnnotatedString {
    withStyle(SpanStyle(color = ClockInk.ink)) { append(m.day.uppercase()) }
    append(" " + m.date.uppercase() + tail.uppercase())
}

private fun weatherLine(m: ClockMoment): String? = m.temp?.let { t -> listOfNotNull(t, m.sky).joinToString(" · ") }

// Label baselines: 46 from the top and 44 from the bottom of the frame, as in the mockup.
private const val TOP_LINE = 60f
private const val BOTTOM_LINE = 492f
private const val EDGE = 56f

/** A face's clock without its surroundings: drawn full size on the face, and as the corner miniature. */
private class Core(val w: Float, val h: Float, val draw: DrawScope.(Kit, small: Boolean) -> Unit)

/** Draws the whole screen and returns where the visible cloud is, in screen pixels. */
internal fun DrawScope.drawClockScreen(
    kit: Kit, face: ClockFace, m: ClockMoment, mood: CloudMood?, words: RotationWords?, labels: ClockLabels,
    rotation: Float, shift: Offset,
): Rect {
    val chrome = (1f - rotation * 2f).coerceIn(0f, 1f)
    // The words wait until the clock has mostly left the middle.
    val wordsIn = if (words == null) 0f else ((rotation - 0.7f) / 0.3f).coerceIn(0f, 1f)
    val placed = placeFace(kit, face, m, mood ?: defaultMood(face), labels, chrome)
    val core = placed.core
    // Flow between the face's own place and the corner, scaling the type (not a bitmap) so it stays sharp.
    val cornerScale = cornerWidth(face) / core.w
    val scale = lerp(1f, cornerScale, rotation)
    val x = lerp(placed.x, CORNER_RIGHT - core.w * cornerScale, rotation)
    val y = lerp(placed.y, CORNER_TOP, rotation)
    val corner = kit.at(x, y) + shift * (1f - rotation)
    core.draw(this, kit.scaled(scale, corner), scale < 0.5f)
    if (wordsIn > 0f && words != null) {
        val cloud = drawWords(kit, words, labels, wordsIn)
        if (rotation >= 0.7f) return cloud
    }
    return placed.avatar(corner, scale)
}

private fun defaultMood(face: ClockFace) = when (face) {
    ClockFace.Tall -> CloudMood.Look
    ClockFace.StandBy, ClockFace.Night -> CloudMood.Asleep
    else -> CloudMood.Idle
}

/** How wide the clock is in the corner, in design pixels: about a sixth of the screen, the dial a little less. */
private fun cornerWidth(face: ClockFace) = when (face) {
    ClockFace.Blob -> 92f
    ClockFace.StandBy, ClockFace.Night -> 150f
    else -> 176f
}

/**
 * A face laid out: its [core] at ([x], [y]) in design pixels, the surroundings already drawn, and [avatar] to find
 * the cloud given where the core was finally drawn and how big.
 */
private class Placed(val core: Core, val x: Float, val y: Float, val avatar: (Offset, Float) -> Rect)

private fun DrawScope.placeFace(kit: Kit, face: ClockFace, m: ClockMoment, mood: CloudMood, labels: ClockLabels, a: Float): Placed =
    when (face) {
        ClockFace.Dot -> dotFace(kit, m, mood, labels, a)
        ClockFace.Tall -> tallFace(kit, m, mood, a)
        ClockFace.Word -> wordFace(kit, m, mood, labels, a)
        ClockFace.StandBy -> standByFace(kit, m, mood, labels, a)
        ClockFace.Blob -> blobFace(kit, m, a)
        ClockFace.Night -> nightFace(kit, m, mood, labels, a)
    }

private fun fixed(kit: Kit, x: Float, y: Float, w: Float): (Offset, Float) -> Rect = { _, _ ->
    Rect(kit.at(x, y), Size(w * kit.u, w * CLOUD_ASPECT * kit.u))
}

// ---------- Dot: the cloud is the colon ----------

private const val DOT_SIZE = 330f
private const val DOT_CLOUD = 170f
private const val DOT_GAP = 26f
private const val DOT_H = 252f

private fun dotCore(kit: Kit, m: ClockMoment, mood: CloudMood): Core {
    fun digits(k: Kit) = k.style(InterTight, FontWeight.Medium, DOT_SIZE, ClockInk.ink, tracking = -0.065f)
    val st = digits(kit)
    val w = kit.w(kit.line(m.hour, st)) + DOT_GAP * 2 + DOT_CLOUD + kit.w(kit.line(m.minute, st))
    return Core(w, DOT_H) { k, _ ->
        val s = digits(k)
        val hour = k.line(m.hour, s)
        val baseline = DOT_H - 6f
        put(k, hour, 0f, baseline)
        val cloudX = k.w(hour) + DOT_GAP
        val cloudY = baseline - INTER_CAP * DOT_SIZE / 2 - DOT_CLOUD * CLOUD_ASPECT / 2
        drawCloud(k.chars, mood, k.at(cloudX, cloudY), DOT_CLOUD * k.u, k.cell)
        put(k, k.line(m.minute, s), cloudX + DOT_CLOUD + DOT_GAP, baseline)
    }
}

private fun DrawScope.dotFace(kit: Kit, m: ClockMoment, mood: CloudMood, labels: ClockLabels, a: Float): Placed {
    val core = dotCore(kit, m, mood)
    val x = (FRAME_W - core.w) / 2
    val y = 144f
    put(kit, kit.label(dateLabel(m)), EDGE, TOP_LINE, alpha = a)
    weatherLine(m)?.let { put(kit, kit.label(it, maxWidth = 520f), FRAME_W - EDGE, TOP_LINE, 1f, a) }
    m.next?.let { put(kit, kit.label("${labels.next} · $it", maxWidth = 860f), EDGE, BOTTOM_LINE, alpha = a) }
    m.meridiem?.let { put(kit, kit.label(it), FRAME_W - EDGE, BOTTOM_LINE, 1f, a) }
    return Placed(core, x, y) { corner, scale ->
        // The cloud sits inside the core: find it the way the core drew it.
        val k = kit.scaled(scale, corner)
        val hourW = k.w(k.line(m.hour, k.style(InterTight, FontWeight.Medium, DOT_SIZE, ClockInk.ink, tracking = -0.065f)))
        val cy = DOT_H - 6f - INTER_CAP * DOT_SIZE / 2 - DOT_CLOUD * CLOUD_ASPECT / 2
        Rect(k.at(hourW + DOT_GAP, cy), Size(DOT_CLOUD * k.u, DOT_CLOUD * CLOUD_ASPECT * k.u))
    }
}

// ---------- Tall: condensed heavy numerals, square dots, superscript PM ----------

private const val TALL_SIZE = 577f
private const val TALL_SQUEEZE = 0.72f
private const val TALL_GAP = 22f
private const val TALL_DOT = 54f

private fun tallCore(kit: Kit, m: ClockMoment, room: Float): Core {
    fun numerals(k: Kit, size: Float) = k.style(InterTight, FontWeight.Black, size, ClockInk.ink, tracking = -0.02f, scaleX = TALL_SQUEEZE)
    val pmStyle = { k: Kit -> k.style(GeistMono, FontWeight.Medium, 46f, ClockInk.ink, tracking = 0.04f) }
    val st = numerals(kit, TALL_SIZE)
    val digitsW = kit.w(kit.line(m.hour, st)) + kit.w(kit.line(m.minute, st)) + TALL_GAP * 2 + TALL_DOT + 12f
    val pmW = m.meridiem?.let { kit.w(kit.line(it, pmStyle(kit))) + 6f } ?: 0f
    val size = TALL_SIZE * min(1f, (room - pmW) / digitsW)
    val r = size / TALL_SIZE
    val h = INTER_CAP * size
    return Core(digitsW * r + pmW, h) { k, _ ->
        val s = numerals(k, size)
        val hour = k.line(m.hour, s)
        put(k, hour, 0f, h)
        val dotX = k.w(hour) + (TALL_GAP + 6f) * r
        val dot = TALL_DOT * r
        val low = h - 98f * r - dot
        val high = low - 120f * r - dot
        for (top in listOf(high, low)) drawRect(ClockInk.ink, k.at(dotX, top), Size(dot * k.u, dot * k.u))
        val minute = k.line(m.minute, s)
        val minuteX = dotX + dot + (TALL_GAP + 6f) * r
        put(k, minute, minuteX, h)
        m.meridiem?.let { put(k, k.line(it, pmStyle(k)), minuteX + k.w(minute) + 6f, MONO_CAP * 46f) }
    }
}

private fun DrawScope.pill(kit: Kit, text: String, right: Float, bottom: Float, red: Boolean, a: Float): Float {
    if (a <= 0f) return 0f
    val layout = kit.line(text, kit.style(GeistMono, FontWeight.Normal, 15f, if (red) Color.White else ClockInk.ink, tracking = 0.04f), 300f)
    val w = kit.w(layout) + 24f
    val h = 30f
    val topLeft = kit.at(right - w, bottom - h)
    val size = Size(w * kit.u, h * kit.u)
    val corner = CornerRadius(4f * kit.u)
    if (red) drawRoundRect(ClockInk.red, topLeft, size, corner, alpha = a)
    else drawRoundRect(ClockInk.pill, topLeft, size, corner, alpha = a, style = Stroke(1.5f * kit.u))
    put(kit, layout, right - w + 12f, bottom - 10f, alpha = a)
    return h
}

private fun tallPills(m: ClockMoment) = listOfNotNull(m.next?.let { it to true }, weatherLine(m)?.let { it to false })

private fun DrawScope.tallFace(kit: Kit, m: ClockMoment, mood: CloudMood, a: Float): Placed {
    val pills = tallPills(m)
    val pillsW = pills.maxOfOrNull { (text, _) ->
        kit.w(kit.line(text, kit.style(GeistMono, FontWeight.Normal, 15f, ClockInk.ink, tracking = 0.04f), 300f)) + 24f
    } ?: 0f
    val room = min(1060f, FRAME_W - 88f - if (pills.isEmpty()) 0f else pillsW + 30f)
    val core = tallCore(kit, m, room)
    var bottom = FRAME_H - 44f
    for ((text, red) in pills) bottom -= pill(kit, text, FRAME_W - 44f, bottom, red, a) + 10f
    // The cloud peeks in from the right edge.
    drawCloud(kit.chars, mood, kit.at(FRAME_W + 22f - 72f, 236f), 72f * kit.u, kit.cell, a)
    return Placed(core, 44f, FRAME_H - 44f - core.h, fixed(kit, FRAME_W + 22f - 72f, 236f, 72f))
}

// ---------- Word: the time spelled ----------

private const val WORD_SIZE = 208f
private const val WORD_ROOM = 1064f

private fun wordCore(kit: Kit, m: ClockMoment): Core {
    val (hour, minutes) = spelled(m.time)
    fun heavy(k: Kit, size: Float) = k.style(InterTight, FontWeight.SemiBold, size, ClockInk.ink, tracking = -0.06f)
    fun light(k: Kit, size: Float) = k.style(InterTight, FontWeight.Light, size, ClockInk.pale, tracking = -0.06f)
    val widest = max(kit.w(kit.line(hour, heavy(kit, WORD_SIZE))), kit.w(kit.line(minutes, light(kit, WORD_SIZE))))
    val size = WORD_SIZE * min(1f, WORD_ROOM / widest)
    val first = 0.80f * size
    val second = first + 0.92f * size
    return Core(widest * size / WORD_SIZE, second + 0.12f * size) { k, _ ->
        put(k, k.line(hour, heavy(k, size)), 0f, first)
        put(k, k.line(minutes, light(k, size)), 0f, second)
    }
}

private fun DrawScope.wordFace(kit: Kit, m: ClockMoment, mood: CloudMood, labels: ClockLabels, a: Float): Placed {
    put(kit, kit.label(labels.its), EDGE, TOP_LINE, alpha = a)
    put(kit, kit.label(dateLabel(m)), FRAME_W - EDGE, TOP_LINE, 1f, a)
    val bottom = m.next?.let { "${labels.next} · $it" } ?: weatherLine(m)
    bottom?.let {
        put(kit, kit.line(it, kit.style(GeistMono, FontWeight.Normal, 22f, ClockInk.dim), 900f), 58f, BOTTOM_LINE, alpha = a)
    }
    val cloudX = FRAME_W - EDGE - 72f
    val cloudY = FRAME_H - 40f - 72f * CLOUD_ASPECT
    drawCloud(kit.chars, mood, kit.at(cloudX, cloudY), 72f * kit.u, kit.cell, a)
    return Placed(wordCore(kit, m), 50f, 66f, fixed(kit, cloudX, cloudY, 72f))
}

// ---------- StandBy: huge digits left, a quiet rail right ----------

private const val STANDBY_SIZE = 520f
private const val STANDBY_ROOM = 680f
private const val RAIL = 800f
private const val RAIL_W = 326f

private fun standByCore(kit: Kit, m: ClockMoment): Core {
    fun digits(k: Kit, size: Float) = k.style(InterTight, FontWeight.ExtraBold, size, ClockInk.ink, tracking = -0.03f, scaleX = 0.8f)
    val w = kit.w(kit.line(m.digits, digits(kit, STANDBY_SIZE)))
    val size = STANDBY_SIZE * min(1f, STANDBY_ROOM / w)
    val h = INTER_CAP * size
    return Core(w * size / STANDBY_SIZE, h) { k, _ -> put(k, k.line(m.digits, digits(k, size)), 0f, h) }
}

private fun DrawScope.standByFace(kit: Kit, m: ClockMoment, mood: CloudMood, labels: ClockLabels, a: Float): Placed {
    val core = standByCore(kit, m)
    put(kit, kit.label(dateLabel(m, m.meridiem?.let { " · $it" }.orEmpty())), EDGE, BOTTOM_LINE, alpha = a)
    if (a > 0f) {
        val hair = { x: Float, y: Float, w: Float, h: Float -> drawRect(ClockInk.hair, kit.at(x, y), Size(w * kit.u, h * kit.u), alpha = a) }
        hair(760f, 44f, 1f, FRAME_H - 88f)
        var top = 44f
        m.temp?.let { temp ->
            put(kit, kit.label(labels.weather), RAIL, top + 14f, alpha = a)
            val big = kit.line(temp, kit.style(InterTight, FontWeight.Light, 64f, ClockInk.ink, tracking = -0.04f))
            put(kit, big, RAIL, top + 90f, alpha = a)
            m.sky?.let { put(kit, kit.line(it, kit.style(InterTight, FontWeight.Light, 22f, ClockInk.dim), RAIL_W - kit.w(big) - 14f), RAIL + kit.w(big) + 14f, top + 90f, alpha = a) }
            hair(RAIL, top + 156f, RAIL_W, 1f)
            top += 182f
        }
        m.next?.let { next ->
            put(kit, kit.label(labels.nextTitle), RAIL, top + 14f, alpha = a)
            val title = kit.block(next, kit.style(InterTight, FontWeight.Medium, 34f, ClockInk.ink, tracking = -0.025f), RAIL_W, 2)
            put(kit, title, RAIL, top + 62f, alpha = a)
            hair(RAIL, top + 30f + kit.h(title) + 30f, RAIL_W, 1f)
        }
        val cloudY = FRAME_H - 44f - 58f * CLOUD_ASPECT
        drawCloud(kit.chars, mood, kit.at(RAIL, cloudY), 58f * kit.u, kit.cell, a)
        put(kit, kit.line(labels.resting, kit.style(GeistMono, FontWeight.Normal, 15f, ClockInk.dim), RAIL_W - 74f), RAIL + 74f, cloudY + 32f, alpha = a)
    }
    val y = ((FRAME_H - 60f) / 2 - core.h / 2).coerceAtLeast(EDGE)
    return Placed(core, 44f, y, fixed(kit, RAIL, FRAME_H - 44f - 58f * CLOUD_ASPECT, 58f))
}

// ---------- Blob: the cloud is the dial ----------

private const val DIAL_SIZE = 460f

private fun blobCore(m: ClockMoment): Core = Core(DIAL_SIZE, DIAL_SIZE) { k, _ ->
    drawDial(k.chars, m.time.hour, m.time.minute, k.at(0f, 0f), DIAL_SIZE * k.u, k.cell)
}

private fun DrawScope.blobFace(kit: Kit, m: ClockMoment, a: Float): Placed {
    put(kit, kit.line(m.digits, kit.style(InterTight, FontWeight.SemiBold, 118f, ClockInk.ink, tracking = -0.055f)), 720f, 246f, alpha = a)
    put(kit, kit.label(dateLabel(m, m.meridiem?.let { " · $it" }.orEmpty())), 726f, 296f, alpha = a)
    m.next?.let { put(kit, kit.block(it, kit.style(GeistMono, FontWeight.Normal, 17f, ClockInk.dim), 380f, 2), 726f, 346f, alpha = a) }
    weatherLine(m)?.let { put(kit, kit.label(it, maxWidth = 380f), 726f, BOTTOM_LINE, alpha = a) }
    // The dial is the cloud: no second avatar. A tap on the dial is a tap on the face.
    return Placed(blobCore(m), 120f, 40f) { corner, scale ->
        Rect(corner, Size(DIAL_SIZE * kit.u * scale, DIAL_SIZE * kit.u * scale))
    }
}

// ---------- Night: one dim grey, thin numerals, no accent ----------

private const val NIGHT_SIZE = 250f

private fun nightCore(kit: Kit, m: ClockMoment): Core {
    fun digits(k: Kit) = k.style(InterTight, FontWeight.ExtraLight, NIGHT_SIZE, ClockInk.night, tracking = -0.06f)
    val h = INTER_CAP * NIGHT_SIZE
    return Core(kit.w(kit.line(m.digits, digits(kit))), h) { k, _ -> put(k, k.line(m.digits, digits(k)), 0f, h) }
}

private fun DrawScope.nightFace(kit: Kit, m: ClockMoment, mood: CloudMood, labels: ClockLabels, a: Float): Placed {
    val core = nightCore(kit, m)
    m.alarm?.let { put(kit, kit.label("${labels.alarm} $it", ClockInk.nightLow), EDGE, BOTTOM_LINE, alpha = a) }
    m.meridiem?.let { put(kit, kit.label(it, ClockInk.nightLow), FRAME_W - EDGE, BOTTOM_LINE, 1f, a) }
    val cloudX = (FRAME_W - 52f) / 2
    drawCloud(kit.chars, mood, kit.at(cloudX, 400f), 52f * kit.u, kit.cell, a * 0.55f)
    return Placed(core, (FRAME_W - core.w) / 2, 160f, fixed(kit, cloudX, 400f, 52f))
}

// ---------- Rotation: a few words, the clock in the corner ----------

/** Draws the words and returns where their cloud is. */
private fun DrawScope.drawWords(kit: Kit, words: RotationWords, labels: ClockLabels, a: Float): Rect {
    val rise = (1f - a) * 24f
    // Keep the face beside the message, large enough to tap even at the smaller docked sizes.
    val cloud = kit.at(64f, 176f + rise)
    val diameter = 208f * kit.u
    drawCloud(kit.chars, CloudMood.Up, cloud, diameter, kit.cell, a)
    val label = buildAnnotatedString {
        append(labels.muse.uppercase() + " · ")
        withStyle(SpanStyle(color = ClockInk.pale)) { append(words.label.uppercase()) }
    }
    val headline = kit.block(words.headline,
        kit.style(InterTight, FontWeight.ExtraBold, 98f, ClockInk.ink, tracking = -0.045f), 794f, 2)
    val detail = words.detail?.let {
        kit.block(it, kit.style(InterTight, FontWeight.Light, 42f, ClockInk.pale, tracking = -0.02f), 790f, 2)
    }
    val height = kit.h(headline) + (detail?.let { kit.h(it) + 10f } ?: 0f)
    val top = 292f - height / 2f + rise
    put(kit, kit.label(label, maxWidth = 550f), 320f, top - 18f, alpha = a)
    put(kit, headline, 316f, top + headline.firstBaseline / kit.u, alpha = a)
    if (detail != null) {
        val dTop = top + kit.h(headline) + 10f
        put(kit, detail, 320f, dTop + detail.firstBaseline / kit.u, alpha = a)
    }
    return Rect(cloud, Size(diameter, diameter * CLOUD_ASPECT))
}

/**
 * Only the chosen clock, miniaturised in the top-right corner, same face and type: what stays on screen while
 * something else has it. A frame of [ClockScreen] with the rotation all the way over and nothing in the middle.
 */
@Composable
fun CornerClock(face: ClockFace, moment: ClockMoment, modifier: Modifier = Modifier, shift: Offset = Offset.Zero) =
    ClockScreen(face, moment, modifier, rotation = { 1f }, shift = shift)
