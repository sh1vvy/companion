package com.sh1vvy.companion.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.sh1vvy.companion.R
import kotlin.math.ceil

/*
 * Everything alive on screen is drawn in characters: Muse's body, and the voice being heard. Type that has settled
 * is solid. Characters are never used for text to be read.
 */

/** From barely lit to full. */
internal const val RAMP = ".:-=+*#%@"
/** What a voice is made of before it becomes words. */
internal const val NOISE = "abcdefghikmnorstuvwxz0123456789%#&@$"
private const val GLYPHS = "$RAMP$NOISE/"
internal const val NOISE_AT = 9
internal const val SLASH = GLYPHS.length - 1

/** One character's cell, in dp. */
internal const val CELL_W = 6.5f
internal const val CELL_H = 10f
/** The baseline below the top of its cell. */
internal const val CELL_BASE = 9f
private const val TYPE = 10.5f
private const val TILE_W = 9f
private const val TILE_H = 14f
private const val PAD = 1f
private const val TILE_BASE = 10f

/** Every glyph drawn once, white, so a frame only copies them. [scale] is px per dp. */
internal class CharacterSheet(val face: Typeface, val scale: Float) {
    val tileW = ceil(TILE_W * scale)
    val tileH = ceil(TILE_H * scale)
    val shader: BitmapShader

    init {
        val bitmap = Bitmap.createBitmap((tileW * GLYPHS.length).toInt(), tileH.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = TYPE * scale; color = android.graphics.Color.WHITE }
        for (i in GLYPHS.indices) canvas.drawText(GLYPHS, i, i + 1, i * tileW + PAD * scale, TILE_BASE * scale, paint)
        shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    companion object {
        private var last: CharacterSheet? = null

        /** One sheet serves the whole app; a display change makes a new one. Main thread only. */
        fun of(context: Context, scale: Float): CharacterSheet =
            last?.takeIf { it.scale == scale } ?: CharacterSheet(context.resources.getFont(R.font.geist_mono_regular), scale).also { last = it }
    }
}

/**
 * One frame's characters, sent to the screen in a single call. The arrays are kept and reused: thousands of
 * characters a frame, and nothing for the garbage collector.
 */
internal class Characters(private val sheet: CharacterSheet) {
    private var room = 0
    private var verts = FloatArray(0)
    private var texs = FloatArray(0)
    private var colors = IntArray(0)
    private var order = ShortArray(0)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = sheet.shader }
    private val plain by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sheet.face } }
    var count = 0
        private set

    /** Puts one character with its baseline starting at ([x], [y]) px, at [scale] px per dp. */
    fun put(glyph: Int, x: Float, y: Float, scale: Float, rgb: Int, alpha: Float) {
        val a = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        if (a == 0 || count == MOST) return
        if (count == room) grow()
        val k = scale / sheet.scale
        val left = x - PAD * scale
        val top = y - TILE_BASE * scale
        val right = left + sheet.tileW * k
        val bottom = top + sheet.tileH * k
        val u = glyph * sheet.tileW
        val v = count * 8
        verts[v] = left; verts[v + 1] = top; verts[v + 2] = right; verts[v + 3] = top
        verts[v + 4] = right; verts[v + 5] = bottom; verts[v + 6] = left; verts[v + 7] = bottom
        texs[v] = u; texs[v + 1] = 0f; texs[v + 2] = u + sheet.tileW; texs[v + 3] = 0f
        texs[v + 4] = u + sheet.tileW; texs[v + 5] = sheet.tileH; texs[v + 6] = u; texs[v + 7] = sheet.tileH
        val color = (a shl 24) or (rgb and 0xFFFFFF)
        for (i in 0 until 4) colors[count * 4 + i] = color
        count++
    }

    /** Draws what was put and starts over. */
    fun flush(scope: DrawScope) {
        val n = count
        count = 0
        if (n == 0) return
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || !canvas.isHardwareAccelerated) {
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 8, verts, 0, texs, 0, colors, 0, order, 0, n * 6, paint)
            return
        }
        // Before Android 10 a hardware canvas can't draw vertices. Slower, the same picture.
        for (i in 0 until n) {
            val v = i * 8
            val scale = (verts[v + 5] - verts[v + 1]) / sheet.tileH * sheet.scale
            val glyph = (texs[v] / sheet.tileW + 0.5f).toInt()
            plain.textSize = TYPE * scale
            plain.color = colors[i * 4]
            canvas.drawText(GLYPHS, glyph, glyph + 1, verts[v] + PAD * scale, verts[v + 1] + TILE_BASE * scale, plain)
        }
    }

    private fun grow() {
        room = (room * 2).coerceIn(512, MOST)
        verts = verts.copyOf(room * 8)
        texs = texs.copyOf(room * 8)
        colors = colors.copyOf(room * 8)   // some versions check for a colour per coordinate
        order = ShortArray(room * 6) { i ->
            val corner = i / 6 * 4
            (corner + QUAD[i % 6]).toShort()
        }
    }

    private companion object {
        /** Four corners each, within what a short index can reach. */
        const val MOST = 8_000
        val QUAD = intArrayOf(0, 1, 2, 0, 2, 3)
    }
}

@Composable
internal fun rememberCharacters(): Characters {
    val context = LocalContext.current
    val scale = LocalDensity.current.density
    return remember(context, scale) { Characters(CharacterSheet.of(context, scale)) }
}

/** Repeatable chance, 0 until 1: the same cell in the same deal always draws the same. */
internal fun chance(cell: Int, deal: Int): Float {
    var h = cell * 374761393 + deal * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) ushr 1) / 2147483648f
}

internal fun noiseGlyph(cell: Int, deal: Int) = NOISE_AT + (chance(cell, deal) * NOISE.length).toInt().coerceAtMost(NOISE.length - 1)
/** The characters are dealt again this many times a second. */
internal const val DEALS = 9.0
