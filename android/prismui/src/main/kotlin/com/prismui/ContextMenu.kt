package com.prismui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import com.prismui.navigation.navigator

/**
 * A touch long press or a secondary click opens [menuItems] (or what
 * [menuBuilder] builds as it opens) below the point, keeping clear of the
 * region on a long press, which a finger would otherwise cover.
 */
@Composable
fun ContextMenuRegion(
    modifier: Modifier = Modifier,
    menuItems: List<PopupMenuItem>? = null,
    menuBuilder: (() -> List<PopupMenuItem>)? = null,
    content: @Composable () -> Unit,
) {
    require(menuItems == null || menuBuilder == null)
    val nav = navigator
    val view = LocalView.current
    val sorting = LocalSortableItem.current?.sorting == true
    val enabled = (menuBuilder != null || !menuItems.isNullOrEmpty()) && !sorting
    val items by rememberUpdatedState(menuItems)
    val builder by rememberUpdatedState(menuBuilder)
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val open = remember { arrayOfNulls<AnchoredPopupRoute<Unit>>(1) }

    fun close() {
        val m = open[0] ?: return
        open[0] = null
        if (m.isCurrent) nav.pop()
    }

    fun show(windowPoint: Offset, avoid: Boolean) {
        val list = items ?: builder?.invoke()
        val c = coords[0]
        if (list.isNullOrEmpty() || c == null || !c.isAttached) return
        val row = c.boundsInWindow()
        val route = AnchoredPopupRoute<Unit>(
            builder = { PopupMenu(list) },
            anchorOf = { Rect(windowPoint, windowPoint) },
            placement = PopupPlacement.BelowPoint,
            avoid = if (avoid) row else null,
        )
        open[0] = route
        nav.push(route)
    }
    // A row withdraws its menu while its item updates, which the open menu would otherwise still act on.
    if (!enabled) close()
    DisposableEffect(Unit) { onDispose { close() } }

    val gestures = if (!enabled) Modifier else Modifier
        .pointerInput(Unit) {
            detectTapGestures(
                onLongPress = { local ->
                    val c = coords[0] ?: return@detectTapGestures
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    show(c.localToWindow(local), avoid = true)
                },
            )
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val e = currentEvent
                if (down.type == PointerType.Mouse && e.buttons.isSecondaryPressed) {
                    val c = coords[0] ?: return@awaitEachGesture
                    show(c.localToWindow(down.position), avoid = false)
                }
            }
        }
    ExactBox(modifier.onGloballyPositioned { coords[0] = it }.then(gestures)) { content() }
}
