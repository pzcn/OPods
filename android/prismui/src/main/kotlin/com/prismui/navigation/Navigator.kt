package com.prismui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.DoubleAnimation
import com.prismui.animation.StoppedAnimation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred

/** Flutter's LocalHistoryEntry: an entry a pop removes before the route itself. */
class LocalHistoryEntry(val onRemove: (() -> Unit)? = null) {
    internal var route: Route<*>? = null

    fun remove() {
        val r = route ?: return
        r.removeLocalHistoryEntry(this)
    }
}

/** A guard on popping: Flutter's PopScope. */
class PopGuardEntry(var canPop: Boolean, var onPopInvoked: ((didPop: Boolean, result: Any?) -> Unit)?)

/**
 * A page of a navigator, as Flutter's ModalRoute: it owns an animation the
 * navigator drives on push and pop, and sees the next route's as its
 * secondary animation when it can transition to it.
 */
@Stable
abstract class Route<T> {
    lateinit var navigator: NavigatorState
        internal set
    lateinit var controller: AnimationController
        internal set
    val completer = CompletableDeferred<T?>()

    /** The route's own transition, 0 off screen to 1 in place. */
    val animation: DoubleAnimation get() = controller

    /** The transition of the route above, when this one can follow it. */
    val secondaryAnimation: DoubleAnimation get() = navigator.secondaryOf(this)

    open val opaque: Boolean = true
    open val maintainState: Boolean = true
    open val barrierColor: Color? = null
    open val barrierDismissible: Boolean = false
    open val transitionDurationMillis: Long = 300
    open val reverseTransitionDurationMillis: Long get() = transitionDurationMillis
    open val popGestureEnabled: Boolean get() = !willHandlePopInternally && popGuards.all { it.canPop }
    open val fullscreenDialog: Boolean = false

    internal val localHistory = mutableListOf<LocalHistoryEntry>()
    internal val popGuards = mutableListOf<PopGuardEntry>()

    /** Bumped when the route's position in the stack changes, for recomposition. */
    internal var revision by mutableIntStateOf(0)

    /** True while a sheet covering this route is dragged or settling between detents. */
    internal var coveredByMovingSheet by mutableStateOf(false)

    val willHandlePopInternally: Boolean get() = localHistory.isNotEmpty()

    /** Holds the push back until [ready] (ArrivalHold); a route that cannot wait ignores it. */
    open fun holdArrival(ready: kotlinx.coroutines.CompletableDeferred<Unit>) {}

    val isCurrent: Boolean get() = navigator.currentRoute === this
    val isActive: Boolean get() = navigator.isActive(this)
    val isFirst: Boolean get() = navigator.firstActive === this

    open fun canTransitionTo(next: Route<*>): Boolean = true
    open fun canTransitionFrom(previous: Route<*>): Boolean = true

    /** Called once the route has a navigator and a controller. */
    open fun install() {}

    /** Animates the route in; returns when it settles. */
    open fun didPush(): CompletableDeferred<Boolean> = controller.forward()

    /** An initial route arrives in place. */
    open fun didAdd() { controller.value = 1.0 }

    /** Starts the route leaving; true if it pops (rather than a local entry). */
    open fun didPop(result: T?): Boolean {
        val local = localHistory.lastOrNull()
        if (local != null) {
            localHistory.removeAt(localHistory.size - 1)
            local.route = null
            local.onRemove?.invoke()
            return false
        }
        completer.complete(result)
        controller.reverse()
        return true
    }

    open fun didChangeNext(next: Route<*>?) {}
    open fun didPopNext(next: Route<*>) {}
    open fun dispose() { controller.dispose() }

    fun addLocalHistoryEntry(entry: LocalHistoryEntry) {
        entry.route = this
        localHistory += entry
        revision++
    }

    fun removeLocalHistoryEntry(entry: LocalHistoryEntry) {
        if (localHistory.remove(entry)) {
            entry.route = null
            entry.onRemove?.invoke()
            revision++
        }
    }

    /** A tap on the barrier; by default the navigator's maybePop. */
    open fun onBarrierTap() { navigator.maybePop() }

    /** The route under this one in the stack, if any. */
    val routeBelow: Route<*>? get() = navigator.routeBelow(this)

