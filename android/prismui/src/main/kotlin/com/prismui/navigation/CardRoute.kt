package com.prismui.navigation

import android.os.Build
import android.view.RoundedCorner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.prismui.Brightness
import com.prismui.SurfaceLevel
import com.prismui.Theme
import com.prismui.animation.AnimationStatus
import com.prismui.animation.ArrivingSimulation
import com.prismui.animation.DoubleAnimation
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringSimulation
import com.prismui.animation.Tolerance
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.roundedSuperellipsePath
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** iOS 27 pushes and pops a page on a critically damped spring of 0.3 s, set off at nine widths a second. */
internal val pushSpring = SpringDescription.withDurationAndBounce(300)
internal const val PUSH_SPEED = 9.0
private val settleTolerance = Tolerance(distance = 1e-3, velocity = 1e-2)

internal fun settlingTimeOf(spring: SpringDescription, launchSpeed: Double): Long {
    val sim = SpringSimulation(spring, 0.0, 1.0, launchSpeed, tolerance = settleTolerance)
    var ms = 0L
    while (!sim.isDone(ms / 1000.0)) ms++
    return ms
}

private const val COVERED_SLIDE = 0.3f

/** How far a page moves, in its corner radii, before its corners are fully round. */
private const val CORNER_RAMP = 2f
private val coveredDim = Color(0f, 0f, 0f, 0.1f)
private const val RECEDED_SHRINK_WIDTH = 34.667f
private const val RECEDED_MIN_SCALE = 0.8f
private val recededDim = Color(0f, 0f, 0f, 0.15f)
private const val CARD_SHADOW_SIGMA = 12f
private val cardShadowStops = floatArrayOf(0f, 1f / 6, 1f / 3, 1f / 2, 2f / 3, 1f)
private val cardShadowColors = listOf(0.5f, 0.3085f, 0.1587f, 0.0668f, 0.0228f, 0f).map { Color(0f, 0f, 0f, 0.04f * it) }

internal fun recededShrinkOf(size: Size, density: Float) = min(1 - RECEDED_MIN_SCALE, RECEDED_SHRINK_WIDTH * density / size.width)

private fun scaleTowardCenter(rect: Rect, size: Size, scale: Float): Rect {
    val cx = size.width / 2; val cy = size.height / 2
    return Rect(cx + (rect.left - cx) * scale, cy + (rect.top - cy) * scale, cx + (rect.right - cx) * scale, cy + (rect.bottom - cy) * scale)
}

/** [rect] (px) where a page receded by [covered] shows it. */
fun recededRect(rect: Rect, size: Size, covered: Float, density: Float): Rect =
    scaleTowardCenter(rect, size, 1 - recededShrinkOf(size, density) * covered)

/** [rect] (px) seen on a page receded by [covered], back at rest. */
fun unrecededRect(rect: Rect, size: Size, covered: Float, density: Float): Rect =
    scaleTowardCenter(rect, size, 1 / (1 - recededShrinkOf(size, density) * covered))

/** The display's corners where the platform reports them (API 31+), in dp. */
@Composable
@ReadOnlyComposable
fun displayRadius(): CornerRadii {
    if (Build.VERSION.SDK_INT < 31) return CornerRadii.ZERO
    val view = LocalView.current
    val insets = view.rootWindowInsets ?: return CornerRadii.ZERO
    val d = view.resources.displayMetrics.density
    fun r(pos: Int) = (insets.getRoundedCorner(pos)?.radius ?: 0) / d
    return CornerRadii.only(
        r(RoundedCorner.POSITION_TOP_LEFT), r(RoundedCorner.POSITION_TOP_RIGHT),
        r(RoundedCorner.POSITION_BOTTOM_RIGHT), r(RoundedCorner.POSITION_BOTTOM_LEFT),
    )
}

/** How a card route moves its page's bar items. */
data class BarItemsMotion(val lifted: Boolean, val moving: Boolean, val shown: Boolean, val tracking: Double?)

/**
 * iOS 27's navigation push: the page slides in from the reading end on a
 * spring over the page it covers, which slides back a third and dims; a drag
 * from anywhere toward the reading end pops it.
 */
@Stable
open class CardRoute<T>(private val builder: @Composable () -> Unit) : DragBackRoute<T>() {
    open val openSpring: SpringDescription get() = pushSpring
    open val closeSpring: SpringDescription get() = pushSpring
    open val openLaunchSpeed: Double get() = PUSH_SPEED
    open val closeLaunchSpeed: Double get() = PUSH_SPEED

    /** Whether this route shrinks the page it covers, as iOS's zoom does. */
    open val recedesCovered: Boolean get() = false

    /** The page's size and density as last drawn, for measuring a tile on it at rest. */
    var lastSize: Size = Size.Zero
        internal set
    var lastDensity: Float = 1f
        internal set

    override val opaque: Boolean get() = true
    override val maintainState: Boolean get() = true
    override val transitionDurationMillis: Long by lazy { settlingTimeOf(openSpring, openLaunchSpeed) }
    override val reverseTransitionDurationMillis: Long by lazy { settlingTimeOf(closeSpring, closeLaunchSpeed) }

