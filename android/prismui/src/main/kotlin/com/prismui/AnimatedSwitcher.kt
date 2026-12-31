package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.Cubic
import com.prismui.animation.Curve
import com.prismui.animation.CurvedAnimation
import com.prismui.animation.Curves
import com.prismui.animation.DoubleAnimation
import com.prismui.animation.Easings
import com.prismui.animation.Interval
import com.prismui.animation.Linear

private class SwitcherEntry(val key: Any?, val controller: AnimationController, val animation: DoubleAnimation, val content: @Composable () -> Unit)

/**
 * Flutter's AnimatedSwitcher: when [targetKey] changes, the new child runs its
 * transition in while the old ones run theirs out. The transition gets an
 * animation that goes 0→1 entering and 1→0 leaving.
 */
@Composable
fun AnimatedSwitcher(
    targetKey: Any?,
    durationMillis: Long,
    modifier: Modifier = Modifier,
    reverseDurationMillis: Long? = null,
    switchInCurve: Curve = Linear,
    switchOutCurve: Curve = Linear,
    alignment: Alignment = Alignment.Center,
    transition: @Composable (animation: DoubleAnimation, content: @Composable () -> Unit) -> Unit = { a, c -> FadeTransition(a, content = c) },
    /** A layoutBuilder that stacks the live child under the leaving ones. */
    liveBelow: (key: Any?) -> Boolean = { false },
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val entries = remember { mutableStateListOf<SwitcherEntry>() }
    val current = entries.lastOrNull()
    if (current == null || current.key != targetKey) {
        val first = current == null
        val controller = AnimationController(scope, if (first) 1.0 else 0.0, durationMillis, reverseDurationMillis)
        val anim = CurvedAnimation(controller, switchInCurve, switchOutCurve)
        val entry = SwitcherEntry(targetKey, controller, anim, content)
        current?.controller?.reverse()
        entries.add(entry)
        if (!first) controller.forward()
        controller.addStatusListener { s ->
            if (s == AnimationStatus.Dismissed && entries.lastOrNull() !== entry) {
                entries.remove(entry)
                controller.dispose()
            }
        }
        // Earlier outgoing entries keep reversing.
    }
    // The live child takes the latest content lambda.
    val live = entries.last()
    val liveContent = content
    Box(modifier, contentAlignment = alignment, propagateMinConstraints = false) {
        val list = entries.toList()
        val ordered = if (liveBelow(live.key)) listOf(live) + (list - live) else list
        for (e in ordered) {
            key(e) {
                transition(e.animation, if (e === live) liveContent else e.content)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { entries.forEach { it.controller.dispose() } } }
}

@Composable
fun FadeTransition(opacity: DoubleAnimation, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    ExactBox(modifier.graphicsLayer { alpha = opacity.value.toFloat().coerceIn(0f, 1f) }) { content() }
}

@Composable
fun ScaleTransition(scale: () -> Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    ExactBox(modifier.graphicsLayer { val s = scale(); scaleX = s; scaleY = s }) { content() }
}

/** Cross-fades a change of child; the key decides what counts as a change. */
@Composable
fun FadeBox(targetKey: Any?, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center, content: @Composable () -> Unit) {
    AnimatedSwitcher(
        targetKey = targetKey,
        durationMillis = motionDuration(commonDuration),
        modifier = modifier,
        switchInCurve = Curves.easeOut,
        switchOutCurve = Curves.easeIn,
        alignment = alignment,
        transition = { a, c -> FadeTransition(a, content = c) },
        content = content,
    )
}

@Composable
fun FadeScaleBox(targetKey: Any?, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center, content: @Composable () -> Unit) {
    AnimatedSwitcher(
        targetKey = targetKey,
        durationMillis = commonDuration,
        modifier = modifier,
        switchInCurve = Curves.easeInBack,
        switchOutCurve = Curves.easeOutBack,
        alignment = alignment,
        transition = { a, c ->
            FadeTransition(a) { ScaleTransition({ 0.4f + 0.6f * a.value.toFloat() }) { c() } }
        },
        content = content,
    )
}

private val fadeScaleFade = Interval(0.0, 0.3)
private val fadeScaleScale: Cubic = Easings.legacyDecelerate

@Composable
fun FadeScaleEnterTransition(animation: DoubleAnimation, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    ExactBox(
        modifier.graphicsLayer {
            val t = animation.value
            alpha = fadeScaleFade.transform(t).toFloat()
            val s = (0.7 + 0.3 * fadeScaleScale.transform(t)).toFloat()
            scaleX = s; scaleY = s
        }
    ) { content() }
}

private val fadeSlideFade = Interval(0.0, 0.25)

@Composable
fun FadeSlideEnterTransition(
    animation: DoubleAnimation,
    modifier: Modifier = Modifier,
    distance: Float = 24f,
    horizontal: Boolean = true,
    content: @Composable () -> Unit,
) {
    ExactBox(
        modifier.graphicsLayer {
            val t = animation.value
            alpha = fadeSlideFade.transform(t).toFloat()
            val k = 1 - Easings.emphasizedDecelerate.transform(t).toFloat()
            if (horizontal) translationX = -distance * density * k else translationY = distance * density * k
        }
    ) { content() }
}

/** Fades and scales its child in once, when first shown. */
@Composable
fun FadeScaleEnterBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val disable = LocalDisableAnimations.current
    if (disable) {
        ExactBox(modifier) { content() }
        return
    }
    val scope = rememberCoroutineScope()
    val controller = remember { AnimationController(scope, 0.0, commonDuration) }
    val curve = remember { CurvedAnimation(controller, Curves.easeInOut) }
    LaunchedEffect(Unit) { controller.forward() }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }
    FadeScaleEnterTransition(curve, modifier, content)
}
