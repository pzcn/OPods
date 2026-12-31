package com.prismui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.Cubic
import com.prismui.animation.Curves
import com.prismui.animation.Interval
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringSimulation
import com.prismui.animation.dropletSpring
import com.prismui.animation.riseAndFall
import com.prismui.foundation.BoxShadow
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.drawBoxShadows
import com.prismui.foundation.roundedSuperellipsePath
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.navigation.LocalNavigator
import com.prismui.navigation.NavigatorState
import com.prismui.navigation.PopScope
import com.prismui.navigation.Route
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

enum class PopupPlacement { OverAnchorEnd, OverAnchorStart, BelowPoint }

private const val SCREEN_MARGIN = 16f
private const val ANCHOR_OVERLAP = 8f
private const val AVOID_GAP = 8f
private const val CARD_INSET = 8f
private const val ITEM_RADIUS = AppCorner.md
private const val CARD_RADIUS = ITEM_RADIUS + CARD_INSET
private const val ITEM_ICON_SIZE = 20f
private const val DETAIL_GAP = 8f
private const val SUBMENU_ARROW_SIZE = 16f
private val itemPadding = EdgeInsets.symmetric(horizontal = 12f, vertical = 12f)
private val itemArrowPadding = EdgeInsets(12f, 12f, 8f, 12f)
private const val DIVIDER_HEIGHT = CARD_INSET * 2 + 1
private const val MAX_CONTENT_BLUR = 8f
private const val OVERSHOOT_PER_LONGEST_SIDE = 0.1f
private const val OPEN_DURATION = 450L
private const val DISMISS_DURATION = 500L
private const val SHRINK_DURATION = 200L
private const val DISMISS_SCALE = 0.8f
private const val OPEN_SECONDS = OPEN_DURATION / 1000.0
private const val DISMISS_SECONDS = DISMISS_DURATION / 1000.0

private val droplet = SpringSimulation(dropletSpring, 0.0, 1.0, 0.0)
private const val DROPLET_BLEND = 28f
private const val DROPLET_CONTENT_OUT = 0.1
private const val DROPLET_GLYPH_IN = 0.47
private val dropletGlyphCurve = Cubic(0.25, 0.1, 0.25, 1)
private val dropletAbsorbed = Interval(0.6, 0.9, Curves.easeInOut)
private val openSim = SpringSimulation(SpringDescription.withDampingRatio(mass = 1.0, stiffness = 400.0, ratio = 0.754), 0.0, 1.0, 0.0)
private val cornersSim = SpringSimulation(SpringDescription.withDampingRatio(mass = 1.0, stiffness = 324.0, ratio = 0.75), 1.0, 0.0, 0.0)
private const val CORNERS_DELAY = 0.07
private const val CORNERS_REACH_PER_WIDTH = 0.48f
private const val OPEN_CONTENT_BLUR = 4f
private const val OPEN_BLUR_BUMP = 1.9f
private const val UNSEEN_BLUR = 0.1f
private const val PLATTER_IN_CONTROL = 0.41f
private const val DROPLET_SHARE = 0.25f
private const val RIM_DEPTH = 8f
private const val GLYPH_UNDER_AT = 0.25f
private val bareControlMargin = EdgeInsets.symmetric(horizontal = 12f, vertical = 6f)
private const val DWELL_DURATION = 400L
private val unfoldSpring = SpringDescription.withDurationAndBounce(420, bounce = 0.15)
private val foldSpring = SpringDescription.withDurationAndBounce(340)

/** A menu's soft drop shadow. */
fun menuShadows(cs: ColorScheme, depth: Float = 1f): List<BoxShadow> {
    val strength = if (cs.brightness == Brightness.Dark) 1.5f else 1f
    return listOf(BoxShadow(cs.shadow.copy(alpha = 0.118f * strength * depth), Offset(0f, 8f), 29f))
}

private fun beyondRound(anchor: Rect) = Size(max(0f, anchor.width - anchor.height), max(0f, anchor.height - anchor.width))

private fun lerpR(a: Rect, b: Rect, t: Float) = Rect(a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t, a.right + (b.right - a.right) * t, a.bottom + (b.bottom - a.bottom) * t)
private fun lerpO(a: Offset, b: Offset, t: Float) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
private fun rectFromCenter(c: Offset, w: Float, h: Float) = Rect(c.x - w / 2, c.y - h / 2, c.x + w / 2, c.y + h / 2)
private fun Rect.expand(o: Rect) = Rect(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))

/** The press that opened a popup on its control, which hands its moves on to the menu. */
@Stable
internal class CarriedPress {
    var onMove: ((Offset) -> Unit)? = null
    var onRelease: ((Offset) -> Unit)? = null
    var onCancel: (() -> Unit)? = null
}

@Stable
internal class PopupSurfaceProbe {
    /** The part of the popup that returns into its control (window px), when not all. */
    var rectIn: (() -> Rect?)? = null
}

@Stable
internal class PopupScopeData(
    val platter: () -> Boolean,
    val press: CarriedPress,
    val surface: PopupSurfaceProbe,
    val runPicked: (() -> Unit) -> Unit,
    val unfold: () -> Unit,
)

internal val LocalPopupScope = compositionLocalOf<PopupScopeData?> { null }

/** Records the first surface fill under a popup anchor, as the platter starts from it. */
@Stable
internal class SourceColorProbe { var color: Color? = null }

internal val LocalSourceColorProbe = compositionLocalOf<SourceColorProbe?> { null }

/**
 * A popup anchored to a control: it grows out of the control's snapshot as
 * iOS 27 menus leave their button, and returns into it.
 */
