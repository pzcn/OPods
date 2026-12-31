package com.prismui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import com.prismui.animation.AnimationStatus
import com.prismui.animation.Curve
import com.prismui.animation.Curves
import com.prismui.navigation.LocalHistoryEntry
import com.prismui.navigation.LocalNavigator
import com.prismui.navigation.LocalRoute
import com.prismui.navigation.PopScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

// --- pop_scope.dart ---

/**
 * Vetoes a pop while [onPop] is given, and on one asks it: true pops the
 * route, then [onPopSuccess] runs. Any handler turns off the drag back too,
 * so pass one only while there is something to intercept. A back layer of
 * the route ([BackLayerScope]) takes the pop first.
 */
@Composable
fun PopGuard(
    onPop: (suspend () -> Boolean)? = null,
    onPopSuccess: (suspend () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val route = LocalRoute.current
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val rev = route?.revision
    val hasBackLayer = route?.willHandlePopInternally == true
    PopScope(
        canPop = onPop == null || hasBackLayer,
        onPopInvoked = if (onPop == null) null else ({ didPop, _ ->
            if (!didPop) {
                if (route?.willHandlePopInternally == true) nav?.pop()
                else scope.launch {
                    if (!onPop()) return@launch
                    nav?.pop()
                    onPopSuccess?.invoke()
                }
            }
        }),
        content = content,
    )
}

/**
 * Lets back close a layer of the page, as a search over its list, before the
 * page: it adds an entry to the route's history a frame after it shows,
 * which [onBack] hears when a pop removes it. On a page that is not active
 * it closes the layer instead.
 */
@Composable
fun BackLayerScope(onBack: () -> Unit, content: @Composable () -> Unit) {
    val route = LocalRoute.current
    val active = LocalPageActive.current
    val currentOnBack by rememberUpdatedState(onBack)
    DisposableEffect(route, active) {
        var detaching = false
        var entry: LocalHistoryEntry? = null
        val job = route?.navigator?.scope?.launch {
            withFrameNanos { }
            if (!active) { currentOnBack(); return@launch }
            entry = LocalHistoryEntry(onRemove = { entry = null; if (!detaching) currentOnBack() }).also { route.addLocalHistoryEntry(it) }
        }
        onDispose {
            job?.cancel()
            detaching = true
            entry?.remove()
            detaching = false
        }
    }
    content()
}

// --- keep_scope.dart ---

/** Keeps [content] built while a lazy list or pager scrolls it out of view, as AutomaticKeepAlive does. */
@Composable
fun KeepScope(content: @Composable () -> Unit) {
    val pinnable = androidx.compose.ui.layout.LocalPinnableContainer.current
    DisposableEffect(pinnable) {
        val handle = pinnable?.pin()
        onDispose { handle?.release() }
    }
    content()
}

// --- keyboard_inset_hold.dart ---

/**
 * Holds the bottom inset of a page under another route or on an inactive
 * tab, which is still laid out and would otherwise resize with every frame
 * of a keyboard it cannot use. It catches up once the keyboard comes down to
 * it or the focus moves inside.
 */
@Composable
fun KeyboardInsetHold(content: @Composable () -> Unit) {
    val route = LocalRoute.current
    val active = LocalPageActive.current
    val live = viewInsets
    val livePadding = mediaPadding
    var focusInside by remember { mutableStateOf(false) }
    val held = remember { arrayOfNulls<Pair<Float, Float>>(1) }
    val shown = remember { arrayOfNulls<Pair<Float, Float>>(1) }
    @Suppress("UNUSED_VARIABLE") val rev = route?.revision
    val isShown = (route?.isCurrent ?: true) && active
    val liveBottom = live.bottom to livePadding.bottom
    val next: Pair<Float, Float>? = when {
        focusInside -> null
        else -> {
            val h = held[0] ?: (if (isShown) null else shown[0])
            if (h == null || live.bottom <= h.first) (if (isShown) null else liveBottom) else h
        }
    }
    held[0] = next
    shown[0] = next ?: liveBottom
    val box: @Composable () -> Unit = {
        androidx.compose.foundation.layout.Box(Modifier.onFocusChangedAny { focusInside = it }) { content() }
    }
    if (next == null) box()
    else CompositionLocalProvider(
        LocalViewInsets provides live.copy(bottom = next.first),
        LocalMediaPadding provides livePadding.copy(bottom = next.second),
        content = box,
    )
}

private fun Modifier.onFocusChangedAny(onChange: (Boolean) -> Unit) =
    this.onFocusChanged { onChange(it.hasFocus) }

// --- scroll.dart / scroll_behavior.dart ---

/** Whether a scroll sits at its end, within Flutter's precision tolerance. */
fun ScrollState.isAtEnd(): Boolean = value >= maxValue - 1

/** Whether a lazy list sits at its end. */
fun LazyListState.isAtEnd(): Boolean = !canScrollForward

/**
 * FollowEndScrollPhysics: while [isFollowing] says so, a scroll at its end
 * stays at the end as the content grows.
 */
@Composable
fun FollowEnd(state: ScrollState, isFollowing: () -> Boolean) {
    val following by rememberUpdatedState(isFollowing)
    LaunchedEffect(state) {
        var lastMax = state.maxValue
        snapshotFlow { state.maxValue }.collect { max ->
            if (following() && state.value >= lastMax - 1) state.scrollTo(max)
            lastMax = max
        }
    }
}

/** [FollowEnd] for a lazy list. */
@Composable
fun FollowEnd(state: LazyListState, isFollowing: () -> Boolean) {
    val following by rememberUpdatedState(isFollowing)
    LaunchedEffect(state) {
        var wasAtEnd = state.isAtEnd()
        snapshotFlow { state.layoutInfo.totalItemsCount to state.layoutInfo.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size } }
            .collect { (count, _) ->
                if (following() && wasAtEnd && count > 0 && !state.isAtEnd()) state.scrollToItem(count - 1, Int.MAX_VALUE / 2)
                wasAtEnd = state.isAtEnd()
            }
    }
}

