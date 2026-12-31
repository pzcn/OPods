package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringSimulation
import com.prismui.navigation.BarItemsMotion
import com.prismui.navigation.CardRoute
import com.prismui.navigation.LocalCardRoute
import com.prismui.navigation.LocalOverlay
import com.prismui.navigation.LocalPageRest
import com.prismui.navigation.OverlayEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * SwiftUI's glass toolbar springs an item in from 1.2 and a blur of 10 a
 * frame after its page first moves. Only ultra glass blurs.
 */
private val presenceSpring = SpringDescription.withDurationAndBounce(416, bounce = 0.25)
private val titleSpring = SpringDescription.withDurationAndBounce(330)
private const val ABSENT_SCALE = 1.2f
private const val ABSENT_BLUR = 10f
private const val SWAPPED_GLYPH_SCALE = 0.2f

/** SwiftUI's swell of a glass container that changes its glyph. */
private val pulseUp = SpringSimulation(SpringDescription.withDurationAndBounce(292, bounce = 0.5), 0.0, 1.0, 0.0)
private val pulseDownAcross = SpringSimulation(SpringDescription.withDurationAndBounce(416, bounce = 0.5), 0.0, 1.0, 0.0)
private val pulseDownDown = SpringSimulation(SpringDescription.withDurationAndBounce(416, bounce = 0.416), 0.0, 1.0, 0.0)
private const val PULSE_ACROSS_LAG = 0.142
private const val PULSE_DOWN_LAG = 0.113
private const val PULSE_SWELL = 0.2
private const val PULSE_LENGTH = 900L

private fun springAt(spring: SpringSimulation, time: Double) = if (time <= 0) 0.0 else spring.x(time)

/** The pulse's scale across and down at [progress] of its 0.9 s. */
private fun pulseAt(progress: Double): Pair<Float, Float> {
    val time = progress * PULSE_LENGTH / 1000.0
    val up = springAt(pulseUp, time)
    return (1 + PULSE_SWELL * (up - springAt(pulseDownAcross, time - PULSE_ACROSS_LAG))).toFloat() to
        (1 + PULSE_SWELL * (up - springAt(pulseDownDown, time - PULSE_DOWN_LAG))).toFloat()
}

/** What a [BarItemPresence] holds. */
enum class BarItemKind {
    /** An item that holds still out of a zoom, springing in and out. */
    Item,

    /** Rests over a zoom out of its page, emptied and fading, as iOS's tab bar. */
    Held,

    /** A title, which slides with its page but fades in place across a zoom. */
    Title,

    /** Glass at a page's foot, riding a push but resting out of a zoom. */
    Foot,
}

/** The presence of the bar item content is in, its glyph swap, and whether its bar shows filled. */
@Stable
class BarItemPresenceScope internal constructor(
    val presence: State<Double>,
    val filled: State<Boolean>,
    internal val item: PresenceItem? = null,
)

val LocalBarItemPresence = compositionLocalOf<BarItemPresenceScope?> { null }

private val restingMotion = BarItemsMotion(lifted = false, moving = false, shown = true, tracking = null)

private fun motionOf(kind: BarItemKind, motion: BarItemsMotion?, covering: Double): BarItemsMotion = when {
    motion == null -> restingMotion
    (kind == BarItemKind.Title || kind == BarItemKind.Foot) && !motion.lifted -> restingMotion
    kind == BarItemKind.Held && motion.lifted ->
        BarItemsMotion(true, false, motion.shown, motion.tracking ?: (if (motion.shown) null else 1 - covering))
    kind == BarItemKind.Held -> restingMotion
    kind == BarItemKind.Title || kind == BarItemKind.Foot -> BarItemsMotion(true, false, motion.shown, motion.tracking)
    else -> motion
}