@Stable
class AnchoredPopupRoute<T>(
    private val builder: @Composable () -> Unit,
    /** The control's rect in the navigator's (window) coordinates, px. */
    val anchorOf: () -> Rect?,
    override val barrierDismissible: Boolean = true,
    val placement: PopupPlacement = PopupPlacement.OverAnchorEnd,
    val elevated: Boolean = false,
    val sourceColor: Color = Color.Transparent,
    /** The control's snapshot, null until taken; a route with none shrinks as it fades. */
    val sourceImage: (() -> ImageBitmap?)? = null,
    val hasSource: Boolean = sourceImage != null,
    val bareSource: Boolean = false,
    val modal: Boolean = true,
    /** A rect (window px) the popup keeps clear of when there is room. */
    val avoid: Rect? = null,
) : Route<T>() {
    override val opaque = false
    override val transitionDurationMillis = OPEN_DURATION
    override val reverseTransitionDurationMillis: Long get() = if (!hasSource) SHRINK_DURATION else DISMISS_DURATION

    internal var unfolded by mutableStateOf(false)
    internal val press = CarriedPress()
    internal val surface = PopupSurfaceProbe()
    private val pin = PopupPin()

    /** Whether the platter shows rather than the cards. */
    internal val platter: Boolean
        get() {
            if (animation.status == AnimationStatus.Reverse) return hasSource
            return animation.value < 1.0 && !unfolded
        }

    // A controller reverses over the share it had run, so a popup closed while
    // opening would rush the return its morph times in full.
    override fun didPop(result: T?): Boolean {
        controller.reverseDurationMillis = (reverseTransitionDurationMillis / max(controller.value, 1e-3)).toLong()
        return super.didPop(result)
    }

    private fun dismiss() { if (isCurrent) navigator.pop() }

    /** A popup that returns into its control runs a picked item once landed. */
    internal fun runPicked(action: () -> Unit) {
        if (!hasSource) { action(); return }
        completer.invokeOnCompletion { finishedLater(action) }
    }

    private val pendingAfterReturn = mutableListOf<() -> Unit>()
    private fun finishedLater(action: () -> Unit) {
        pendingAfterReturn += action
    }

    override fun dispose() {
        pendingAfterReturn.forEach { it() }
        pendingAfterReturn.clear()
        super.dispose()
    }

    @Composable
    override fun BuildPage() {
        val cs = Theme.colorScheme
        SurfaceScope(SurfaceLevel.floatingOf(cs)) {
            CompositionLocalProvider(
                LocalPopupScope provides PopupScopeData({ platter }, press, surface, ::runPicked) { unfolded = true },
            ) { builder() }
        }
    }

    @Composable
    override fun BuildTransitions(page: @Composable () -> Unit) {
        if (elevated) ElevatedSurfaceTheme { Popup(page) } else Popup(page)
    }

    @Composable
    private fun Popup(page: @Composable () -> Unit) {
        val cs = Theme.colorScheme
        val padding = mediaPadding
        val insets = viewInsets
        val safe = EdgeInsets(padding.left + insets.left, padding.top + insets.top, padding.right + insets.right, padding.bottom + insets.bottom)
        var anchor by remember { mutableStateOf<Rect?>(null) }
        if (anchor == null) anchor = anchorOf() ?: Rect.Zero
        LaunchedEffect(Unit) {
            withFrameNanos { }
            anchorOf()?.let { if (it != anchor) anchor = it }
        }
        Box(Modifier.fillMaxSize()) {
            // The dismiss layer: a tap outside closes the popup.
            Box(
                Modifier.fillMaxSize().pointerInput(modal) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!modal) { dismiss(); return@awaitEachGesture }
                        down.consume()
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) { dismiss(); break }
                        }
                    }
                },
            )
            PopupLayout(anchor!!, safe, placement, avoid, pin) {
                PopupMorph(
                    route = this@AnchoredPopupRoute,
                    anchorInWindow = anchor!!,
                    surfaceColor = SurfaceLevel.floatingOf(cs).colorOf(cs),
                    shadows = menuShadows(cs),
                ) { page() }
            }
        }
    }
}

/** Keeps the top right corner the menu levels stack from while a sub menu unfolds. */
private class PopupPin {
    var key: Any? = null
    var size = IntSize.Zero
    var topRight = Offset.Zero
}

@Composable
private fun PopupLayout(
    anchor: Rect,
    safe: EdgeInsets,
    placement: PopupPlacement,
    avoid: Rect?,
    pin: PopupPin,
    content: @Composable () -> Unit,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    Layout(content, Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) { ms, c ->
        val d = density
        val ins = EdgeInsets(
            (safe.left + SCREEN_MARGIN) * d, (safe.top + SCREEN_MARGIN) * d,
            (safe.right + SCREEN_MARGIN) * d, (safe.bottom + SCREEN_MARGIN) * d,
        )
        val p = ms[0].measure(Constraints(0, max(0, (c.maxWidth - ins.horizontal).roundToInt()), 0, max(0, (c.maxHeight - ins.vertical).roundToInt())))
        val a = anchor.translate(-origin.x, -origin.y)
        val w = c.maxWidth.toFloat(); val h = c.maxHeight.toFloat()
        val maxX = w - ins.right - p.width
        val maxY = h - ins.bottom - p.height
        val placeKey = listOf(a, safe, placement, avoid)
        val pinned = if (pin.key == placeKey && pin.size == IntSize(c.maxWidth, c.maxHeight)) pin.topRight else null
        val (x, y) = if (pinned != null) (pinned.x - p.width) to pinned.y else when (placement) {
            PopupPlacement.OverAnchorEnd -> (a.right - p.width) to (a.top - ANCHOR_OVERLAP * d)
            PopupPlacement.OverAnchorStart -> a.left to (a.top - ANCHOR_OVERLAP * d)
            PopupPlacement.BelowPoint -> {
                var yy: Float? = null
                if (avoid != null) {
                    val av = avoid.translate(-origin.x, -origin.y)
                    val above = av.top - AVOID_GAP * d - p.height
                    val below = av.bottom + AVOID_GAP * d
                    yy = if (above >= ins.top) above else if (below <= maxY) below else null
                }
                a.left to (yy ?: if (a.bottom > maxY && a.top - p.height >= ins.top) a.top - p.height else a.bottom)
            }
        }
        val minY = if (placement == PopupPlacement.BelowPoint) ins.top else max(safe.top * d, min(ins.top, y))
        val px = x.coerceIn(ins.left, max(ins.left, maxX))
        val py = y.coerceIn(minY, max(minY, maxY))
        if (pinned == null) {
            pin.key = placeKey; pin.size = IntSize(c.maxWidth, c.maxHeight); pin.topRight = Offset(px + p.width, py)
        }
        layout(c.maxWidth, c.maxHeight) { placeExact(p, px, py) }
    }
}

private class Opening(val platter: Rect, val radius: Float, val droplet: Rect?, val progress: Float)

