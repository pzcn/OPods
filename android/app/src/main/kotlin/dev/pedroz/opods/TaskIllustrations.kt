package dev.pedroz.opods

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal enum class GoldenVisualMode { Hero, Prepare, Scan, Tone }

private fun easeInOut(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 2f * x * x else 1f - ((-2f * x + 2f) * (-2f * x + 2f)) / 2f
}

private fun strokeStyle(width: Float = 3f) = Stroke(
    width = width,
    cap = StrokeCap.Round,
    join = StrokeJoin.Round,
)

private fun budPath(): Path = Path().apply {
    moveTo(-4f, 7f)
    cubicTo(-15f, 4f, -14f, -9f, -4f, -10f)
    lineTo(1f, -10f)
    quadraticTo(9f, -10f, 9f, -2f)
    lineTo(9f, 15f)
    // Rounded stem tip matching Flutter arcToPoint(Offset(1, 15), radius: 4)
    cubicTo(9f, 19.2f, 1f, 19.2f, 1f, 15f)
    lineTo(1f, 7f)
    close()
}

private fun DrawScope.drawBud(
    at: Offset,
    side: Float,
    color: Color,
    scaleFactor: Float = 1f,
    tiltRad: Float = 0f,
    outlineOnly: Boolean = false,
) {
    withTransform({
        translate(at.x, at.y)
        scale(scaleX = side * scaleFactor, scaleY = scaleFactor, pivot = Offset.Zero)
        rotate(degrees = (tiltRad * 180f / PI).toFloat(), pivot = Offset.Zero)
    }) {
        val path = budPath()
        if (outlineOnly) {
            drawPath(path, color.copy(alpha = 0.14f))
            drawPath(path, color.copy(alpha = 0.65f), style = strokeStyle(2.1f))
        } else {
            drawPath(path, color)
        }
    }
}

private fun DrawScope.drawHead(
    ink: Color,
    accent: Color,
    yaw: Float = 0f,
    buds: Boolean = true,
    axis: Boolean = false,
) {
    val shift = sin(yaw)
    val chin = 16f * shift
    val face = Path().apply {
        moveTo(0f, -59f)
        cubicTo(33f, -59f, 51f, -37f, 47f, 0f)
        cubicTo(44f, 30f, chin + 22f, 59f, chin, 59f)
        cubicTo(chin - 22f, 59f, -44f, 30f, -47f, 0f)
        cubicTo(-51f, -37f, -33f, -59f, 0f, -59f)
        close()
    }
    drawPath(face, ink.copy(alpha = 0.055f))
    drawPath(face, ink, style = strokeStyle(3.4f))
    if (axis) {
        val meridian = Path().apply {
            moveTo(0f, -59f)
            cubicTo(58f * shift, -36f, 58f * shift, 27f, chin, 59f)
        }
        drawPath(meridian, ink.copy(alpha = 0.48f), style = strokeStyle(2f))
    }
    if (!buds) return
    for (side in floatArrayOf(-1f, 1f)) {
        val near = (1f - max(0f, side * shift) * 1.85f).coerceIn(0f, 1f)
        if (near > 0f) {
            drawBud(
                at = Offset(side * 50f * cos(yaw), 0f),
                side = side,
                color = accent,
                scaleFactor = near,
                tiltRad = 0.14f,
            )
        }
    }
}

private fun DrawScope.drawCurvedArrow(rect: Rect, startRad: Float, sweepRad: Float, accent: Color) {
    val startDeg = (startRad * 180f / PI).toFloat()
    val sweepDeg = (sweepRad * 180f / PI).toFloat()
    drawArc(
        color = accent,
        startAngle = startDeg,
        sweepAngle = sweepDeg,
        useCenter = false,
        topLeft = rect.topLeft,
        size = rect.size,
        style = strokeStyle(3.5f),
    )
    val t = startRad + sweepRad
    val end = Offset(
        rect.center.x + rect.width / 2f * cos(t),
        rect.center.y + rect.height / 2f * sin(t),
    )
    val dir = atan2(rect.height * cos(t), -rect.width * sin(t)) + if (sweepRad < 0f) PI.toFloat() else 0f
    for (a in floatArrayOf(-0.75f, 0.75f)) {
        val tipAngle = dir + PI.toFloat() + a
        val tip = Offset(end.x + cos(tipAngle) * 12f, end.y + sin(tipAngle) * 12f)
        drawLine(accent, end, tip, strokeWidth = 3.5f, cap = StrokeCap.Round)
    }
}

