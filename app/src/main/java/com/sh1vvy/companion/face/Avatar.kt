package com.sh1vvy.companion.face

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.dp
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Expression.*
import com.sh1vvy.companion.standby.Pace
import com.sh1vvy.companion.standby.rememberFaceClock
import kotlin.math.cos
import kotlin.math.sin

enum class Expression {
    Idle, Listening, Thinking, Speaking, Happy, Wink, Love, StarStruck, Surprised,
    Sleepy, Celebrating, Concerned, Dizzy,
}

enum class Presence { Small, Large }

/**
 * Pass an existing seconds clock to synchronise several avatars. Otherwise use the same
 * lifecycle and low-power pacing as standby. Voice is a normalised envelope, read at draw time.
 */
@Composable
fun Avatar(
    expression: Expression,
    modifier: Modifier = Modifier,
    presence: Presence = Presence.Large,
    voice: (() -> Float)? = null,
    seconds: (() -> Double)? = null,
) {
    val clock = if (seconds == null) {
        val pace = when {
            !ValueAnimator.areAnimatorsEnabled() -> Pace.Still
            expression == Idle -> Pace.Resting
            expression == Sleepy -> Pace.Asleep
            else -> Pace.Awake
        }
        rememberFaceClock(pace)
    } else null
    // Independent weights let an interrupted reaction fade from its current frame.
    val weights = Expression.entries.map {
        animateFloatAsState(if (it == expression) 1f else 0f, tween(320), label = it.name)
    }
    val mix = remember(weights) { Mix { weights[it.ordinal].value } }
    Avatar(
        pose = {
            val t = seconds?.invoke() ?: requireNotNull(clock).doubleValue
            val level = voice?.invoke()?.coerceIn(0f, 1f) ?: (.55f + .4f * sin(t * 13).toFloat())
            poseAt(t, 1f - mix[Idle] - mix[Sleepy], mix[Sleepy])
                .talking(t, mix[Listening], mix[Thinking], mix[Speaking], level)
        },
        lightAngle = -2f,
        modifier = modifier.size(if (presence == Presence.Small) 76.dp else 280.dp),
        mix = mix,
    )
}

internal class Mix(private val weight: (Expression) -> Float) {
    operator fun get(expression: Expression) = weight(expression)
    companion object { val Neutral = Mix { 0f } }
}

/** Standby already interpolates wake, touch, night, call and ring independently on its own clock. */
@Composable
internal fun Avatar(
    pose: () -> FacePose,
    lightAngle: Float,
    modifier: Modifier,
    mix: Mix = Mix.Neutral,
) {
    val shell = ImageBitmap.imageResource(R.drawable.cloud_shell)
    val lobe = ImageBitmap.imageResource(R.drawable.cloud_lobe)
    val light = ImageBitmap.imageResource(R.drawable.cloud_light)
    val cloud = remember(shell, lobe, light) { Cloud(shell, lobe, light) }
    Canvas(modifier) {
        val frame = pose()
        val unit = size.minDimension / 240f
        withTransform({
            translate(center.x, center.y)
            scale(unit, unit, Offset.Zero)
        }) { with(cloud) { render(frame, lightAngle, mix) } }
    }
}

private class Cloud(val shell: ImageBitmap, val lobe: ImageBitmap, val light: ImageBitmap) {
    val path = Path()
    val halo = bloom(Color(0xff6745e9))
    val pink = bloom(Color(0xffff559e))
    val blue = bloom(Color(0xff54fbe7))
    val pearl = bloom(Color(0xffffeaff))

    // Each material has four texels per design unit. All transforms pivot around the eyes.
    fun DrawScope.layer(
        bitmap: ImageBitmap, x: Float, y: Float, angle: Float = 0f,
        sx: Float = 1f, sy: Float = 1f, alpha: Float = 1f,
    ) = withTransform({
        translate(x, y)
        rotate(angle, Offset.Zero)
        scale(.25f * sx, .25f * sy, Offset.Zero)
    }) {
        drawImage(bitmap, Offset(-bitmap.width / 2f, -bitmap.height / 2f), alpha.coerceIn(0f, 1f))
    }