/** Grows the popup out of its anchor as iOS 27 menus leave their button, and returns it. */
@Composable
private fun PopupMorph(
    route: AnchoredPopupRoute<*>,
    anchorInWindow: Rect,
    surfaceColor: Color,
    shadows: List<BoxShadow>,
    content: @Composable () -> Unit,
) {
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val st = remember { MorphState() }
    val animation = route.animation
    // Remember where the opening stood when the close began.
    if (animation.status == AnimationStatus.Reverse && st.closingFrom == null) {
        st.closingFrom = animation.value
        st.closingFrame = if (animation.value >= 1) null else (animation.value * OPEN_SECONDS to route.platter)
        st.closingSurface = route.surface.rectIn?.invoke()?.let { r ->
            val c = coords ?: return@let null
            val o = c.positionInWindow()
            r.translate(-o.x, -o.y)
        }
    } else if (animation.status != AnimationStatus.Reverse) st.closingFrom = null
    val density = LocalDensity.current.density
    val contentLayer = rememberGraphicsLayer()
    val sourceLayer = rememberGraphicsLayer()
    val cs = Theme.colorScheme
    val glassScope = LocalLiquidGlass.current
    val pane = rememberLiquidGlassPane()
    val glassCtx = rememberGlassContext()
    val glass = if (glassScope.enabled) PlatterGlass(
        LiquidGlassStyle.regular(cs), LiquidGlassStyle.menu(cs), LiquidGlassRim.menu(cs),
        coarse = glassScope.quality == LiquidGlassQuality.Standard, pane = pane, context = glassCtx,
    ) else null
    ExactBox(
        Modifier
            .onGloballyPositioned { coords = it }
            .then(if (glass != null) Modifier.liquidGlassPane(pane) else Modifier)
            .drawWithContent {
                contentLayer.record { this@drawWithContent.drawContent() }
                val c = coords ?: return@drawWithContent
                val o = c.positionInWindow()
                val localAnchor = anchorInWindow.translate(-o.x, -o.y)
                val dropAnchor = if (route.bareSource) Rect(
                    localAnchor.left - bareControlMargin.left * density, localAnchor.top - bareControlMargin.top * density,
                    localAnchor.right + bareControlMargin.right * density, localAnchor.bottom + bareControlMargin.bottom * density,
                ) else localAnchor
                val m = MorphDraw(this, route, localAnchor, dropAnchor, surfaceColor, shadows, contentLayer, sourceLayer, glass)
                if (animation.status != AnimationStatus.Reverse) {
                    m.paintFrame(if (animation.value >= 1) null else (animation.value * OPEN_SECONDS to route.platter))
                    return@drawWithContent
                }
                val from = st.closingFrom ?: 1.0
                val dismissal = if (from <= 0) 1.0 else (1 - animation.value / from).coerceIn(0.0, 1.0)
                if (route.hasSource) {
                    m.paintReturn(st.closingFrame, dismissal * DISMISS_SECONDS, st.closingSurface)
                    return@drawWithContent
                }
                val shrink = Curves.easeOut.transform(dismissal).toFloat()
                val scale = 1 + (DISMISS_SCALE - 1) * shrink
                val origin = Offset(localAnchor.center.x.coerceIn(0f, size.width), localAnchor.center.y.coerceIn(0f, size.height))
                drawContext.canvas.save()
                drawContext.transform.scale(scale, scale, origin)
                drawContext.canvas.saveLayer(Rect(Offset.Zero, size).inflate(size.maxDimension), androidx.compose.ui.graphics.Paint().apply { alpha = 1 - shrink })
                m.paintFrame(st.closingFrame)
                drawContext.canvas.restore()
                drawContext.canvas.restore()
            },
    ) { CompositionLocalProvider(LocalInLiftedPane provides (glass != null)) { content() } }
}

/** The platter's glass: from a button's to a menu's as it opens. */
private class PlatterGlass(
    val from: LiquidGlassStyle,
    val to: LiquidGlassStyle,
    val rim: LiquidGlassRim,
    val coarse: Boolean,
    val pane: LiquidGlassPaneState,
    val context: GlassContext,
)

private class MorphState {
    var closingFrom: Double? = null
    var closingFrame: Pair<Double, Boolean>? = null
    var closingSurface: Rect? = null
}