    /** The barrier's color now; by default [barrierColor] faded in with [animation]. */
    /** ModalRoute.barrierCurve: how the barrier fades with the route's animation (ease, as Flutter's). */
    open val barrierCurve: com.prismui.animation.Curve? get() = com.prismui.animation.Curves.ease

    open fun barrierColorNow(): Color? = barrierColor?.let {
        val v = animation.value.coerceIn(0.0, 1.0)
        it.copy(alpha = it.alpha * (barrierCurve?.transform(v) ?: v).toFloat())
    }

    /** The page itself. */
    @Composable
    abstract fun BuildPage()

    /** Wraps the page in the route's transition; the default shows it as is. */
    @Composable
    open fun BuildTransitions(page: @Composable () -> Unit) = page()
}

internal enum class Lifecycle { Adding, Pushing, Idle, Popping, Removed }

internal class Entry(val route: Route<*>, lifecycle: Lifecycle) {
    var lifecycle by mutableStateOf(lifecycle)
}

@Stable
class NavigatorState internal constructor(internal val scope: CoroutineScope) {
    private val entries = mutableStateListOf<Entry>()
    var userGestureInProgress by mutableStateOf(false)
        private set
    private var gestures = 0

    internal val visibleEntries: List<Entry> get() = entries.filter { it.lifecycle != Lifecycle.Removed }

    internal fun routeBelow(route: Route<*>): Route<*>? {
        val list = visibleEntries.filter { it.lifecycle != Lifecycle.Popping || it.route === route }
        val i = list.indexOfFirst { it.route === route }
        return if (i > 0) list[i - 1].route else null
    }

    val currentRoute: Route<*>? get() = entries.lastOrNull { it.lifecycle == Lifecycle.Idle || it.lifecycle == Lifecycle.Pushing || it.lifecycle == Lifecycle.Adding }?.route
    val firstActive: Route<*>? get() = entries.firstOrNull { isActiveEntry(it) }?.route
    val routes: List<Route<*>> get() = entries.filter { isActiveEntry(it) }.map { it.route }

    private fun isActiveEntry(e: Entry) = e.lifecycle == Lifecycle.Idle || e.lifecycle == Lifecycle.Pushing || e.lifecycle == Lifecycle.Adding
    fun isActive(route: Route<*>) = entries.any { it.route === route && isActiveEntry(it) }

    fun didStartUserGesture() { gestures++; userGestureInProgress = true }
    fun didStopUserGesture() { gestures = (gestures - 1).coerceAtLeast(0); userGestureInProgress = gestures > 0 }

    internal fun secondaryOf(route: Route<*>): DoubleAnimation {
        val i = entries.indexOfFirst { it.route === route }
        if (i < 0) return StoppedAnimation(0.0)
        val next = entries.drop(i + 1).firstOrNull { it.lifecycle != Lifecycle.Removed }?.route ?: return StoppedAnimation(0.0)
        return if (route.canTransitionTo(next) && next.canTransitionFrom(route)) next.animation else StoppedAnimation(0.0)
    }

    private fun install(route: Route<*>) {
        route.navigator = this
        route.controller = AnimationController(scope, 0.0, route.transitionDurationMillis, route.reverseTransitionDurationMillis)
        route.install()
    }

    private fun notifyNext() {
        val active = entries.filter { isActiveEntry(it) }
        for ((i, e) in active.withIndex()) {
            e.route.didChangeNext(active.getOrNull(i + 1)?.route)
            e.route.revision++
        }
    }

    internal fun addInitial(route: Route<*>) {
        install(route)
        val e = Entry(route, Lifecycle.Idle)
        entries += e
        route.didAdd()
        notifyNext()
    }

    fun <T> push(route: Route<T>): Deferred<T?> {
        install(route)
        val e = Entry(route, Lifecycle.Pushing)
        entries += e
        notifyNext()
        route.didPush().invokeOnCompletion { if (e.lifecycle == Lifecycle.Pushing) e.lifecycle = Lifecycle.Idle }
        return route.completer
    }

    fun <T> pushReplacement(route: Route<T>, result: Any? = null): Deferred<T?> {
        val current = entries.lastOrNull { isActiveEntry(it) }
        val d = push(route)
        if (current != null) {
            @Suppress("UNCHECKED_CAST") (current.route as Route<Any?>).completer.complete(result)
            remove(current)
        }
        return d
    }

    val canPop: Boolean get() = entries.count { isActiveEntry(it) } > 1 || (currentRoute?.willHandlePopInternally ?: false)

