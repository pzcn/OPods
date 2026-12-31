package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.prismui.animation.DoubleAnimation

private class SwitcherPage(
    val key: Any?,
    val primary: AnimationController,
    val secondary: AnimationController,
    var content: @Composable () -> Unit,
)

/**
 * The animations package's PageTransitionSwitcher: a new [targetKey] runs
 * the new page's primary animation in and the old page's secondary one
 * (or, [reverse]d, the old page's primary out and the new one's secondary).
 */
@Composable
fun PageTransitionSwitcher(
    targetKey: Any?,
    modifier: Modifier = Modifier,
    durationMillis: Long = 300L,
    reverse: Boolean = false,
    alignment: Alignment = Alignment.Center,
    transition: @Composable (primary: DoubleAnimation, secondary: DoubleAnimation, content: @Composable () -> Unit) -> Unit,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val entries = remember { mutableStateListOf<SwitcherPage>() }
    val current = remember { arrayOfNulls<SwitcherPage>(1) }

    fun newEntry(animate: Boolean): SwitcherPage {
        val primary = AnimationController(scope, 0.0, durationMillis)
        val secondary = AnimationController(scope, 0.0, durationMillis)
        if (animate) {
            if (reverse) {
                primary.value = 1.0
                secondary.value = 1.0
                secondary.reverse()
            } else {
                primary.forward()
            }
        } else {
            primary.value = 1.0
        }
        val entry = SwitcherPage(targetKey, primary, secondary, content)
        secondary.addStatusListener { s ->
            if (s == AnimationStatus.Completed) { entries.remove(entry); primary.dispose(); secondary.dispose() }
        }
        primary.addStatusListener { s ->
            if (s == AnimationStatus.Dismissed) { entries.remove(entry); primary.dispose(); secondary.dispose() }
        }
        return entry
    }

    val cur = current[0]
    if (cur == null) {
        val e = newEntry(animate = false)
        current[0] = e
        entries.add(e)
    } else if (cur.key != targetKey) {
        if (reverse) cur.primary.reverse() else cur.secondary.forward()
        val e = newEntry(animate = true)
        current[0] = e
        // Reversed, the new page goes under the old one.
        if (reverse && entries.isNotEmpty()) entries.add(entries.size - 1, e) else entries.add(e)
    } else {
        cur.content = content
    }
    DisposableEffect(Unit) { onDispose { entries.forEach { it.primary.dispose(); it.secondary.dispose() } } }
    ExactBox(modifier, propagateMinConstraints = false) {
        for (e in entries.toList()) key(e) {
            ExactAlignedLayer(alignment) { transition(e.primary, e.secondary, if (e === current[0]) content else e.content) }
        }
    }
}

@Composable
private fun ExactAlignedLayer(alignment: Alignment, content: @Composable () -> Unit) =
    ExactAlign(alignment = alignment) { content() }

/** The animations package's FadeThroughTransition. */
@Composable
fun FadeThroughTransition(animation: DoubleAnimation, secondaryAnimation: DoubleAnimation, content: @Composable () -> Unit) {
    ZoomedFadeInFadeOut(animation) {
        ZoomedFadeInFadeOut(ReverseAnimation(secondaryAnimation)) { content() }
    }
}

/** Flutter's ReverseAnimation. */
class ReverseAnimation(val parent: DoubleAnimation) : DoubleAnimation {
    override val value: Double get() = 1.0 - parent.value
    override val status: AnimationStatus
        get() = when (parent.status) {
            AnimationStatus.Forward -> AnimationStatus.Reverse
            AnimationStatus.Reverse -> AnimationStatus.Forward
            AnimationStatus.Completed -> AnimationStatus.Dismissed
            AnimationStatus.Dismissed -> AnimationStatus.Completed
        }
}

/**
 * Flutter's DualTransitionBuilder: the forward builder runs while the
 * animation goes forward (or rests dismissed), the reverse one while it goes
 * back (or rests complete); a turn mid-way keeps the effective direction.
 */
@Composable
private fun ZoomedFadeInFadeOut(animation: DoubleAnimation, content: @Composable () -> Unit) {
    val last = remember { arrayOf(animation.status) }
    val current = animation.status
    val effective = when (current) {
        AnimationStatus.Dismissed, AnimationStatus.Completed -> current
        AnimationStatus.Forward -> if (last[0] == AnimationStatus.Reverse) last[0] else current
        AnimationStatus.Reverse -> if (last[0] == AnimationStatus.Forward) last[0] else current
    }
    last[0] = effective
    val forwardPhase = effective == AnimationStatus.Dismissed || effective == AnimationStatus.Forward
    ExactBox(
        Modifier.graphicsLayer {
            if (forwardPhase) {
                // _ZoomedFadeIn on the animation; _FadeOut on a dismissed one is opaque.
                val t = animation.value
                alpha = sequence(t, 0.0, 0.0, 1.0).toFloat().coerceIn(0f, 1f)
                val s = sequence(t, 0.92, 0.92, 1.0).toFloat()
                scaleX = s; scaleY = s
            } else {
                // _ZoomedFadeIn on a complete one is still; _FadeOut on the reversed animation.
                val t = 1 - animation.value
                alpha = fadeOut(t).toFloat().coerceIn(0f, 1f)
                scaleX = 1f; scaleY = 1f
            }
        },
    ) { content() }
}

private val inCurve = Cubic(0.0, 0.0, 0.2, 1.0)
private val outCurve = Cubic(0.4, 0.0, 1.0, 1.0)

/** TweenSequence: constant [hold] for 6/20, then [from]→[to] on the in curve for 14/20. */
private fun sequence(t: Double, hold: Double, from: Double, to: Double): Double {
    val split = 6.0 / 20.0
    if (t < split) return hold
    if (t >= 1.0) return to
    val u = (t - split) / (1 - split)
    return from + (to - from) * inCurve.transform(u)
}

/** 1→0 on the out curve over the first 6/20, then 0. */
private fun fadeOut(t: Double): Double {
    val split = 6.0 / 20.0
    if (t >= split) return 0.0
    return 1.0 - outCurve.transform(t / split)
}

/** Fades through to a new [targetKey]'s content, the old one out first. */
@Composable
fun FadeThroughBox(
    targetKey: Any?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.CenterStart,
    content: @Composable () -> Unit,
) {
    // Container(alignment) takes all the room it is given, when bounded.
    ExpandIfBounded(modifier) {
        PageTransitionSwitcher(
            targetKey = targetKey,
            durationMillis = motionDuration(commonDuration),
            alignment = alignment,
            transition = { a, s, c -> FadeThroughTransition(a, s, c) },
            content = content,
        )
    }
}

@Composable
private fun ExpandIfBounded(modifier: Modifier, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    androidx.compose.ui.layout.Layout(content, modifier.exactSize(exact)) { ms, c ->
        val ec = ExactConstraints.take(c)
        val w = if (ec.maxWidth.isFinite()) ec.maxWidth else -1f
        val h = if (ec.maxHeight.isFinite()) ec.maxHeight else -1f
        val p = ms.first().measureExact(ExactConstraints(if (w >= 0) w else 0f, if (w >= 0) w else Float.POSITIVE_INFINITY, if (h >= 0) h else 0f, if (h >= 0) h else Float.POSITIVE_INFINITY))
        val ew = if (w >= 0) w else p.exactWidth(p.width)
        val eh = if (h >= 0) h else p.exactHeight(p.height)
        exact.width = ew
        exact.height = eh
        layout(kotlin.math.round(ew).toInt(), kotlin.math.round(eh).toInt()) { p.place(0, 0) }
    }
}
