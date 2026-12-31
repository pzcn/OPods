package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import com.prismui.animation.CurvedAnimation
import com.prismui.animation.SpringCurve
import com.prismui.animation.SpringDescription
import com.prismui.foundation.BoxConstraints
import com.prismui.navigation.NavigatorState
import com.prismui.navigation.Route
import kotlinx.coroutines.Deferred
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val ACTION_GAP = 8f
private const val ACTION_INSET = 16f
private const val ACTION_HEIGHT = 48f
private const val TEXT_INSET = 30f
private const val ALERT_WIDTH = 348f
private const val CONTENT_MAX_WIDTH = 300f
private const val FIELD_INPUT_GAP = 4f
private const val ALERT_PRESS_GROWTH = 4.0
private const val ALERT_PRESS_PULL = 3.0
private const val PRESSED_FILL_SHARE = 0.4f
private const val PRESSED_DARK_DEFAULT_SHARE = 0.5f

// UIAlertController on iOS 27 grows in from 1.2 times its size and only fades
// out, both on one critically damped spring that settles in 0.404 s.
private const val ALERT_DURATION = 404L
private const val ALERT_ENTRY_SCALE = 1.2f
internal val alertSpring = SpringCurve(SpringDescription.withDurationAndBounce(275), seconds = ALERT_DURATION / 1000.0)

/** Where a page grows from, given its size (px); its center when null. */
typealias AlertScaleOrigin = (size: Size) -> TransformOrigin

/** Moves a route and its barrier as UIKit moves an alert. */
@Stable
abstract class AlertMotionRoute<T> : Route<T>() {
    override val opaque = false
    override val transitionDurationMillis: Long = ALERT_DURATION
    private val spring by lazy { CurvedAnimation(animation, alertSpring, alertSpring.flipped) }

    open val scaleOrigin: AlertScaleOrigin? get() = null

    override fun barrierColorNow(): Color? = barrierColor?.let { lerp(it.copy(alpha = 0f), it, spring.value.toFloat()) }

    private var heldScale: Float? = null

    @Composable
    override fun BuildTransitions(page: @Composable () -> Unit) {
        val origin = scaleOrigin
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val v = spring.value.toFloat()
                // On the way out the alert keeps its scale and only fades.
                heldScale = if (animation.status == com.prismui.animation.AnimationStatus.Reverse) heldScale ?: (ALERT_ENTRY_SCALE + (1 - ALERT_ENTRY_SCALE) * v) else null
                val s = heldScale ?: (ALERT_ENTRY_SCALE + (1 - ALERT_ENTRY_SCALE) * v)
                scaleX = s; scaleY = s
                transformOrigin = origin?.invoke(size) ?: TransformOrigin.Center
                alpha = v.coerceIn(0f, 1f)
            },
        ) { page() }
    }
}

private class AlertRoute<T>(
    override val barrierColor: Color,
    override val barrierDismissible: Boolean,
    private val content: @Composable () -> Unit,
) : AlertMotionRoute<T>() {
    @Composable
    override fun BuildPage() {
        SafeArea {
            SurfaceScope(SurfaceLevel.floatingOf(Theme.colorScheme)) { content() }
        }
    }
}

/** Shows [content] as an alert over a scrim; resolves with what it pops with. */
fun <T> showFloatingDialog(
    navigator: NavigatorState,
    colorScheme: ColorScheme,
    dismissible: Boolean = true,
    content: @Composable () -> Unit,
): Deferred<T?> = navigator.push(AlertRoute<T>(colorScheme.alertScrim, dismissible, content))

/** A box whose intrinsic width is [intrinsicWidthDp] whatever it holds, as a Container(width: ∞) under a max width. */
@Composable
private fun FixedIntrinsicWidth(intrinsicWidthDp: Float, content: @Composable () -> Unit) {
    val policy = remember(intrinsicWidthDp) {
        object : MeasurePolicy {
            override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
                val w = if (constraints.hasBoundedWidth) constraints.maxWidth else (intrinsicWidthDp * density).roundToInt()
                val p = measurables.map { it.measure(constraints.copy(minWidth = w, maxWidth = w)) }
                val h = p.maxOfOrNull { it.height } ?: 0
                return layout(w, h.coerceIn(constraints.minHeight, constraints.maxHeight)) { p.forEach { it.place(0, 0) } }
            }
            override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = (intrinsicWidthDp * density).roundToInt()
            override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = (intrinsicWidthDp * density).roundToInt()
            override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = measurables.maxOfOrNull { it.maxIntrinsicHeight(width) } ?: 0
            override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = measurables.maxOfOrNull { it.minIntrinsicHeight(width) } ?: 0
        }
    }
    Layout(content, Modifier, policy)
}

