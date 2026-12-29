package com.sh1vvy.companion.clocks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import com.sh1vvy.companion.face.CELL_BASE
import com.sh1vvy.companion.face.CELL_H
import com.sh1vvy.companion.face.CELL_W
import com.sh1vvy.companion.face.Characters
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.INK_RGB
import com.sh1vvy.companion.face.Seat
import com.sh1vvy.companion.face.chance
import com.sh1vvy.companion.face.drawMuse
import com.sh1vvy.companion.face.puff

/**
 * How Muse looks on the gallery clocks. It stays small and still there; only the eyes change.
 * [Look] glances aside, [Up] looks up to say something, [Asleep] is a pair of closed lids.
 */
enum class CloudMood { Idle, Look, Up, Asleep }

/** Width to height of the cloud's box. */
internal const val CLOUD_ASPECT = 0.9f

private val poses = mapOf(
    CloudMood.Idle to FacePose(),
    CloudMood.Look to FacePose(gazeX = 1f),
    CloudMood.Up to FacePose(gazeX = -.6f, gazeY = -1f, wake = 1f),
    CloudMood.Asleep to FacePose(eyeOpen = 0f, sleep = 1f),
)

/**
 * Muse, [width] wide with its box's top-left corner at [at], in the same characters as everywhere else.
 * [unit] is how many px a dp-sized character cell gets, so a small preview has small characters.
 */
internal fun DrawScope.drawCloud(chars: Characters, mood: CloudMood, at: Offset, width: Float, unit: Float, alpha: Float = 1f) {
    val seat = Seat(at + Offset(width / 2, width * CLOUD_ASPECT / 2), width / 2.44f)
    drawMuse(chars, poses.getValue(mood), seat, minOf(unit, seat.radius / 26f), LIGHT, alpha = alpha)
}

private const val LIGHT = -2.2f

/**
 * The blob face's dial, [size] across with its top-left at [at]: a big dim cloud of characters with twelve ticks,
 * solid square hands and one red pivot.
 */
internal fun DrawScope.drawDial(chars: Characters, hour: Int, minute: Int, at: Offset, size: Float, unit: Float, ink: Color = ClockInk.ink) {
    val c = at + Offset(size / 2, size / 2)
    val r = size / 2.44f
    val cell = minOf(unit, r / 40f)
    for (row in ((c.y - r) / cell / CELL_H).toInt()..((c.y + r) / cell / CELL_H).toInt()) {
        for (col in ((at.x) / cell / CELL_W).toInt()..((at.x + size) / cell / CELL_W).toInt()) {
            val d = puff(((col + .5f) * CELL_W * cell - c.x) / r, ((row + .6f) * CELL_H * cell - c.y) / r, -.5f, -.66f)
            if (d <= 0f) continue
            val glyph = ((d + (chance(row * 1024 + col, 0) - .5f) * .1f).coerceIn(0f, 1f) * 9).toInt().coerceAtMost(8)
            chars.put(glyph, col * CELL_W * cell, (row * CELL_H + CELL_BASE) * cell, cell, INK_RGB, .12f + .3f * d)
        }
    }
    chars.flush(this)
    withTransform({
        translate(at.x, at.y)
        scale(size / 220f, size / 220f, Offset.Zero)
        translate(10f, 10f)
    }) {
        val middle = Offset(100f, 100f)
        for (k in 0 until 12) {
            val major = k % 3 == 0
            rotate(k * 30f, middle) {
                drawLine(ink.copy(alpha = if (major) 1f else 0.5f), Offset(100f, 28f), Offset(100f, if (major) 38f else 34f), if (major) 3f else 1.6f)
            }
        }
        rotate((hour % 12) * 30f + minute * 0.5f, middle) { drawRect(ink, Offset(94f, 56f), Size(12f, 52f)) }
        rotate(minute * 6f, middle) { drawRect(ink, Offset(96.5f, 34f), Size(7f, 74f)) }
        drawRect(ClockInk.red, Offset(95f, 95f), Size(10f, 10f))
    }
}