private class MorphDraw(
    val s: DrawScope,
    val route: AnchoredPopupRoute<*>,
    val localAnchor: Rect,
    val dropAnchor: Rect,
    val surfaceColor: Color,
    val shadows: List<BoxShadow>,
    val contentLayer: androidx.compose.ui.graphics.layer.GraphicsLayer,
    val sourceLayer: androidx.compose.ui.graphics.layer.GraphicsLayer,
    val glass: PlatterGlass? = null,
) {
    val d = s.density

    fun bareGlassOpening(time: Double): Float = if (route.bareSource) min(1.0, time / BARE_GLASS_IN).toFloat() else 1f

    /** The platter's pane over [outline]: its own corners merged, a goo of it and the droplet apart. */
    fun paintGlass(platter: Rect, radius: Float, droplet: Rect?, blend: Float, merged: Boolean, outline: Path, style: LiquidGlassStyle, rim: LiquidGlassRim?, opacity: Float) {
        val g = glass ?: return
        val bounds = outline.getBounds()
        val shape = if (merged || droplet == null) LiquidGlassShape.Corners(CornerRadii.all(radius / d))
        else {
            val local = Path().apply { addPath(outline, -bounds.topLeft) }
            fun dp(r: Rect) = Rect((r.left - bounds.left) / d, (r.top - bounds.top) / d, (r.right - bounds.left) / d, (r.bottom - bounds.top) / d)
            LiquidGlassShape.Goo(local, listOf(dp(platter), dp(droplet)), listOf(blend / d), firstRadius = max(radius / d, 1e-3f))
        }
        s.drawLiquidGlass(g.pane, g.context, if (merged || droplet == null) platter else bounds, shape, style, rim = rim, opacity = opacity, hold = true)
    }
    val size = s.size

    fun glyphIn(droplet: Rect): Rect = rectFromCenter(
        droplet.center,
        droplet.width * localAnchor.width / dropAnchor.width,
        droplet.height * localAnchor.height / dropAnchor.height,
    )

    fun openingOf(time: Double, card: Rect): Opening {
        val anchor = dropAnchor
        val progress = openSim.x(time).toFloat()
        val scale = (PLATTER_IN_CONTROL * min(anchor.width, anchor.height) / card.width).let { it + (1 - it) * progress }
        val height = card.width + (card.height - card.width) * progress
        val toCard = card.center.y - anchor.center.y
        val distance = abs(toCard)
        val dip = if (!route.hasSource) 0f else (sign(toCard) * (min(1f, distance / (30 * d)) * 23 * d + 0.124f * distance) * riseAndFall(time, 0.098, 3.3)).toFloat()
        val beyond = beyondRound(anchor).let { Size(it.width * (1 - progress).coerceIn(0f, 1f), it.height * (1 - progress).coerceIn(0f, 1f)) }
        val platter = rectFromCenter(
            lerpO(anchor.center, card.center, progress) + Offset(0f, dip),
            max(0f, card.width * scale + beyond.width),
            max(0f, height * scale + beyond.height),
        )
        val corners = CARD_RADIUS * d + card.width * CORNERS_REACH_PER_WIDTH * cornersSim.x(max(0.0, time - CORNERS_DELAY)).toFloat()
        var drop: Rect? = null
        if (route.hasSource) {
            val share = 1 + (DROPLET_SHARE - 1) * progress
            val inner = card.inflate(-(max(anchor.width, anchor.height) * DROPLET_SHARE / 2 + DROPLET_BLEND * d + RIM_DEPTH * d))
            val sunk = lerpO(anchor.center, card.center, DROPLET_SHARE)
            val target = if (inner.width <= 0 || inner.height <= 0) card.center else Offset(sunk.x.coerceIn(inner.left, inner.right), sunk.y.coerceIn(inner.top, inner.bottom))
            drop = rectFromCenter(lerpO(anchor.center, target, progress), anchor.width * share, anchor.height * share)
        }
        return Opening(platter, max(0f, min(height / 2, corners) * scale), drop, progress)
    }

    fun contentTransformDraw(rect: Rect, scale: Float, alpha: Float, blur: Float, source: Rect = Rect(Offset.Zero, size)) {
        if (alpha <= 0f) return
        contentLayer.alpha = alpha
        contentLayer.renderEffect = if (blur >= UNSEEN_BLUR) BlurEffect(blur * d, blur * d) else null
        with(s) {
            drawContext.canvas.save()
            drawContext.transform.translate(rect.center.x, rect.center.y)
            drawContext.transform.scale(scale, scale, Offset.Zero)
            drawContext.transform.translate(-source.center.x, -source.center.y)
            drawLayer(contentLayer)
            drawContext.canvas.restore()
        }
    }

    fun paintShadows(path: Path, rect: Rect, radius: Float, strength: Float) {
        if (strength <= 0f) return
        val reach = shadows.maxOfOrNull { it.blurSigma * 3 * d + it.offset.getDistance() * d } ?: 0f
        val clip = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(path.getBounds().inflate(reach))
            addPath(path)
        }
        with(s) {
            clipPath(clip) {
                drawBoxShadows(AppShape.all(radius / d), rect, shadows.map { it.copy(color = it.color.copy(alpha = it.color.alpha * strength)) })
            }
        }
    }

    fun paintSource(rect: Rect, opacity: Float, blur: Float = 0f) {
        val image = route.sourceImage?.invoke() ?: return
        if ((opacity * 255).roundToInt() == 0) return
        sourceLayer.alpha = opacity
        sourceLayer.renderEffect = if (blur > 0f) BlurEffect(blur * d, blur * d) else null
        with(s) {
            sourceLayer.record(IntSize(image.width, image.height)) { drawImage(image) }
            drawContext.canvas.save()
            drawContext.transform.translate(rect.left, rect.top)
            drawContext.transform.scale(rect.width / image.width, rect.height / image.height, Offset.Zero)
            drawLayer(sourceLayer)
            drawContext.canvas.restore()
        }
    }

    fun paintFrame(frame: Pair<Double, Boolean>?) {
        val full = Rect(Offset.Zero, size)
        if (frame == null || size.width <= 0 || size.height <= 0) {
            contentTransformDraw(full, 1f, 1f, 0f)
            return
        }
        val (time, platterShows) = frame
        val o = openingOf(time, full)
        if (route.hasSource && route.sourceImage?.invoke() == null) return
        if (!platterShows) {
            contentTransformDraw(o.platter, o.platter.width / size.width, 1f, 0f)
            return
        }
        val settled = o.progress.coerceIn(0f, 1f)
        val clip = roundedSuperellipsePath(o.platter, CornerRadii.all(o.radius))
        val depth = if (o.droplet == null) RIM_DEPTH * d else gooPairDepth(o.platter, o.radius, o.droplet, DROPLET_BLEND * d)
        val merged = depth >= 0
        val outline = if (merged) clip else gooPairOutline(o.platter, o.radius, o.droplet!!, DROPLET_BLEND * d, coarse = glass?.coarse ?: false)
        if (glass != null) {
            // Frosted as the card, shadowed after.
            val rim = if (merged) glass.rim.scale(settled * min(1f, depth / (RIM_DEPTH * d))) else null
            val style = LiquidGlassStyle.lerp(glass.from, glass.to, settled).copy(blur = glass.to.blur)
            paintGlass(o.platter, o.radius, o.droplet, DROPLET_BLEND * d, merged, outline, style, rim, bareGlassOpening(time))
        }
        paintShadows(outline, o.platter, o.radius, settled)
        s.drawPath(outline, if (glass == null) lerp(route.sourceColor, surfaceColor, settled) else route.sourceColor.copy(alpha = route.sourceColor.alpha * (1 - settled)))
        if (o.droplet != null) {
            val under = min(1f, settled / GLYPH_UNDER_AT)
            paintSource(glyphIn(o.droplet), 1 - under, OPEN_CONTENT_BLUR * under)
        }
        if (settled > 0) {
            val blur = sqrt((OPEN_CONTENT_BLUR * (1 - settled)).pow(2) + (OPEN_BLUR_BUMP * riseAndFall(time, 0.069, 2.1).toFloat()).pow(2))
            with(s) { clipPath(clip) { contentTransformDraw(o.platter, o.platter.width / size.width, settled, blur) } }
        }
    }

    fun paintReturn(start: Pair<Double, Boolean>?, time: Double, closingSurface: Rect?) {
        if (route.sourceImage?.invoke() == null) return
        val anchor = dropAnchor
        val bounds = Rect(Offset.Zero, size)
        val card = closingSurface ?: bounds
        if (card.width <= 0 || card.height <= 0) return
        val opening = start?.let { openingOf(it.first, card) }
        val from = opening?.platter ?: card
        val fromRadius = opening?.radius ?: CARD_RADIUS * d
        val fromDroplet = opening?.droplet ?: rectFromCenter(lerpO(anchor.center, from.center, DROPLET_SHARE), anchor.width * DROPLET_SHARE, anchor.height * DROPLET_SHARE)
        val ringing = (1 - Curves.easeIn.transform(((time - 0.4) / 0.1).coerceIn(0.0, 1.0))).toFloat()
        val progress = (1 + (droplet.x(time) - 1) * ringing).toFloat()
        val toCard = from.center.y - anchor.center.y
        val away = sign(toCard)
        val dip = (min(0.21f * abs(toCard), 22f * d) * riseAndFall(time, 0.072, 2.4)).toFloat()
        val lift = (min(0.25f * abs(toCard), 19f * d) * riseAndFall(time, 0.176, 4.9)).toFloat()
        val scale = 1 + (PLATTER_IN_CONTROL * min(anchor.width, anchor.height) / max(from.width, from.height) - 1) * progress
        val beyond = beyondRound(anchor).let { Size(it.width * progress.coerceIn(0f, 1f), it.height * progress.coerceIn(0f, 1f)) }
        val platter = rectFromCenter(
            lerpO(from.center, anchor.center, progress) + Offset(0f, away * dip * ringing),
            max(0f, from.width * scale + beyond.width),
            max(0f, (from.height + (from.width - from.height) * progress) * scale + beyond.height),
        )
        val platterRadius = max(0f, (fromRadius + (from.width / 2 - fromRadius) * progress) * scale)
        val drop = rectFromCenter(
            lerpO(fromDroplet.center, anchor.center, progress) - Offset(0f, away * lift * ringing),
            fromDroplet.width + (anchor.width - fromDroplet.width) * progress,
            fromDroplet.height + (anchor.height - fromDroplet.height) * progress,
        )
        val absorbed = dropletAbsorbed.transform((time / DISMISS_SECONDS).coerceIn(0.0, 1.0)).toFloat()
        val blend = DROPLET_BLEND * d * min(1f, (time / 0.05).toFloat()) * (1 - absorbed)
        val outline = gooPairOutline(platter, platterRadius, drop, blend, coarse = glass?.coarse ?: false)
        val reveal = (opening?.progress?.coerceIn(0f, 1f) ?: 1f) * (1 - Curves.easeOut.transform((time / DROPLET_CONTENT_OUT).coerceIn(0.0, 1.0)).toFloat())
        val remaining = (1 - progress).coerceIn(0f, 1f)
        if (glass != null) {
            val style = LiquidGlassStyle.lerp(glass.from, glass.to, remaining).copy(blur = glass.to.blur + (glass.from.blur - glass.to.blur) * absorbed)
            val opacity = if (route.bareSource) min(bareGlassOpening(start?.first ?: BARE_GLASS_IN), 1 - absorbed) else 1f
            paintGlass(platter, platterRadius, drop, blend, false, outline, style, null, opacity)
        }
        // Returning cards keep their own shadow as they fade into the platter's; on glass the platter holds throughout.
        paintShadows(outline, platter, platterRadius, remaining * (if (glass == null) 1 - reveal else 1f))
        s.drawPath(outline, if (glass == null) lerp(surfaceColor, route.sourceColor, progress) else route.sourceColor.copy(alpha = route.sourceColor.alpha * (1 - remaining)))
        paintSource(glyphIn(drop), (0.2 + 0.8 * dropletGlyphCurve.transform((time / DROPLET_GLYPH_IN).coerceIn(0.0, 1.0))).toFloat())
        if (reveal > 0 && size.width > 0) {
            contentTransformDraw(platter, min(platter.width / card.width, platter.height / card.height), reveal, MAX_CONTENT_BLUR * (1 - reveal), card)
        }
    }
}

