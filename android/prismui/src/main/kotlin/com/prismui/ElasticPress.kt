package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringValue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

internal const val PRESS_GROWTH = 1.0 / 8
internal const val MAX_PRESS_GROWTH = 16.0
internal const val LIFT_SNAP = 0.975
internal const val HOVER_SWELL = 0.4
internal const val PULL_LIMIT = 7.0 / 32
internal const val PULL_STRETCH = 0.5

internal val trackSpring = SpringDescription.withDurationAndBounce(120)
internal val pressSpring = SpringDescription.withDampingRatio(mass = 1.0, stiffness = 311.0, ratio = 0.593)
internal val settleSpring = SpringDescription.withDurationAndBounce(500, bounce = 0.32)

internal fun rubberBand(overshoot: Double, limit: Double): Double {
    val pull = 1 - 1 / (abs(overshoot) * 0.55 / limit + 1)
    return limit * pull * sign(overshoot)
}

/** Drives an [ElasticPress] with a press it does not hear, at window positions (px). */
interface ElasticPressHandle {
    fun press(position: Offset)
    fun drag(position: Offset)
    fun release()
    fun hover(entered: Boolean)
}

val LocalElasticPress = compositionLocalOf<ElasticPressHandle?> { null }

object ElasticPressDefaults {
    /** How far a full press scales a panel whose longest side is [side] (dp). */
    fun growthOf(side: Double, maxGrowth: Double = MAX_PRESS_GROWTH): Double = min(PRESS_GROWTH * 2, maxGrowth / side)
}

@Stable
/** How far a press (never a hover) swells an [ElasticPress]. */
interface ElasticPressLift {
    val liftValue: Double
}

private class ElasticState(scope: kotlinx.coroutines.CoroutineScope) : ElasticPressHandle, ElasticPressLift {
    override val liftValue: Double get() = lift.value
    val lift = SpringValue(scope, 0.0)
    val hoverS = SpringValue(scope, 0.0)
    val pullX = SpringValue(scope, 0.0)
    val pullY = SpringValue(scope, 0.0)
    var pointer: Long? = null
    var hovers = 0
    var origin = Offset.Zero
    var releasing = false
    var enabled = true
    var pullPastEdges = false
    var maxPull: Double? = null
    var density = 1f
    var coords: LayoutCoordinates? = null
    var panelOf: ((Size) -> Rect)? = null

    init { lift.addListener { settle() } }

    fun panel(): Rect {
        val s = coords?.size ?: return Rect.Zero
        val size = Size(s.width / density, s.height / density)
        return panelOf?.invoke(size) ?: Rect(Offset.Zero, size)
    }

    fun swell(o: Offset) { origin = o; releasing = false; lift.springTo(1.0, pressSpring) }

    fun pullToward(position: Offset) {
        val panel = panel()
        val limit = maxPull ?: (panel.minDimension * PULL_LIMIT)
        val pull = if (pullPastEdges) {
            position - Offset(position.x.coerceIn(panel.left, panel.right), position.y.coerceIn(panel.top, panel.bottom))
        } else position - origin
        pullX.springTo(rubberBand(pull.x.toDouble(), limit), trackSpring)
        pullY.springTo(rubberBand(pull.y.toDouble(), limit), trackSpring)
    }

    fun releaseNow() {
        pointer = null
        pullX.springTo(0.0, pressSpring)
        pullY.springTo(0.0, pressSpring)
        releasing = true
        settle()
    }

    // A tap lets go before the swell has risen; it rises all the way first.
    fun settle() {
        if (!releasing || lift.value < LIFT_SNAP) return
        releasing = false
        lift.springTo(0.0, pressSpring)
    }

    private fun local(p: Offset): Offset {
        val c = coords ?: return Offset.Zero
        val l = c.windowToLocal(p)
        return Offset(l.x / density, l.y / density)
    }

