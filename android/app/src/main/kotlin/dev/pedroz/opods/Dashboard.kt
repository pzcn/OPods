package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private data class DashboardPlan(
    val layout: List<String>, val available: List<String>, val defaults: List<String>,
    val placeholders: List<String>, val syncing: Boolean,
)

private fun PodsState.dashboardPlan(): DashboardPlan {
    val liveCards = dashboardCards()
    // Plan the default rows once from a complete inventory. A returning headset keeps
    // its previous slots while it syncs. New devices start with the common cards.
    val syncing = online && (!ready || !device.optBoolean("initialReadsComplete", true))
    val inventory = if (syncing) dashboardCards(savedControls?.strings().orEmpty().toSet(),
        includeLive = false) else liveCards
    val available = if (syncing) dashboardIds.filter { it in inventory || it in liveCards } else liveCards
    val placeholders = inventory - liveCards.toSet()
    val layouts = env.obj("dashboards")
    val stored = layouts.optJSONArray(deviceId.ifBlank { "default" })?.strings()
    val default = defaultDashboard(inventory)
    return DashboardPlan(resolveDashboard(stored, default), available, default, placeholders, syncing)
}

@Composable internal fun Screen.DashboardEditor() {
    val plan = s.dashboardPlan()
    val panes = LocalPodsLayout.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // The editor takes over the full window. Mirror the dashboard's narrower card pane.
        val width = panes.cardAreaWidth(maxWidth - panes.railWidth)
        val columns = dashboardColumns(width - cardMargin * 2, LocalDensity.current.fontScale)
        key(s.deviceId, s.session, s.ready, plan.syncing) {
            DashboardEditor(plan.layout, plan.available, plan.defaults, columns)
        }
    }
}

@Composable internal fun Screen.Dashboard(scroll: ScrollState, bottom: Dp) {
    val plan = s.dashboardPlan()
    val cold = !s.ready && s.savedControls == null
    val available = dashboardOptions(plan.available, plan.layout)
    val shown = plan.layout.filter { it in available || cold && !(s.product == "06E010" && it == "anc") }
    if (!s.preview && s.product.isNotBlank()) LaunchedEffect(s.product, s.color) {
        command("artworkFetch", "product" to s.product, "color" to s.color)
    }
    val position = remember(scroll, s.deviceId, shown) { DashboardPosition() }
    DashboardWithOverview(scroll, bottom, position) { width ->
        val columns = dashboardColumns(width - cardMargin * 2, LocalDensity.current.fontScale)
        SessionBar(showStatus = false)
        DashboardDay(enabled = !s.preview && shown.any { it == "usage" || it == "posture" || it in separateHistoryCards }) {
            dashboardRows(shown, columns).forEach { ids ->
                key(s.deviceId, ids) { DashboardRow(ids, plan.placeholders, width, columns, position.row(ids)) }
            }
        }
        if (shown.isEmpty() && s.ready) kit.Panel { kit.Link(Page.Board.title) { go(Page.Board) } }
    }
}

internal val dashboardMaxWidth = 960.dp
private val cardMargin = 16.dp
private val cardGap = 12.dp

private fun PodsLayout.cardAreaWidth(width: Dp): Dp = when {
    split -> width - leadingWidth - gutter
    tablet || tabletop -> width
    else -> width.coerceAtMost(600.dp)
}.coerceIn(0.dp, dashboardMaxWidth)

// The grid, editor and history card share a breakpoint based on their usable inner width.
internal fun dashboardColumns(contentWidth: Dp, fontScale: Float): Int {
    val minimum = 154.dp * fontScale.coerceIn(1f, 1.4f)
    return if (contentWidth >= cardGap * 3 + minimum * 4) 4 else DASHBOARD_COLUMNS
}

// Slot positions are relative to the unscrolled Column. No snapshot writes on every scroll tick.
internal class DashboardPosition {
    var header = 0
    var contentTop = 0f
    private val tops = mutableMapOf<String, Int>()
    data class Anchor(val id: String? = null, val offset: Int = 0)

    // The sheet can cover a pinned model without clipping its layout bounds.
    // In a short window the model itself scrolls past the top edge instead.
    fun obscuresModel(scroll: ScrollState, model: Rect): Boolean {
        if (header == 0 || scroll.value == 0) return false
        val sheetTop = contentTop + header - scroll.value
        return model.top < contentTop || model.bottom > sheetTop
    }

    fun row(ids: List<String>) = Modifier.onPlaced { coordinates ->
        val top = coordinates.positionInParent().y.roundToInt()
        ids.forEach { tops[it] = top }
    }

    fun capture(scroll: ScrollState): Anchor? {
        if (tops.isEmpty() || scroll.value == 0) return null
        val y = scroll.value - header
        val first = tops.entries.filter { it.value <= y }.maxByOrNull { it.value } ?: return Anchor()
        return Anchor(first.key, y - first.value)
    }

    fun restore(anchor: Anchor): Int {
        val top = anchor.id?.let(tops::get) ?: return 0
        return header + top + anchor.offset
    }
}

