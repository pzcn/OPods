package com.prismui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import com.prismui.animation.Curve
import com.prismui.animation.Curves
import com.prismui.animation.DoubleAnimation
import com.prismui.animation.AnimationStatus

const val kTabScrollDuration = 300L

/**
 * Flutter's TabController: the selected [index] and an [animation] whose
 * value is the page position, fractional while the view moves.
 */
@Stable
class TabController(initialIndex: Int = 0, val length: Int) {
    init {
        require(length >= 0 && initialIndex >= 0 && (length == 0 || initialIndex < length))
    }

    var index by mutableIntStateOf(initialIndex)
        private set
    var previousIndex by mutableIntStateOf(initialIndex)
        private set
    private var changing by mutableIntStateOf(0)
    private var position by mutableDoubleStateOf(initialIndex.toDouble())
    internal var pending: Pair<Int, Pair<Long, Curve>>? by androidx.compose.runtime.mutableStateOf(null)

    val indexIsChanging: Boolean get() = changing != 0

    /** The page position, as Flutter's controller.animation reads it. */
    val animation: DoubleAnimation = object : DoubleAnimation {
        override val value: Double get() = position
        override val status: AnimationStatus get() = if (changing != 0) AnimationStatus.Forward else AnimationStatus.Completed
    }

    /** offset = animation − index, within ±1. */
    var offset: Double
        get() = position - index
        set(v) {
            require(v in -1.0..1.0 && !indexIsChanging)
            position = v + index
        }

    /** Jumps to [value]. */
    fun jumpTo(value: Int) = change(value, null, null)

    fun animateTo(value: Int, durationMillis: Long = kTabScrollDuration, curve: Curve = Curves.ease) =
        change(value, durationMillis, curve)

    private fun change(value: Int, duration: Long?, curve: Curve?) {
        require(value >= 0 && (value < length || length == 0))
        if (value == index || length < 2) return
        previousIndex = index
        index = value
        if (duration != null && duration > 0) {
            changing += 1
            pending = value to (duration to curve!!)
        } else {
            position = value.toDouble()
            pending = value to (0L to Curves.linear)
        }
    }

    internal fun syncPosition(p: Double) { position = p }
    internal fun settleIndex(i: Int) { if (i != index) { previousIndex = index; index = i } }
    internal fun finishChange() { if (changing > 0) changing -= 1 }
}

@Composable
fun rememberTabController(length: Int, initialIndex: Int = 0): TabController = remember(length) { TabController(initialIndex, length) }

/** Flutter's TabBarView: a page per tab, swiped or warped to as [controller] selects. */
@Composable
fun TabBarView(controller: TabController, modifier: Modifier = Modifier, pages: List<@Composable () -> Unit>) {
    val pager: PagerState = rememberPagerState(initialPage = controller.index) { pages.size }
    // The controller drives the pager when it changes index.
    LaunchedEffect(controller) {
        snapshotFlow { controller.pending }.collect { p ->
            if (p == null) return@collect
            val (target, motion) = p
            val (duration, curve) = motion
            if (duration == 0L) pager.scrollToPage(target)
            else {
                pager.animateScrollToPage(target, animationSpec = tween(duration.toInt(), easing = { curve.transform(it.toDouble()).toFloat() }))
                controller.finishChange()
            }
            controller.pending = null
        }
    }
    // The pager drives the controller while it is dragged.
    LaunchedEffect(controller) {
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction.toDouble() }.collect { page ->
            controller.syncPosition(page)
            if (!controller.indexIsChanging && !pager.isScrollInProgress) controller.settleIndex(Math.round(page).toInt())
        }
    }
    LaunchedEffect(controller) {
        snapshotFlow { pager.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && !controller.indexIsChanging) controller.settleIndex(pager.currentPage)
        }
    }
    HorizontalPager(state = pager, modifier = modifier.clipToBounds(), beyondViewportPageCount = 0) { page ->
        pages[page]()
    }
}
