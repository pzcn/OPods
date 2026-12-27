package dev.pedroz.opods

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal class DockPeek(val direction: Float, val windowWidth: Dp, val progress: () -> Float)

/** Both kits follow the same back gesture and stop accepting taps while the dock exits. */
@Composable internal fun AnimatedDock(
    dockVisible: Boolean, dockPeekProgress: DockPeek?, floating: Boolean,
    verticalPadding: Dp, selected: Int, select: (Int) -> Unit, content: @Composable ((Int) -> Unit) -> Unit,
) {
    val dockAnim = remember { Animatable(if (dockVisible) 1f else 0f) }
    LaunchedEffect(dockVisible, dockPeekProgress) {
        if (dockPeekProgress != null) {
            snapshotFlow { dockPeekProgress.progress().coerceIn(0f, 1f) }.collect { dockAnim.snapTo(it) }
        } else {
            val target = if (dockVisible) 1f else 0f
            if (dockAnim.value != target) {
                dockAnim.animateTo(target, tween(if (dockVisible) 300 else 220, easing = MiuixNavEasing))
            }
        }
    }
    val dockOnScreen by remember { derivedStateOf { dockAnim.value > 0.005f } }
    val dockEntered by remember { derivedStateOf { dockAnim.value > 0.85f } }
    val interactive = dockVisible && dockPeekProgress == null && dockEntered
    if (!dockVisible && dockPeekProgress == null && !dockOnScreen) return
    val layout = LocalPodsLayout.current
    val startDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -1f else 1f
    val dockBounds = when {
        layout.rail -> Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
            .width(layout.railWidth)
            .fillMaxHeight()
        // Keep Scaffold's bottom slot full width, but measure the bar in the leading pane.
        layout.split -> Modifier.fillMaxWidth().wrapContentWidth(Alignment.Start)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
            .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
            .width(layout.leadingWidth)
        else -> Modifier.fillMaxWidth()
    }
    val dockMod = dockBounds
        .drawWithContent {
            // Scaffold draws the dock above both pages. Reveal it only behind the moving edge.
            val peek = dockPeekProgress
            if (peek == null || peek.direction == 0f) {
                drawContent()
            } else {
                val p = peek.progress().coerceIn(0f, 1f)
                val limit = BackMotion.Slide.previewLimit
                // A rail or a half-width dock is anchored at the start of the whole window.
                val window = maxOf(size.width, peek.windowWidth.toPx())
                val travel = minOf(window, MaxSlideTravel.toPx())
                val reveal = travel * p + (window - travel) * ((p - limit) / (1f - limit)).coerceAtLeast(0f)
                val origin = if (layoutDirection == LayoutDirection.Ltr) 0f else window - size.width
                val left = (if (peek.direction > 0) 0f else window - reveal) - origin
                if (left < size.width && left + reveal > 0f) clipRect(left = maxOf(0f, left), right = minOf(size.width, left + reveal)) {
                    this@drawWithContent.drawContent()
                }
            }
        }
        .then(
            if (floating && !layout.rail) Modifier.navigationBarsPadding()
                .padding(horizontal = if (layout.split) 10.dp else 24.dp, vertical = verticalPadding)
            else Modifier,
        )
        .graphicsLayer {
            val p = (dockPeekProgress?.progress?.invoke() ?: dockAnim.value).coerceIn(0f, 1f)
            alpha = p
            if (layout.rail) {
                translationX = startDirection * (1f - p) * if (floating) 32.dp.toPx() else size.width
            } else {
                translationY = (1f - p) * if (floating) 32.dp.toPx() else size.height
            }
            scaleX = if (floating) 0.92f + 0.08f * p else 1f
            scaleY = scaleX
        }
        .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {})
    Box(dockMod, contentAlignment = Alignment.Center) {
        ControlFeedback { haptics ->
            // Only a committed tap, drag or accessibility action selects a tab.
            // Back previews and redirects update selected without calling this callback.
            content { index ->
                if (interactive && index != selected) {
                    haptics.tick()
                    select(index)
                }
            }
        }
    }
}

@Composable internal fun AnimatedBanner(text: String?, modifier: Modifier, content: @Composable (String) -> Unit) {
    AnimatedVisibility(
        visible = !text.isNullOrBlank(),
        modifier = modifier.statusBarsPadding().padding(top = 12.dp, start = 20.dp, end = 20.dp),
        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 2 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it / 2 },
    ) {
        // Keep the last message and its width until AnimatedVisibility disposes the pill.
        var lastMessage by remember { mutableStateOf(text.orEmpty()) }
        if (!text.isNullOrBlank()) SideEffect { lastMessage = text }
        content(text?.takeIf { it.isNotBlank() } ?: lastMessage)
    }
}

@Composable internal fun DashboardPull(
    enabled: Boolean, refreshing: Boolean, refresh: () -> Unit, content: @Composable () -> Unit,
    indicator: @Composable BoxScope.(offset: Float, fraction: Float) -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val onRefresh by rememberUpdatedState(refresh)
    val isRefreshing by rememberUpdatedState(refreshing)
    val thresholdPx = with(density) { 74.dp.toPx() }
    val maxPullPx = with(density) { 126.dp.toPx() }
    val pull = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }

    LaunchedEffect(refreshing) {
        if (refreshing) {
            pull.animateTo(thresholdPx * 0.72f, spring(0.82f, 420f))
        } else {
            armed = false
            pull.animateTo(0f, spring(0.85f, 420f))
        }
    }

    val connection = remember(thresholdPx, maxPullPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || pull.value <= 0f || isRefreshing) {
                    return Offset.Zero
                }
                val consumed = available.y.coerceAtLeast(-pull.value / 0.55f)
                val next = (pull.value + consumed * 0.55f).coerceAtLeast(0f)
                if (next < thresholdPx) armed = false
                scope.launch { pull.snapTo(next) }
                return Offset(0f, consumed)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f) return Offset.Zero
                if (isRefreshing) {
                    // Consume repeated downward pulls while refreshing so the page never stretches or slides down.
                    return Offset(0f, available.y)
                }
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val resistance = 0.48f * (1f - (pull.value / maxPullPx).coerceIn(0f, 0.72f))
                val next = (pull.value + available.y * resistance).coerceIn(0f, maxPullPx)
                if (!armed && next >= thresholdPx) {
                    armed = true
                    haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                }
                scope.launch { pull.snapTo(next) }
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (isRefreshing || pull.value <= 0f) return Velocity.Zero
                val trigger = armed
                armed = false
                if (trigger) onRefresh()
                // Reconnect and ignored pulls never enter the refreshing state.
                // Only an actual state change may pin the spinner on screen.
                scope.launch { pull.animateTo(0f, spring(0.85f, 420f)) }
                return Velocity(0f, available.y)
            }
        }
    }

    Box(Modifier.fillMaxSize().nestedScroll(connection)) {
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            content()
        }
        val offset = pull.value
        if (offset > 1f || refreshing) {
            val fraction = (offset / thresholdPx).coerceIn(0f, 1f)
            indicator(offset, fraction)
        }
    }
}