@Composable private fun animatedPhase(durationMs: Int, label: String): State<Float>? {
    if (!ValueAnimator.areAnimatorsEnabled()) return null
    val transition = rememberInfiniteTransition(label = label)
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMs, easing = LinearEasing), RepeatMode.Restart),
        label = "${label}Phase",
    )
}

@Composable private fun TaskCanvas(
    height: Dp,
    modifier: Modifier = Modifier,
    draw: DrawScope.(accent: Color, ink: Color) -> Unit,
) {
    val accent = colors.primary
    val dark = colors.surface.luminance() < 0.35f
    val ink = if (dark) Color(0xFFC7DCDA) else Color(0xFF36535A)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(20.dp))
            .background(accent.copy(alpha = if (dark) 0.08f else 0.055f)),
    ) {
        val s = min(size.width / 320f, size.height / 194f)
        withTransform({
            translate(size.width / 2f, size.height / 2f)
            scale(s, s, Offset.Zero)
        }) { draw(accent, ink) }
    }
}

@Composable internal fun TaskIllustration(
    task: String,
    active: Boolean = false,
    height: Dp = 156.dp,
    modifier: Modifier = Modifier,
) {
    val animation = animatedPhase(durationMs = 3200, label = "TaskIllustration_$task")
    TaskCanvas(height, modifier) { accent, ink ->
        val phase = animation?.value ?: 0.25f
        val cycle = phase * (PI * 2.0).toFloat()
        val travel = 0.5f - 0.5f * cos(cycle)
        when (task) {
            "fit" -> drawFit(phase, travel, active, accent, ink)
            "personal" -> drawAnc(cycle, active, accent, ink)
            "postureCalibrate" -> drawLevel(travel, active, accent, ink)
        }
    }
}

// A pending start can be stopped, but only confirmed playback gets sound waves.
internal val PodsState.finderRinging: Boolean
    get() = value("ring") == 1 && effective("ring") == 1 && !anyWorn

@Composable internal fun FinderIllustration(ringing: Boolean, leftWorn: Boolean, rightWorn: Boolean, height: Dp) {
    val pulse = if (ringing) animatedPhase(3200, "Finder") else null
    val lift = if ((leftWorn || rightWorn) && ValueAnimator.areAnimatorsEnabled()) {
        val progress = remember(leftWorn, rightWorn) { Animatable(0f) }
        LaunchedEffect(progress) { progress.animateTo(1f, tween(850, easing = LinearEasing)) }
        progress
    } else null
    TaskCanvas(height) { accent, ink ->
        val phase = pulse?.value ?: .25f
        val travel = lift?.value?.let { sin(it * PI.toFloat()).coerceAtLeast(0f) } ?: 0f
        drawFinder(phase, ringing, leftWorn, rightWorn, travel, accent, ink)
    }
}