/**
 * Tells a list following its end when the reader scrolls off the end and
 * back onto it: a drag toward the start cancels it, and one that rests off
 * the end does; resting back at the end resumes it. Turned on, it jumps to
 * the end.
 */
@Composable
fun ScrollToEndBox(
    state: ScrollState,
    enable: Boolean = true,
    onCancelToEnd: (() -> Unit)? = null,
    onResumeToEnd: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val cancel by rememberUpdatedState(onCancelToEnd)
    val resume by rememberUpdatedState(onResumeToEnd)
    val enabled by rememberUpdatedState(enable)
    LaunchedEffect(enable) { if (enable && !state.isAtEnd()) { withFrameNanos { }; state.scrollTo(state.maxValue) } }
    LaunchedEffect(state) {
        var dragging = false
        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
            if (scrolling) { dragging = true; return@collect }
            if (!dragging) return@collect
            dragging = false
            val atEnd = state.isAtEnd()
            if (enabled && !atEnd) cancel?.invoke() else if (!enabled && atEnd) resume?.invoke()
        }
    }
    androidx.compose.foundation.layout.Box(
        Modifier.pointerInput(Unit) {
            // A drag toward the start (the content moving down) cancels the follow at once.
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull() ?: continue
                    if (c.pressed && c.previousPressed && c.position.y - c.previousPosition.y > 0 && state.isScrollInProgress) cancel?.invoke()
                }
            }
        },
    ) { content() }
}

// --- super_sliver_list.dart ---

/**
 * SuperSliverList's ListController for a [LazyListState]: jumps or animates
 * to a row, its [alignment] of the viewport at the row's same share.
 */
class ListController(val state: LazyListState) {
    suspend fun jumpToItem(index: Int, alignment: Float = 0f) {
        state.scrollToItem(index)
        alignTo(index, alignment)
    }

