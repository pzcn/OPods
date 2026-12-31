package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import com.prismui.animation.AnimationStatus
import com.prismui.foundation.CornerRadii
import com.prismui.navigation.BarItemsMotion
import com.prismui.navigation.CardRoute
import com.prismui.navigation.LocalNavigator
import com.prismui.navigation.Navigator
import com.prismui.navigation.NavigatorState
import com.prismui.navigation.PopScope
import com.prismui.navigation.Route
import com.prismui.navigation.displayRadius
import com.prismui.navigation.rememberNavigatorState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// NavigatorResizable (navigator_resizable.dart, after navigator_resizable 3.1.0)
// ---------------------------------------------------------------------------

/** The content sizes of the routes a [NavigatorResizable] follows, px. */
@Stable
class RouteSizes internal constructor() {
    internal val sizes = mutableStateMapOf<Route<*>, Size>()
    internal var navigator by mutableStateOf<NavigatorState?>(null)
    private var lastValid: Size? = null

    /**
     * The size to take now: the current route's content, or, while a route
     * moves in or out (or is dragged back), the sizes of it and the route
     * below lerped by its transition.
     */
    internal fun value(): Size? {
        val nav = navigator ?: return lastValid
        val list = nav.visibleEntries.map { it.route }.filter { sizes.containsKey(it) }
        val top = list.lastOrNull() ?: return lastValid
        val topSize = sizes[top]
        val moving = top.animation.status.isAnimating || (top as? CardRoute<*>)?.isDragBackActive == true
        val below = if (moving && list.size >= 2) list[list.size - 2] else null
        val size = if (below == null) topSize else {
            val from = sizes[below]
            val t = top.animation.value.toFloat()
            if (from == null || topSize == null) topSize ?: from
            else Size(from.width + (topSize.width - from.width) * t, from.height + (topSize.height - from.height) * t)
        }
        if (size != null && size.width.isFinite() && size.height.isFinite()) lastValid = size
        return lastValid
    }

    /** The measured destination height (dp) while a transition is running, or null at rest. */
    internal fun destinationHeightDp(density: Float): Double? {
        val nav = navigator ?: return null
        val list = nav.visibleEntries.map { it.route }.filter { sizes.containsKey(it) }
        val top = list.lastOrNull() ?: return null
        val moving = top.animation.status.isAnimating || (top as? CardRoute<*>)?.isDragBackActive == true
        if (!moving) return null
        val target = sizes[top] ?: return null
        return if (target.height.isFinite() && density > 0f) (target.height / density).toDouble() else null
    }
}

private val LocalRouteSizes = compositionLocalOf<RouteSizes?> { null }

/**
 * Sizes itself to the content of the current route of the [Navigator] below
 * it, and follows the routes' transitions from one size to the next. The
 * navigator gets all the room and may overflow this box, which clips it.
 */
@Composable
fun NavigatorResizable(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val sizes = remember { RouteSizes() }
    val departure = LocalKeyboardDeparture.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    DisposableEffect(departure, sizes, density) {
        val getter: () -> Double? = { sizes.destinationHeightDp(density) }
        departure?.track(getter)
        onDispose { departure?.untrack(getter) }
    }
    val policy = remember(sizes) {
        object : MeasurePolicy {
            override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
                val c = Constraints(0, constraints.maxWidth, 0, constraints.maxHeight)
                val p = measurables.first().measure(c)
                val want = sizes.value()
                val w = (want?.width?.let { ceil(it - 0.001f).toInt() } ?: constraints.maxWidth).coerceIn(constraints.minWidth, constraints.maxWidth)
                val h = (want?.height?.let { ceil(it - 0.001f).toInt() } ?: constraints.maxHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
                return layout(w, h) { p.place(0, 0) }
            }

            // A sheet fitting its content asks for the height this box takes now.
            override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
                sizes.value()?.height?.let { ceil(it - 0.001f).toInt() } ?: Constraints.Infinity

            override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
                maxIntrinsicHeight(measurables, width)
        }
    }
    CompositionLocalProvider(LocalRouteSizes provides sizes) {
        Layout(content, modifier.clipToBounds(), policy)
    }
}

/** The page a [NavigatorResizable] sizes to while [route] is current, laid out at its own size from the top left. */
@Composable
fun ResizableContent(route: Route<*>, content: @Composable () -> Unit) {
    val sizes = LocalRouteSizes.current
    val nav = LocalNavigator.current
    if (sizes != null) {
        if (nav != null && sizes.navigator !== nav) sizes.navigator = nav
        DisposableEffect(route, sizes) { onDispose { sizes.sizes.remove(route) } }
    }
    Layout(content) { ms, c ->
        val p = ms.first().measure(Constraints(0, c.maxWidth, 0, c.maxHeight))
        val size = Size(p.exactWidth(p.width), p.exactHeight(p.height))
        if (sizes != null && sizes.sizes[route] != size) sizes.sizes[route] = size
        layout(c.maxWidth, c.maxHeight) { p.place(0, 0) }
    }
}

// ---------------------------------------------------------------------------
// Sheet navigator (sheet_navigator.dart)
// ---------------------------------------------------------------------------

/** The navigator of the sheet pages this is in, if any. */
val LocalSheetPagesNavigator = compositionLocalOf<NavigatorState?> { null }