/**
 * Opens a popup out of the button [targetBuilder] builds. A press on the button
 * opens it at once, as iOS menus do, so the finger can slide on into the menu
 * and let go on an item.
 */
@Composable
fun PopupAnchor(
    targetBuilder: @Composable (open: () -> Unit) -> Unit,
    popupBuilder: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    placement: PopupPlacement = PopupPlacement.OverAnchorEnd,
    /** Whether the target shows no surface of its own at rest, as a bar's title. */
    bare: Boolean = false,
    /** Whether the target takes taps; a disabled one opens nothing. */
    enabled: Boolean = true,
) {
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val cs = Theme.colorScheme
    val glass = LocalLiquidGlass.current.enabled
    val elevated = ElevatedSurfaceTheme.isIn
    val inScroll = LocalInScrollView.current
    val view = LocalView.current
    val elastic = LocalElasticPress.current
    val probe = remember { SourceColorProbe() }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var hidden by remember { mutableStateOf(false) }
    var route by remember { mutableStateOf<AnchoredPopupRoute<Unit>?>(null) }
    var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    val layer = rememberGraphicsLayer()
    val slop = LocalViewConfiguration.current.touchSlop

    fun sourceColor(): Color {
        val c = probe.color
        if (c != null && c.alpha > 0f) return c
        if (glass) return Color.Transparent
        return SurfaceLevel.floatingOf(cs).colorOf(cs)
    }

    fun open() {
        if (route != null || nav == null) return
        snapshot = null
        val r = AnchoredPopupRoute<Unit>(
            builder = popupBuilder,
            anchorOf = { coords?.takeIf { it.isAttached }?.boundsInWindow() },
            placement = placement,
            elevated = elevated,
            sourceColor = if (bare) Color.Transparent else sourceColor(),
            sourceImage = { snapshot },
            bareSource = bare,
        )
        route = r
        nav.push(r)
        r.controller.addStatusListener { if (it == AnimationStatus.Dismissed) hidden = false }
        r.completer.invokeOnCompletion {
            if (route === r) route = null
        }
        // The control repaints its ink as it is pressed, so it is captured a frame on.
        scope.launch {
            withFrameNanos { }
            if (!r.isActive) return@launch
            snapshot = layer.toImageBitmap()
            hidden = true
        }
        scope.launch {
            // Reveal once the route has gone, whatever closed it.
            r.completer.await()
            while (!r.controller.isDismissed && r.navigator.routes.contains(r)) withFrameNanos { }
            hidden = false
            route = null
        }
    }

    val gesture = Modifier.pointerInput(enabled, inScroll) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (route != null) return@awaitEachGesture
            var pressed = false
            var moved = false
            val timer = if (inScroll) scope.launch { delay(100); pressed = true; open(); elastic?.release() } else null
            if (!inScroll) { pressed = true; open(); scope.launch { elastic?.release() } }
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (!pressed && (c.position - down.position).getDistance() > slop) { timer?.cancel(); return@awaitEachGesture }
                // The press is the popup's now: the button's tap and tooltip stand down.
                if (pressed) c.consume()
                if (!c.pressed) {
                    if (!pressed) { timer?.cancel(); pressed = true; open() }
                    if (moved) route?.press?.onRelease?.invoke(c.position + (coords?.positionInWindow() ?: Offset.Zero))
                    return@awaitEachGesture
                }
                if (pressed) {
                    moved = moved || (c.position - down.position).getDistance() > slop
                    if (moved) route?.press?.onMove?.invoke(c.position + (coords?.positionInWindow() ?: Offset.Zero))
                }
            }
            if (pressed) route?.press?.onCancel?.invoke()
            @Suppress("UNUSED_EXPRESSION") view
        }
    }
    probe.color = null
    CompositionLocalProvider(LocalSourceColorProbe provides probe) {
        ExactBox(
            modifier
                .onGloballyPositioned { coords = it }
                .then(gesture)
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    if (!hidden) drawLayer(layer)
                },
        ) { targetBuilder(::open) }
    }
}

/** A menu item: a label, an optional glyph, detail, subtitle, check or sub menu. */
@Immutable
data class PopupMenuItem(
    val label: String,
    /** Follows [label] on its line in the secondary color, such as a count. */
    val detail: String? = null,
    val subtitle: String? = null,
    val glyph: Glyph? = null,
    val onPressed: (() -> Unit)? = null,
    val danger: Boolean = false,
    val checked: Boolean? = null,
    /** iOS's keepsMenuPresented, for one of several choices. */
    val keepsOpen: Boolean = false,
    /** Sets this item and those after it apart, as an inline section. */
    val section: PopupMenuSection? = null,
    val subItems: List<PopupMenuItem> = emptyList(),
)

@Immutable
data class PopupMenuSection(val title: String? = null)

private const val MENU_MIN_WIDTH = 160f
private const val MENU_MAX_WIDTH = 280f
private const val DEFAULT_MAX_VISIBLE_ITEMS = 7
private const val HEADER_INDEX = -1
private const val LEVEL_WIDTH_SCALE = 1.12f
private const val LEVEL_SCALE_STEP = 0.05f
private const val LEVEL_FADE_STEP = 0.2f
private const val LEVEL_SHADOW_STEP = 1f / 3
private const val MIN_SHADOW = 1f / 6
private const val WIDTH_SPAN = 0.3f
private const val BARE_GLASS_IN = 0.1
private const val GLASS_SPAN_END = 0.35

object PopupMenuDefaults {
    val labelMaxWidth: Float = MENU_MAX_WIDTH - 2 * CARD_INSET - itemPadding.horizontal
}

private class MenuStep(val index: Int, val itemTop: Float, val itemHeight: Float, val cardWidth: Float)

private class MenuLevel(
    val items: List<PopupMenuItem>,
    val top: Float,
    val fromWidth: Float,
    val minWidth: Float,
    val maxWidth: Float,
    val owner: PopupMenuItem? = null,
    val step: MenuStep? = null,
)

private fun span(t: Double, begin: Double, end: Double) = ((t - begin) / (end - begin)).coerceIn(0.0, 1.0)

/** A row's hit area for the menu's own press tracking. */
private class RowEntry(val index: Int, var onTap: (() -> Unit)?, var togglesSubMenu: Boolean, var coords: LayoutCoordinates? = null)