    open fun settledFillOf(surface: Color): Color = surface

    /** The corners of the card the page moves in: the display's, or a sheet's. */
    @Composable
    open fun cardRadius(): CornerRadii = displayRadius()

    override fun canTransitionTo(next: Route<*>): Boolean = next is CardRoute<*>

    // The route above, once one covers this one.
    private var next by mutableStateOf<CardRoute<*>?>(null)
    internal val coveredByZoom: Boolean get() = next?.recedesCovered ?: false
    internal val coveredByOpaque: Boolean
        get() {
            val n = next ?: return false
            return n.opaque && !n.recedesCovered && secondaryAnimation.status == AnimationStatus.Dismissed
        }

    override fun didChangeNext(next: Route<*>?) {
        this.next = if (isActive) next as? CardRoute<*> else null
    }

    /** How far the page above has been pulled past rest. */
    internal val coveringOverdrag: Double get() = next?.dragBackOverdrag ?: 0.0

    override val canDragBack: Boolean
        get() = isCurrent && popGestureEnabled && secondaryAnimation.status == AnimationStatus.Dismissed &&
            !navigator.userGestureInProgress && !isFirst

    /** Whether [animation]'s card has moved in and not yet back out. */
    fun hasCome(a: DoubleAnimation): Boolean = when (a.status) {
        AnimationStatus.Forward -> a.value > 0
        AnimationStatus.Reverse -> a.value == 1.0
        AnimationStatus.Completed -> true
        AnimationStatus.Dismissed -> false
    }

    /** iOS's bar items hold still while a push moves the pages under them. */
    open fun barItems(): BarItemsMotion {
        val secondary = secondaryAnimation
        if (coveredByZoom && secondary.status != AnimationStatus.Dismissed) {
            return BarItemsMotion(lifted = true, moving = true, shown = !hasCome(secondary), tracking = null)
        }
        return BarItemsMotion(
            lifted = false,
            moving = animation.status.isAnimating || secondary.status.isAnimating || (!recedesCovered && isDragBackActive),
            shown = hasCome(animation) && !hasCome(secondary),
            tracking = null,
        )
    }

    fun settleTo(target: Double, velocity: Double? = null): CompletableDeferred<Boolean> {
        val from = controller.value
        val opens = target == 1.0
        val sim = SpringSimulation(
            if (opens) openSpring else closeSpring, from, target,
            velocity ?: (target - from) * (if (opens) openLaunchSpeed else closeLaunchSpeed),
            snapToEnd = true, tolerance = settleTolerance,
        )
        val settle = ArrivingSimulation(sim, target)
        return if (opens) controller.animateWith(settle) else controller.animateBackWith(settle)
    }

    override fun didPush(): CompletableDeferred<Boolean> = settleTo(1.0)

