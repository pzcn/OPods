package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import com.prismui.animation.AnimationController
import com.prismui.animation.Curves
import com.prismui.animation.Easings
import com.prismui.animation.animateTween
import com.prismui.icons.AnimatedGlyph
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val COMPACT_WIDTH = 48f
private const val EXPANDED_WIDTH = 220f
private const val ITEM_SIZE = 40f
private const val ITEM_GAP = 4f
private const val TOGGLE_GAP = 8f
private const val VERTICAL_INSET = 4f
private const val MAX_SIDE_INSET = 12f
private const val SIDEBAR_ICON = 24f
private const val LABEL_GAP = 12f
private const val INDICATOR_WIDTH = 3f
private const val INDICATOR_HEIGHT = 16f
private const val EXPAND_DURATION = 250L
private const val INDICATOR_DURATION = 320L
private val itemShape = AppShape.all(10f)

@Immutable
class SidebarDestination(val glyph: Glyph, val label: String)

private class SidebarOverlay(val cs: ColorScheme) : StateOverlay(hovered = true, pressed = true) {
    override fun resolveFor(states: Set<WidgetState>, brightness: Brightness): Color? = when {
        WidgetState.Pressed in states -> cs.onSurface.copy(alpha = 0.06f)
        WidgetState.Focused in states -> cs.onSurface.copy(alpha = 0.1f)
        WidgetState.Hovered in states -> cs.onSurface.copy(alpha = 0.04f)
        else -> Color.Transparent
    }
}

/**
 * The sidebar of a wide window. Where it cannot widen in place, [onToggle] is
 * null and the toggle opens the expanded pane over the content instead.
 * [windowControls] is the area native window buttons cover at the top start.
 */
@Composable
fun NavigationSidebar(
    destinations: List<SidebarDestination>,
    selectedIndex: Int,
    expanded: Boolean,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onToggle: (() -> Unit)? = null,
    windowControls: DpSize = DpSize.Zero,
) {
    val progress = animateTween(if (expanded) 1.0 else 0.0, EXPAND_DURATION, Easings.standard).value.toFloat()
    val scope = rememberCoroutineScope()
    val overlayState = com.prismui.navigation.LocalOverlay.current
    val overlayExpansion = remember { AnimationController(scope, 0.0, EXPAND_DURATION) }
    val overlayProgress = remember { com.prismui.animation.CurvedAnimation(overlayExpansion, Easings.standard) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    val entry = remember { arrayOfNulls<com.prismui.navigation.OverlayEntry>(1) }
    val safePadding = mediaPadding
    val current = androidx.compose.runtime.rememberUpdatedState(Triple(destinations, selectedIndex, onSelected))
    val currentPadding = androidx.compose.runtime.rememberUpdatedState(safePadding)
    fun hideIfDismissed() { if (overlayExpansion.isDismissed) { entry[0]?.remove(); entry[0] = null } }
    fun closeOverlay() { overlayExpansion.reverse().invokeOnCompletion { hideIfDismissed() } }
    DisposableEffect(Unit) { onDispose { entry[0]?.remove(); overlayExpansion.dispose() } }
    // A sidebar that widens in place again drops the pane over the content.
    if (onToggle != null && entry[0] != null) { overlayExpansion.value = 0.0; hideIfDismissed() }
    fun handleToggle() {
        when {
            onToggle != null -> onToggle()
            overlayExpansion.isForwardOrCompleted -> closeOverlay()
            overlayState != null -> {
                if (entry[0] == null) {
                    val e = com.prismui.navigation.OverlayEntry {
                        val (dests, sel, onSel) = current.value
                        SidebarOverlay(anchor, overlayProgress.value.toFloat(), ::closeOverlay) { p ->
                            Padded(currentPadding.value) {
                                SidebarPane(p, windowControls, true, dests, sel, { i -> onSel(i); closeOverlay() }, ::closeOverlay)
                            }
                        }
                    }
                    entry[0] = e
                    overlayState.insert(e)
                }
                overlayExpansion.forward()
            }
        }
    }
    SafeArea(modifier.androidxOnPositioned { anchor = it }) {
        SidebarPane(progress, windowControls, expanded, destinations, selectedIndex, onSelected, ::handleToggle)
    }
}

private fun Modifier.androidxOnPositioned(onRect: (Rect) -> Unit) =
    this.then(androidx.compose.ui.Modifier.onGloballyPositioned { c ->
        val p = c.positionInWindow()
        onRect(Rect(p.x, p.y, p.x + c.size.width, p.y + c.size.height))
    })

/**
 * The expanded pane opened over the content where the sidebar cannot widen
 * in place: a scrim-less layer a tap anywhere outside closes, the pane on
 * chrome at the sidebar's place, raised 8 with a hairline at its end.
 */
@Composable
private fun SidebarOverlay(anchor: Rect?, progress: Float, onDismiss: () -> Unit, builder: @Composable (Float) -> Unit) {
    val cs = Theme.colorScheme
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val divider = DividerDefaults.color()
    var origin by remember { mutableStateOf(Offset.Zero) }
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { origin = it.positionInWindow() }
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        val a = anchor ?: return@Box
        Layout(
            content = {
                Surface(
                    modifier = Modifier
                        .pointerInput(Unit) { detectTapGestures { } }
                        .onKeyEvent { if (it.key == androidx.compose.ui.input.key.Key.Escape) { onDismiss(); true } else false }
                        .drawWithContent {
                            drawContent()
                            // The end side's hairline, as Divider.createBorderSide draws it.
                            val x = if (rtl) 0f else size.width - 1f
                            drawRect(divider, Offset(x, 0f), androidx.compose.ui.geometry.Size(1f, size.height))
                        },
                    color = cs.chromeSurface,
                    shape = AppShape.none,
                    elevation = 8f,
                    shadowColor = cs.shadow,
                ) { builder(progress) }
            },
        ) { ms, c ->
            val p = ms.first().measure(Constraints(0, c.maxWidth, (a.height).roundToInt(), (a.height).roundToInt()))
            layout(c.maxWidth, c.maxHeight) {
                val left = if (rtl) a.right - origin.x - p.width else a.left - origin.x
                p.place(left.roundToInt(), (a.top - origin.y).roundToInt())
            }
        }
    }
}