@Stable
private class MenuState(scope: kotlinx.coroutines.CoroutineScope) {
    val unfold = AnimationController(scope, 1.0, lowerBound = Double.NEGATIVE_INFINITY, upperBound = Double.POSITIVE_INFINITY)
    val path = mutableStateListOf<MenuStep>()
    var folding by mutableStateOf(false)
    var pressed by mutableStateOf<Int?>(null)
    var landed = false
    var carrying = false
    val toggled = mutableStateListOf<PopupMenuItem>()
    val rows = mutableListOf<RowEntry>()
    var dwell: kotlinx.coroutines.Job? = null
    var stack: LayoutCoordinates? = null
    val cardRects = HashMap<Int, () -> Rect?>()
}

/** The menu a popup holds: rows, sections, sub menus that unfold over it. */
@Composable
fun PopupMenu(items: List<PopupMenuItem>, modifier: Modifier = Modifier, maxVisibleItems: Int? = null) {
    val scope = rememberCoroutineScope()
    val st = remember { MenuState(scope) }
    DisposableEffect(Unit) { onDispose { st.unfold.dispose(); st.dwell?.cancel() } }
    val popup = LocalPopupScope.current
    val nav = LocalNavigator.current
    val view = LocalView.current
    val cs = Theme.colorScheme
    val density = LocalDensity.current.density
    val elasticHolder = remember { arrayOfNulls<ElasticPressHandle>(1) }

    fun springTo(target: Double, spring: SpringDescription) =
        st.unfold.animateWith(SpringSimulation(spring, st.unfold.value, target, st.unfold.velocity))

    fun unfoldTop() { springTo(1.0, unfoldSpring).invokeOnCompletion { if (!st.folding) st.unfold.value = 1.0 } }

    fun levels(): List<MenuLevel> {
        val out = mutableListOf(MenuLevel(items, 0f, MENU_MIN_WIDTH, MENU_MIN_WIDTH, MENU_MAX_WIDTH))
        for (step in st.path) {
            val parent = out.last()
            if (step.index >= parent.items.size) break
            val item = parent.items[step.index]
            if (item.subItems.isEmpty()) break
            val fromWidth = max(step.cardWidth, parent.minWidth)
            val minWidth = fromWidth * LEVEL_WIDTH_SCALE
            out += MenuLevel(item.subItems, max(0f, step.itemTop - CARD_INSET), fromWidth, minWidth, max(minWidth, MENU_MAX_WIDTH), item, step)
        }
        return out
    }

    fun push(itemCoords: LayoutCoordinates?, index: Int) {
        val stack = st.stack
        val placed = itemCoords != null && stack != null && itemCoords.isAttached && stack.isAttached
        popup?.unfold?.invoke()
        st.folding = false
        st.path.add(
            MenuStep(
                index,
                if (placed) stack.localPositionOf(itemCoords, Offset.Zero).y / density else 0f,
                if (placed) itemCoords.size.height / density else 0f,
                if (placed) itemCoords.size.width / density + 2 * CARD_INSET else MENU_MIN_WIDTH,
            ),
        )
        st.unfold.value = 0.0
        unfoldTop()
    }

    fun pop() {
        if (st.path.isEmpty() || st.folding) return
        st.folding = true
        springTo(0.0, foldSpring).invokeOnCompletion {
            if (!st.folding) return@invokeOnCompletion
            st.folding = false
            val step = st.path.removeAt(st.path.size - 1)
            if (st.pressed == HEADER_INDEX) st.pressed = step.index
            st.unfold.value = 1.0
        }
    }

    fun toggleTop() {
        if (!st.folding) { pop(); return }
        st.folding = false
        unfoldTop()
    }

    fun isChecked(item: PopupMenuItem) = (item.checked ?: false) != st.toggled.contains(item)
    fun toggle(item: PopupMenuItem, onPressed: () -> Unit) {
        if (!st.toggled.remove(item)) st.toggled.add(item)
        onPressed()
    }
    fun select(onPressed: () -> Unit) {
        nav?.pop()
        val run = popup?.runPicked
        if (run == null) onPressed() else run(onPressed)
    }

    fun rowAt(position: Offset): RowEntry? {
        for (r in st.rows.toList().asReversed()) {
            val c = r.coords ?: continue
            if (!c.isAttached) continue
            if (c.boundsInWindow().contains(position)) return r
        }
        return null
    }

    fun hold(row: RowEntry?) {
        st.dwell?.cancel()
        st.landed = false
        val onTap = row?.onTap
        val index = if (onTap == null) null else row.index
        st.pressed = index
        if (onTap == null || !row.togglesSubMenu) return
        st.dwell = scope.launch {
            delay(DWELL_DURATION)
            if (st.pressed != index) return@launch
            onTap()
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            st.pressed = HEADER_INDEX
            st.landed = true
        }
    }
    fun slidePress(position: Offset) {
        val row = rowAt(position)
        val index = if (row?.onTap == null) null else row.index
        if (index == st.pressed) return
        if (index != null) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        hold(row)
    }
    fun cancelPress() {
        st.dwell?.cancel()
        st.landed = false
        if (st.pressed != null) st.pressed = null
    }
    fun endPress(position: Offset) {
        val onTap = if (st.landed) null else rowAt(position)?.onTap
        cancelPress()
        onTap?.invoke()
    }

    // The press that opened the menu on its control.
    popup?.press?.let { p ->
        p.onMove = { pos ->
            if (!st.carrying && !(popup.platter())) { st.carrying = true; elasticHolder[0]?.press(pos) }
            if (st.carrying) elasticHolder[0]?.drag(pos)
            slidePress(pos)
        }
        p.onRelease = { pos -> st.carrying = false; elasticHolder[0]?.release(); endPress(pos) }
        p.onCancel = { st.carrying = false; elasticHolder[0]?.release(); cancelPress() }
    }
    popup?.surface?.rectIn = {
        val top = levels().size - 1
        if (top == 0) null else st.cardRects[top]?.invoke()
    }

    val lv = levels()
    val topIndex = lv.size - 1
    st.rows.clear()
    val platter = popup?.platter?.invoke() ?: false

    PopScope(canPop = topIndex == 0, onPopInvoked = { didPop, _ -> if (!didPop) pop() }) {
        ElasticPress(modifier, enabled = !platter, pullPastEdges = true) {
            elasticHolder[0] = LocalElasticPress.current
            Box(
                Modifier
                    .onGloballyPositioned { st.stack = it }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val origin = st.stack?.positionInWindow() ?: Offset.Zero
                            val row = rowAt(down.position + origin) ?: return@awaitEachGesture
                            hold(row)
                            while (true) {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) {
                                    // The menu takes the release, so the row's own tap stands down.
                                    c.consume()
                                    endPress(c.position + origin)
                                    return@awaitEachGesture
                                }
                                val f = awaitPointerEvent(PointerEventPass.Final)
                                val fc = f.changes.firstOrNull { it.id == down.id } ?: break
                                if (fc.isConsumed) { cancelPress(); return@awaitEachGesture }
                                slidePress(c.position + origin)
                            }
                            cancelPress()
                        }
                    },
                contentAlignment = Alignment.TopEnd,
            ) {
                for (index in 0..topIndex) {
                    key(index) {
                        Padded(EdgeInsets(top = lv[index].top), Modifier.align(Alignment.TopEnd)) {
                            MenuLevelCard(
                                level = lv[index],
                                depth = topIndex - index,
                                pivot = if (index < topIndex) st.path[index].itemTop - lv[index].top else 0f,
                                covered = if (index < topIndex) st.path[index].index else null,
                                st = st,
                                cs = cs,
                                platter = platter,
                                maxVisibleItems = maxVisibleItems,
                                cardIndex = index,
                                onPop = ::pop,
                                isChecked = ::isChecked,
                                buildItemTap = { item, idx, coordsOf ->
                                    when {
                                        item.subItems.isNotEmpty() -> ({ push(coordsOf(), idx) })
                                        item.onPressed == null -> null
                                        item.keepsOpen -> ({ toggle(item, item.onPressed) })
                                        else -> ({ select(item.onPressed) })
                                    }
                                },
                                onToggleTop = ::toggleTop,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuLevelCard(
    level: MenuLevel,
    depth: Int,
    pivot: Float,
    covered: Int?,
    st: MenuState,
    cs: ColorScheme,
    platter: Boolean,
    maxVisibleItems: Int?,
    cardIndex: Int,
    onPop: () -> Unit,
    isChecked: (PopupMenuItem) -> Boolean,
    buildItemTap: (PopupMenuItem, Int, () -> LayoutCoordinates?) -> (() -> Unit)?,
    onToggleTop: () -> Unit,
) {
    val receding = depth > 0
    val step = if (receding) null else level.step
    val unfold = st.unfold.value
    val settled = unfold.coerceIn(0.0, 1.0).toFloat()
    val widthT = if (step == null) 1f else (settled / WIDTH_SPAN).coerceIn(0f, 1f)
    val distance = if (receding) depth - 1 + settled else 0f
    val scale = max(0f, 1 - LEVEL_SCALE_STEP * distance)
    val shadow = if (receding) max(MIN_SHADOW, 1 - distance * LEVEL_SHADOW_STEP) else if (step == null) 1f else settled
    val fill = SurfaceLevel.floatingOf(cs).colorOf(cs)
    val dim = cs.surface.copy(alpha = min(0.4f, LEVEL_FADE_STEP * distance))
    val minW = level.fromWidth + (level.minWidth - level.fromWidth) * widthT
    val maxW = level.fromWidth + (level.maxWidth - level.fromWidth) * widthT
    val rowExtent = itemPadding.vertical + AppTextStyle.Subheadline.leading * textScale
    val maxVisible = maxVisibleItems ?: DEFAULT_MAX_VISIBLE_ITEMS
    val maxH = if (level.owner != null) Float.POSITIVE_INFINITY else 2 * CARD_INSET + (maxVisible + 0.5f) * rowExtent
    val grow = if (step == null) 1f else unfold.toFloat()
    val origin = step?.let { (it.itemTop - level.top) to it.itemHeight }
    var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val density = LocalDensity.current.density
    fun cardRect(size: Size): Rect {
        val bounds = Rect(Offset.Zero, size)
        val o = origin ?: return bounds
        val item = Rect(CARD_INSET * density, o.first * density, size.width - CARD_INSET * density, (o.first + o.second) * density)
        return lerpR(item, bounds, grow)
    }
    val radius = if (origin == null) CARD_RADIUS else max(0f, ITEM_RADIUS + (CARD_RADIUS - ITEM_RADIUS) * grow)
    st.cardRects[cardIndex] = {
        cardCoords?.takeIf { it.isAttached }?.let { c ->
            val r = cardRect(Size(c.size.width.toFloat(), c.size.height.toFloat()))
            val w = c.localToWindow(r.topLeft)
            val br = c.localToWindow(r.bottomRight)
            Rect(w, br)
        }
    }
    val shadows = menuShadows(cs, shadow)
    val glassOn = LocalLiquidGlass.current.enabled
    val glassSpan = (unfold / GLASS_SPAN_END).coerceIn(0.0, 1.0).toFloat()
    val glassStyle = if (!glassOn) null else LiquidGlassStyle.menu(cs).let { if (step == null) it else it.scale(glassSpan) }
    val glassRim = if (!glassOn) null else LiquidGlassRim.menu(cs).let { if (step == null) it else it.scale(glassSpan) }
    val pane = rememberLiquidGlassPane()
    val glassCtx = rememberGlassContext()
    Box(
        Modifier
            .onGloballyPositioned { cardCoords = it }
            .then(if (glassOn) Modifier.liquidGlassPane(pane) else Modifier)
            .graphicsLayer {
                alpha = if (receding && platter) 0f else 1f
                scaleX = scale; scaleY = scale
                transformOrigin = TransformOrigin(1f, if (size.height > 0) pivot * density / size.height else 0f)
            }
            .pointerInput(receding) {
                if (!receding) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    // A card behind a sub menu takes a tap as one outside it.
                    val up = awaitPointerEvent()
                    if (up.changes.all { !it.pressed }) onPop()
                }
            }
            .drawWithContent {
                val rect = cardRect(size)
                if (rect.width <= 0 || rect.height <= 0) return@drawWithContent
                val shape = roundedSuperellipsePath(rect, CornerRadii.all(radius * density))
                if (glassStyle == null) {
                    drawBoxShadows(AppShape.all(radius), rect, shadows)
                    drawPath(shape, fill)
                } else if (!platter) {
                    drawLiquidGlass(
                        pane, glassCtx, rect, LiquidGlassShape.Corners(CornerRadii.all(radius)), glassStyle,
                        shadows = shadows, rim = glassRim, hold = true,
                    )
                }
                clipPath(shape) {
                    this@drawWithContent.drawContent()
                    if (dim.alpha > 0f) drawPath(shape, dim)
                }
            }
            .then(Modifier.widthIn(minW, maxW, maxH)),
        // ConstrainedBox hands its minimum on, so the rows stretch to the card.
        propagateMinConstraints = true,
    ) {
        ActivateBox(active = !receding) {
            Surface(color = null) {
                Padded(EdgeInsets.all(CARD_INSET)) {
                    ExactBox(Modifier.verticalScroll(rememberScrollState())) {
                        IntrinsicWidthBox {
                            MenuContent(level, active = !receding, covered = covered, st = st, cs = cs, isChecked = isChecked, buildItemTap = buildItemTap, onToggleTop = onToggleTop)
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.widthIn(minW: Float, maxW: Float, maxH: Float) = this.then(
    Modifier.layout { m, c ->
        val minPx = (minW * density).roundToInt().coerceAtMost(c.maxWidth)
        val maxPx = (maxW * density).roundToInt().coerceIn(minPx, c.maxWidth)
        val maxHPx = if (maxH.isInfinite()) c.maxHeight else (maxH * density).roundToInt().coerceAtMost(c.maxHeight)
        val p = m.measure(Constraints(minPx, maxPx, 0, maxHPx))
        layout(p.width, p.height) { p.place(0, 0) }
    },
)

/** IntrinsicWidth: the child laid out at its max intrinsic width within the constraints. */
@Composable
private fun IntrinsicWidthBox(content: @Composable () -> Unit) {
    Layout(content) { ms, c ->
        val w = ms.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }.coerceIn(c.minWidth, c.maxWidth)
        val ps = ms.map { it.measure(c.copy(minWidth = w, maxWidth = w)) }
        layout(w, ps.maxOf { it.height }) { ps.forEach { it.place(0, 0) } }
    }
}

@Composable
private fun MenuContent(
    level: MenuLevel,
    active: Boolean,
    covered: Int?,
    st: MenuState,
    cs: ColorScheme,
    isChecked: (PopupMenuItem) -> Boolean,
    buildItemTap: (PopupMenuItem, Int, () -> LayoutCoordinates?) -> (() -> Unit)?,
    onToggleTop: () -> Unit,
) {
    val owner = level.owner
    val itemsBlock: @Composable () -> Unit = {
        level.items.forEachIndexed { index, item ->
            item.section?.let { section ->
                if (index > 0) Divider(height = DIVIDER_HEIGHT, thickness = 1f)
                section.title?.let { SectionTitle(it) }
            }
            ExactBox(Modifier.graphicsLayer { alpha = if (index == covered) 0f else 1f }) {
                var coords: LayoutCoordinates? = null
                val tap = buildItemTap(item, index) { coords }
                MenuRow(item, index, tap, pressed = active && st.pressed == index, st = st, cs = cs, isChecked = isChecked, onCoords = { coords = it })
            }
        }
    }
    if (owner == null) {
        FlutterColumn(stretch = true) { itemsBlock() }
        return
    }
    val unfold = st.unfold.value
    FlutterColumn(stretch = true) {
        MenuRow(
            owner, HEADER_INDEX, onToggleTop, pressed = active && st.pressed == HEADER_INDEX, st = st, cs = cs, isChecked = isChecked,
            arrowTurns = if (active) (span(unfold, 0.0, 1.0) * 0.25).toFloat() else 0.25f,
        )
        ActivateBox(active = !(active && st.folding)) {
            ExactBox(Modifier.graphicsLayer { alpha = if (active) span(st.unfold.value, 0.05, 0.4).toFloat() else 1f }) {
                FlutterColumn(stretch = true) {
                    Divider(height = DIVIDER_HEIGHT, thickness = 1f)
                    itemsBlock()
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Padded(EdgeInsets(12f, 8f, 12f, 2f)) {
        EmojiText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = AppTextStyle.Footnote.of().copy(color = Theme.colorScheme.onSurfaceVariant))
    }
}

@Composable
private fun MenuRow(
    item: PopupMenuItem,
    index: Int,
    onTap: (() -> Unit)?,
    pressed: Boolean,
    st: MenuState,
    cs: ColorScheme,
    isChecked: (PopupMenuItem) -> Boolean,
    arrowTurns: Float? = null,
    onCoords: ((LayoutCoordinates) -> Unit)? = null,
) {
    val enabled = onTap != null
    val color = if (item.danger) cs.error else cs.onSurface
    val fg = if (enabled) color else color.opacity30
    val arrow: (@Composable () -> Unit)? = when {
        item.subItems.isNotEmpty() -> ({
            ExactBox(Modifier.graphicsLayer { rotationZ = (arrowTurns ?: 0f) * 360f }) {
                GlyphIcon(Glyphs.chevronForward, size = SUBMENU_ARROW_SIZE, color = fg)
            }
        })
        isChecked(item) -> ({ GlyphIcon(Glyphs.check, size = SUBMENU_ARROW_SIZE, color = fg) })
        else -> null
    }
    val entry = remember { RowEntry(index, onTap, false) }
    entry.onTap = onTap
    entry.togglesSubMenu = item.subItems.isNotEmpty() && !(index == HEADER_INDEX && st.folding)
    st.rows += entry
    val dark = Theme.brightness == Brightness.Dark
    PressRegion(
        modifier = Modifier.onGloballyPositioned { entry.coords = it; onCoords?.invoke(it) },
        shape = AppShape.all(ITEM_RADIUS),
        onTap = onTap,
        overlay = StateOverlay.hoverOverlay,
        hoverColor = if (item.danger) cs.error.opacity10 else null,
    ) {
        ExactBox(Modifier.drawBehind {
            if (pressed) drawPath(AppShape.all(ITEM_RADIUS).getOuterPath(Rect(Offset.Zero, size), density), if (dark) Color(0x40CCCCCC) else Color(0x66BCBCBC))
        }) {
            Padded(if (arrow != null) itemArrowPadding else itemPadding) {
                ExpandedRow(
                    leading = {
                        if (item.glyph != null) {
                            GlyphIcon(item.glyph, size = ITEM_ICON_SIZE, color = fg)
                            androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp).exactSizeDp(widthDp = 12f))
                        }
                    },
                    expanded = {
                        FlutterColumn {
                            MenuLabel(item, fg, enabled)
                            item.subtitle?.let {
                                EmojiText(it, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = AppTextStyle.Footnote.of().copy(color = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.opacity30))
                            }
                        }
                    },
                ) {
                    if (arrow != null) {
                        androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp).exactSizeDp(widthDp = 8f))
                        arrow()
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuLabel(item: PopupMenuItem, color: Color, enabled: Boolean) {
    val style = AppTextStyle.Subheadline.of()
    val detail = item.detail
    if (detail == null) {
        EmojiText(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style.copy(color = color))
        return
    }
    val secondary = Theme.colorScheme.onSurfaceVariant
    ExpandedRow(spacing = DETAIL_GAP, loose = true, expanded = {
        ExactBox(propagateMinConstraints = false) { EmojiText(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style.copy(color = color)) }
    }) {
        EmojiText(detail, maxLines = 1, style = style.toTabular.copy(color = if (enabled) secondary else secondary.opacity30))
    }
}

/** A value in a button that opens a popup, crossfading through a blur when it changes. */
@Composable
fun PopupValueText(text: String, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center) {
    val duration = motionDuration(commonDuration)
    AnimatedSwitcher(
        targetKey = text,
        durationMillis = duration,
        modifier = modifier,
        switchInCurve = Interval(0.3, 1.0, Curves.easeOut),
        switchOutCurve = Interval(0.6, 1.0, Curves.easeIn),
        alignment = alignment,
        transition = { a, c ->
            ExactBox(Modifier.graphicsLayer {
                val v = a.value.toFloat()
                alpha = v.coerceIn(0f, 1f)
                val sigma = 4f * (1 - v)
                renderEffect = if (sigma > 0f) BlurEffect(sigma * density, sigma * density) else null
            }) { c() }
        },
    ) { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Opens [builder] as a popup over [anchor] (window px) with no control to return into. */
fun <T> showAnchoredPopup(
    navigator: NavigatorState,
    anchor: () -> Rect?,
    placement: PopupPlacement = PopupPlacement.BelowPoint,
    modal: Boolean = true,
    avoid: Rect? = null,
    builder: @Composable () -> Unit,
) = navigator.push(AnchoredPopupRoute<T>(builder, anchor, placement = placement, modal = modal, avoid = avoid))

@Suppress("unused") private val unusedShape: Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rectangle(Rect(Offset.Zero, size))
}