    fun DrawScope.render(p: FacePose, angle: Float, m: Mix) {
        val t = p.seconds
        val bounce = sin(t * 7).toFloat()
        val cheer = m[Celebrating]
        val wave = cheer + m[Wink]
        val surprise = m[Surprised]
        val drowsy = p.sleep * (1f - p.wake.coerceIn(0f, 1f))
        val yawn = drowsy * cos(t * .56).toFloat().coerceAtLeast(0f).let { it * it * it * it }
        val glow = (.82f + .18f * p.wake - .39f * p.sleep).coerceIn(0f, 1f)
        val tilt = -9f * p.attend + 6f * p.ponder - 9f * wave - 7f * m[StarStruck] +
            8f * m[Concerned] + 13f * m[Dizzy] * sin(t * 4).toFloat()
        val squash = .022f * p.breath + .04f * p.mouth + .06f * surprise +
            .05f * bounce * cheer - .11f * drowsy - .04f * m[Happy]
        val size = .96f + .04f * p.wake + .025f * p.lift
        val hover = 3.8f * p.breath + (6f + 6f * bounce) * cheer + 5f * surprise - 9f * drowsy

        glow(halo, 0f, 12f, 119f, 113f, glow * (.64f + .18f * p.lift))
        glow(halo, 0f, 86f, 83f, 19f, glow * .24f)
        glow(pink, -16f, 89f, 48f, 13f, glow * .09f)
        withTransform({
            translate(0f, -hover)
            rotate(tilt, Offset.Zero)
            scale(size - .48f * squash, size + squash, Offset.Zero)
        }) {
            for (s in -1..1 step 2) {
                val raised = if (s == 1) wave else 0f
                val swing = raised * (58f + 21f * bounce * cheer) + 34f * surprise
                layer(lobe, s * (33f + 5f * drowsy), 54f - s * 4f * wave, s * 54f, alpha = glow)
                layer(lobe, s * (66f + 5f * surprise + 9f * raised), 14f - .47f * swing,
                    s * (-35f - swing), sy = 1f + raised * .22f, alpha = glow * (1f - raised))
            }
            layer(shell, 0f, 0f, alpha = glow)
            // Shift the inner light independently of the rim for parallax as it looks around.
            val x = 7f * p.gazeX + 9f * p.attend
            val y = 6f * p.gazeY + 6f * drowsy
            val swell = 1f + .045f * p.breath + .1f * p.lift
            layer(light, x * .4f, y * .4f, 4f * p.breath, swell, swell, glow * (1f - .58f * drowsy))
            glow(blue, 29f + x, -18f + y, 31f, 30f, glow * (.12f + .26f * p.lift))
            glow(pink, -26f + x, 5f + y, 42f, 42f, glow * (.11f + .22f * p.mouth))
            glow(pearl, 55f * cos(angle), 50f * sin(angle), 23f, 20f, .13f * glow)
            if (wave > 0f) {
                // Bring the waving arm over the rim at the shoulder.
                layer(lobe, 73f, -12f - 9f * bounce * cheer, -111f + 18f * bounce * cheer,
                    .96f, 1.18f, wave * glow)
            }
            withTransform({ translate(x, y) }) {
                features(path, pearl, pink, p, m, yawn, glow)
            }
        }
    }
}

internal fun bloom(color: Color) = Brush.radialGradient(
    0f to color, .38f to color.copy(alpha = .57f), .74f to color.copy(alpha = .13f),
    1f to color.copy(alpha = 0f), center = Offset.Zero, radius = 1f,
)

internal fun DrawScope.glow(brush: Brush, x: Float, y: Float, rx: Float, ry: Float, power: Float) {
    if (power <= 0f) return
    withTransform({
        translate(x, y)
        scale(rx, ry, Offset.Zero)
    }) { drawCircle(brush, 1f, Offset.Zero, alpha = power.coerceAtMost(1f)) }
}
