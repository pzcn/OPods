package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.foundation.CornerRadii
import kotlin.math.max
import kotlin.math.roundToInt

private const val LIST_HEADER_TRAILING_HEIGHT = 36f
private const val HEADER_ACTION_GLYPH_SIZE = 22f
private const val HEADER_ACTION_WIDTH = listRowMinHeight
private const val HEADER_ACTION_REACH = (HEADER_ACTION_WIDTH - HEADER_ACTION_GLYPH_SIZE) / 2f
private const val HEADER_ACTION_OVERHANG =
    HEADER_ACTION_REACH + listLeadingGlyphInkInset * HEADER_ACTION_GLYPH_SIZE / com.prismui.icons.Glyph.SIZE

/** Marks whether the section below is the leading section of its container. */
internal val LocalLeadSection = compositionLocalOf<Boolean?> { null }

/**
 * A section's title. Its actions stand bare in the accent color, as iOS sets
 * a button in a list's content, so the title sits where it does without them.
 */
@Composable
fun ListHeader(
    title: String,
    modifier: Modifier = Modifier,
    /** Sits under [title]; the actions center against the two together. */
    caption: String? = null,
    padding: EdgeInsets? = null,
    actions: List<IconButtonData> = emptyList(),
    trailing: (@Composable () -> Unit)? = null,
    /** Drops the gap above, for a list's first section. */
    atTop: Boolean = false,
) {
    val pad = padding ?: listHeaderPadding()
    val header = LocalListTextScale.current.header
    val lineHeight = rememberMeasure().textHeight(header)
    val grows = trailing != null
    val overhang = if (caption == null && grows) (LIST_HEADER_TRAILING_HEIGHT - lineHeight) / 2 else 0f
    val titleStyle = header.of(emphasized = true).copy(color = Theme.colorScheme.onSurfaceVariant)
    val captionStyle = listCaptionStyle
    val lead = atTop || LocalLeadSection.current == true
    val outer = EdgeInsets(
        pad.left,
        if (lead) 0f else max(0f, pad.top - overhang),
        pad.right,
        if (grows) max(listHeaderGap, pad.bottom - overhang) else pad.bottom,
    )
    HeaderWithActions(
        padding = outer,
        actions = actions,
        gap = 12f,
        modifier = modifier.fillMaxWidth(),
    ) {
        ExpandedRow(
            minHeight = if (grows) LIST_HEADER_TRAILING_HEIGHT else 0f,
            spacing = 12f,
            expanded = {
                if (caption == null) Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = titleStyle)
                else FlutterColumn(spacing = 2f) {
                    Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = titleStyle)
                    Text(caption, style = captionStyle)
                }
            },
        ) {
            trailing?.invoke()
        }
    }
}

/**
 * A header's [content] with its actions bare at the end, the last glyph's ink
 * on the end inset and the tap targets reaching up into the gap above but
 * never below the header, so the content sits where it does without them.
 */