/** One live bar item: its motions, its glyph, and where it rests, for pairing it with another. */
@Stable
internal class PresenceItem(val kind: BarItemKind, scope: CoroutineScope, initial: Double) {
    val presence = AnimationController(scope, initial, lowerBound = Double.NEGATIVE_INFINITY, upperBound = Double.POSITIVE_INFINITY)
    val swap = AnimationController(scope, 1.0, lowerBound = Double.NEGATIVE_INFINITY, upperBound = Double.POSITIVE_INFINITY)
    val pulse = AnimationController(scope, 0.0, PULSE_LENGTH)
    var target = initial
    var tracking by mutableStateOf(false)
    var route: CardRoute<*>? = null
    var coordinates: LayoutCoordinates? = null
    var restOf: ((LayoutCoordinates) -> Rect?)? = null

    /** The one glyph of the item, which another can swap in place of its own. */
    var glyph: Pair<Any?, @Composable () -> Unit>? = null
    var glyphCount = 0

    /** The glyph of the item it took over from, shrinking away. */
    var swapped by mutableStateOf<(@Composable () -> Unit)?>(null)

    val materializes get() = kind == BarItemKind.Item
    val arriving get() = materializes && target == 1.0 && presence.value <= 0.1 && swapped == null
    val leaving get() = materializes && target == 0.0 && presence.value >= 0.9

    // A layout that has left the tree (its pager page or bar hidden) has no place to draw.
    fun rest(): Rect? = coordinates?.takeIf { it.isAttached }?.let { c -> restOf?.invoke(c) }

    fun sharesSlotWith(other: PresenceItem): Boolean {
        val r = route
        val o = other.route
        if (!other.leaving || r == null || o == null || r === o || r.navigator !== o.navigator) return false
        val a = rest() ?: return false
        val b = other.rest() ?: return false
        return (a.topLeft - b.topLeft).getDistance() < 0.5f && (a.bottomRight - b.bottomRight).getDistance() < 0.5f
    }

    fun takeOver(leaving: PresenceItem) {
        val mine = glyph ?: return
        val theirs = leaving.glyph ?: return
        if (glyphCount != 1 || leaving.glyphCount != 1) return
        val swappedAt = if (leaving.swap.status.isAnimating) leaving.swap.value else null
        val pulsedAt = if (leaving.pulse.status.isAnimating) leaving.pulse.value else null
        leaving.handOver()
        val same = mine.first != null && mine.first == theirs.first
        if (!same) {
            val from = if (swappedAt == null) 0.0 else 1 - swappedAt
            swap.animateWith(SpringSimulation(presenceSpring, from, 1.0, 0.0, snapToEnd = true))
            pulse.forward(from = pulsedAt ?: 0.0)
            swapped = theirs.second
        }
        presence.value = 1.0
    }

    fun handOver() {
        endSwap()
        presence.value = 0.0
    }

    fun endSwap() {
        swap.value = 1.0
        pulse.value = 0.0
        swapped = null
    }

    fun dispose() { presence.dispose(); swap.dispose(); pulse.dispose() }

    companion object {
        val live = LinkedHashSet<PresenceItem>()
        private var pairingScheduled = false

        /** Pairs the items that set off in this frame once both pages' have. */
        fun schedulePairing(scope: CoroutineScope) {
            if (pairingScheduled) return
            pairingScheduled = true
            scope.launch {
                // Once both pages' items have set off in this frame, as Flutter's post-frame callback.
                kotlinx.coroutines.yield()
                kotlinx.coroutines.yield()
                pairingScheduled = false
                for (arriving in live.filter { it.arriving }) {
                    for (leaving in live) {
                        if (arriving.sharesSlotWith(leaving)) { arriving.takeOver(leaving); break }
                    }
                }
            }
        }
    }
}

/**
 * A bar item whose presence follows its page's route: it springs in as the
 * page arrives and out as another covers it. While it moves it is lifted
 * into the app's overlay where it rests, as iOS's stay out of a zoom and hold
 * still in a push; an item arriving where a leaving page's rests takes over
 * from it, swelling and swapping its glyph if the two differ.
 */
