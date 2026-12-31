package com.prismui

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.prismui.animation.AnimationStatus
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringSimulation
import androidx.compose.ui.geometry.center
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.RoundedSuperellipseBorder
import com.prismui.foundation.roundedSuperellipsePath
import com.prismui.navigation.CardRoute
import com.prismui.navigation.LocalCardRoute
import com.prismui.navigation.navigator
import com.prismui.navigation.recededRect
import com.prismui.navigation.recededShrinkOf
import com.prismui.navigation.unrecededRect
import kotlinx.coroutines.launch
import kotlin.math.max

/** How an [OpenContainer] opens its page. */
enum class OpenContainerTransition { Push, Zoom }

/**
 * iOS 27's zoom, read from UIKit's settings on the simulator: it opens on a
 * critically damped 0.34 s spring set off at 0.016 of its stiffness, and
 * closes from rest on a 0.34 s one with a 0.08 bounce. The card fills in
 * with the progress while the page fades in over the first 65% of the way and
 * the tile fades out over the last 65%, under a shadow that grows to 40% black.
 */
private val zoomOpenSpring = SpringDescription.withDurationAndBounce(340)
private val zoomOpenSpeed = 0.016 * zoomOpenSpring.stiffness
private val zoomCloseSpring = SpringDescription.withDurationAndBounce(340, bounce = 0.08)
private const val FADE_END = 0.65
private const val SHADOW_ALPHA = 0.4f
private const val CLOSED_SHADOW_SIGMA = 3f
private const val OPEN_SHADOW_SIGMA = 40f
private const val CLOSED_SHADOW_DY = -3f
private const val OPEN_SHADOW_DY = 10f

/**
 * iOS 27's interactive zoom dismissal: a drag toward the reading end or down
 * sets off past 10 dp and moves the page with the finger, rubber-banded
 * across and past 60% of the way, shrinking it about where the drag set off
 * by 0.4 for each 60% of the way. Let go, it dismisses once the drag and
 * 0.1 s of its velocity reach 150 dp: the page morphs into the tile on a
 * critically damped 0.4 s spring while its scale and place chase the tile's
 * on 0.42 s and 0.45 s ones; short of that it springs back over 0.25 s.
 */
private const val DISMISS_SLOP = 10f
private const val DISMISS_REACH = 0.6f
private const val DISMISS_SHRINK = 0.4f
private const val DISMISS_DISTANCE = 150f
private const val DISMISS_LEAD = 0.1f
private const val DISMISS_RUBBER = 0.55f
private const val BAR_ITEMS_FADE = 0.6
private const val DRAGGED_VALUE = 1 - 1e-6
private val firstFollowSpring = SpringDescription.withDurationAndBounce(200)
private val morphSpring = SpringDescription.withDurationAndBounce(400)
private val chaseScaleSpring = SpringDescription.withDurationAndBounce(420, bounce = 0.2)
private val chasePlaceSpring = SpringDescription.withDurationAndBounce(450, bounce = 0.18)
private val returnSpring = SpringDescription.withDurationAndBounce(250)

/** The page let go to its tile: [morph] drives the route, which the page's scale and place chase (px). */
private class DragDismiss(
    val morph: SpringSimulation,
    var scale: Double,
    var scaleVelocity: Double,
    var center: Offset,
    var centerVelocity: Offset,
    val target: (progress: Double) -> Pair<Double, Offset>,
) : com.prismui.animation.Simulation() {
    private var time = 0.0

    private fun pull(spring: SpringDescription, offset: Double, speed: Double) = (-spring.stiffness * offset - spring.damping * speed) / spring.mass

    private fun advance(to: Double) {
        while (time < to) {
            val step = kotlin.math.min(STEP, to - time)
            time += step
            val (scaleTarget, centerTarget) = target(morph.x(time))
            scaleVelocity += pull(chaseScaleSpring, scale - scaleTarget, scaleVelocity) * step
            scale += scaleVelocity * step
            val off = center - centerTarget
            centerVelocity += Offset(
                (pull(chasePlaceSpring, off.x.toDouble(), centerVelocity.x.toDouble()) * step).toFloat(),
                (pull(chasePlaceSpring, off.y.toDouble(), centerVelocity.y.toDouble()) * step).toFloat(),
            )
            center += centerVelocity * step.toFloat()
        }
    }

    override fun x(time: Double): Double { advance(time); return morph.x(time) }
    override fun dx(time: Double): Double = morph.dx(time)
    override fun isDone(time: Double): Boolean {
        advance(time)
        val (scaleTarget, centerTarget) = target(morph.x(time))
        return morph.isDone(time) && kotlin.math.abs(scale - scaleTarget) < 1e-4 && kotlin.math.abs(scaleVelocity) < 1e-3 &&
            (center - centerTarget).getDistance() < 0.05f && centerVelocity.getDistance() < 0.5f
    }

    companion object { const val STEP = 1.0 / 480 }
}