@Composable internal fun DashboardFeed(
    scroll: ScrollState, bottom: Dp, overview: @Composable () -> Unit,
    position: DashboardPosition = remember(scroll) { DashboardPosition() },
    background: @Composable BoxScope.() -> Unit = {}, cards: @Composable (Dp) -> Unit,
) {
    val panes = LocalPodsLayout.current
    val fixed = panes.split || panes.tabletop
    val showCards = !panes.split || !LocalDashboardDetail.current
    val bounds = when {
        fixed -> Modifier
        panes.tablet -> Modifier.widthIn(max = dashboardMaxWidth)
        else -> Modifier.widthIn(max = 600.dp)
    }
    val insets = WindowInsets.statusBars
    val density = LocalDensity.current
    BoxWithConstraints(bounds.fillMaxSize().onGloballyPositioned {
        position.contentTop = it.positionInRoot().y + insets.getTop(density)
    }) {
        // Use the actual viewport even on the first frame of a predictive back gesture.
        // A newly restored ScrollState has no viewportSize until after measurement.
        val viewport = constraints.maxHeight
        val surface = colors.surface
        val gap = 12.dp
        val cardWidth = panes.cardAreaWidth(maxWidth)
        val columns = dashboardColumns(cardWidth - cardMargin * 2, LocalDensity.current.fontScale)
        val anchor = remember(position, fixed, columns) { position.capture(scroll) }
        LaunchedEffect(position, fixed, columns) {
            if (anchor != null) {
                // Wait for the new row placements and ScrollState.maxValue.
                withFrameNanos { }
                scroll.scrollTo(position.restore(anchor))
            }
        }
        val start = if (panes.split) panes.leadingWidth + panes.gutter else 0.dp
        // Only the background reaches under the card stack. The model stays inside its pane.
        val backgroundWidth = if (panes.split) start + minOf(panes.leadingWidth * .5f, cardWidth * .55f) else maxWidth
        val foreground = if (panes.split) Modifier.width(panes.leadingWidth).fillMaxHeight().clipToBounds()
            else Modifier.fillMaxWidth()
        val sheet = if (panes.split) Modifier else Modifier.background(
            surface, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        )
        // Keep one composition for the model when a fold moves the scroll container.
        val feed = if (fixed) Modifier else Modifier.verticalScroll(scroll).padding(bottom = bottom)
        val list = if (fixed) Modifier.verticalScroll(scroll)
            .then(if (panes.split) Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Top)) else Modifier)
            .padding(bottom = bottom)
        else Modifier
        Layout(
            modifier = Modifier.fillMaxSize().then(feed),
            content = {
                Box(if (fixed) Modifier.fillMaxSize().clipToBounds() else Modifier.fillMaxWidth()) {
                    background()
                    Box(foreground, contentAlignment = Alignment.TopCenter) { overview() }
                }
                // Detach the list when covered so its controls and scroll gestures cannot
                // receive input through the detail. The dashboard still owns its ScrollState.
                if (showCards) Box(Modifier.fillMaxWidth().then(list)) {
                    Column(
                        Modifier.fillMaxWidth()
                            .then(sheet)
                            // Cover gaps between cards as well. The parent still owns vertical drags.
                            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                            .padding(horizontal = cardMargin).padding(top = gap),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) { cards(cardWidth) }
                }
            },
        ) { items, limits ->
            if (fixed) {
                position.header = 0
                val left = start.roundToPx().coerceIn(0, limits.maxWidth)
                val top = if (panes.tabletop) (panes.topHeight + panes.gutter).roundToPx().coerceIn(0, viewport) else 0
                val header = items[0].measure(Constraints.fixed(
                    backgroundWidth.roundToPx().coerceIn(0, limits.maxWidth),
                    if (panes.tabletop) panes.topHeight.roundToPx().coerceIn(0, top) else viewport,
                ))
                val width = minOf(cardWidth.roundToPx(), limits.maxWidth - left)
                val stack = items.getOrNull(1)?.measure(Constraints.fixed(width, viewport - top))
                return@Layout layout(limits.maxWidth, viewport) {
                    header.placeRelative(0, 0)
                    stack?.placeRelative(left + (limits.maxWidth - left - width) / 2, top)
                }
            }
            val status = insets.getTop(this)
            val available = viewport - status - bottom.roundToPx()
            val childLimits = limits.copy(minHeight = 0)
            val header = items[0].measure(childLimits)
            val stack = items[1].measure(childLimits)
            // Measure before adding any space below the last row. Short lists scroll normally.
            val span = header.height - status
            position.header = span
            val pin = span in 1 until available && stack.height - gap.roundToPx() >= available * .75f
            val height = header.height + if (pin) maxOf(stack.height, available) else stack.height
            layout(limits.maxWidth, maxOf(height, limits.minHeight)) {
                val y = scroll.value
                if (pin && y < span) {
                    // Cancel only the parent's translation. The model retains its size and pose.
                    header.placeRelativeWithLayer(0, y) {
                        val fade = ((y.toFloat() / span - .22f) / .78f).coerceIn(0f, 1f)
                        alpha = 1f - fade * fade * (3f - 2f * fade)
                    }
                } else {
                    // Move a fully covered hero out of view so its texture and mist stop updating.
                    header.placeRelative(0, if (pin) -status else 0)
                }
                stack.placeRelative(0, header.height)
            }
        }
        // Keep cards passing behind the system clock legible up to the status bar edge.
        if (showCards && !panes.tabletop) Spacer(Modifier.padding(start = start).fillMaxWidth().windowInsetsTopHeight(insets).drawWithCache {
            val end = size.height + 12.dp.toPx()
            val shade = Brush.verticalGradient(
                0f to surface, size.height / end to surface.copy(alpha = .92f),
                1f to surface.copy(alpha = 0f), endY = end,
            )
            onDrawBehind {
                if (size.height > 0f && scroll.value > 0) {
                    drawRect(shade, size = Size(size.width, end), alpha = (scroll.value / size.height).coerceAtMost(1f))
                }
            }
        })
    }
}