    /** Pops the current route (or its local history), whatever its guards say. */
    fun pop(result: Any? = null) {
        val e = entries.lastOrNull { isActiveEntry(it) } ?: return
        @Suppress("UNCHECKED_CAST") val route = e.route as Route<Any?>
        val popped = route.didPop(result)
        if (!popped) return
        e.lifecycle = Lifecycle.Popping
        route.popGuards.toList().forEach { it.onPopInvoked?.invoke(true, result) }
        notifyNext()
        entries.lastOrNull { isActiveEntry(it) }?.route?.didPopNext(route)
        finishWhenDismissed(e)
    }

    private fun finishWhenDismissed(e: Entry) {
        val c = e.route.controller
        fun done() {
            if (e.lifecycle == Lifecycle.Removed) return
            e.lifecycle = Lifecycle.Removed
            entries.remove(e)
            e.route.dispose()
        }
        if (c.isDismissed) { done(); return }
        lateinit var listener: (AnimationStatus) -> Unit
        listener = { s -> if (s == AnimationStatus.Dismissed) { c.removeStatusListener(listener); done() } }
        c.addStatusListener(listener)
    }

    /** Pops unless a guard of the current route vetoes it; true if handled. */
    fun maybePop(result: Any? = null): Boolean {
        val route = currentRoute ?: return false
        if (!route.willHandlePopInternally && route.popGuards.any { !it.canPop }) {
            route.popGuards.toList().forEach { it.onPopInvoked?.invoke(false, result) }
            return true
        }
        if (!canPop) return false
        pop(result)
        return true
    }

    fun popUntil(predicate: (Route<*>) -> Boolean) {
        while (true) {
            val r = currentRoute ?: return
            if (predicate(r) || entries.count { isActiveEntry(it) } <= 1) return
            pop()
        }
    }

    /** Removes [route] at once, without its transition. */
    fun removeRoute(route: Route<*>) {
        val e = entries.firstOrNull { it.route === route } ?: return
        remove(e)
    }

    private fun remove(e: Entry) {
        e.lifecycle = Lifecycle.Removed
        entries.remove(e)
        notifyNext()
        e.route.dispose()
    }

    /** Whether routes below [index] are covered by an opaque route at rest. */
    internal fun offstageBelow(): Int {
        val list = visibleEntries
        for (i in list.indices.reversed()) {
            val r = list[i].route
            if (r.opaque && r.controller.isCompleted && list[i].lifecycle == Lifecycle.Idle) return i
        }
        return 0
    }
}

val LocalNavigator = compositionLocalOf<NavigatorState?> { null }

/** Where what lies in a page rests: as laid out in the page, which at rest fills its navigator. */
class PageRest internal constructor(private val navigatorRoot: Array<androidx.compose.ui.layout.LayoutCoordinates?>) {
    internal var page: androidx.compose.ui.layout.LayoutCoordinates? = null

    /** [c]'s bounds in the window as they are with the page's route at rest. */
    fun restInWindow(c: androidx.compose.ui.layout.LayoutCoordinates): androidx.compose.ui.geometry.Rect? {
        val p = page ?: return null
        val n = navigatorRoot[0] ?: return null
        if (!p.isAttached || !n.isAttached || !c.isAttached) return null
        val r = p.localBoundingBoxOf(c, clipBounds = false)
        val o = n.positionInWindow()
        return r.translate(o.x, o.y)
    }
}

val LocalPageRest = compositionLocalOf<PageRest?> { null }
val LocalRoute = compositionLocalOf<Route<*>?> { null }
val LocalCarryingRoutes = compositionLocalOf<List<Route<*>>> { emptyList() }

/** The navigator above. */
val navigator: NavigatorState
    @Composable get() = LocalNavigator.current ?: error("No Navigator above")

/** The route of the page this is on. */
val currentRoute: Route<*>?
    @Composable get() = LocalRoute.current

@Composable
fun rememberNavigatorState(initial: () -> Route<*>): NavigatorState {
    val scope = rememberCoroutineScope()
    return remember { NavigatorState(scope).also { it.addInitial(initial()) } }
}

