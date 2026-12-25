package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import kotlinx.coroutines.delay

private const val KEY_EMPTY_VISIBLE = "__empty_visible__"
private const val KEY_DIVIDER = "__hidden_divider__"

private fun LazyGridState.cardItemAt(point: Offset) = layoutInfo.visibleItemsInfo.firstOrNull { item ->
    val key = item.key as? String ?: return@firstOrNull false
    !key.startsWith("__") &&
        point.x in item.offset.x.toFloat()..(item.offset.x + item.size.width).toFloat() &&
        (point.y - layoutInfo.beforeContentPadding) in item.offset.y.toFloat()..(item.offset.y + item.size.height).toFloat()
}

/**
 * Unified inline dashboard editor:
 * All cards live in one grid split by a divider line — drag above the line to display & reorder,
 * drag below the line to hide. The held card floats smoothly under the finger until release.
 */
@Composable internal fun Screen.DashboardEditor(
    initial: List<String>, available: List<String>, defaults: List<String>, columns: Int,
) {
    var order by remember(s.deviceId, s.ready) { mutableStateOf(initial) }
    val hidden = available.filter { it !in order }

    val grid = rememberLazyGridState()
    val feedback = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edge = with(density) { 58.dp.toPx() }
    val dark = colors.surface.luminance() < .35f

    var held by remember { mutableStateOf<String?>(null) }
    var heldSize by remember { mutableStateOf(IntSize.Zero) }
    var heldCompact by remember { mutableStateOf(true) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }

    val activeOrder = dragOrder ?: order
    val activeVisible = activeOrder.filter(available::contains)
    val activeHidden = available.filter { it !in activeOrder }
    val activeVisibleWide by rememberUpdatedState(dashboardRows(activeVisible, columns).filter { it.size == 1 }.flatten().toSet())
    val activeHiddenWide by rememberUpdatedState(dashboardRows(activeHidden, columns).filter { it.size == 1 }.flatten().toSet())

    fun commit(next: List<String>) {
        val current = vm.state.value
        if (!current.ready || current.deviceId != s.deviceId || current.session != s.session || next == order) return
        order = next
        command("dashboard", "deviceId" to s.deviceId, "cards" to next)
    }

    // Grid offsets exclude content padding. When the divider is scrolled out of
    // view its index still tells us which section currently fills the viewport.
    val dividerIndex by rememberUpdatedState(activeVisible.size.coerceAtLeast(1))
    val pointerBelowDivider by remember {
        derivedStateOf {
            if (held == null) return@derivedStateOf false
            val info = grid.layoutInfo
            val divider = info.visibleItemsInfo.firstOrNull { it.key == KEY_DIVIDER }
            if (divider == null) grid.firstVisibleItemIndex > dividerIndex
            else pointer.y - info.beforeContentPadding > divider.offset.y + divider.size.height / 2f
        }
    }
    val hoverCard by remember {
        derivedStateOf {
            if (held == null) null else grid.cardItemAt(pointer)?.key as? String
        }
    }

    val applyPreview by rememberUpdatedState<() -> Unit> {
        val from = held ?: return@rememberUpdatedState
        val current = dragOrder ?: order
        val curVisible = current.filter(available::contains)
        val inVisible = from in curVisible
        if (from !in available) return@rememberUpdatedState

        if (pointerBelowDivider) {
            // Dragged below the divider line -> hide the card.
            if (inVisible) {
                dragOrder = current - from
                feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            return@rememberUpdatedState
        }

        if (!inVisible) {
            // Dragged above the divider line -> show on dashboard.
            val target = hoverCard
            val insertAt = if (target != null && target in curVisible) curVisible.indexOf(target) else curVisible.size
            dragOrder = reorderDashboard(current + from, available, curVisible.size, insertAt)
            feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
            return@rememberUpdatedState
        }

        val to = hoverCard ?: return@rememberUpdatedState
        if (to != from && to in curVisible) {
            val i = curVisible.indexOf(from)
            val j = curVisible.indexOf(to)
            if (i >= 0 && j >= 0 && i != j) {
                dragOrder = reorderDashboard(current, available, i, j)
                feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        }
    }

    // Reorder/cross-divider preview smoothly while holding, without ever snapping the lifted card.
    LaunchedEffect(held, hoverCard, pointerBelowDivider) {
        if (held == null) return@LaunchedEffect
        delay(80)
        applyPreview()
    }

    // Auto-scroll near top/bottom viewport edges while dragging.
    LaunchedEffect(held) {
        while (held != null) {
            val y = pointer.y
            val bottom = grid.layoutInfo.viewportSize.height - edge
            val distance = when {
                y < edge -> y - edge
                y > bottom -> y - bottom
                else -> 0f
            }
            if (distance != 0f) grid.scrollBy(distance.coerceIn(-edge, edge) * .18f)
            delay(16)
        }
    }

    val latestOrder by rememberUpdatedState(order)
    val latestCommit by rememberUpdatedState<(List<String>) -> Unit> { commit(it) }
    val dockClearance = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 116.dp

    Column(Modifier.widthIn(max = 600.dp).fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            kit.Label(Page.Board.title, Modifier.weight(1f), 22, bold = true)
            if (s.ready) HeaderIcon(R.drawable.ic_dash_refresh, tr("恢复默认", "Reset to defaults")) { commit(defaults) }
            Spacer(Modifier.width(8.dp))
            kit.Action(tr("完成", "Done"), primary = true) { back() }
        }
        if (!s.ready) Hint(tr("连接耳机后可编辑卡片", "Connect your earbuds to edit cards."))

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(s.deviceId, s.ready) {
                    if (!s.ready) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val startItem = grid.cardItemAt(down.position) ?: return@awaitEachGesture
                        val id = startItem.key as? String ?: return@awaitEachGesture

                        // Wait for long press without interfering with quick taps or normal scrolling.
                        var aborted = false
                        withTimeoutOrNull(300L) {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed || change.changedToUpIgnoreConsumed()) {
                                    aborted = true
                                    break
                                }
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    aborted = true
                                    break
                                }
                            }
                        }
                        if (aborted) return@awaitEachGesture

                        // Exclusive Initial-pass drag: neither LazyVerticalGrid nor child controls can interrupt it.
                        val currentItem = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: startItem
                        grab = down.position - currentItem.offset.toOffset() - Offset(0f, grid.layoutInfo.beforeContentPadding.toFloat())
                        pointer = down.position
                        heldSize = currentItem.size
                        heldCompact = id !in activeVisibleWide && id !in activeHiddenWide
                        dragOrder = latestOrder
                        held = id
                        feedback.performHapticFeedback(HapticFeedbackType.LongPress)

                        var cancelled = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    cancelled = true
                                    break
                                }
                                if (!change.pressed || change.changedToUpIgnoreConsumed()) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                                pointer = change.position
                            }
                        } finally {
                            if (!cancelled) {
                                applyPreview()
                                val finalOrder = dragOrder
                                held = null
                                dragOrder = null
                                if (finalOrder != null) latestCommit(finalOrder)
                            } else {
                                held = null
                                dragOrder = null
                            }
                        }
                    }
                },
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = grid,
                userScrollEnabled = held == null,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 10.dp, bottom = dockClearance),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (activeVisible.isEmpty()) {
                    item(key = KEY_EMPTY_VISIBLE, span = { GridItemSpan(maxLineSpan) }) {
                        val activeDrop = held != null && !pointerBelowDivider
                        val borderTint by animateColorAsState(
                            if (activeDrop) colors.primary else colors.divider,
                            tween(180),
                            label = "EmptyDropBorder",
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (activeDrop) colors.primarySoft.copy(alpha = 0.5f) else colors.card.copy(alpha = 0.5f))
                                .border(1.2.dp, borderTint, RoundedCornerShape(20.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            kit.Label(
                                if (activeDrop) tr("松手显示在仪表盘", "Drop to show on dashboard")
                                else tr("将下方卡片拖到此处显示", "Drag cards here to show on dashboard"),
                                size = 14,
                                color = if (activeDrop) colors.primary else colors.muted,
                                bold = activeDrop,
                            )
                        }
                    }
                } else {
                    items(
                        activeVisible,
                        key = { it },
                        span = { GridItemSpan(if (it in activeVisibleWide) maxLineSpan else 1) },
                    ) { id ->
                        val isHeld = held == id
                        val title = cardTitle(id)
                        Box(
                            Modifier
                                .animateItem(placementSpec = tween(220))
                                .fillMaxWidth()
                                .alpha(if (isHeld) 0.18f else 1f),
                        ) {
                            Box(Modifier.clearAndSetSemantics {}) {
                                if (id == "anc") NoiseCard() else DashboardTile(id, Modifier.fillMaxWidth(), id !in activeVisibleWide)
                            }
                            val label = tr("长按拖动排序 · $title", "Hold and drag to reorder $title")
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                                    .clearAndSetSemantics { contentDescription = label },
                            )
                            if (s.ready && !isHeld) {
                                val remove = tr("移除 $title", "Remove $title")
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 9.dp, y = (-10).dp)
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .clickable { commit(order - id) }
                                        .semantics { contentDescription = remove },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier.size(25.dp).background(colors.text, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(Modifier.size(12.dp, 2.dp).background(colors.card, CircleShape))
                                    }
                                }
                            }
                        }
                    }
                }

                // Divider line separating shown cards (above) and hidden cards (below).
                item(key = KEY_DIVIDER, span = { GridItemSpan(maxLineSpan) }) {
                    val hideHighlight = held != null && pointerBelowDivider
                    val showHighlight = held != null && !pointerBelowDivider && held in hidden
                    val lineColor by animateColorAsState(
                        when {
                            hideHighlight -> Color(0xFFD94D4D)
                            showHighlight -> colors.primary
                            else -> colors.divider
                        },
                        tween(180),
                        label = "DividerTint",
                    )
                    val caption = when {
                        hideHighlight -> tr("松手隐藏卡片", "Release to hide card")
                        showHighlight -> tr("松手显示在仪表盘", "Release to show on dashboard")
                        activeHidden.isEmpty() -> tr("拖到线下方即可隐藏卡片", "Drag below line to hide cards")
                        else -> tr("已隐藏 · 拖到上方显示", "Hidden · Drag above to show")
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.weight(1f).height(1.dp).background(lineColor))
                        kit.Label(
                            caption,
                            Modifier
                                .clip(CircleShape)
                                .background(
                                    when {
                                        hideHighlight -> Color(0xFFD94D4D).copy(alpha = 0.14f)
                                        showHighlight -> colors.primarySoft
                                        else -> colors.cardHigh
                                    },
                                )
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            size = 12,
                            color = when {
                                hideHighlight -> Color(0xFFD94D4D)
                                showHighlight -> colors.primary
                                else -> colors.muted
                            },
                            bold = hideHighlight || showHighlight,
                        )
                        Box(Modifier.weight(1f).height(1.dp).background(lineColor))
                    }
                }

                // Hidden cards below the divider line.
                items(
                    activeHidden,
                    key = { it },
                    span = { GridItemSpan(if (it in activeHiddenWide) maxLineSpan else 1) },
                ) { id ->
                    val isHeld = held == id
                    val title = cardTitle(id)
                    Box(
                        Modifier
                            .animateItem(placementSpec = tween(220))
                            .fillMaxWidth()
                            .alpha(if (isHeld) 0.18f else 0.68f),
                    ) {
                        Box(Modifier.clearAndSetSemantics {}) {
                            if (id == "anc") NoiseCard() else DashboardTile(id, Modifier.fillMaxWidth(), id !in activeHiddenWide)
                        }
                        val label = tr("长按拖动显示 · $title", "Hold and drag to show $title")
                        Box(
                            Modifier
                                .matchParentSize()
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                                .clearAndSetSemantics { contentDescription = label },
                        )
                        if (s.ready && !isHeld) {
                            val add = tr("添加 $title", "Add $title")
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 9.dp, y = (-10).dp)
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable { commit(order + id) }
                                    .semantics { contentDescription = add },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(25.dp).background(colors.primary, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.size(12.dp, 2.dp).background(colors.onPrimary, CircleShape))
                                    Box(Modifier.size(2.dp, 12.dp).background(colors.onPrimary, CircleShape))
                                }
                            }
                        }
                    }
                }
            }

            // Floating lifted card overlay: follows finger 1:1 with zero premature snapping until release.
            held?.let { id ->
                val wDp = with(density) { heldSize.width.toDp() }
                val hDp = with(density) { heldSize.height.toDp() }
                val scale by animateFloatAsState(1.045f, spring(0.72f, 490f), label = "HeldScale")
                Box(
                    Modifier
                        .size(wDp, hDp)
                        .graphicsLayer {
                            translationX = pointer.x - grab.x
                            translationY = pointer.y - grab.y
                            scaleX = scale
                            scaleY = scale
                        }
                        .shadow(16.dp, RoundedCornerShape(20.dp), ambientColor = Color.Black.copy(if (dark) .45f else .22f))
                        .clearAndSetSemantics {},
                ) {
                    if (id == "anc") NoiseCard() else DashboardTile(id, Modifier.fillMaxWidth(), heldCompact)
                }
            }
        }
    }
}
