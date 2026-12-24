package dev.pedroz.opods

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

private fun LazyGridState.itemAt(point: Offset) = layoutInfo.visibleItemsInfo.firstOrNull {
    point.x in it.offset.x.toFloat()..(it.offset.x + it.size.width).toFloat() &&
        point.y in it.offset.y.toFloat()..(it.offset.y + it.size.height).toFloat()
}

/** Editing uses the actual cards with an inert cover. No tap in this grid may write to the earbuds. */
@Composable internal fun Screen.DashboardEditor(
    initial: List<String>, available: List<String>, defaults: List<String>, columns: Int,
) {
    var order by remember(s.deviceId, s.ready) { mutableStateOf(initial) }
    val visible = order.filter(available::contains)
    val hidden = available - order.toSet()
    val wide = dashboardRows(visible, columns).filter { it.size == 1 }.flatten()
    val grid = rememberLazyGridState()
    val feedback = LocalHapticFeedback.current
    var adding by remember(s.deviceId) { mutableStateOf(false) }
    var held by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val edge = with(density) { 58.dp.toPx() }
    val hover by remember { derivedStateOf { if (held == null) null else grid.itemAt(pointer)?.key as? String } }

    fun save(next: List<String>) {
        if (!s.ready || next == order) return
        order = next
        command("dashboard", "deviceId" to s.deviceId, "cards" to next)
    }

    val move by rememberUpdatedState<(String, String) -> Unit> { from, to ->
        val i = visible.indexOf(from)
        val j = visible.indexOf(to)
        if (i >= 0 && j >= 0 && i != j) {
            save(reorderDashboard(order, available, i, j))
            feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
    LaunchedEffect(held, hover) {
        val from = held ?: return@LaunchedEffect
        val to = hover ?: return@LaunchedEffect
        if (from != to) {
            delay(150)
            move(from, to)
        }
    }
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
    Column(Modifier.widthIn(max = 600.dp).fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            kit.Label(Page.Board.title, Modifier.weight(1f), 22, bold = true)
            if (s.ready) HeaderIcon(R.drawable.ic_dash_refresh, tr("恢复默认", "Reset to defaults")) { save(defaults) }
            Spacer(Modifier.width(8.dp))
            kit.Action(tr("完成", "Done"), primary = true) { back() }
        }
        if (!s.ready) Hint(tr("连接耳机后可编辑卡片", "Connect your earbuds to edit cards."))
        if (visible.isEmpty()) Hint(tr("仪表盘暂无卡片", "No dashboard cards"))
        Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(GridCells.Fixed(columns), state = grid,
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 10.dp, bottom = 84.dp),
                modifier = Modifier.fillMaxSize().pointerInput(s.deviceId, s.ready) {
                    if (!s.ready) return@pointerInput
                    detectDragGesturesAfterLongPress(
                        onDragStart = { at ->
                            grid.itemAt(at)?.let { item ->
                                grab = at - item.offset.toOffset()
                                pointer = at
                                held = item.key as String
                                feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        },
                        onDrag = { change, _ -> change.consume(); pointer = change.position },
                        onDragEnd = {
                            held?.let { from -> hover?.let { to -> move(from, to) } }
                            held = null
                        },
                        onDragCancel = { held = null },
                    )
                }) {
                items(visible, key = { it }, span = { GridItemSpan(if (it in wide) maxLineSpan else 1) }) { id ->
                    val dragging = held == id
                    val scale by animateFloatAsState(if (dragging) 1.045f else 1f, spring(.72f, 490f))
                    val title = cardTitle(id)
                    Box(Modifier.animateItem(placementSpec = if (dragging) null else tween(240))
                        .fillMaxWidth().zIndex(if (dragging) 1f else 0f).graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            val origin = if (dragging) grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.offset else null
                            val delta = if (origin != null) pointer - grab - origin.toOffset() else Offset.Zero
                            translationX = delta.x
                            translationY = delta.y
                        }) {
                        Box(Modifier.clearAndSetSemantics {}) {
                            if (id == "anc") NoiseCard() else DashboardTile(id, Modifier.fillMaxWidth(), id !in wide)
                        }
                        val label = tr("长按拖动排序 · $title", "Hold and drag to reorder $title")
                        Box(Modifier.matchParentSize().clickable(enabled = false) {}
                            .clearAndSetSemantics { contentDescription = label })
                        if (s.ready) {
                            val remove = tr("移除 $title", "Remove $title")
                            Box(Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-10).dp).size(42.dp).clip(CircleShape)
                                .clickable { save(order - id) }.semantics { contentDescription = remove },
                                contentAlignment = Alignment.Center) {
                                Box(Modifier.size(25.dp).background(colors.text, CircleShape), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(12.dp, 2.dp).background(colors.card, CircleShape))
                                }
                            }
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(held == null && s.ready && hidden.isNotEmpty(),
                modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 12.dp),
                enter = fadeIn(tween(220)) + scaleIn(tween(220), initialScale = .88f),
                exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = .88f)) {
                kit.Action(tr("＋ 添加卡片", "＋ Add card"), Modifier.heightIn(min = 50.dp), primary = true) { adding = true }
            }
        }
    }
    if (adding && s.ready) kit.Dialog(tr("添加仪表盘卡片", "Add dashboard card"), null, { adding = false }) {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            hidden.forEach { id ->
                kit.Link(cardTitle(id), icon = cardIcon(id)) { save(order + id); adding = false }
            }
        }
    }
}