    suspend fun animateToItem(index: Int, alignment: Float = 0f, durationMillis: Int = 300, curve: Curve = Curves.easeInOut) {
        val info = state.layoutInfo
        val seen = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (seen == null) {
            state.scrollToItem(index)
            alignTo(index, alignment)
            return
        }
        val viewport = info.viewportEndOffset - info.viewportStartOffset
        val target = seen.offset - alignment * (viewport - seen.size)
        state.animateScrollBy(target, androidx.compose.animation.core.tween(durationMillis, easing = { curve.transform(it.toDouble()).toFloat() }))
    }

    private suspend fun alignTo(index: Int, alignment: Float) {
        if (alignment == 0f) return
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
        val viewport = info.viewportEndOffset - info.viewportStartOffset
        state.scrollBy(item.offset - alignment * (viewport - item.size))
    }

    val isAttached: Boolean get() = state.layoutInfo.totalItemsCount > 0
}

private suspend fun LazyListState.scrollBy(delta: Float) { scroll { scrollBy(delta) } }

// --- route_motion_hold.dart ---

private fun isAnyCarryingRouteMoving(routes: List<com.prismui.navigation.Route<*>>): Boolean =
    routes.any { route ->
        route.animation.status.isAnimating ||
            route.secondaryAnimation.status.isAnimating ||
            route.coveredByMovingSheet ||
            route.navigator.userGestureInProgress ||
            (route as? com.prismui.navigation.DragBackRoute<*>)?.isDragBackActive == true
    }

private fun isAnyCarryingRouteUnderway(routes: List<com.prismui.navigation.Route<*>>): Boolean =
    routes.any { route ->
        (route.animation.status.isAnimating && route.animation.value > 0.0) ||
            (route.secondaryAnimation.status.isAnimating && route.secondaryAnimation.value > 0.0) ||
            route.coveredByMovingSheet ||
            route.navigator.userGestureInProgress ||
            (route as? com.prismui.navigation.DragBackRoute<*>)?.isDragBackActive == true
    }

/** Whether a route transition, a sheet or a drag moves this page or covers it. */
val isRouteMoving: Boolean
    @Composable get() {
        val carrying = com.prismui.navigation.LocalCarryingRoutes.current
        val routes = if (carrying.isNotEmpty()) carrying else listOfNotNull(LocalRoute.current)
        return isAnyCarryingRouteMoving(routes)
    }

/** Runs [onSettled] once the route that brought the page in has settled. */
@Composable
fun RouteSettledEffect(onSettled: () -> Unit) {
    val route = LocalRoute.current
    val settled by rememberUpdatedState(onSettled)
    LaunchedEffect(route) {
        if (route == null) { settled(); return@LaunchedEffect }
        snapshotFlow { route.animation.status }.collect { if (it == AnimationStatus.Completed) { settled(); return@collect } }
    }
}

/** Builds [content] a frame after itself, to split a first screen over frames. */
@Composable
fun NextFrame(content: @Composable () -> Unit) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withFrameNanos { }; ready = true }
    if (ready) content()
}

// --- deferred_push.dart ---

/** At most this long an [ArrivalHold] holds its route's push back. */
const val ARRIVAL_HOLD_LIMIT_MS = 50L

/**
 * Holds the push of its page's route, and of the sheets carrying it, until
 * [ready], for at most [ARRIVAL_HOLD_LIMIT_MS]. Counts only in the first
 * frame of a page its route pushed.
 */
@Composable
fun ArrivalHold(ready: Boolean, content: @Composable () -> Unit) {
    val route = LocalRoute.current
    val hold = remember {
        val r = route
        if (ready || r == null || r.animation.status != AnimationStatus.Forward || r.animation.value > 0.0) null
        else CompletableDeferred<Unit>().also { r.holdArrival(it) }
    }
    if (ready) hold?.complete(Unit)
    DisposableEffect(Unit) { onDispose { hold?.complete(Unit) } }
    content()
}

// --- builder.dart ---

/** Builds [content] for the width it is laid out at, as a bottom sheet lays its rows out without rebuilding at each height. */
@Composable
fun WidthBuilder(content: @Composable (widthDp: Float) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints { content(constraints.maxWidth / androidx.compose.ui.platform.LocalDensity.current.density) }
}