@Stable
private class PanelHolder {
    var root: LayoutCoordinates? = null
    var surface: LayoutCoordinates? = null
    fun rect(density: Float, fallback: Size): Rect {
        val r = root; val s = surface
        if (r == null || s == null || !r.isAttached || !s.isAttached) return Rect(0f, 0f, fallback.width, fallback.height)
        val b = r.localBoundingBoxOf(s, clipBounds = false)
        return Rect(b.left / density, b.top / density, b.right / density, b.bottom / density)
    }
}

/**
 * An iOS alert: a title, content and text buttons, the last the default action
 * and filled; the first, cancel by convention, ends a stack.
 */
@Composable
fun AlertDialog(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    actions: List<@Composable () -> Unit> = emptyList(),
    padding: EdgeInsets? = null,
    /** Sets fields in the content as wide as the buttons. */
    hasFields: Boolean = false,
    /** The last action destroys data: red on the plain fill. */
    destructive: Boolean = false,
    content: (@Composable () -> Unit)? = null,
) {
    val contentInset = if (hasFields) ACTION_INSET else TEXT_INSET
    val cs = Theme.colorScheme
    val glass = LocalLiquidGlass.current.enabled
    val fill: Color? = if (glass) glassFillOf(cs) else null
    val holder = remember { PanelHolder() }
    val pane = rememberLiquidGlassPane()
    val glassCtx = rememberGlassContext()
    var frameCoords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    val glassModifier = if (!glass) Modifier else Modifier
        .liquidGlassPane(pane)
        .onGloballyPositioned { frameCoords = it }
        .drawBehind {
            // The pane goes where the alert's surface lies.
            val frame = frameCoords ?: return@drawBehind
            val surface = holder.surface ?: return@drawBehind
            if (!frame.isAttached || !surface.isAttached) return@drawBehind
            val rect = frame.localBoundingBoxOf(surface, clipBounds = false)
            drawLiquidGlass(
                pane, glassCtx, rect,
                LiquidGlassShape.Corners(com.prismui.foundation.CornerRadii.all(AppCorner.alert)),
                LiquidGlassStyle.alert(cs),
                shadows = menuShadowsOf(cs),
                rim = LiquidGlassRim.alert(cs),
                hold = true,
            )
        }
    val surfaceColor = if (glass) Colors.Transparent else SurfaceLevel.floatingOf(cs).colorOf(cs)
    val titleStyle = if (hasFields) AppTextStyle.Body.of() else AppTextStyle.Headline.of()
    val bodyStyle = AppTextStyle.Subheadline.of().copy(
        color = cs.onSurfaceVariant.copy(alpha = if (cs.brightness == Brightness.Dark) 1f else 0.85f),
    )
    val insets = viewInsets
    val pad = (padding ?: EdgeInsets(contentInset, if (hasFields) 16f else 6f, contentInset, 20f))
    val contentMax = if (padding == null) ALERT_WIDTH - contentInset * 2 else CONTENT_MAX_WIDTH

    ElasticPress(
        modifier.fillMaxSize().onGloballyPositioned { holder.root = it },
        pullPastEdges = true,
        maxGrowth = ALERT_PRESS_GROWTH,
        maxPull = ALERT_PRESS_PULL,
        panelOf = { size -> holder.rect(holder.root?.let { it.size.width / size.width } ?: 1f, size) },
    ) {
        // The frame: clear of the keyboard and the window's edge, centered.
        Padded(EdgeInsets(40f + insets.left, 24f + insets.top, 40f + insets.right, 24f + insets.bottom), Modifier.fillMaxSize().then(glassModifier)) {
            RemoveViewInsets {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Surface(
                        Modifier.onGloballyPositioned { holder.surface = it }.minWidthDp(280f),
                        color = surfaceColor,
                        shape = AppShape.all(AppCorner.alert),
                    ) {
                        AlertColumn(
                            title = {
                                Padded(EdgeInsets(TEXT_INSET, 21f, TEXT_INSET, 0f)) {
                                    DefaultTextStyle(titleStyle) { AlertTitle(title, hasFields, trailing) }
                                }
                            },
                            body = {
                                Padded(pad) {
                                    DefaultTextStyle(bodyStyle) {
                                        FixedIntrinsicWidth(contentMax) {
                                            Box(Modifier.verticalScroll(rememberScrollState())) {
                                                if (hasFields) {
                                                    FilledInputTheme(
                                                        fillColor = fill,
                                                        borderRadius = AppRadius.all(ACTION_HEIGHT / 2),
                                                        contentPadding = EdgeInsets.symmetric(horizontal = TEXT_INSET - ACTION_INSET - FIELD_INPUT_GAP, vertical = 12f),
                                                    ) { content?.invoke() }
                                                } else content?.invoke()
                                            }
                                        }
                                    }
                                }
                            },
                            actions = if (actions.isEmpty()) null else ({
                                Padded(EdgeInsets(ACTION_INSET, 0f, ACTION_INSET, ACTION_INSET)) {
                                    AlertActions(actions, fill = fill, destructive = destructive)
                                }
                            }),
                        )
                    }
                }
            }
        }
    }
}