/** Where an [OpenContainer]'s tile rests, and whether it shows there now. */
@Stable
internal class TileState {
    /** The tile in window px, as measured with its page at rest. */
    var rect by mutableStateOf<Rect?>(null)
    var hidden by mutableStateOf(false)
    var measured: Rect? = null
    var source: CardRoute<*>? = null
}

/**
 * A tile that opens a page: pushed as a card, or zoomed out of the tile as
 * iOS 27 opens a tile. [closedContent] gets the action that opens it;
 * [openContent] the one that closes the page with a result.
 */
@Composable
fun <T> OpenContainer(
    closedContent: @Composable (open: () -> Unit) -> Unit,
    openContent: @Composable (close: (T?) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    closedShape: RoundedSuperellipseBorder? = null,
    onClosed: ((T?) -> Unit)? = null,
    transition: OpenContainerTransition = OpenContainerTransition.Push,
) {
    val nav = navigator
    val tile = remember { TileState() }
    val source = LocalCardRoute.current
    tile.source = source
    val open: () -> Unit = {
        val route: com.prismui.navigation.Route<T> = when (transition) {
            OpenContainerTransition.Push -> CardRoute<T> { openContent { nav.pop(it) } }
            OpenContainerTransition.Zoom -> {
                tile.rect = unrecededTile(tile)
                OpenContainerRoute(closedShape?.radii ?: CornerRadii.ZERO, tile, { closedContent {} }) { openContent { nav.pop(it) } }
            }
        }
        val result = nav.push(route)
        nav.scope.launch {
            val v = result.await()
            onClosed?.invoke(v)
        }
    }
    Surface(
        modifier = modifier
            .onGloballyPositioned { tile.measured = it.boundsInWindow() }
            .graphicsLayer { alpha = if (tile.hidden) 0f else 1f },
        color = Color.Transparent,
        shape = closedShape,
        clip = true,
    ) { closedContent(open) }
}

/** The tile's rect with the page it is on at rest. */
private fun unrecededTile(tile: TileState): Rect? {
    val r = tile.measured ?: return null
    val src = tile.source ?: return r
    val covered = src.secondaryAnimation.value.toFloat()
    if (covered <= 0f) return r
    val size = src.lastSize
    return if (size.width > 0) unrecededRect(r, size, covered, src.lastDensity) else r
}

private class ZoomFrame(val rect: Rect, val radius: CornerRadii, val shadowSigma: Float, val shadowDy: Float) {
    fun movedBy(from: ZoomFrame, to: ZoomFrame, t: Float): ZoomFrame {
        fun move(v: Float, a: Float, b: Float) = v + (b - a) * t
        return ZoomFrame(
            Rect(move(rect.left, from.rect.left, to.rect.left), move(rect.top, from.rect.top, to.rect.top), move(rect.right, from.rect.right, to.rect.right), move(rect.bottom, from.rect.bottom, to.rect.bottom)),
            CornerRadii.lerp(radius, radius, 0f).let { r ->
                CornerRadii.only(
                    move(r.topLeft.x, from.radius.topLeft.x, to.radius.topLeft.x),
                    move(r.topRight.x, from.radius.topRight.x, to.radius.topRight.x),
                    move(r.bottomRight.x, from.radius.bottomRight.x, to.radius.bottomRight.x),
                    move(r.bottomLeft.x, from.radius.bottomLeft.x, to.radius.bottomLeft.x),
                )
            },
            move(shadowSigma, from.shadowSigma, to.shadowSigma),
            move(shadowDy, from.shadowDy, to.shadowDy),
        )
    }
}

private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Zooms the page out of its tile and back. Not a page route in Flutter, so the tile stays shown. */
internal class OpenContainerRoute<T>(
    private val closedRadius: CornerRadii,
    private val tile: TileState,
    private val closed: @Composable () -> Unit,
    open: @Composable () -> Unit,
) : CardRoute<T>(open) {
    override val openSpring get() = zoomOpenSpring
    override val closeSpring get() = zoomCloseSpring
    override val openLaunchSpeed get() = zoomOpenSpeed
    override val closeLaunchSpeed get() = 0.0
    override val recedesCovered get() = true
    override val barrierDismissible = false

    /** Where a drag back has moved the page, toward the reading end and down (dp). */
    private var dragged by mutableStateOf(Offset.Zero)

    /** The page's scale and place once a drag back lets it go to the tile. */
    private var dismiss by mutableStateOf<DragDismiss?>(null)
    private var rtlNow = false

    override val dragBackDownward get() = true
    override val dragBackSlop get() = DISMISS_SLOP

    private fun extentAlong(size: Size) = if (dragBackAxis == com.prismui.navigation.DragAxis.Horizontal) size.width else size.height

    /** How far along a drag back has taken the page, 1 at 60% of the way. */
    private val dragProgress: Float
        get() {
            val along = if (dragBackAxis == com.prismui.navigation.DragAxis.Horizontal) dragged.x else dragged.y
            val extent = extentAlong(dragBackExtent)
            return if (extent == 0f) 0f else along / (DISMISS_REACH * extent)
        }

    private fun onScreen(logical: Offset) = if (rtlNow) Offset(-logical.x, logical.y) else logical

    /** The scale and center (px) a drag back holds the page at. */
    private fun draggedTransform(size: Size, d: Float): Pair<Float, Offset> {
        val scale = 1 - DISMISS_SHRINK * dragProgress
        val center = size.center
        return scale to (center + onScreen(dragged) * d + (dragBackOrigin * d - center) * (1 - scale))
    }

    private val followsDrag get() = isDragBackHeld && dismiss == null

    override fun barItems(): com.prismui.navigation.BarItemsMotion {
        val covered = super.barItems()
        if (settled) return covered
        if (followsDrag) return covered.copy(moving = true, shown = true, tracking = (1 - dragProgress / BAR_ITEMS_FADE).coerceIn(0.0, 1.0))
        return covered.copy(shown = covered.shown && dismiss == null)
    }

    override fun dragBackTargetOf(translation: Offset): Offset {
        val size = dragBackExtent
        fun rubber(distance: Float) = (1 - 1 / (DISMISS_RUBBER * distance / size.width + 1)) * size.width
        val horizontal = dragBackAxis == com.prismui.navigation.DragAxis.Horizontal
        val along = if (horizontal) translation.x else translation.y
        val across = if (horizontal) translation.y else translation.x
        val reach = DISMISS_REACH * extentAlong(size)
        val moved = if (along < 0) -rubber(-along) else if (along <= reach) along else reach + rubber(along - reach)
        val aside = kotlin.math.sign(across) * rubber(kotlin.math.abs(across))
        return if (horizontal) Offset(moved, aside) else Offset(aside, moved)
    }

    override fun dragBackFollowSpring(first: Boolean): SpringDescription =
        if (first) firstFollowSpring else super.dragBackFollowSpring(first)

    override fun didFollowDragBack(followed: Offset) { dragged = followed }

    override fun dragBackPops(translation: Offset, velocity: Offset): Boolean =
        (if (dragBackAxis == com.prismui.navigation.DragAxis.Horizontal) translation.x + DISMISS_LEAD * velocity.x
        else translation.y + DISMISS_LEAD * velocity.y) >= DISMISS_DISTANCE

    override fun settleDragBack(pops: Boolean, velocity: Offset): kotlinx.coroutines.CompletableDeferred<Unit>? {
        if (!pops) return followDragBackTo(Offset.Zero, returnSpring)
        if (isCurrent) navigator.pop()
        return whenStopped(controller)
    }

    /** Lets the page go to the tile from where the drag holds it, carrying on at the speed it follows the finger. */
    private fun dismissFromDrag() {
        val d = lastDensity
        val size = lastSize
        if (size.width <= 0f) return
        val (scale, center) = draggedTransform(size, d)
        val velocity = dragBackFollowVelocity
        val alongVelocity = if (dragBackAxis == com.prismui.navigation.DragAxis.Horizontal) velocity.x else velocity.y
        val scaleVelocity = -DISMISS_SHRINK * alongVelocity / (DISMISS_REACH * extentAlong(dragBackExtent))
        val sim = DragDismiss(
            morph = SpringSimulation(morphSpring, controller.value, 0.0, 0.0),
            scale = scale.toDouble(),
            scaleVelocity = scaleVelocity.toDouble(),
            center = center,
            centerVelocity = onScreen(velocity) * d - (dragBackOrigin * d - size.center) * scaleVelocity,
            target = { progress ->
                val tile = closedRectAt(size, progress.toFloat(), d)
                (tile.width / size.width).toDouble() to tile.center
            },
        )
        dismiss = sim
        controller.animateBackWith(sim)
    }

    /** The tile's rect (px) once the page below has receded by [covered]. */
    private fun closedRectAt(size: Size, covered: Float, d: Float): Rect {
        val r = tile.rect ?: Rect(Offset.Zero, size)
        return if (sourceRecedes) recededRect(r, size, covered, d) else r
    }

    override fun didStartDragBack() {
        super.didStartDragBack()
        controller.value = DRAGGED_VALUE
    }

    override fun didEndDragBack() {
        super.didEndDragBack()
        if (isCurrent) {
            dragged = Offset.Zero
            controller.value = 1.0
        }
    }

    private val sourceRecedes get() = tile.source?.let { it.canTransitionTo(this) } ?: false
    private var cut: Triple<Float, ZoomFrame, ZoomFrame>? = null
    private var lastStatus = AnimationStatus.Dismissed

    private val settled get() = animation.status == AnimationStatus.Completed
    private val openOpacity get() = if (settled) 1f else (animation.value / FADE_END).toFloat().coerceIn(0f, 1f)
    private val closedOpacity get() = if (settled) 0f else ((1 - animation.value) / FADE_END).toFloat().coerceIn(0f, 1f)

    override fun install() {
        super.install()
        controller.addStatusListener { s ->
            when (s) {
                AnimationStatus.Dismissed -> tile.hidden = false
                AnimationStatus.Forward, AnimationStatus.Completed -> tile.hidden = true
                AnimationStatus.Reverse -> {}
            }
        }
    }

    override fun didPop(result: T?): Boolean {
        // The tile may have moved with its page since the push.
        unrecededTile(tile)?.let { tile.rect = it }
        val dragged = isDragBackActive
        val popped = super.didPop(result)
        if (dragged) dismissFromDrag()
        return popped
    }

    private fun closedRectIn(size: Size, density: Float): Rect? {
        val r = tile.rect ?: return null
        if (!sourceRecedes) return r
        val covered = tile.source?.secondaryAnimation?.value?.toFloat() ?: 0f
        return recededRect(r, size, covered, density)
    }

    private fun ends(size: Size, density: Float): Pair<Rect, Rect> {
        val open = Rect(Offset.Zero, size)
        return (closedRectIn(size, density) ?: open) to open
    }

    private fun closedRadiusPx(closed: Rect, density: Float): CornerRadii {
        var r = closedRadius.scaled(density)
        val t = tile.rect
        if (t != null && t.width > 0) r = r.scaled(closed.width / t.width)
        return r
    }

    private fun openingFrame(closed: Rect, open: Rect, cr: CornerRadii, or: CornerRadii, p: Float, d: Float): ZoomFrame {
        if (closed.width <= 0) return closingFrame(closed, open, cr, or, p, d)
        val from = closed.width / open.width
        val scale = lerpF(from, 1f, p)
        val cx = lerpF(closed.center.x, open.center.x, p)
        val cy = lerpF(closed.center.y, open.center.y, p)
        val w = open.width * scale
        val h = lerpF(closed.height / from, open.height, p) * scale
        return ZoomFrame(
            Rect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2),
            CornerRadii.lerp(cr.scaled(1 / from), or, p).scaled(scale),
            lerpF(CLOSED_SHADOW_SIGMA / from, OPEN_SHADOW_SIGMA, p) * scale * d,
            lerpF(CLOSED_SHADOW_DY / from, OPEN_SHADOW_DY, p) * scale * d,
        )
    }

    private fun closingFrame(closed: Rect, open: Rect, cr: CornerRadii, or: CornerRadii, p: Float, d: Float) = ZoomFrame(
        Rect(lerpF(closed.left, open.left, p), lerpF(closed.top, open.top, p), lerpF(closed.right, open.right, p), lerpF(closed.bottom, open.bottom, p)),
        CornerRadii.lerp(cr, or, p.coerceIn(0f, 1f)),
        lerpF(CLOSED_SHADOW_SIGMA, OPEN_SHADOW_SIGMA, p) * d,
        lerpF(CLOSED_SHADOW_DY, OPEN_SHADOW_DY, p) * d,
    )

    /** The container's frame, or null once the route has settled. */
    private fun frame(size: Size, d: Float): ZoomFrame? {
        if (settled) return null
        val (closed, open) = ends(size, d)
        val cr = closedRadiusPx(closed, d)
        val or = CornerRadii.ZERO
        val p = animation.value.toFloat()
        val status = animation.status
        dismiss?.let { dm ->
            // The page morphing into the tile in its own scale, which with its place chases the tile's.
            lastStatus = status
            val from = if (closed.width > 0) closed.width / size.width else 1f
            val scale = dm.scale.toFloat()
            val w = size.width * scale
            val h = lerpF(closed.height / from, size.height, p) * scale
            return ZoomFrame(
                Rect(dm.center.x - w / 2, dm.center.y - h / 2, dm.center.x + w / 2, dm.center.y + h / 2),
                CornerRadii.lerp(cr.scaled(1 / from), or, p).scaled(scale),
                lerpF(CLOSED_SHADOW_SIGMA / from, OPEN_SHADOW_SIGMA, p) * scale * d,
                lerpF(CLOSED_SHADOW_DY / from, OPEN_SHADOW_DY, p) * scale * d,
            )
        }
        if (isDragBackActive) {
            // The page scaled whole where a drag back holds it.
            lastStatus = status
            val (scale, center) = draggedTransform(size, d)
            val w = size.width * scale
            val h = size.height * scale
            return ZoomFrame(
                Rect(center.x - w / 2, center.y - h / 2, center.x + w / 2, center.y + h / 2),
                or.scaled(scale), OPEN_SHADOW_SIGMA * scale * d, OPEN_SHADOW_DY * scale * d,
            )
        }
        // A close that cuts the opening short eases from the opening's frame into its own.
        if (status == AnimationStatus.Reverse && lastStatus != AnimationStatus.Reverse) {
            cut = if (p > 0f && p < 1f) Triple(p, openingFrame(closed, open, cr, or, p, d), closingFrame(closed, open, cr, or, p, d)) else null
        }
        lastStatus = status
        if (status != AnimationStatus.Reverse) return openingFrame(closed, open, cr, or, p, d)
        val f = closingFrame(closed, open, cr, or, p, d)
        val c = cut ?: return f
        return f.movedBy(c.third, c.second, p / c.first)
    }

    @Composable
    override fun BuildTransitions(page: @Composable () -> Unit) {
        val cs = Theme.colorScheme
        val pageColor = SurfaceLevel.Page.colorOf(cs)
        val settledColor = cs.surface
        val shadow = cs.brightness == Brightness.Light
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        var size by remember { mutableStateOf(Size.Zero) }
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        rtlNow = rtl
        Box(
            Modifier
                .fillMaxSize()
                .then(dragBackModifier(rtl))
                .drawBehind {
                    size = this.size
                    lastSize = this.size
                    lastDensity = density
                    val f = frame(this.size, density)
                    if (f == null) { drawRect(settledColor); return@drawBehind }
                    val p = animation.value.toFloat()
                    if (shadow && p > 0f) paintShadow(f, p)
                }
                .graphicsLayer {
                    val f = frame(this.size, density)
                    clip = f != null
                    shape = if (f == null) androidx.compose.ui.graphics.RectangleShape else FrameShape(f)
                }
                .drawBehind {
                    val f = frame(this.size, density) ?: return@drawBehind
                    val fill = pageColor.copy(alpha = pageColor.alpha * animation.value.toFloat().coerceIn(0f, 1f))
                    drawRect(fill, f.rect.topLeft, f.rect.size)
                },
        ) {
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    // The tile, as it rests in the page below, fades out as the page fades in.
                    Box(Modifier.graphicsLayer { alpha = closedOpacity }) { closed() }
                    Box(
                        Modifier.drawBehind {
                            if (!settled) drawRect(pageColor)
                        }.graphicsLayer { alpha = openOpacity },
                    ) {
                        CompositionLocalProvider(LocalCardRoute provides this@OpenContainerRoute) { page() }
                    }
                },
            ) { ms, c ->
                val t = tile.rect
                val closedP = ms[0].measure(
                    if (t == null) Constraints.fixed(0, 0)
                    else Constraints.fixed(t.width.toInt().coerceAtLeast(0), t.height.toInt().coerceAtLeast(0)),
                )
                val openP = ms[1].measure(Constraints.fixed(c.maxWidth, c.maxHeight))
                layout(c.maxWidth, c.maxHeight) {
                    val sz = Size(c.maxWidth.toFloat(), c.maxHeight.toFloat())
                    val closing = animation.status == AnimationStatus.Reverse
                    val placeOpen = {
                        openP.placeWithLayer(0, 0, zIndex = if (closing) 0f else 1f) {
                            val f = frame(sz, density)
                            transformOrigin = TransformOrigin(0f, 0f)
                            if (f == null) { scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f } else {
                                val s = f.rect.width / sz.width
                                scaleX = s; scaleY = s
                                translationX = f.rect.left; translationY = f.rect.top
                            }
                        }
                    }
                    val placeClosed = {
                        closedP.placeWithLayer(0, 0, zIndex = if (closing) 1f else 0f) {
                            val f = frame(sz, density)
                            val tw = tile.rect?.width ?: 0f
                            transformOrigin = TransformOrigin(0f, 0f)
                            if (f == null || tw <= 0f) { alpha = 0f } else {
                                val s = f.rect.width / tw
                                scaleX = s; scaleY = s
                                translationX = f.rect.left; translationY = f.rect.top
                                alpha = 1f
                            }
                        }
                    }
                    placeClosed(); placeOpen()
                }
            }
        }
        @Suppress("UNUSED_VARIABLE") val unused = size
    }

    /** iOS keeps the shadow out of the card, which shows the page below until it fills in. */
    private fun androidx.compose.ui.graphics.drawscope.DrawScope.paintShadow(f: ZoomFrame, p: Float) {
        val sigma = f.shadowSigma
        val shadowRect = f.rect.translate(0f, f.shadowDy)
        val outside = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(shadowRect.inflate(3 * sigma))
            addPath(roundedSuperellipsePath(f.rect, f.radius))
        }
        clipPath(outside) {
            drawIntoCanvas { canvas ->
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color(0f, 0f, 0f, SHADOW_ALPHA * p).toArgb()
                    if (sigma > 0.5f) maskFilter = BlurMaskFilter(max(0.01f, (sigma - 0.5f) / 0.57735f), BlurMaskFilter.Blur.NORMAL)
                }
                val path = roundedSuperellipsePath(shadowRect, f.radius)
                canvas.nativeCanvas.drawPath((path as androidx.compose.ui.graphics.AndroidPath).internalPath, paint)
            }
        }
    }

    private class FrameShape(val f: ZoomFrame) : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
            if (f.radius.isZero) Outline.Rectangle(f.rect) else Outline.Generic(roundedSuperellipsePath(f.rect, f.radius))
    }

    @Suppress("unused") private val unusedShrink = recededShrinkOf(Size(1f, 1f), 1f)
}