@Composable
fun HeaderWithActions(
    padding: EdgeInsets,
    actions: List<IconButtonData>,
    gap: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (actions.isEmpty()) {
        Padded(padding, modifier) { content() }
        return
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reachTop = max(0f, padding.top - HEADER_ACTION_REACH)
    val glyphShift = padding.top - padding.bottom - reachTop
    val end = if (rtl) padding.left else padding.right
    val actionPadding = EdgeInsets(0f, max(0f, glyphShift), 0f, max(0f, -glyphShift))
    val reserve = HEADER_ACTION_WIDTH * actions.size - HEADER_ACTION_OVERHANG
    val exact = remember { ExactSize() }
    Layout(
        modifier = modifier.exactSize(exact),
        content = {
            Padded(padding) {
                ExpandedRow(spacing = gap, expanded = content) {
                    SizedBoxExact(widthDp = max(0f, reserve)) {}
                }
            }
            HeaderActions(actions, actionPadding)
        },
    ) { ms, c ->
        val rowP = ms[0].measureExact(ExactConstraints.take(c))
        val rw = rowP.exactWidth(rowP.width)
        val rh = rowP.exactHeight(rowP.height)
        val actH = max(0f, rh - reachTop * density)
        val actP = ms[1].measureExact(ExactConstraints(0f, Float.POSITIVE_INFINITY, actH, actH))
        exact.width = rw
        exact.height = rh
        val endOffset = (end - HEADER_ACTION_OVERHANG) * density
        val actW = actP.exactWidth(actP.width)
        layout(rowP.width, rowP.height) {
            placeExact(rowP, 0f, 0f)
            placeExact(actP, if (rtl) endOffset else rw - endOffset - actW, reachTop * density)
        }
    }
}

@Composable
private fun HeaderActions(actions: List<IconButtonData>, padding: EdgeInsets) {
    val cs = Theme.colorScheme
    ButtonTheme(LocalButtonTheme.current.copy(icon = ButtonStyle())) {
        FlutterRow {
            for (data in actions) {
                val button: @Composable ((() -> Unit)?) -> Unit = { onPressed ->
                    IconButton(
                        tooltip = data.tooltip,
                        isSelected = data.isSelected,
                        style = ButtonStyle.from(
                            foregroundColor = cs.primary,
                            backgroundColor = Colors.Transparent,
                            minimumSize = androidx.compose.ui.geometry.Size.Zero,
                            padding = padding,
                            iconSize = HEADER_ACTION_GLYPH_SIZE,
                            tapTargetSize = TapTargetSize.ShrinkWrap,
                            pressLook = PressLook.Tint,
                        ),
                        onPressed = if (data.isLoading) null else onPressed,
                        icon = {
                            if (data.isLoading) ActivityIndicator(size = HEADER_ACTION_GLYPH_SIZE)
                            else com.prismui.icons.GlyphIcon(
                                data.resolveGlyph(selectedFallback = com.prismui.icons.Glyphs.check),
                                fill = 0f,
                            )
                        },
                    )
                }
                SizedBoxExact(widthDp = HEADER_ACTION_WIDTH) {
                    val items = data.menuItems
                    if (items == null) button(data.onPressed)
                    else PopupAnchor(targetBuilder = { open -> button(open) }, popupBuilder = { PopupMenu(items()) })
                }
            }
        }
    }
}

/**
 * Flutter's Row(spacing:) of [leading] parts at their own width, an Expanded
 * child, and [rest] at their own width, centered across, at least as tall as
 * the constraints ask. The expanded slot keeps its width even when empty.
 */
@Composable
fun ExpandedRow(
    modifier: Modifier = Modifier,
    spacing: Float = 0f,
    /** In dp, kept fractional. */
    minHeight: Float = 0f,
    /** Flexible rather than Expanded: the middle child takes at most the room left. */
    loose: Boolean = false,
    leading: @Composable () -> Unit = {},
    expanded: @Composable () -> Unit,
    rest: @Composable () -> Unit,
) {
    val exact = remember { ExactSize() }
    val policy = remember(spacing, minHeight, loose) {
        object : androidx.compose.ui.layout.MultiContentMeasurePolicy {
            private fun androidx.compose.ui.layout.IntrinsicMeasureScope.gaps(n: Int) = (spacing * density * max(0, n - 1)).roundToInt()
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<List<androidx.compose.ui.layout.IntrinsicMeasurable>>, height: Int): Int {
                val all = measurables.flatten()
                return all.sumOf { it.maxIntrinsicWidth(height) } + gaps(measurables[0].size + 1 + measurables[2].size)
            }
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<List<androidx.compose.ui.layout.IntrinsicMeasurable>>, height: Int): Int {
                val all = measurables.flatten()
                return all.sumOf { it.minIntrinsicWidth(height) } + gaps(measurables[0].size + 1 + measurables[2].size)
            }
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<List<androidx.compose.ui.layout.IntrinsicMeasurable>>, width: Int): Int =
                max(measurables.flatten().maxOfOrNull { it.maxIntrinsicHeight(Constraints.Infinity) } ?: 0, (minHeight * density).roundToInt())
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<List<androidx.compose.ui.layout.IntrinsicMeasurable>>, width: Int): Int =
                max(measurables.flatten().maxOfOrNull { it.minIntrinsicHeight(Constraints.Infinity) } ?: 0, (minHeight * density).roundToInt())
            override fun androidx.compose.ui.layout.MeasureScope.measure(measurables: List<List<androidx.compose.ui.layout.Measurable>>, constraints: Constraints): androidx.compose.ui.layout.MeasureResult {
                val (lead, ex, others) = measurables
                val c = constraints
                val ec = ExactConstraints.take(c)
                val maxW = ec.maxWidth
                val gap = spacing * density
                val looseC = Constraints(0, c.maxWidth, 0, c.maxHeight)
                val leadP = lead.map { it.measure(looseC) }
                val restP = others.map { it.measure(looseC) }
                val slots = leadP.size + 1 + restP.size
                val fixedW = (leadP + restP).sumOf { it.exactWidth(it.width).toDouble() }.toFloat() + gap * (slots - 1)
                val exW = if (c.hasBoundedWidth) (maxW - fixedW).coerceAtLeast(0f)
                    else (ex.maxOfOrNull { it.maxIntrinsicWidth(c.maxHeight) } ?: 0).toFloat()
                val exP = ex.map { it.measureExact(ExactConstraints(if (loose) 0f else exW, exW, 0f, ec.maxHeight)) }
                val exUsed = if (loose) (exP.maxOfOrNull { it.exactWidth(it.width) } ?: 0f) else exW
                val heights = (leadP + exP + restP).map { it.exactHeight(it.height) }
                val h = max(max(heights.maxOrNull() ?: 0f, c.minHeight.toFloat()), minHeight * density)
                val totalW = if (c.hasBoundedWidth && !loose) maxW else (fixedW + exUsed).coerceIn(ec.minWidth, maxW)
                exact.width = totalW
                exact.height = h
                val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
                val w = totalW.roundToInt()
                return layout(w, h.roundToInt()) {
                    var x = 0f
                    fun put(p: androidx.compose.ui.layout.Placeable, pw: Float) =
                        placeExactRelative(p, x, (h - p.exactHeight(p.height)) / 2, w, pw, rtl = rtl)
                    for (p in leadP) { put(p, p.exactWidth(p.width)); x += p.exactWidth(p.width) + gap }
                    for (p in exP) put(p, exUsed)
                    x += exUsed + gap
                    for (p in restP) { put(p, p.exactWidth(p.width)); x += p.exactWidth(p.width) + gap }
                }
            }
        }
    }
    Layout(contents = listOf(leading, expanded, rest), modifier = modifier.exactSize(exact), measurePolicy = policy)
}