/** A sheet's own navigator, which holds only the pages of that sheet. */
@Composable
fun SheetPagesNavigator(state: NavigatorState, modifier: Modifier = Modifier) {
    val outer = LocalNavigator.current
    CompositionLocalProvider(
        LocalSheetPagesNavigator provides state,
        LocalSheetHostNavigator provides (LocalSheetHostNavigator.current ?: outer),
        LocalIsSheetPage provides true,
    ) {
        // The sheet's route takes the back press (NestedPagedSheet's guard) and pops its pages.
        Navigator(state, modifier, handlesBack = false)
    }
}

private val LocalSheetHostNavigator = compositionLocalOf<NavigatorState?> { null }

/** Whether this is a page of a sheet's own navigator. */
val isSheetPage: Boolean @Composable get() = LocalSheetPagesNavigator.current != null && LocalNavigator.current === LocalSheetPagesNavigator.current

/** The navigator a sheet opened from here goes over: the one the sheet itself is shown in, not its pages'. */
val sheetNavigator: NavigatorState
    @Composable get() = (if (isSheetPage) LocalSheetHostNavigator.current else null) ?: com.prismui.navigation.navigator

// ---------------------------------------------------------------------------
// Paged sheet (paged_sheet.dart)
// ---------------------------------------------------------------------------

/**
 * A page of a sheet: it moves in as a card within the sheet's corners, and
 * the sheet resizes to it. [onPopFirst] takes a pop of the first page, which
 * has no page to go back to.
 */
open class PagedSheetRoute<T>(
    private val builder: @Composable () -> Unit,
    private val onPopFirst: ((Any?) -> Unit)? = null,
) : CardRoute<T>(builder) {
    override fun didPop(result: T?): Boolean {
        val first = onPopFirst
        if (first != null) {
            first(result)
            return false
        }
        return super.didPop(result)
    }

    @Composable
    override fun cardRadius(): CornerRadii = when (LocalSheet.current?.type) {
        SheetType.BottomSheet -> LocalSheetCorners.current?.value ?: floatingSheetRadius(displayRadius(), 0f)
        SheetType.FormSheet -> CornerRadii.all(AppCorner.alert)
        else -> CornerRadii.ZERO
    }

    override fun settledFillOf(surface: Color): Color = Color.Transparent

    // The sheet resizes with a push, so the items ride the page with no motion of their own.
    override fun barItems(): BarItemsMotion = BarItemsMotion(lifted = false, moving = false, shown = true, tracking = null)

    @Composable
    override fun BuildPage() {
        ResizableContent(this) { builder() }
    }
}

/** A sheet of pages: [content] holds a [SheetPagesNavigator], which the sheet resizes to. */
@Composable
fun PagedSheet(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val type = LocalSheet.current?.type
    val cs = Theme.colorScheme
    val bottom = type == SheetType.BottomSheet
    val radius = if (bottom) (LocalSheetCorners.current?.value ?: floatingSheetRadius(displayRadius(), 0f)) else CornerRadii.ZERO
    Surface(
        modifier = modifier,
        color = SurfaceLevel.Page.colorOf(cs),
        shape = if (bottom) com.prismui.foundation.RoundedSuperellipseBorder(radius) else AppShape.none,
        clip = true,
    ) {
        if (!bottom) NavigatorResizable { content() }
        else Box {
            NavigatorResizable { content() }
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.TopCenter) { SheetDragHandle() }
        }
    }
}

/**
 * A sheet whose pages push and pop inside it, for [showSheet] with a clear
 * background. [onDismiss] is told whether a page is pushed over the root;
 * with no callbacks, back on the root and a tap outside close the sheet.
 */
@Composable
fun NestedPagedSheet(
    onExit: (() -> Unit)? = null,
    onDismiss: (suspend (hasPushedPages: Boolean) -> Unit)? = null,
    builder: @Composable () -> Unit,
) {
    val outer = com.prismui.navigation.navigator
    val sheetInfo = LocalSheet.current ?: SheetInfo(SheetType.BottomSheet)
    val scope = rememberCoroutineScope()
    val popSheet: (Any?) -> Unit = remember(outer) { { r -> outer.pop(r) } }
    val pages = rememberNavigatorState { PagedSheetRoute<Any?>(builder, onPopFirst = popSheet) }
    val currentOnExit by rememberUpdatedState(onExit)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    fun hasPushedPages() = pages.canPop
    fun handlePop() {
        if (hasPushedPages()) { pages.pop(); return }
        (currentOnExit ?: { outer.pop() })()
    }
    val handleDismiss: suspend () -> Unit = {
        val d = currentOnDismiss
        if (d == null) outer.pop() else d(hasPushedPages())
    }
    val holder = LocalSheetDismiss.current
    DisposableEffect(holder) {
        holder?.handler = handleDismiss
        onDispose { if (holder?.handler === handleDismiss) holder.handler = null }
    }
    val sheet: @Composable () -> Unit = { PagedSheet { SheetPagesNavigator(pages) } }
    PopScope(canPop = false, onPopInvoked = { didPop, _ -> if (!didPop) handlePop() }) {
        CompositionLocalProvider(
            LocalSheet provides SheetInfo(sheetInfo.type, nestedNavigatorPop = popSheet, onClose = { handlePop() }),
        ) {
            if (sheetInfo.type.isCompact) sheet()
            else Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { scope.launch { handleDismiss() } } }) {
                // The sheet itself swallows taps, so only those outside dismiss.
                Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).pointerInput(Unit) { detectTapGestures { } }) { sheet() }
            }
        }
    }
}

@Suppress("unused") private val unusedStatus = AnimationStatus.Completed
@Suppress("unused") private fun unusedRound(f: Float) = f.roundToInt()
@Suppress("unused") private val unusedHeight = Modifier.height(androidx.compose.ui.unit.Dp.Hairline)