/** Lays the navigator's routes out over one another, the top one last. */
@Composable
fun Navigator(state: NavigatorState, modifier: Modifier = Modifier, handlesBack: Boolean = true) {
    val list = state.visibleEntries
    val firstShown = state.offstageBelow()
    val navigatorRoot = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    Box(modifier.fillMaxSize().onGloballyPositioned { navigatorRoot[0] = it }) {
        for ((i, e) in list.withIndex()) {
            key(e.route) {
                val route = e.route
                @Suppress("UNUSED_VARIABLE") val rev = route.revision
                val offstage = i < firstShown
                if (!offstage || route.maintainState) {
                    val hide = if (offstage) Modifier.layout { m, c ->
                        val p = m.measure(c)
                        layout(p.width, p.height) { }
                    } else Modifier
                    CompositionLocalProvider(
                        LocalNavigator provides state,
                        LocalRoute provides route,
                        LocalCarryingRoutes provides (LocalCarryingRoutes.current + route),
                        com.prismui.LocalGlassOrder provides com.prismui.LocalGlassOrder.current + i,
                    ) {
                        // Each route is a backdrop the panes of those above it read.
                        // Under glass the route draws its barrier as the veil a pane on it takes from its shader.
                        val glassy = com.prismui.LocalGlassBackdrops.current != null
                        com.prismui.GlassBackdrop(visible = { !offstage }, veil = { route.barrierColorNow() }) { glassModifier ->
                        Box(hide.fillMaxSize().then(glassModifier)) {
                            if (route.barrierColor != null || route.barrierDismissible) {
                                Box(
                                    Modifier.fillMaxSize()
                                        .drawBehind { if (!glassy) route.barrierColorNow()?.let { drawRect(it) } }
                                        .pointerInput(route.barrierDismissible) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    val ev = awaitPointerEvent(PointerEventPass.Main)
                                                    val up = ev.changes.any { !it.pressed && it.previousPressed }
                                                    ev.changes.forEach { it.consume() }
                                                    if (up && route.barrierDismissible && route.isCurrent) route.onBarrierTap()
                                                }
                                            }
                                        },
                                )
                            }
                            // A route ignores pointers while it moves, as Flutter's do.
                            val moving = route.animation.status.isAnimating || state.userGestureInProgress
                            Box(
                                Modifier.fillMaxSize().then(
                                    if (moving) Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                        }
                                    } else Modifier,
                                ),
                            ) {
                                val rest = remember(route) { PageRest(navigatorRoot) }
                                // Under a remote, a route that opens moves focus to its first control.
                                val landing = remember(route) { androidx.compose.ui.focus.FocusRequester() }
                                val remote = com.prismui.isRemoteFocus
                                @Suppress("UNUSED_VARIABLE") val rev2 = route.revision
                                val current = route.isActive && state.currentRoute === route
                                androidx.compose.runtime.LaunchedEffect(remote, current) {
                                    if (remote && current) {
                                        val unused = runCatching { landing.requestFocus() }
                                    }
                                }
                                route.BuildTransitions {
                                    // The page's own root, inside its transitions: what lies in it rests where it lays out.
                                    androidx.compose.ui.layout.Layout(
                                        content = { CompositionLocalProvider(LocalPageRest provides rest) { route.BuildPage() } },
                                        modifier = Modifier.onGloballyPositioned { rest.page = it }
                                            .then(if (remote) Modifier.focusProperties { canFocus = false }.focusRequester(landing).focusGroup() else Modifier),
                                    ) { ms, c ->
                                        val ps = ms.map { it.measure(c) }
                                        layout(ps.maxOfOrNull { it.width } ?: c.minWidth, ps.maxOfOrNull { it.height } ?: c.minHeight) { ps.forEach { it.place(0, 0) } }
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }
    if (handlesBack) {
        BackHandler(enabled = state.canPop || (state.currentRoute?.popGuards?.any { !it.canPop } ?: false)) { state.maybePop() }
    }
}

/** Flutter's PopScope: vetoes pops while [canPop] is false and hears every attempt. */
@Composable
fun PopScope(canPop: Boolean, onPopInvoked: ((didPop: Boolean, result: Any?) -> Unit)? = null, content: @Composable () -> Unit) {
    val route = LocalRoute.current
    val entry = remember { PopGuardEntry(canPop, onPopInvoked) }
    entry.canPop = canPop
    entry.onPopInvoked = onPopInvoked
    DisposableEffect(route) {
        route?.popGuards?.add(entry)
        route?.let { it.revision++ }
        onDispose { route?.popGuards?.remove(entry); route?.let { it.revision++ } }
    }
    content()
}