@Composable
private fun SidebarPane(
    progress: Float,
    windowControls: DpSize,
    expanded: Boolean,
    destinations: List<SidebarDestination>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    onToggle: () -> Unit,
) {
    val cs = Theme.colorScheme
    val strings = UiStrings.current
    val fontSize = AppTextStyle.Subheadline.size
    val labelOpacity = ((progress - 0.4f) / 0.6f).coerceIn(0f, 1f)
    val compactWidth = max(COMPACT_WIDTH, windowControls.width.value)
    val sideInset = min(MAX_SIDE_INSET, (compactWidth - ITEM_SIZE) / 2)
    val itemWidth = compactWidth - sideInset * 2
    val iconInset = (itemWidth - SIDEBAR_ICON) / 2
    val itemHeight = ITEM_SIZE + fontSize * textScale - fontSize
    val rowWidth = EXPANDED_WIDTH - sideInset * 2
    val labelStyle = AppTextStyle.Subheadline.of().copy(color = cs.onSurface)
    val labelWidth = rowWidth - iconInset - SIDEBAR_ICON - LABEL_GAP * 2
    val measure = rememberMeasure()
    fun rowTooltip(label: String) =
        if (expanded && progress == 1f && measure.textSize(label, labelStyle).width <= labelWidth) "" else label
    val overlay = remember(cs) { SidebarOverlay(cs) }
    SizedBoxExact(widthDp = compactWidth + (EXPANDED_WIDTH - compactWidth) * progress) {
        // Column(stretch): the toggle, then the destinations in an Expanded scroll view.
        val exact = remember { ExactSize() }
        Layout(
            modifier = Modifier.exactSize(exact),
            contents = listOf(
                {
                    FlutterColumn(stretch = true) {
                        SizedBoxExact(heightDp = windowControls.height.value + VERTICAL_INSET) {}
                        ExactAlign(alignment = Alignment.CenterStart) {
                            SidebarButton(overlay, itemHeight, sideInset, if (expanded) strings.showLess else strings.showMore, null, onToggle) {
                                SizedBoxExact(widthDp = itemWidth) { ExactAlign { GlyphIcon(Glyphs.sidebar(progress)) } }
                            }
                        }
                        SizedBoxExact(heightDp = TOGGLE_GAP) {}
                    }
                },
                {
                    Box(Modifier.verticalScroll(rememberScrollState())) {
                        FlutterColumn(stretch = true) {
                            destinations.forEachIndexed { index, d ->
                                SidebarButton(overlay, itemHeight, sideInset, rowTooltip(d.label), index == selectedIndex, { onSelected(index) }) {
                                    DestinationRow(d, index == selectedIndex, rowWidth, iconInset, labelStyle, labelOpacity)
                                }
                            }
                        }
                        if (selectedIndex < destinations.size) SelectionIndicator(cs.primary, selectedIndex, sideInset, itemHeight + ITEM_GAP)
                    }
                },
            ),
        ) { (head, body), c ->
            val ec = ExactConstraints.take(c)
            val w = ec.maxWidth
            val hp = head.first().measureExact(ExactConstraints(w, w, 0f, Float.POSITIVE_INFINITY))
            val hh = hp.exactHeight(hp.height)
            val foot = VERTICAL_INSET * density
            val total = if (ec.maxHeight.isFinite()) ec.maxHeight else hh + foot
            val rest = max(0f, total - hh - foot)
            val bp = body.first().measureExact(ExactConstraints(w, w, rest, rest))
            exact.width = w
            exact.height = total
            layout(w.roundToInt(), total.roundToInt()) {
                placeExact(hp, 0f, 0f)
                placeExact(bp, 0f, hh)
            }
        }
    }
}