@Composable
fun BarItemPresence(kind: BarItemKind = BarItemKind.Item, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val route = LocalCardRoute.current
    val pageRest = LocalPageRest.current
    val overlay = LocalOverlay.current
    val motion = remember(route, kind) {
        derivedStateOf { motionOf(kind, route?.barItems(), route?.secondaryAnimation?.value ?: 0.0) }
    }
    val item = remember(kind) {
        val now = motion.value
        PresenceItem(kind, scope, if (now.shown && !now.lifted) 1.0 else 0.0)
    }
    item.route = route
    item.restOf = { c -> pageRest?.restInWindow(c) ?: c.boundsInWindowRect() }
    DisposableEffect(item) {
        PresenceItem.live += item
        onDispose { PresenceItem.live -= item; item.dispose() }
    }
    LaunchedEffect(motion) {
        snapshotFlow { motion.value }.collect { now ->
            val t = now.tracking
            if (t != null) {
                item.tracking = true
                item.presence.value = t
                return@collect
            }
            val goal = if (now.shown) 1.0 else 0.0
            if (item.tracking || goal != item.target) {
                item.tracking = false
                item.target = goal
                if (kind == BarItemKind.Held) {
                    item.presence.value = goal
                } else if (item.presence.status.isAnimating || item.presence.value != goal) {
                    val v = if (item.presence.status.isAnimating) item.presence.velocity else 0.0
                    item.presence.animateWith(
                        SpringSimulation(if (kind == BarItemKind.Item) presenceSpring else titleSpring, item.presence.value, goal, v, snapToEnd = true),
                    )
                    PresenceItem.schedulePairing(scope)
                }
            }
        }
    }
    val filled = remember(motion) {
        derivedStateOf { val m = motion.value; !m.lifted || m.shown || route?.barItems()?.tracking != null }
    }
    val presenceState = remember { derivedStateOf { item.presence.value } }
    // Lifted while it moves, is moved, or swaps; at rest it draws in place.
    val lifts by remember(item) {
        derivedStateOf {
            val now = motion.value
            overlay != null && pageRest != null &&
                (now.lifted || now.moving || item.presence.status.isAnimating || item.swap.status.isAnimating ||
                    item.pulse.status.isAnimating || item.tracking)
        }
    }
    val layer = rememberGraphicsLayer()
    val scales = kind == BarItemKind.Item
    // The overlay draws the lifted item where its slot rests.
    DisposableEffect(lifts, overlay) {
        if (!lifts || overlay == null) return@DisposableEffect onDispose { }
        var origin = Offset.Zero
        val entry = OverlayEntry {
            androidx.compose.foundation.Canvas(
                Modifier.matchParentSizeFallback().onGloballyPositioned { origin = it.positionInWindow() },
            ) {
                @Suppress("UNUSED_VARIABLE") val tick = item.presence.value + item.swap.value + item.pulse.value + (route?.animation?.value ?: 0.0)
                val rest = item.rest() ?: return@Canvas
                translate(rest.left - origin.x, rest.top - origin.y) {
                    val sx = item.coordinates?.size?.width?.takeIf { it > 0 }?.let { rest.width / it } ?: 1f
                    scale(sx, sx, Offset.Zero) {
                        run draw@{
                            val p = item.presence.value
                            val pulsing = item.pulse.value != 0.0 && item.pulse.value != 1.0
                            val w = item.coordinates?.size?.width?.toFloat() ?: 0f
                            val h = item.coordinates?.size?.height?.toFloat() ?: 0f
                            if (p >= 1.0 && !pulsing) { layer.alpha = 1f; drawLayer(layer); return@draw }
                            val alpha = p.toFloat().coerceIn(0f, 1f)
                            if (alpha <= 0f) return@draw
                            val s = if (scales) ABSENT_SCALE - (ABSENT_SCALE - 1) * p.toFloat() else 1f
                            val (across, down) = pulseAt(item.pulse.value)
                            scale(s * across, s * down, Offset(w / 2, h / 2)) {
                                layer.alpha = alpha
                                drawLayer(layer)
                            }
                        }
                    }
                }
            }
        }
        overlay.insert(entry)
        onDispose { entry.remove() }
    }
    val absent = item.presence.value <= 0
    CompositionLocalProvider(LocalBarItemPresence provides BarItemPresenceScope(presenceState, filled, item)) {
        ExactBox(
            modifier
                .onGloballyPositioned { item.coordinates = it }
                .then(if (absent) Modifier.clearAndSetSemantics { } else Modifier)
                .then(
                    if (lifts) Modifier.drawWithContent {
                        // Lifted: recorded for the overlay, not drawn in its slot.
                        layer.record { this@drawWithContent.drawContent() }
                    } else Modifier.graphicsLayer {
                        val p = item.presence.value
                        val pulsing = item.pulse.value != 0.0 && item.pulse.value != 1.0
                        if (p >= 1.0 && !pulsing) {
                            alpha = 1f; scaleX = 1f; scaleY = 1f
                        } else {
                            alpha = p.toFloat().coerceIn(0f, 1f)
                            val s = if (scales) ABSENT_SCALE - (ABSENT_SCALE - 1) * p.toFloat() else 1f
                            val (across, down) = pulseAt(item.pulse.value)
                            scaleX = s * across; scaleY = s * down
                        }
                    },
                ),
        ) { content() }
    }
}