    override fun press(position: Offset) { if (enabled) swell(local(position)) }
    override fun drag(position: Offset) = pullToward(local(position))
    override fun release() = releaseNow()
    override fun hover(entered: Boolean) {
        hovers = max(0, hovers + if (entered) 1 else -1)
        hoverS.springTo(if (enabled && hovers > 0) HOVER_SWELL else 0.0, settleSpring)
    }

    fun dispose() { lift.dispose(); hoverS.dispose(); pullX.dispose(); pullY.dispose() }
}

/**
 * Grows under a press and stretches after a dragging finger, springing back
 * on release. The press only paints: layout and hit testing see it at rest.
 */
@Composable
fun ElasticPress(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pullPastEdges: Boolean = false,
    maxGrowth: Double = MAX_PRESS_GROWTH,
    maxPull: Double? = null,
    /** Where the pressed panel lies in this box (dp), when the box is larger. */
    panelOf: ((Size) -> Rect)? = null,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val st = remember { ElasticState(scope) }
    DisposableEffect(Unit) { onDispose { st.dispose() } }
    st.enabled = enabled
    st.pullPastEdges = pullPastEdges
    st.maxPull = maxPull
    st.panelOf = panelOf
    val pointerModifier = Modifier.pointerInput(Unit) {
        st.density = density
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                for (c in e.changes) {
                    val pos = Offset(c.position.x / density, c.position.y / density)
                    when {
                        c.pressed && !c.previousPressed -> {
                            if (st.enabled && st.pointer == null && e.type == PointerEventType.Press) {
                                st.pointer = c.id.value
                                st.swell(pos)
                            }
                        }
                        c.pressed && c.id.value == st.pointer -> st.pullToward(pos)
                        !c.pressed && c.previousPressed && c.id.value == st.pointer -> st.releaseNow()
                    }
                }
            }
        }
    }
    CompositionLocalProvider(LocalElasticPress provides st) {
        ExactBox(
            modifier
                .onGloballyPositioned { st.coords = it }
                .then(pointerModifier)
                .graphicsLayer {
                    st.density = density
                    val l = st.lift.value
                    val lift = l + (1 - l) * st.hoverS.value
                    val pull = Offset(st.pullX.value.toFloat(), st.pullY.value.toFloat())
                    if (lift == 0.0 && pull == Offset.Zero) {
                        scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f
                        return@graphicsLayer
                    }
                    val panel = st.panel()
                    if (panel.width <= 0f || panel.height <= 0f) return@graphicsLayer
                    val swell = 1 + lift * ElasticPressDefaults.growthOf(max(panel.width, panel.height).toDouble(), maxGrowth)
                    val sx = (swell * (1 + abs(pull.x) / panel.width * PULL_STRETCH)).toFloat()
                    val sy = (swell * (1 + abs(pull.y) / panel.height * PULL_STRETCH)).toFloat()
                    val box = size
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = sx; scaleY = sy
                    translationX = (panel.center.x * (1 - sx) + pull.x) * density
                    translationY = (panel.center.y * (1 - sy) + pull.y) * density
                    @Suppress("UNUSED_VARIABLE") val unused = box
                }
        ) { content() }
    }
}

/** Lifts the [ElasticPress] around the content part way while a pointer hovers. */
@Composable
fun ElasticHover(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val handle = LocalElasticPress.current
    var entered by remember { mutableStateOf(false) }
    DisposableEffect(handle) { onDispose { if (entered) handle?.hover(false) } }
    ExactBox(
        modifier.pointerInput(handle) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Main)
                    if (e.type == PointerEventType.Enter && !entered) { entered = true; handle?.hover(true) }
                    if (e.type == PointerEventType.Exit && entered) { entered = false; handle?.hover(false) }
                }
            }
        }
    ) { content() }
}

/** Leaves a press on the button inside to [ElasticPress]. */
@Composable
fun ElasticButton(modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    val unlit = ButtonStyle(pressLook = PressLook.None)
    ElasticPress(modifier, enabled = enabled) {
        MergeButtonTheme(ButtonThemeData(icon = unlit, text = unlit, filled = unlit, outlined = unlit), content)
    }
}