private const val FOOTER_TOP = 6.5f
private const val NEXT_HEADER_GAP = 16.33f

/**
 * A section's footnote. Its last line hangs into the gap above the next
 * section; a [last] footer ends its list, so it hangs nowhere.
 */
@Composable
fun ListFooter(text: String, modifier: Modifier = Modifier, last: Boolean = false) {
    val leading = ListInsets.current.leading
    val scale = 1f.mAp()
    val hang = if (last) 0f else (listSectionGap - NEXT_HEADER_GAP) * scale
    val style = listCaptionStyle
    val exact = remember { ExactSize() }
    Layout(
        content = { Text(text, style = style) },
        modifier = modifier.exactSize(exact),
    ) { ms, c ->
        // Container(alignment: centerStart, padding: (leading, top, leading, 0) × scale)
        // in a hanging bottom.
        val ec = ExactConstraints.take(c)
        val side = leading * scale * density
        val top = FOOTER_TOP * scale * density
        val maxW = ec.maxWidth
        val p = ms[0].measureExact(ExactConstraints(0f, max(0f, maxW - 2 * side), 0f, Float.POSITIVE_INFINITY))
        val w = if (maxW.isFinite()) maxW else p.exactWidth(p.width) + 2 * side
        val full = top + p.exactHeight(p.height)
        val hPx = max(0f, full - hang * density)
        exact.height = hPx
        exact.width = w
        val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
        layout(w.roundToInt().coerceIn(c.minWidth, c.maxWidth), hPx.roundToInt().coerceIn(c.minHeight, c.maxHeight)) {
            placeExact(p, if (rtl) w - side - p.exactWidth(p.width) else side, top)
        }
    }
}


