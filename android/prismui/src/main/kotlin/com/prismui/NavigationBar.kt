package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.prismui.animation.Curves
import com.prismui.animation.animateTween
import kotlin.math.roundToInt

@Immutable
class NavigationDestination(val icon: @Composable () -> Unit, val label: String)

private const val NAV_BAR_HEIGHT = 80f
private const val INDICATOR_W = 64f
private const val INDICATOR_H = 32f
private const val NAV_MOTION = 500L

/** The bar a window's tabs stand on where the floating dock is turned off. */
@Composable
fun NavigationBar(
    destinations: List<NavigationDestination>,
    selectedIndex: Int,
    onDestinationSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = Theme.colorScheme
    Surface(modifier, color = SurfaceLevel.floatingOf(cs).colorOf(cs)) {
        SafeArea {
            val exact = remember { ExactSize() }
            Layout(
                modifier = Modifier.exactSize(exact),
                content = {
                    destinations.forEachIndexed { i, d ->
                        NavDestination(d, i == selectedIndex) { onDestinationSelected(i) }
                    }
                },
            ) { ms, c ->
                val h = NAV_BAR_HEIGHT * density
                val w = c.maxWidth.toFloat()
                // Row of Expanded: each cell an equal, fractional share.
                val cell = if (ms.isEmpty()) 0f else w / ms.size
                val ps = ms.map {
                    val cw = cell.roundToInt()
                    it.measure(Constraints(cw, cw, h.roundToInt(), h.roundToInt()))
                }
                exact.width = w
                exact.height = h
                layout(c.maxWidth, h.roundToInt()) {
                    ps.forEachIndexed { i, p -> placeExact(p, cell * i, 0f) }
                }
            }
        }
    }
}

@Composable
private fun NavDestination(destination: NavigationDestination, selected: Boolean, onTap: () -> Unit) {
    val cs = Theme.colorScheme
    val floating = SurfaceLevel.floatingOf(cs)
    val t = animateTween(if (selected) 1.0 else 0.0, motionDuration(NAV_MOTION), Curves.easeInOutCubicEmphasized)
    PressRegion(
        modifier = Modifier.semantics(mergeDescendants = true) { role = Role.Button; this.selected = selected },
        onTap = onTap,
    ) {
        Layout(
            content = {
                Box(Modifier.size(INDICATOR_W.dp, INDICATOR_H.dp).exactSizeDp(INDICATOR_W, INDICATOR_H), contentAlignment = Alignment.Center) {
                    val fill = floating.next.colorOf(cs)
                    Canvas(
                        Modifier.size(INDICATOR_W.dp, INDICATOR_H.dp).graphicsLayer {
                            val v = t.value.toFloat()
                            alpha = v.coerceIn(0f, 1f)
                            scaleX = v
                        },
                    ) {
                        drawPath(AppShape.full.getOuterPath(Rect(Offset.Zero, size), density), fill)
                    }
                    IconTheme(IconThemeData(size = 24f, color = if (selected) cs.primary else cs.onSurfaceVariant)) {
                        destination.icon()
                    }
                }
                Text(
                    destination.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppTextStyle.Caption1.of(emphasized = true)
                        .copy(color = if (selected) cs.onSurface else cs.onSurfaceVariant),
                )
            },
        ) { ms, c ->
            // Column(mainAxisAlignment: center, spacing: 4), children centered.
            val loose = Constraints(0, c.maxWidth, 0, c.maxHeight)
            val ind = ms[0].measure(loose)
            val label = ms[1].measure(loose)
            val ih = ind.exactHeight(ind.height)
            val lh = label.exactHeight(label.height)
            val gap = 4 * density
            val total = ih + gap + lh
            val w = c.maxWidth
            val h = c.maxHeight
            layout(w, h) {
                val y0 = (h - total) / 2
                placeExact(ind, (w - ind.exactWidth(ind.width)) / 2, y0)
                placeExact(label, (w - label.exactWidth(label.width)) / 2, y0 + ih + gap)
            }
        }
    }
}