// Width is a property of the card, independent of its neighbours and of the editor section.
private const val DASHBOARD_COLUMNS = 2
internal val wideDashboardCards = listOf("anc", "dual", "usage")
private val commonCards = listOf("codec", "white")
private val separateHistoryCards = listOf("listening", "batteryTrend")
private val extraCards = listOf("posture", "spatial", "game", "hires", "sound", "wind", "finder")
internal val dashboardIds = wideDashboardCards + commonCards + extraCards

internal fun defaultDashboard(available: List<String>): List<String> {
    val extra = extraCards.filter(available::contains)
    val rows = minOf(3, extra.size / DASHBOARD_COLUMNS)
    return wideDashboardCards.filter(available::contains) + commonCards.filter(available::contains) +
        extra.take(rows * DASHBOARD_COLUMNS)
}

@Composable private fun Screen.DashboardRow(
    ids: List<String>, placeholders: List<String>, width: Dp, columns: Int, modifier: Modifier,
) {
    if (ids.any { it in wideDashboardCards }) {
        val pitch = (width - cardMargin * 2 + cardGap) / columns
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(cardGap)) {
            for (id in ids) {
                val size = (pitch * dashboardSpan(id, columns) - cardGap).coerceAtLeast(0.dp)
                if (id == "anc" && id !in placeholders) {
                    Box(Modifier.width(size)) { NoiseCard(cardWidth = size) }
                } else DashboardTile(id, Modifier.width(size), id !in wideDashboardCards, id in placeholders)
            }
        }
    } else {
        Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(cardGap)) {
            ids.forEach { id -> DashboardTile(id, Modifier.weight(1f).fillMaxHeight(), true, id in placeholders) }
            repeat(columns - ids.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

internal fun dashboardSpan(id: String, columns: Int) = when (id) {
    "usage" -> columns
    "anc", "dual" -> minOf(2, columns)
    else -> 1
}

/** Place in saved order, just as LazyVerticalGrid does in the editor. */
internal fun dashboardRows(cards: List<String>, columns: Int): List<List<String>> = buildList {
    val row = mutableListOf<String>()
    var occupied = 0
    fun flush() {
        if (row.isNotEmpty()) add(row.toList())
        row.clear()
        occupied = 0
    }
    for (id in cards) {
        val span = dashboardSpan(id, columns)
        if (occupied + span > columns) flush()
        row.add(id)
        occupied += span
    }
    flush()
}

// Existing layouts may have just one history tile, or place the two in different rows.
// Offer one representation at a time, including while resetting or hiding cards in the editor.
internal fun dashboardOptions(available: List<String>, order: List<String>): List<String> {
    if ("usage" !in available || order.none { it in separateHistoryCards }) return available
    return available.flatMap { if (it == "usage") separateHistoryCards else listOf(it) }
}

internal fun dashboardLayout(saved: List<String>): List<String> {
    val allowed = if ("usage" in saved) dashboardIds else dashboardIds + separateHistoryCards
    return saved.map { if (it == "peers") "dual" else it }.filter { it in allowed }.distinct()
}

internal fun resolveDashboard(saved: List<String>?, defaults: List<String>): List<String> {
    // An empty saved list deliberately hides every card. An obsolete layout should recover.
    if (saved == null) return defaults
    val retained = dashboardLayout(saved)
    return if (saved.isNotEmpty() && retained.isEmpty()) defaults else retained
}

/** A partial device snapshot should never erase or move currently unsupported cards. */
internal fun reorderDashboard(order: List<String>, available: List<String>, from: Int, to: Int): List<String> {
    val visible = order.filter { it in available }.toMutableList()
    if (from !in visible.indices || to !in visible.indices) return order
    visible.add(to, visible.removeAt(from))
    val moved = visible.iterator()
    return order.map { if (it in available) moved.next() else it }
}