@Composable
fun ListSectionGap() {
    val h = if (LocalLeadSection.current == true) 0f else listHeaderPadding().top
    Spacer(Modifier.height(h.dp).exactSizeDp(heightDp = h))
}

/** Sections one widget lays out together, the first of them maybe a page's. */
@Composable
fun SectionColumn(
    children: List<@Composable () -> Unit>,
    modifier: Modifier = Modifier,
) {
    val lead = LocalLeadSection.current ?: true
    FlutterColumn(modifier.fillMaxWidth(), stretch = true) {
        children.forEachIndexed { index, child ->
            CompositionLocalProvider(LocalLeadSection provides (lead && index == 0)) {
                child()
            }
        }
    }
}

/** A scrollable page of sections, landing its first section at [contentTopPadding]. */
@Composable
fun SectionsView(
    children: List<@Composable () -> Unit>,
    modifier: Modifier = Modifier,
    banner: (@Composable () -> Unit)? = null,
    bottom: Float = 16f,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
) {
    val pad = ListInsets.current.page(top = contentTopPadding, bottom = bottom + bottomInset)
    PrismLazyColumn(modifier = modifier, state = state, padding = pad) { registry ->
        val items = ArrayList<@Composable () -> Unit>()
        if (banner != null) items += banner
        children.forEachIndexed { index, child ->
            items += {
                CompositionLocalProvider(LocalLeadSection provides (index == 0)) { child() }
            }
        }
        prismItems(items.size, registry) { i -> items[i]() }
    }
}

/** Lazy builder form of [SectionsView]. */
@Composable
fun SectionsView(
    itemCount: Int,
    modifier: Modifier = Modifier,
    bottom: Float = 16f,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    key: ((Int) -> Any)? = null,
    itemContent: @Composable (index: Int) -> Unit,
) {
    val pad = ListInsets.current.page(top = contentTopPadding, bottom = bottom + bottomInset)
    PrismListView(itemCount = itemCount, modifier = modifier, state = state, padding = pad, key = key) { i ->
        CompositionLocalProvider(LocalLeadSection provides (i == 0)) { itemContent(i) }
    }
}

/** Index of a row within its group, and the group's separator state. */
@Stable
class ListGroupState {
    val highlighted = mutableStateMapOf<Int, Boolean>()
}

internal val LocalListGroup = compositionLocalOf<ListGroupState?> { null }
internal val LocalListIndex = compositionLocalOf { -1 }

/** A section's rows alone, stacked with their positions. */
@Composable
fun ListGroup(count: Int, modifier: Modifier = Modifier, item: @Composable (index: Int) -> Unit) {
    val group = remember { ListGroupState() }
    FlutterColumn(modifier.fillMaxWidth(), stretch = true) {
        for (i in 0 until count) {
            CompositionLocalProvider(
                LocalItemPosition provides ItemPosition.get(i, count),
                LocalListGroup provides group,
                LocalListIndex provides i,
            ) { item(i) }
        }
    }
}

/** A titled section: a header, its rows and a footer. */
@Composable
fun ListSection(
    count: Int,
    title: String? = null,
    actions: List<IconButtonData> = emptyList(),
    footer: String? = null,
    atTop: Boolean = false,
    last: Boolean = false,
    item: @Composable (index: Int) -> Unit,
) {
    FlutterColumn(Modifier.fillMaxWidth(), stretch = true) {
        if (count > 0) {
            if (title != null) ListHeader(title, actions = actions, atTop = atTop)
            else if (!atTop) ListSectionGap()
        }
        ListGroup(count, item = item)
        if (count > 0 && footer != null) ListFooter(footer, last = last)
    }
}