/** Keeps the subtree [content] made while [inputs] stay equal. */
@Composable
fun MemoBuilder(vararg inputs: Any?, content: @Composable () -> Unit) {
    val memo = remember(*inputs) { androidx.compose.runtime.movableContentOf(content) }
    memo()
}

@Suppress("unused") private val unusedLayout: @Composable () -> Unit = { Layout({}) { _, _ -> layout(0, 0) {} } }
@Suppress("unused") private val unusedConstraints = Constraints()

// --- scroll_behavior.dart ---

/** Whether the scroll views below show a scrollbar, and its padding: none on a touch screen unless asked. */
@androidx.compose.runtime.Immutable
data class ScrollBehaviorData(val showScrollbar: Boolean, val scrollbarPadding: EdgeInsets = EdgeInsets.Zero)

val LocalScrollBehavior = androidx.compose.runtime.compositionLocalOf { ScrollBehaviorData(showScrollbar = false) }

/** HiddenBarScrollBehavior: no scrollbar below. */
@Composable
fun HiddenBarScrollBehavior(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalScrollBehavior provides ScrollBehaviorData(false), content = content)

/** ShowBarScrollBehavior: a scrollbar on the scroll views below, inset by [scrollbarPadding]. */
@Composable
fun ShowBarScrollBehavior(scrollbarPadding: EdgeInsets = EdgeInsets.Zero, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalScrollBehavior provides ScrollBehaviorData(true, scrollbarPadding), content = content)

/** Wraps a lazy list in the ambient scrollbar when the scroll behavior shows one. */
@Composable
internal fun AmbientScrollbar(state: LazyListState, content: @Composable () -> Unit) {
    val behavior = LocalScrollBehavior.current
    if (!behavior.showScrollbar) content()
    else Scrollbar(state.asScrollbarSource(), padding = behavior.scrollbarPadding) { content() }
}

// --- sheet_header.dart ---

/** Holds [content] clear of the part of the sheet that hangs below the screen while the sheet is dragged below its shortest detent. */
@Composable
fun SheetOverhangLift(content: @Composable () -> Unit) {
    val overhang = LocalSheetOverhang.current?.overhang
    androidx.compose.foundation.layout.Box(
        Modifier.graphicsLayerCompat { translationY = -(overhang?.value ?: 0f) * density },
    ) { content() }
}

private fun Modifier.graphicsLayerCompat(block: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit) =
    this.then(Modifier.graphicsLayer(block))

/**
 * RouteMotionHoldMixin: holds list refreshes while the page's route is
 * pushed, popped, covered, uncovered or dragged back, and replays the latest
 * one per key a frame after it settles.
 */
@androidx.compose.runtime.Stable
class RouteMotionHold internal constructor() {
    internal var moving: () -> Boolean = { false }
    internal var underway: () -> Boolean = { false }
    private val held = LinkedHashMap<Any, () -> Unit>()
    private var settling = false

    fun updateWhenRouteSettled(key: Any = DefaultKey, update: () -> Unit) {
        if (settling || moving()) { held[key] = update; return }
        held.remove(key)
        update()
    }

    /** Applies at once while [ArrivalHold] keeps the push at value zero. */
    fun showFirstContent(key: Any = DefaultKey, update: () -> Unit) {
        if (settling || underway()) { held[key] = update; return }
        held.remove(key)
        update()
    }

    internal suspend fun release() {
        settling = true
        withFrameNanos { }
        settling = false
        if (moving()) return
        val updates = held.values.toList()
        held.clear()
        updates.forEach { it() }
    }

    private object DefaultKey
}

@Composable
fun rememberRouteMotionHold(): RouteMotionHold {
    val carrying = com.prismui.navigation.LocalCarryingRoutes.current
    val routes = if (carrying.isNotEmpty()) carrying else listOfNotNull(LocalRoute.current)
    val hold = remember(routes) { RouteMotionHold() }
    hold.moving = { isAnyCarryingRouteMoving(routes) }
    hold.underway = { isAnyCarryingRouteUnderway(routes) }
    LaunchedEffect(hold) {
        snapshotFlow { hold.moving() }.collect { moving -> if (!moving) hold.release() }
    }
    return hold
}