/** Removes Flutter's view insets below. */
@Composable
fun RemoveViewInsets(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalViewInsets provides EdgeInsets.Zero, content = content)

private fun Modifier.minWidthDp(w: Float) = this.then(
    androidx.compose.ui.Modifier.layout { m, c ->
        val minW = (w * density).roundToInt().coerceAtMost(c.maxWidth)
        val p = m.measure(c.copy(minWidth = max(c.minWidth, minW)))
        layout(p.width, p.height) { p.place(0, 0) }
    },
)

/**
 * IntrinsicWidth(Column(stretch: title, Flexible(body), actions)): as wide as
 * its widest child would be, the body taking what height is left.
 */
@Composable
private fun AlertColumn(title: @Composable () -> Unit, body: @Composable () -> Unit, actions: (@Composable () -> Unit)?) {
    Layout(
        contents = listOf(title, body, actions ?: {}),
    ) { (t, b, a), c ->
        val intrinsic = (t + b + a).maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
        val w = intrinsic.coerceIn(c.minWidth, c.maxWidth)
        val fixed = Constraints(w, w, 0, Constraints.Infinity)
        val tp = t.map { it.measure(fixed) }
        val ap = a.map { it.measure(fixed) }
        val used = tp.sumOf { it.height } + ap.sumOf { it.height }
        val left = if (c.hasBoundedHeight) (c.maxHeight - used).coerceAtLeast(0) else Constraints.Infinity
        val bp = b.map { it.measure(Constraints(w, w, 0, left)) }
        val all = tp + bp + ap
        val tExact = (tp + bp + ap).sumOf { it.exactHeight(it.height).toDouble() }.toFloat()
        layout(w, all.sumOf { it.height }.coerceIn(c.minHeight, c.maxHeight)) {
            var y = 0f
            for (p in all) { placeExact(p, 0f, y); y += p.exactHeight(p.height) }
        }.also { @Suppress("UNUSED_VARIABLE") val unused = tExact }
    }
}

@Composable
private fun AlertTitle(title: String, hasFields: Boolean, trailing: (@Composable () -> Unit)?) {
    if (!hasFields) {
        if (trailing == null) Text(title)
        else ExpandedRow(expanded = { Text(title) }) { trailing() }
        return
    }
    if (trailing == null) {
        Box(Modifier.fillMaxSizeWidth()) { Text(title, textAlign = TextAlign.Center) }
        return
    }
    CenteredTitle({ Text(title, textAlign = TextAlign.Center) }, trailing)
}

private fun Modifier.fillMaxSizeWidth() = this.fillMaxWidth()

