package dev.pedroz.opods

import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Speed in screen progress per second. Button events can have NaN touch coordinates. */
internal class BackGestureSpeed {
    private var lastFrame = 0L
    private var received = -1L
    private var previous = 0f
    private var speed = 0f

    fun add(event: BackEventCompat, now: Long = SystemClock.uptimeMillis()) {
        val frame = event.frameTimeMillis
        val dt = if (frame > 0 && lastFrame > 0) frame - lastFrame else now - received
        val delta = event.progress - previous
        speed = when {
            received < 0 || dt > 100 || delta < 0f -> 0f
            dt <= 0 -> speed
            else -> .35f * speed + .65f * (delta * 1000f / dt).coerceIn(0f, 5f)
        }
        previous = event.progress
        lastFrame = frame
        received = now
    }

    fun release(now: Long = SystemClock.uptimeMillis()): Float = if (now - received in 0..100) speed else 0f
}

internal val MaterialBackEasing = CubicBezierEasing(.1f, .1f, 0f, 1f)
internal val MaxSlideTravel = 540.dp

internal enum class BackMotion(val previewLimit: Float) {
    Slide(.60f), Center(.82f), Model(.80f);

    fun settleMillis(progress: Float, speed: Float): Int {
        val base = if (this == Model) 310 else 255
        return (base - 112 * progress - 15 * speed).toInt().coerceAtLeast(105)
    }
}

/** Only a real edge gesture should pick a horizontal direction. */
internal fun backDirection(edge: Int, material: Boolean): Float = when {
    material -> 0f
    edge == BackEventCompat.EDGE_LEFT -> 1f
    edge == BackEventCompat.EDGE_RIGHT -> -1f
    else -> 0f
}

// Overlap the two fades around 35% so holding a gesture there never exposes an empty window.
internal fun Modifier.centerBack(incoming: Boolean, progress: () -> Float) = graphicsLayer {
    val p = progress().coerceIn(0f, 1f)
    if (incoming) {
        val remaining = ((.59f - p) / .30f).coerceIn(0f, 1f)
        scaleX = 1f + .10f * remaining * remaining * remaining
        val fade = ((.66f - p) / .34f).coerceIn(0f, 1f)
        alpha = 1f - fade * fade * fade
    } else {
        scaleX = 1f - .10f * (p / .38f).coerceAtMost(1f)
        alpha = ((.38f - p) / .18f).coerceIn(0f, 1f)
        clip = true
        shape = RoundedCornerShape(24.dp * (p / .4f).coerceAtMost(1f))
    }
    scaleY = scaleX
}
