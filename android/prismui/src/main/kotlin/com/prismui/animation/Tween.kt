package com.prismui.animation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

private class TweenHolder(val controller: AnimationController, var begin: Double, var end: Double)

/**
 * Flutter's TweenAnimationBuilder<double>: eases from where it is to each new
 * [target] over [durationMillis] along [curve]. The first value shows at once.
 */
@Composable
fun animateTween(target: Double, durationMillis: Long, curve: Curve = Curves.linear): State<Double> {
    val scope = rememberCoroutineScope()
    val h = remember { TweenHolder(AnimationController(scope, 1.0, durationMillis), target, target) }
    DisposableEffect(Unit) { onDispose { h.controller.dispose() } }
    h.controller.durationMillis = durationMillis
    if (h.end != target) {
        val t = h.controller.value
        val current = if (t == 1.0) h.end else h.begin + (h.end - h.begin) * curve.transform(t)
        h.begin = current
        h.end = target
        h.controller.forward(from = 0.0)
    }
    return remember(curve) {
        derivedStateOf {
            val t = h.controller.value
            if (t >= 1.0) h.end else h.begin + (h.end - h.begin) * curve.transform(t)
        }
    }
}

private class ColorTweenHolder(val controller: AnimationController, var begin: Color, var end: Color)

/** Flutter's TweenAnimationBuilder with a ColorTween. */
@Composable
fun animateColorTween(target: Color, durationMillis: Long, curve: Curve = Curves.linear): State<Color> {
    val scope = rememberCoroutineScope()
    val h = remember { ColorTweenHolder(AnimationController(scope, 1.0, durationMillis), target, target) }
    DisposableEffect(Unit) { onDispose { h.controller.dispose() } }
    h.controller.durationMillis = durationMillis
    if (h.end != target) {
        val t = h.controller.value.toFloat()
        val current = if (t == 1f) h.end else lerp(h.begin, h.end, curve.transform(t.toDouble()).toFloat())
        h.begin = current
        h.end = target
        h.controller.forward(from = 0.0)
    }
    return remember(curve) {
        derivedStateOf {
            val t = h.controller.value
            if (t >= 1.0) h.end else lerp(h.begin, h.end, curve.transform(t).toFloat())
        }
    }
}