    /** Starts the push again once [ready], or after the arrival hold's limit, if nothing moved it since. */
    override fun holdArrival(ready: CompletableDeferred<Unit>) {
        if (controller.value > 0.0) return
        controller.stop()
        navigator.scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(com.prismui.ARRIVAL_HOLD_LIMIT_MS) { ready.await() }
            if (isActive && controller.value == 0.0 && !controller.isAnimating) settleTo(1.0)
        }
    }

    override fun didPop(result: T?): Boolean {
        val velocity = if (controller.isAnimating) controller.velocity else null
        val dragged = isDragBackActive
        if (willHandlePopInternally) return super.didPop(result)
        completer.complete(result)
        onDragBackPop()
        if (dragged) return true
        if (!controller.isDismissed) settleTo(0.0, velocity)
        return true
    }

    @Composable
    override fun BuildPage() = builder()

    @Composable
    override fun BuildTransitions(page: @Composable () -> Unit) {
        val cs = Theme.colorScheme
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val radius = cardRadius()
        val surface = SurfaceLevel.Page.colorOf(cs)
        val settledFill = settledFillOf(surface)
        val backdrop = cs.surfaceContainerLowest
        val shadow = cs.brightness == Brightness.Light
        Box(
            Modifier
                .fillMaxSize()
                .then(dragBackModifier(rtl))
                .drawWithContent {
                    val scope = this
                    drawCardTransition(rtl, radius, surface, settledFill, backdrop, shadow) { scope.drawContent() }
                },
        ) {
            CompositionLocalProvider(LocalCardRoute provides this@CardRoute) { page() }
        }
    }

    private fun DrawScope.drawCardTransition(
        rtl: Boolean,
        radiusDp: CornerRadii,
        surface: Color,
        settledFill: Color,
        backdrop: Color,
        shadow: Boolean,
        content: DrawScope.() -> Unit,
    ) {
        lastSize = size
        lastDensity = density
        val a = animation
        val s = secondaryAnimation
        val moving = a.status != AnimationStatus.Completed || s.status != AnimationStatus.Dismissed
        if (!moving) {
            if (settledFill.alpha > 0f) drawRect(settledFill)
            content()
            return
        }
        val d = density
        val recedes = coveredByZoom
        val covered = (s.value + coveringOverdrag).toFloat()
        val w = size.width
        val slide = if (recedes) 0f else COVERED_SLIDE * w * covered
        val dxRaw = (1 - a.value.toFloat() - dragBackOverdrag.toFloat()) * w - slide
        // On whole physical pixels a moving page draws as sharp as at rest.
        val snapped = dxRaw.roundToInt().toFloat()
        val dx = if (rtl) -snapped else snapped
        // The corners round as the page leaves its place and square as it
        // returns, so a page at or near rest shows the screen's own corners
        // rather than snapping from round to square, or flashing what lies
        // behind them, as a move starts or settles.
        val full = radiusDp.scaled(d)
        val reach = max(max(full.topLeft.x, full.bottomLeft.x), max(full.topRight.x, full.bottomRight.x)) * CORNER_RAMP
        val rounding = if (recedes || reach <= 0f) 1f else (abs(dx) / reach).coerceIn(0f, 1f)
        val radius = if (rounding >= 1f) full else radiusDp.scaled(d * rounding)
        val page = Rect(Offset.Zero, size)
        val card = (if (recedes) scaleTowardCenter(page, size, 1 - recededShrinkOf(size, d) * s.value.toFloat()) else page).translate(dx, 0f)

        if (covered > 0f && a.status == AnimationStatus.Completed) {
            if (recedes) drawRect(surface) else paintBesideCard(card, radius, backdrop)
        }
        if (shadow && a.status != AnimationStatus.Completed) paintShadow(card, radius, rtl)

        val paintCard: DrawScope.() -> Unit = {
            drawRect(surface, card.topLeft, card.size)
            val scale = card.width / size.width
            withTransform({
                translate(card.left, card.top)
                scale(scale, scale, Offset.Zero)
            }) { content() }
        }
        if (radius.isZero || (recedes && a.status == AnimationStatus.Completed)) {
            paintCard()
        } else {
            clipPath(roundedSuperellipsePath(card, radius)) { paintCard() }
        }
        if (covered > 0f) {
            val dim = if (recedes) recededDim else coveredDim
            drawRect(dim.copy(alpha = dim.alpha * min(covered, 1f)))
        }
    }

    private fun DrawScope.paintShadow(card: Rect, radius: CornerRadii, rtl: Boolean) {
        val edge = if (rtl) card.right else card.left
        val end = edge + (if (rtl) 3 else -3) * CARD_SHADOW_SIGMA * density
        val top = card.top + (if (rtl) radius.topRight.y else radius.topLeft.y)
        val bottom = card.bottom - (if (rtl) radius.bottomRight.y else radius.bottomLeft.y)
        if (bottom <= top) return
        val brush = Brush.horizontalGradient(
            colorStops = cardShadowStops.indices.map { cardShadowStops[it] to cardShadowColors[it] }.toTypedArray(),
            startX = edge, endX = end,
        )
        drawRect(brush, Offset(min(edge, end), top), Size(abs(end - edge), bottom - top))
    }

    private fun DrawScope.paintBesideCard(card: Rect, r: CornerRadii, backdrop: Color) {
        val screen = Rect(Offset.Zero, size)
        // Only where the card leaves the screen bare: a card at rest, square, covers it all.
        val rects = buildList {
            if (card.left > screen.left) add(Rect(screen.left, screen.top, card.left + 1, screen.bottom))
            if (card.right < screen.right) add(Rect(card.right - 1, screen.top, screen.right, screen.bottom))
            if (!r.isZero) {
                add(Rect(card.left, card.top, card.left + r.topLeft.x + 1, card.top + r.topLeft.y + 1))
                add(Rect(card.right - r.topRight.x - 1, card.top, card.right, card.top + r.topRight.y + 1))
                add(Rect(card.left, card.bottom - r.bottomLeft.y - 1, card.left + r.bottomLeft.x + 1, card.bottom))
                add(Rect(card.right - r.bottomRight.x - 1, card.bottom - r.bottomRight.y - 1, card.right, card.bottom))
            }
        }
        for (rect in rects) {
            val v = rect.intersect(screen)
            if (v.width > 0 && v.height > 0) drawRect(backdrop, v.topLeft, v.size)
        }
    }
}

/** The card route a page is on, when it is on one. */
val LocalCardRoute = androidx.compose.runtime.compositionLocalOf<CardRoute<*>?> { null }

/** A route that fades its page in, for a desktop layout. */
open class FadePageRoute<T>(private val builder: @Composable () -> Unit) : Route<T>() {
    override val transitionDurationMillis: Long = 200
    override val reverseTransitionDurationMillis: Long = 200

    @Composable
    override fun BuildPage() = builder()

    @Composable
    override fun BuildTransitions(page: @Composable () -> Unit) {
        com.prismui.FadeTransition(animation) { page() }
    }
}

/** A navigator's first page: it never animates itself, and recedes under card routes. */
open class HomeRoute<T>(builder: @Composable () -> Unit) : CardRoute<T>(builder) {
    override fun settledFillOf(surface: Color): Color = Color.Transparent
}
