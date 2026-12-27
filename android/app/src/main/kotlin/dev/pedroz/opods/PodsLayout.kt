package dev.pedroz.opods

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.map

internal fun phonePortrait(smallestWidthDp: Int, multiWindow: Boolean) =
    !multiWindow && smallestWidthDp in 1 until 600

/** Dimensions are relative to the safe content area, after the rail. */
@Immutable internal data class PodsLayout(
    val tablet: Boolean = false,
    val split: Boolean = false,
    val tabletop: Boolean = false,
    val leadingWidth: Dp = 0.dp,
    val topHeight: Dp = 0.dp,
    val railWidth: Dp = 0.dp,
    val gutter: Dp = 0.dp,
    val separating: Boolean = false,
) {
    val rail get() = railWidth > 0.dp
}

internal val LocalPodsLayout = compositionLocalOf { PodsLayout() }
internal val LocalWindowPodsLayout = compositionLocalOf { PodsLayout() }
internal val LocalSelectedDetail = compositionLocalOf<Page?> { null }

// The tabletop list sits next to the navigation bar, with the detail above the hinge.
@Composable internal fun PodsLayout.listPane(): Modifier = if (tabletop) {
    Modifier.fillMaxSize().padding(top = topHeight + gutter).clipToBounds()
        .consumeWindowInsets(WindowInsets.statusBars.only(WindowInsetsSides.Top))
} else Modifier.width(leadingWidth).fillMaxHeight().clipToBounds()

@Composable internal fun PodsLayout.detailPane(): Modifier = if (tabletop) {
    Modifier.fillMaxWidth().height(topHeight).clipToBounds()
        .consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
} else Modifier.fillMaxSize().padding(start = leadingWidth + gutter).clipToBounds()

@Composable internal fun Modifier.detailSelection(page: Page): Modifier =
    if (LocalSelectedDetail.current == page) background(colors.primary.copy(alpha = .12f))
        .semantics { selected = true } else this

@Composable internal fun PodsKit.DetailLink(
    page: Page, summary: String? = null, enabled: Boolean = true, icon: Int? = null,
    title: String = page.title, click: () -> Unit,
) {
    if (LocalSelectedDetail.current == page) {
        Box(Modifier.detailSelection(page)) { Link(title, summary, enabled, icon, click) }
    } else Link(title, summary, enabled, icon, click)
}

internal data class PodsHinge(val vertical: Boolean, val start: Dp, val end: Dp)

internal fun podsLayout(
    width: Dp, height: Dp, hinge: PodsHinge? = null, listDetail: Boolean = false, allowRail: Boolean = true,
): PodsLayout {
    if (hinge != null) {
        val gap = (hinge.end - hinge.start).coerceAtLeast(0.dp) + 12.dp
        if (hinge.vertical && minOf(hinge.start, width - hinge.end) >= 286.dp) {
            return PodsLayout(tablet = true, split = true, leadingWidth = hinge.start - 6.dp,
                gutter = gap, separating = true)
        }
        if (!hinge.vertical && minOf(hinge.start, height - hinge.end) >= 224.dp) {
            return PodsLayout(tablet = true, tabletop = true, topHeight = hinge.start - 6.dp,
                gutter = gap, separating = true)
        }
    }
    if (width < 600.dp || height < 480.dp) return PodsLayout()
    // A tall portrait dashboard keeps its model above the grid. Lists can use two panes sooner.
    val split = width >= 640.dp && (width >= height * .80f || listDetail && width >= 700.dp)
    if (!split) return PodsLayout(tablet = true)
    val rail = if (allowRail && width >= 960.dp && width >= height * 1.15f) PodsRailWidth else 0.dp
    val content = width - rail
    val leading = when {
        rail > 0.dp -> (content * .35f).coerceIn(312.dp, 440.dp)
        else -> (content * .46f).coerceIn(300.dp, 400.dp)
    }
    return PodsLayout(tablet = true, split = true, leadingWidth = leading, railWidth = rail, gutter = 8.dp)
}

internal data class PodsViewport(val width: Dp, val height: Dp, val hinge: PodsHinge?) {
    fun layout(listDetail: Boolean, allowRail: Boolean) = podsLayout(width, height, hinge, listDetail, allowRail)
}

@Composable internal fun rememberPodsViewport(width: Dp, height: Dp): PodsViewport {
    val activity = LocalActivity.current
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val left = safe.calculateLeftPadding(dir)
    val right = safe.calculateRightPadding(dir)
    val folding = if (activity == null || width < 560.dp) null else {
        val features = remember(activity) {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { info ->
                info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull { it.isSeparating }
            }
        }
        features.collectAsStateWithLifecycle(initialValue = null).value
    }
    val hinge = folding?.let { feature ->
        val bounds = feature.bounds
        with(density) {
            when {
                feature.orientation == FoldingFeature.Orientation.HORIZONTAL ->
                    PodsHinge(false, bounds.top.toDp(), bounds.bottom.toDp())
                dir == LayoutDirection.Rtl ->
                    PodsHinge(true, width - right - bounds.right.toDp(), width - right - bounds.left.toDp())
                else -> PodsHinge(true, bounds.left.toDp() - left, bounds.right.toDp() - left)
            }
        }
    }
    return PodsViewport(width - left - right, height, hinge)
}