internal fun isEnd(p: ItemPosition?) = p == ItemPosition.End || p == ItemPosition.StartAndEnd

fun listItemRadiusOf(position: ItemPosition?): CornerRadii {
    val isStart = position == ItemPosition.Start || position == ItemPosition.StartAndEnd
    return AppRadius.vertical(
        top = if (isStart) AppCorner.listGroup else AppCorner.none,
        bottom = if (isEnd(position)) AppCorner.listGroup else AppCorner.none,
    )
}

@Stable
private class SeparatorStart {
    var row: LayoutCoordinates? = null
    var start by mutableFloatStateOf(-1f)
    var end by mutableFloatStateOf(-1f)
}

private val LocalSeparatorStart = compositionLocalOf<SeparatorStart?> { null }

/** Marks where a row's separator starts: where its title starts. */
@Composable
fun ListRowSeparatorStart(content: @Composable () -> Unit) {
    val s = LocalSeparatorStart.current
    ExactBox(
        if (s == null) Modifier else Modifier.onGloballyPositioned { c ->
            val row = s.row ?: return@onGloballyPositioned
            if (!row.isAttached || !c.isAttached) return@onGloballyPositioned
            val r = row.localBoundingBoxOf(c, clipBounds = false)
            s.start = r.left; s.end = r.right
        },
    ) { content() }
}

/**
 * A grouped list's row: a card shaped by its place in the group, a [ListRow]
 * inside, and a separator under it that gives way to a highlighted neighbour.
 */