@Composable
private fun SidebarButton(
    overlay: StateOverlay,
    height: Float,
    sideInset: Float,
    tooltip: String,
    selected: Boolean?,
    onTap: () -> Unit,
    content: @Composable () -> Unit,
) {
    val cs = Theme.colorScheme
    Padded(EdgeInsets(sideInset, ITEM_GAP / 2, sideInset, ITEM_GAP / 2)) {
        PressRegion(
            modifier = Modifier
                .semantics { role = Role.Button; if (selected != null) this.selected = selected }
                .focusRing(itemShape),
            onTap = onTap,
            shape = itemShape,
            fill = if (selected == true) cs.onSurface.copy(alpha = 0.08f) else null,
            overlay = overlay,
        ) {
            Tooltip(tooltip) {
                IconTheme(IconThemeData(size = SIDEBAR_ICON, color = cs.onSurfaceVariant)) {
                    SizedBoxExact(heightDp = height) { content() }
                }
            }
        }
    }
}

/** The row lays out at the expanded width whatever the pane's current width, clipping its label. */
@Composable
private fun DestinationRow(d: SidebarDestination, selected: Boolean, width: Float, iconInset: Float, style: androidx.compose.ui.text.TextStyle, labelOpacity: Float) {
    Layout(
        modifier = Modifier.clipToBounds(),
        content = {
            ExpandedRow(
                leading = { FlutterRow(spacing = 0f) { SizedBoxExact(widthDp = iconInset) {}; AnimatedGlyph(d.glyph, selected); SizedBoxExact(widthDp = LABEL_GAP) {} } },
                expanded = {
                    Box(Modifier.graphicsLayer { alpha = labelOpacity }) {
                        Text(d.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = style)
                    }
                },
            ) { SizedBoxExact(widthDp = LABEL_GAP) {} }
        },
    ) { ms, c ->
        val w = (width * density).roundToInt()
        val p = ms.first().measure(c.copy(minWidth = w, maxWidth = w))
        layout(c.maxWidth, c.maxHeight.coerceAtMost(p.height).coerceAtLeast(c.minHeight)) {
            val rtl = layoutDirection == LayoutDirection.Rtl
            placeExact(p, if (rtl) (c.maxWidth - p.width).toFloat() else 0f, ((c.maxHeight.coerceAtLeast(c.minHeight)) - p.height) / 2f)
        }
    }
}

/** The indicator moves by stretching toward the new row before its trailing edge catches up. */
@Composable
private fun SelectionIndicator(color: Color, index: Int, start: Float, stride: Float) {
    val scope = rememberCoroutineScope()
    val controller = remember { AnimationController(scope, 1.0, INDICATOR_DURATION) }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }
    var from by remember { mutableIntStateOf(index) }
    var last by remember { mutableIntStateOf(index) }
    if (last != index) { from = last; last = index; controller.forward(from = 0.0) }
    fun topOf(i: Int) = i * stride + (stride - INDICATOR_HEIGHT) / 2
    Box(
        Modifier.fillMaxSize().drawWithContent {
            val t = controller.value
            val f = topOf(from)
            val to = topOf(index)
            val lead = Curves.easeOutCubic.transform(min(1.0, t / 0.6)).toFloat()
            val trail = Curves.easeInOutCubic.transform(max(0.0, (t - 0.35) / 0.65)).toFloat()
            val (top, bottom) = if (to >= f) (f + (to - f) * trail) to (f + (to - f) * lead) else (f + (to - f) * lead) to (f + (to - f) * trail)
            val d = density
            val rtl = layoutDirection == LayoutDirection.Rtl
            val x = if (rtl) size.width - (start + INDICATOR_WIDTH) * d else start * d
            val r = Rect(x, top * d, x + INDICATOR_WIDTH * d, (bottom + INDICATOR_HEIGHT) * d)
            drawPath(AppShape.full.getOuterPath(r, d), color)
        },
    )
    @Suppress("UNUSED_VARIABLE") val unused = Offset.Zero
}