/** A title centred on its whole width, beside a control at its end. */
@Composable
private fun CenteredTitle(title: @Composable () -> Unit, trailing: @Composable () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Layout(contents = listOf(title, trailing)) { (t, tr), c ->
        val trp = tr.first().measure(c.copy(minWidth = 0, minHeight = 0))
        val side = trp.width
        val width = if (c.hasBoundedWidth) c.maxWidth else t.first().maxIntrinsicWidth(Constraints.Infinity) + side * 2
        val tw = max(0, width - side * 2)
        val tp = t.first().measure(Constraints.fixedWidth(tw))
        val h = max(tp.height, trp.height)
        layout(width, h) {
            tp.place(side, (h - tp.height) / 2)
            trp.place(if (rtl) 0 else width - side, (h - trp.height) / 2)
        }
    }
}

/** Text buttons laid out and filled as [AlertDialog] sets its own. */
@Composable
fun AlertActions(actions: List<@Composable () -> Unit>, fill: Color? = null, destructive: Boolean = false) {
    val cs = Theme.colorScheme
    val raised = raisedSurfaceLevel.colorOf(cs)
    val bodyEmph = AppTextStyle.Body.of(emphasized = true)
    val body = AppTextStyle.Body.of().copy(fontWeight = FontWeight.W500)
    val base = LocalButtonTheme.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Layout(
        content = {
            actions.forEachIndexed { index, action ->
                val isDefault = !destructive && index == actions.size - 1
                val isDestructive = destructive && index == actions.size - 1
                val f = fill ?: raised
                val foreground = when {
                    isDefault -> cs.onPrimary
                    isDestructive -> cs.destructive
                    else -> cs.onSurface
                }
                val background = if (isDefault) cs.primary else f
                val pressedShare = when {
                    isDefault && cs.brightness == Brightness.Dark -> PRESSED_DARK_DEFAULT_SHARE
                    !isDefault && cs.brightness == Brightness.Dark -> 1f
                    else -> PRESSED_FILL_SHARE
                }
                ButtonTheme(
                    base.copy(
                        text = ButtonStyle(
                            foregroundColor = { s -> if (WidgetState.Disabled in s) cs.onSurface.copy(alpha = 0.38f) else foreground },
                            backgroundColor = { s ->
                                when {
                                    WidgetState.Disabled in s -> f
                                    WidgetState.Pressed in s -> background.copy(alpha = background.alpha * pressedShare)
                                    else -> background
                                }
                            },
                            overlayColor = { s ->
                                when {
                                    WidgetState.Focused in s -> foreground.copy(alpha = 0.1f)
                                    WidgetState.Pressed in s -> Colors.Transparent
                                    WidgetState.Hovered in s -> foreground.copy(alpha = 0.08f)
                                    else -> null
                                }
                            },
                            textStyle = if (isDefault) bodyEmph else body,
                            minimumSize = Size(0f, ACTION_HEIGHT),
                            padding = EdgeInsets.symmetric(horizontal = 16f),
                            tapTargetSize = TapTargetSize.ShrinkWrap,
                            pressLook = PressLook.None,
                            ringStandsOff = isDefault,
                        ),
                    ),
                ) { action() }
            }
        },
    ) { ms, c ->
        val gap = ACTION_GAP * density
        val width = if (c.hasBoundedWidth) c.maxWidth else ms.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
        val sideBySide = ms.size == 2 && ms.all { it.maxIntrinsicWidth(Constraints.Infinity) <= (width - gap) / 2 }
        val cw = if (sideBySide) ((width - gap) / 2) else width.toFloat()
        val ps = ms.map { it.measure(Constraints.fixedWidth(cw.roundToInt())) }
        val heights = ps.map { it.exactHeight(it.height) }
        val h = if (ps.isEmpty()) 0f else if (sideBySide) max(heights[0], heights[1]) else heights.sum() + gap * (ps.size - 1)
        layout(width, h.roundToInt()) {
            var y = 0f
            for (step in 1..ps.size) {
                val i = step % ps.size
                val p = ps[i]
                if (sideBySide) {
                    val atLeft = (i == 0) != rtl
                    placeExact(p, if (atLeft) 0f else width - cw, (h - heights[i]) / 2)
                } else {
                    placeExact(p, 0f, y)
                    y += heights[i] + gap
                }
            }
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = min(0, 0) + BoxConstraints().minWidth.toInt()
}