@Composable
fun DecorationListItem(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    useItemIcon: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    isSelected: Boolean? = null,
    horizontalTitleGap: Float? = null,
    contentPadding: EdgeInsets? = null,
    onPressed: (() -> Unit)? = null,
    minVerticalPadding: Float? = null,
    alignment: ListRowAlignment = ListRowAlignment.Center,
    /** Never under the card's tap target. */
    minHeight: Float? = null,
    invalid: Boolean = false,
    /** Off for rows something else runs through, which a line would cut. */
    separated: Boolean = true,
) {
    val proxy = LocalProxyDecorator.current
    val proxyDecorator = proxy?.isProxyDecorator ?: false
    val sortable = LocalSortableItem.current
    val sorting = sortable?.sorting ?: false
    val position = LocalItemPosition.current
    val end = isEnd(position)
    val insets = ListInsets.current
    val measure = rememberMeasure()
    val textScale = LocalListTextScale.current
    val minH = max(minHeight ?: listRowHeight, Card.tapTarget().height)
    val unscaledRowHeight = listRowExtent(titleHeight = textScale.title.leading)
    val shortRow = minHeight != null && subtitle == null && minH < unscaledRowHeight
    val states = remember { WidgetStatesController() }
    val inputMode = LocalInputModeManager.current
    val highlighted = invalid || WidgetState.Pressed in states ||
        (WidgetState.Focused in states && inputMode.inputMode == InputMode.Keyboard)
    val group = LocalListGroup.current
    val index = LocalListIndex.current
    if (group != null && index >= 0 && group.highlighted[index] != highlighted) group.highlighted[index] = highlighted
    DisposableEffect(group, index) { onDispose { group?.highlighted?.remove(index) } }
    val separatedNow = separated && !proxyDecorator && !end
    val start = remember { SeparatorStart() }
    val color = DividerDefaults.color()
    val density = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val thickness = run { val px = (density * 0.75f).roundToInt(); (if (px < 1) 1 else px).toFloat() }

    val row = Modifier
        .onGloballyPositioned { start.row = it }
        .drawWithContent {
            drawContent()
            if (!separatedNow || highlighted) return@drawWithContent
            if (group != null && group.highlighted[index + 1] == true) return@drawWithContent
            val endIndent = insets.leading * density
            val (left, right) = if (!rtl) {
                (if (start.start >= 0) start.start else 0f) to size.width - endIndent
            } else {
                endIndent to (if (start.end >= 0) start.end else size.width)
            }
            // Layout is fractional; a line straddling pixel rows blurs, so it
            // ends on the device pixel row its bottom falls in.
            val rowCoords = start.row
            val overhang = if (rowCoords != null && rowCoords.isAttached) {
                val bottom = rowCoords.localToRoot(Offset(0f, size.height)).y
                bottom - kotlin.math.floor(bottom + 1e-3f)
            } else 0f
            val bottom = size.height - overhang
            drawRect(color, Offset(left, bottom - thickness), androidx.compose.ui.geometry.Size(right - left, thickness))
        }
    val card: @Composable () -> Unit = {
        CompositionLocalProvider(LocalSeparatorStart provides start) {
            Card(
                modifier = row,
                shape = AppShape.of(listItemRadiusOf(position)),
                isError = invalid,
                isSelected = isSelected ?: false,
                padding = EdgeInsets.Zero,
                statesController = states,
                inert = sorting,
                onPressed = if (proxyDecorator) null else onPressed,
            ) {
                FillsBoundedHeight {
                    ListRow(
                        leading = leading,
                        useItemIcon = useItemIcon,
                        leadingIgnoresPointer = sorting,
                        padding = contentPadding ?: EdgeInsets(
                            if (rtl) (if (trailing == null) insets.leading else insets.trailing) else insets.leading, 0f,
                            if (rtl) insets.leading else (if (trailing == null) insets.leading else insets.trailing), 0f,
                        ),
                        title = { ListRowSeparatorStart(title) },
                        subtitle = subtitle,
                        minVerticalPadding = minVerticalPadding
                            ?: if (shortRow) max(0f, listRowVerticalPadding - (unscaledRowHeight - minH) / 2) else null,
                        minHeight = minH,
                        alignment = alignment,
                        horizontalTitleGap = horizontalTitleGap,
                        trailing = if (sortable == null) trailing else ({ SortableTrailing(sortable, trailing) }),
                    )
                }
            }
        }
    }
    if (!proxyDecorator) {
        ExactBox(modifier) { card() }
    } else {
        Box(modifier.clip(AppShape.all(AppCorner.listGroup * proxy.lift).asShape())) { card() }
    }
    @Suppress("UNUSED_VARIABLE") val unused = measure
}

/** Lays its child out to the full bounded height it is given. */
@Composable
private fun FillsBoundedHeight(content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content, Modifier.exactSize(exact)) { ms, c ->
        val cc = if (c.hasBoundedHeight) c.copy(minHeight = c.maxHeight) else c
        val p = ms[0].measure(cc)
        exact.width = p.exactWidth(p.width); exact.height = p.exactHeight(p.height)
        layout(p.width, p.height) { p.place(0, 0) }
    }
}

@Composable
fun SelectedDecorationListItem(
    isSelected: Boolean,
    onSelected: () -> Unit,
    title: @Composable () -> Unit,
    onPressed: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalTitleGap: Float? = null,
    isEditing: Boolean = false,
    invalid: Boolean = false,
    minVerticalPadding: Float? = null,
    subtitle: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val insets = ListInsets.current
    DecorationListItem(
        title = title,
        modifier = modifier,
        minVerticalPadding = minVerticalPadding,
        contentPadding = EdgeInsets(insets.leading, 0f, insets.trailing - CheckboxDefaults.edgeInset, 0f),
        isSelected = isSelected,
        invalid = invalid,
        leading = leading,
        horizontalTitleGap = horizontalTitleGap,
        onPressed = { if (isEditing) onSelected() else onPressed() },
        subtitle = subtitle,
        trailing = { Checkbox(isSelected, { onSelected() }, isCircle = true) },
    )
}

@Suppress("unused") private val unusedIntrinsic = IntrinsicSize.Min
@Suppress("unused") @Composable private fun unusedColumn() = Column { }