private fun DrawScope.drawFinder(
    phase: Float,
    ringing: Boolean,
    leftWorn: Boolean,
    rightWorn: Boolean,
    travel: Float,
    accent: Color,
    ink: Color,
) {
    val cycle = phase * (PI * 2.0).toFloat()
    for (side in floatArrayOf(-1f, 1f)) {
        val worn = if (side < 0f) leftWorn else rightWorn
        val budColor = if (worn) ink.copy(alpha = 0.34f) else accent
        withTransform({ scale(scaleX = side, scaleY = 1f, pivot = Offset.Zero) }) {
            val lift = if (worn && !ringing) travel else 0f
            drawBud(
                at = Offset(44f + 16f * lift, -12f - 6f * lift),
                side = 1f,
                color = budColor,
                scaleFactor = 2.55f,
                tiltRad = -0.24f + if (ringing) 0.05f * sin(cycle * 8f) else 0f,
                outlineOnly = worn,
            )
            val glow = if (ringing) 0.5f + 0.5f * sin(cycle * 2f) else 0f
            val ovalW = 59f + glow * 13f
            drawOval(
                color = budColor.copy(alpha = if (worn) 0.05f else 0.10f + glow * 0.09f),
                topLeft = Offset(50f - ovalW / 2f, 55f - 4.5f),
                size = Size(ovalW, 9f),
            )
            if (worn && !ringing) {
                val end = Offset(120f + 8f * lift, -12f)
                drawLine(ink, Offset(95f, -12f), end, 3.5f, StrokeCap.Round)
                for (dy in floatArrayOf(-9f, 9f)) {
                    drawLine(ink, end, end + Offset(-9f, dy), 3.5f, StrokeCap.Round)
                }
            }
            if (ringing) {
                repeat(3) { i ->
                    val t = (phase * 4f + i / 3f) % 1f
                    val alpha = sin(t * PI.toFloat()) * 0.96f
                    val r = 42f + 48f * t
                    drawArc(
                        color = accent.copy(alpha = alpha),
                        startAngle = (-0.72f * 180f / PI).toFloat(),
                        sweepAngle = (1.44f * 180f / PI).toFloat(),
                        useCenter = false,
                        topLeft = Offset(45f - r, -11f - r),
                        size = Size(r * 2f, r * 2f),
                        style = strokeStyle(3.4f),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawFit(phase: Float, travel: Float, active: Boolean, accent: Color, ink: Color) {
    drawHead(ink, accent, buds = false)
    val fit = if (active) 1f else easeInOut((travel * 1.4f).coerceIn(0f, 1f))
    for (side in floatArrayOf(-1f, 1f)) {
        withTransform({ scale(scaleX = side, scaleY = 1f, pivot = Offset.Zero) }) {
            val x = 110f - 60f * fit
            if (fit < 0.6f) {
                val c = ink.copy(alpha = 0.75f * (1f - fit / 0.6f))
                drawLine(c, Offset(63f, 0f), Offset(x - 20f, 0f), strokeWidth = 2.5f, cap = StrokeCap.Round)
                val arrow = Path().apply {
                    moveTo(70f, -7f)
                    lineTo(63f, 0f)
                    lineTo(70f, 7f)
                }
                drawPath(arrow, c, style = strokeStyle(2.5f))
            }
            if (fit > 0.9f) {
                val t = (phase * 3f) % 1f
                drawCircle(
                    color = accent.copy(alpha = ((1f - t) * (fit - 0.9f) * 6f).coerceIn(0f, 1f)),
                    radius = 17f + 19f * t,
                    center = Offset(50f, 0f),
                    style = strokeStyle(2.5f),
                )
            }
            drawBud(
                at = Offset(x, 0f),
                side = 1f,
                color = accent,
                scaleFactor = 1.38f - 0.38f * fit,
                tiltRad = -0.25f + 0.39f * fit,
            )
        }
    }
}

private fun DrawScope.drawAnc(cycle: Float, active: Boolean, accent: Color, ink: Color) {
    drawHead(ink, accent)
    for (side in floatArrayOf(-1f, 1f)) {
        for (inverse in floatArrayOf(1f, -1f)) {
            val wave = Path().apply {
                moveTo(side * 68f, 0f)
                for (i in 1..74) {
                    val env = sin(i / 74f * PI.toFloat())
                    val amp = 26f * env * (if (active) 1f else 0.68f)
                    lineTo(side * (68f + i), inverse * amp * sin(i * 0.17f - cycle * 2f))
                }
            }
            drawPath(
                wave,
                if (inverse == 1f) accent else ink.copy(alpha = 0.36f),
                style = strokeStyle(2.8f),
            )
        }
    }
}

private fun DrawScope.drawLevel(travel: Float, active: Boolean, accent: Color, ink: Color) {
    val lean = if (active) 0f else 1f - easeInOut((travel * 1.9f).coerceIn(0f, 1f))
    for (side in floatArrayOf(-1f, 1f)) {
        for (i in 0 until 6) {
            val x = side * (75f + 11f * i)
            drawLine(
                ink.copy(alpha = 0.55f),
                Offset(x, 0f),
                Offset(x + 5f * side, 0f),
                strokeWidth = 2f,
                cap = StrokeCap.Round,
            )
        }
    }
    withTransform({ rotate(degrees = (-0.32f * lean * 180f / PI).toFloat(), pivot = Offset.Zero) }) {
        drawHead(ink, accent)
        drawLine(accent.copy(alpha = 0.55f), Offset(-32f, 0f), Offset(32f, 0f), strokeWidth = 2.5f, cap = StrokeCap.Round)
        for (side in floatArrayOf(-1f, 1f)) {
            drawCircle(
                color = accent.copy(alpha = (0.75f - 0.48f * lean).coerceIn(0f, 1f)),
                radius = 17f + 3f * travel,
                center = Offset(side * 50f, 0f),
                style = strokeStyle(2.2f),
            )
        }
    }
}

internal enum class MobilityPhase { Preview, Ready, Move, Hold, Reset }

@Composable internal fun NeckExerciseIllustration(cue: NeckCue?, elapsedMs: () -> Long) {
    val animate = ValueAnimator.areAnimatorsEnabled()
    TaskCanvas(160.dp) { accent, ink ->
        val direction = cue?.direction
        val sign = if (direction == MobilityDirection.TiltLeft || direction == MobilityDirection.TurnLeft) -1f else 1f
        val turning = direction == MobilityDirection.TurnLeft || direction == MobilityDirection.TurnRight
        val fraction = when (cue?.phase) {
            MobilityPhase.Move -> if (animate) easeInOut(cue.fraction(elapsedMs())) else 1f
            MobilityPhase.Reset -> if (animate) easeInOut(cue.fraction(elapsedMs())) else 0f
            MobilityPhase.Hold -> 1f
            else -> 0f
        }
        // The shoulders stay level as the head pivots at the base of the neck.
        val shoulder = Path().apply {
            moveTo(23f, 38f)
            lineTo(23f, 49f)
            cubicTo(23f, 66f, 87f, 56f, 98f, 82f)
        }
        for (side in floatArrayOf(-1f, 1f)) {
            scale(side, 1f, Offset.Zero) { drawPath(shoulder, ink, style = strokeStyle(3.4f)) }
        }
        translate(0f, -16f) {
            rotate(if (turning) 0f else sign * 19f * fraction, Offset(0f, 68f)) {
                val yaw = if (turning) sign * 0.75f * fraction else 0f
                drawHead(ink, accent, yaw, axis = true)
            }
        }
        if (cue?.phase == MobilityPhase.Move) {
            scale(sign, 1f, Offset.Zero) {
                if (turning) {
                    drawCurvedArrow(Rect(-112f, -66f, 112f, 49f), 1.20f, -0.90f - 0.35f * fraction, accent)
                } else {
                    drawCurvedArrow(Rect(center = Offset(0f, 7f), radius = 94f), -1.32f, .72f + .30f * fraction, accent)
                }
            }
        }
    }
}

@Composable internal fun MobilityIllustration(direction: MobilityDirection, phase: MobilityPhase, height: Dp) {
    val duration = when (phase) {
        MobilityPhase.Preview -> 2_300L
        MobilityPhase.Move -> mobilityMotionMillis
        MobilityPhase.Reset -> mobilityResetMillis
        MobilityPhase.Ready, MobilityPhase.Hold -> 0L
    }
    val motion = if (duration > 0 && ValueAnimator.areAnimatorsEnabled()) {
        val progress = remember(direction, phase) { mutableFloatStateOf(0f) }
        LaunchedEffect(progress) {
            // The earbud's measurement window follows elapsed time regardless of animator scale.
            val start = withFrameMillis { it }
            do {
                val elapsed = withFrameMillis { it - start }
                progress.floatValue = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
            } while (elapsed < duration)
        }
        progress
    } else null
    TaskCanvas(height) { accent, ink ->
        val example = when (direction) {
            MobilityDirection.Forward, MobilityDirection.Backward -> 33f
            MobilityDirection.TiltLeft, MobilityDirection.TiltRight -> 26f
            MobilityDirection.TurnLeft, MobilityDirection.TurnRight -> 55f
        }
        val t = motion?.floatValue ?: 1f
        val travel = when (phase) {
            MobilityPhase.Preview -> .5f - .5f * cos((motion?.floatValue ?: .5f) * 2f * PI.toFloat())
            MobilityPhase.Ready -> 0f
            MobilityPhase.Move -> easeInOut(t)
            MobilityPhase.Hold -> 1f
            MobilityPhase.Reset -> 1f - easeInOut(t)
        }
        val showArrow = phase == MobilityPhase.Preview || (phase == MobilityPhase.Move && t < 1f)
        drawMobility(direction.step, example * travel, travel, accent, ink, showArrow)
    }
}

private fun DrawScope.drawMobility(step: Int, degrees: Float, travel: Float, accent: Color, ink: Color, showArrow: Boolean) {
    val sign = if (step == 1 || step == 3 || step == 5) -1f else 1f
    if (step == 1 || step == 2) {
        withTransform({
            translate(-15f, 0f)
            rotate(degrees = sign * degrees, pivot = Offset.Zero)
        }) {
            val profile = Path().apply {
                moveTo(-18f, 29f)
                cubicTo(-73f, -6f, -45f, -62f, 1f, -57f)
                quadraticTo(43f, -54f, 43f, -17f)
                lineTo(53f, 5f)
                quadraticTo(55f, 11f, 44f, 11f)
                lineTo(39f, 37f)
                quadraticTo(36f, 50f, 21f, 46f)
                close()
            }
            drawPath(profile, ink.copy(alpha = 0.055f))
            drawPath(profile, ink, style = strokeStyle(3.4f))
            drawBud(at = Offset(-8f, 0f), side = -1f, color = accent, tiltRad = 0.25f)
        }
        if (showArrow) drawCurvedArrow(
            Rect(center = Offset.Zero, radius = 84f),
            startRad = -sign * 0.57f,
            sweepRad = sign * (1f + travel * 0.32f),
            accent = accent,
        )
    } else {
        withTransform({ scale(scaleX = sign, scaleY = 1f, pivot = Offset.Zero) }) {
            if (step == 3 || step == 4) {
                withTransform({ rotate(degrees = degrees, pivot = Offset.Zero) }) {
                    drawHead(ink, accent)
                }
                if (showArrow) drawCurvedArrow(
                    Rect(center = Offset.Zero, radius = 84f),
                    startRad = -1.37f,
                    sweepRad = 0.89f + travel * 0.25f,
                    accent = accent,
                )
            } else {
                drawHead(ink, accent, yaw = degrees * PI.toFloat() / 180f, axis = true)
                if (showArrow) drawCurvedArrow(
                    Rect(left = -102f, top = 15f - 63f, right = 102f, bottom = 15f + 63f),
                    startRad = 1.98f,
                    sweepRad = -1.4f - 0.28f * travel,
                    accent = accent,
                )
            }
        }
    }
}

/**
 * Port of OPods's 4-mode Golden Sound vector illustration (`Hero`, `Prepare`, `Scan`, `Tone`).
 */
@Composable internal fun GoldenIllustration(
    mode: GoldenVisualMode,
    active: Boolean = true,
    leftWorn: Boolean = true,
    rightWorn: Boolean = true,
    activeSide: Int = 1,
    bandIndex: Int = 2,
    loudness: Float = 0.4f,
    height: Dp = 166.dp,
    modifier: Modifier = Modifier,
) {
    val primary = colors.primary
    val dark = colors.surface.luminance() < 0.35f
    val gold = if (dark) Color(0xFFE6B44C) else Color(0xFFC48212)
    val ink = if (dark) Color(0xFFC7DCDA) else Color(0xFF36535A)
    val animation = animatedPhase(durationMs = 3600, label = "GoldenIllustration_${mode.name}")
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(20.dp))
            .background(gold.copy(alpha = if (dark) 0.08f else 0.06f)),
    ) {
        val phase = animation?.value ?: 0.25f
        val cycle = phase * (PI * 2.0).toFloat()
        val s = min(size.width / 320f, size.height / 194f)
        withTransform({
            translate(size.width / 2f, size.height / 2f)
            scale(s, s, Offset.Zero)
        }) {
            when (mode) {
                GoldenVisualMode.Hero -> drawGoldenHero(phase, cycle, primary, gold)
                GoldenVisualMode.Prepare -> drawGoldenPrepare(phase, cycle, leftWorn, rightWorn, primary, gold, ink)
                GoldenVisualMode.Scan -> drawGoldenScan(phase, cycle, active, primary, gold, ink)
                GoldenVisualMode.Tone -> drawGoldenTone(phase, cycle, active, activeSide, bandIndex, loudness, primary, gold, ink)
            }
        }
    }
}

private fun DrawScope.drawGoldenHero(phase: Float, cycle: Float, primary: Color, gold: Color) {
    val pulse = 0.5f + 0.5f * sin(cycle)
    repeat(3) { i ->
        val t = (phase + i / 3f) % 1f
        val r = 34f + t * 52f
        val a = sin(t * PI.toFloat()) * 0.22f
        drawCircle(gold.copy(alpha = a), r, Offset.Zero, style = strokeStyle(2.2f))
    }
    repeat(2) { layer ->
        val color = if (layer == 0) primary else gold
        val freq = if (layer == 0) 2.4f else 3.6f
        val amp = (if (layer == 0) 18f else 12f) * (0.86f + 0.14f * pulse)
        val shift = if (layer == 0) cycle * 2f else -cycle * 2f + 1.2f
        val path = Path()
        for (i in 0..48) {
            val u = i / 48f
            val x = -66f + u * 132f
            val env = sin(u * PI.toFloat())
            val y = sin(u * PI.toFloat() * freq + shift) * amp * env
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color.copy(alpha = 0.78f), style = strokeStyle(3f))
    }
    val lift = sin(cycle) * 3.5f
    drawBud(Offset(-98f, -4f + lift), -1f, primary, scaleFactor = 2.05f, tiltRad = -0.18f)
    drawBud(Offset(98f, -4f - lift), 1f, gold, scaleFactor = 2.05f, tiltRad = -0.18f)
}

private fun DrawScope.drawGoldenPrepare(
    phase: Float,
    cycle: Float,
    leftWorn: Boolean,
    rightWorn: Boolean,
    primary: Color,
    gold: Color,
    ink: Color,
) {
    drawHead(ink, primary, buds = false)
    val travel = 0.5f - 0.5f * cos(cycle)
    val seat = easeInOut((travel * 1.25f).coerceIn(0f, 1f))
    for (side in floatArrayOf(-1f, 1f)) {
        val worn = if (side < 0f) leftWorn else rightWorn
        val color = if (side < 0f) primary else gold
        val targetX = if (worn) 50f else (96f - 40f * seat)
        withTransform({ scale(scaleX = side, scaleY = 1f, pivot = Offset.Zero) }) {
            if (worn) {
                val ring = (phase * 2f) % 1f
                drawCircle(
                    color.copy(alpha = (1f - ring) * 0.45f),
                    15f + 18f * ring,
                    Offset(50f, 0f),
                    style = strokeStyle(2.3f),
                )
            }
            drawBud(
                at = Offset(targetX, 0f),
                side = 1f,
                color = color,
                scaleFactor = if (worn) 1.08f else 1.25f - 0.17f * seat,
                tiltRad = if (worn) 0.14f else -0.18f + 0.32f * seat,
                outlineOnly = !worn,
            )
        }
    }
}

private fun DrawScope.drawGoldenScan(
    phase: Float,
    cycle: Float,
    active: Boolean,
    primary: Color,
    gold: Color,
    ink: Color,
) {
    drawHead(ink, primary, buds = false)
    val sweep = Path()
    for (i in 0..36) {
        val u = i / 36f
        val x = -34f + u * 68f
        val env = sin(u * PI.toFloat())
        val y = sin(u * PI.toFloat() * 4f - cycle * 3f) * 14f * env +
            sin(u * PI.toFloat() * 7f + cycle * 2f) * 5f * env
        if (i == 0) sweep.moveTo(x, y) else sweep.lineTo(x, y)
    }
    drawPath(sweep, gold.copy(alpha = if (active) 0.85f else 0.35f), style = strokeStyle(2.6f))
    for (side in floatArrayOf(-1f, 1f)) {
        val color = if (side < 0f) primary else gold
        withTransform({ scale(scaleX = side, scaleY = 1f, pivot = Offset.Zero) }) {
            repeat(3) { i ->
                val t = (phase * (if (active) 2.5f else 1f) + i / 3f) % 1f
                val alpha = sin(t * PI.toFloat()) * (if (active) 0.82f else 0.25f)
                val rOut = 14f + 42f * t
                drawArc(
                    color.copy(alpha = alpha),
                    startAngle = (-0.95f * 180f / PI).toFloat(),
                    sweepAngle = (1.9f * 180f / PI).toFloat(),
                    useCenter = false,
                    topLeft = Offset(50f - rOut, -rOut),
                    size = Size(rOut * 2f, rOut * 2f),
                    style = strokeStyle(2.6f),
                )
                val rIn = 10f + 24f * t
                drawArc(
                    color.copy(alpha = alpha * 0.85f),
                    startAngle = ((PI.toFloat() - 0.85f) * 180f / PI).toFloat(),
                    sweepAngle = (1.7f * 180f / PI).toFloat(),
                    useCenter = false,
                    topLeft = Offset(48f - rIn, -rIn),
                    size = Size(rIn * 2f, rIn * 2f),
                    style = strokeStyle(2.2f),
                )
            }
            drawBud(Offset(50f, 0f), 1f, color, scaleFactor = 1.08f, tiltRad = 0.14f)
        }
    }
}

private fun DrawScope.drawGoldenTone(
    phase: Float,
    cycle: Float,
    active: Boolean,
    activeSide: Int,
    bandIndex: Int,
    loudness: Float,
    primary: Color,
    gold: Color,
    ink: Color,
) {
    drawHead(ink, primary, buds = false)
    val isLeft = activeSide == 1
    val activeColor = if (isLeft) primary else gold
    val loud = loudness.coerceIn(0f, 1f)
    val freqSpeed = 1.6f + bandIndex * 0.55f
    val maxReach = 24f + loud * 54f
    val arcCount = if (bandIndex >= 4) 4 else 3
    for (side in floatArrayOf(-1f, 1f)) {
        val isSelected = (side < 0f && isLeft) || (side > 0f && !isLeft)
        val color = if (side < 0f) primary else gold
        withTransform({ scale(scaleX = side, scaleY = 1f, pivot = Offset.Zero) }) {
            if (isSelected) {
                val glow = 0.5f + 0.5f * sin(cycle * 2f)
                drawCircle(
                    activeColor.copy(alpha = if (active) 0.16f else 0.08f),
                    19f + glow * 6f,
                    Offset(50f, 0f),
                )
                if (active) {
                    repeat(arcCount) { i ->
                        val t = (phase * freqSpeed + i / arcCount.toFloat()) % 1f
                        val r = 16f + maxReach * t
                        val alpha = (sin(t * PI.toFloat()) * (0.35f + 0.6f * loud)).coerceIn(0f, 1f)
                        drawArc(
                            activeColor.copy(alpha = alpha),
                            startAngle = (-1.05f * 180f / PI).toFloat(),
                            sweepAngle = (2.1f * 180f / PI).toFloat(),
                            useCenter = false,
                            topLeft = Offset(50f - r, -r),
                            size = Size(r * 2f, r * 2f),
                            style = strokeStyle(2.2f + loud * 1.4f),
                        )
                    }
                    val innerPath = Path()
                    val cycles = 2f + bandIndex * 0.8f
                    val innerAmp = 4f + loud * 9f
                    for (i in 0..24) {
                        val u = i / 24f
                        val x = 44f - u * 40f
                        val env = sin(u * PI.toFloat())
                        val y = sin(u * PI.toFloat() * cycles - cycle * freqSpeed * 1.5f) * innerAmp * env
                        if (i == 0) innerPath.moveTo(x, y) else innerPath.lineTo(x, y)
                    }
                    drawPath(innerPath, activeColor.copy(alpha = 0.72f), style = strokeStyle(2.3f))
                } else {
                    drawCircle(activeColor.copy(alpha = 0.25f), 24f, Offset(50f, 0f), style = strokeStyle(2f))
                }
            }
            drawBud(
                at = Offset(50f, 0f),
                side = 1f,
                color = if (isSelected) color else ink.copy(alpha = 0.34f),
                scaleFactor = if (isSelected) 1.15f else 0.94f,
                tiltRad = 0.14f,
                outlineOnly = !isSelected,
            )
        }
    }
}