private fun Modifier.matchParentSizeFallback() = this.then(Modifier.fillMaxSize())

private fun LayoutCoordinates.boundsInWindowRect(): Rect {
    val o = positionInWindow()
    return Rect(o.x, o.y, o.x + size.width, o.y + size.height)
}

/**
 * The glyph of a bar item, growing out of the glyph it swaps in its
 * container as that one shrinks away; under the ultra tier of glass it
 * blurs as it goes, as iOS's do. [key] tells two glyphs alike, so an item
 * taking over from one with the same glyph only swells.
 */
@Composable
fun BarItemGlyph(key: Any? = null, content: @Composable () -> Unit) {
    val scope = LocalBarItemPresence.current
    val glass = LocalLiquidGlass.current
    val item = scope?.item
    if (item != null) {
        DisposableEffect(item) {
            item.glyphCount++
            onDispose { item.glyphCount-- }
        }
        SideEffect { item.glyph = key to content }
    }
    val blurs = glass.enabled && glass.quality == LiquidGlassQuality.Ultra
    val swapped = item?.swapped
    if (item == null || swapped == null) {
        if (scope == null || !blurs) { content(); return }
        BlurAbsent({ scope.presence.value }) { content() }
        return
    }
    androidx.compose.foundation.layout.Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
        GlyphSwap({ 1 - item.swap.value }, blurs) { swapped() }
        GlyphSwap({ item.swap.value }, blurs) { content() }
    }
}

@Composable
private fun GlyphSwap(shown: () -> Double, blurs: Boolean, content: @Composable () -> Unit) {
    ExactBox(
        Modifier.graphicsLayer {
            val v = shown().toFloat()
            alpha = v.coerceIn(0f, 1f)
            val s = SWAPPED_GLYPH_SCALE + (1 - SWAPPED_GLYPH_SCALE) * v
            scaleX = s; scaleY = s
        },
    ) { if (blurs) BlurAbsent({ shown() }) { content() } else content() }
}

/** Blurs [content] by 10 as [shown] falls from 1 to 0. */
@Composable
private fun BlurAbsent(shown: () -> Double, content: @Composable () -> Unit) {
    ExactBox(
        Modifier.graphicsLayer {
            // Flutter's blur sigma is logical; the platform's radius maps to a sigma of r * 0.57735 + 0.5 px.
            val sigma = ABSENT_BLUR * (1 - shown().toFloat()).coerceIn(0f, 1f) * density
            renderEffect = if (sigma > 0.5f) {
                val r = (sigma - 0.5f) / 0.57735f
                androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Decal)
            } else null
        },
    ) { content() }
}

@Suppress("unused") private val unusedAbs = abs(0)
@Suppress("unused") private val unusedStatus = AnimationStatus.Completed
