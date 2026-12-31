package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.animation.Curves
import com.prismui.foundation.BoxConstraints
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val barButtonGap = 8f
private const val HEADER_OVERHANG = 16f
private const val ICON_BUTTON_TAP_PADDING = 4f

/** Where a filled button sits from the app bar edge: the bar's layout margin. */
@Composable
fun appBarActionInset(compact: Boolean): Float {
    if (!compact) return ListInsets.wide.leading
    return if (isMobileView) ListInsets.current.leading else ListInsets.compact.leading
}

private fun iconActionInset(isMobileView: Boolean) = if (isMobileView) 4f else 8f

@Composable
fun appBarLeadingWidth(compact: Boolean): Float = TonalButtonSize.Bar.button + appBarActionInset(compact) * 2

/** A phone view or a sheet: an iOS compact width. */
@Composable
fun isCompactBar(isMobileView: Boolean): Boolean {
    val sheet = LocalSheet.current?.type
    return isMobileView || (sheet != null && sheet != SheetType.Page)
}

@Composable
@ReadOnlyComposable
private fun tapPadding(): Float = if (Theme.data.tapTargetSize == TapTargetSize.Padded) ICON_BUTTON_TAP_PADDING else 0f

enum class AppBarActionEdge {
    Icon, Container;

    @Composable
    fun spaceOf(isMobileView: Boolean): Float = when (this) {
        Icon -> iconActionInset(isMobileView) - tapPadding()
        Container -> appBarActionInset(isCompactBar(isMobileView))
    }

    val gap: Float get() = when (this) { Icon -> appBarActionSpace; Container -> barButtonGap }
}

/** The actions with their gaps and the edge gap after them. */
fun genActions(actions: List<@Composable () -> Unit>, edge: AppBarActionEdge): List<@Composable () -> Unit> {
    val out = mutableListOf<@Composable () -> Unit>()
    actions.forEachIndexed { i, a ->
        if (i > 0) out += { androidx.compose.foundation.layout.Spacer(Modifier.width(edge.gap.dp).exactSizeDp(widthDp = edge.gap)) }
        out += a
    }
    out += { ActionEdgeGap(edge) }
    return out
}

@Composable
fun ActionEdgeGap(edge: AppBarActionEdge) {
    val w = edge.spaceOf(isMobileView)
    androidx.compose.foundation.layout.Spacer(Modifier.width(w.dp).exactSizeDp(widthDp = w))
}

class ScaffoldSurface(val sheet: SheetInfo?) {
    val isModal = sheet != null && sheet.type != SheetType.Page
    val isCompact = sheet?.type?.isCompact ?: false
    val hasDragHandle = sheet?.type == SheetType.BottomSheet
}

/** Whether a detent sheet fills its height (rather than hugging content). */
@Composable
fun fillsDetent(): Boolean { val s = LocalSheetOverhang.current; return s != null && !s.fitsContent }

/**
 * A page's or a sheet's layout, which knows nothing of what fills its slots.
 * [barHeight] is the bar's height below the top padding.
 */
@Composable
fun PrismScaffold(
    bar: @Composable () -> Unit,
    barHeight: Float,
    body: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** Under the bar, which the body then no longer runs under; null for none. */
    header: (@Composable () -> Unit)? = null,
    foot: (@Composable () -> Unit)? = null,
    footHidden: Boolean = false,
    footInset: Float = 0f,
    footActions: (@Composable () -> Unit)? = null,
    backgroundColor: Color? = null,
    resizeToAvoidBottomInset: Boolean? = null,
) {
    val surface = ScaffoldSurface(LocalSheet.current)
    val isCompact = surface.isCompact
    val bottomInset = LocalBottomInset.current
    val hugsContent = isCompact && !fillsDetent()
    val barFloats = !isCompact
    val bodyLayer: @Composable () -> Unit = {
        SafeArea(top = !barFloats, bottom = false) {
            val hasHeader = header != null
            val barInset = mediaPadding.top
            val overlap = if (barFloats) barInset else if (isCompact) sheetAppBarHeight else 0f
            val content: @Composable () -> Unit = {
                ScaffoldColumn(hugsContent) {
                    if (header != null) Padded(EdgeInsets(top = overlap)) { header() }
                    RemovePadding(top = hasHeader) {
                        CompositionLocalProvider(LocalFloatingBarInset provides if (hasHeader) 0f else overlap) { body() }
                    }
                }
            }
            CompositionLocalProvider(
                LocalTopInset provides if (hasHeader) 0f else LocalTopInset.current,
                LocalFloatingBarInset provides overlap,
            ) { content() }
        }
    }
    val content: @Composable () -> Unit = if (foot != null) {
        { CompositionLocalProvider(LocalBottomInset provides bottomInset + footInset) { bodyLayer() } }
    } else bodyLayer
    if (!isCompact) {
        val overlay: (@Composable () -> Unit)? = if (foot == null || footHidden) null else ({
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.BottomCenter)) {
                    CompositionLocalProvider(LocalBottomInset provides bottomInset + footInset) { BarItemPresenceFoot { foot() } }
                }
            }
        })
        ScaffoldFrame(modifier, bar, barHeight, resizeToAvoidBottomInset, backgroundColor, overlay) { content() }
        return
    }
    val sheetBody: @Composable () -> Unit = {
        FloatingHeaderBody(
            backgroundColor = backgroundColor ?: SurfaceLevel.Page.colorOf(Theme.colorScheme),
            header = { SheetToolBar(appBar = bar, dragHandle = surface.hasDragHandle) },
            footer = if (foot == null || footHidden) null else ({ BarItemPresenceFoot { foot() } }),
            body = content,
        )
    }
    val footed: @Composable () -> Unit = if (footActions != null) {
        { ScaffoldColumn(true, loose = hugsContent) { sheetBody(); footActions() } }
    } else sheetBody
    if (!hugsContent) {
        ScaffoldFrame(modifier, null, 0f, resizeToAvoidBottomInset, backgroundColor, null, footed)
        return
    }
    // A hugging bottom sheet clips to the sheet's corners.
    val clip = if (surface.hasDragHandle) Modifier.clip(
        com.prismui.foundation.RoundedSuperellipseBorder(floatingSheetRadius(com.prismui.navigation.displayRadius(), 0f)).asShape(),
    ) else Modifier
    ExactBox(modifier.then(clip)) { footed() }
}

/** A column whose last child takes the rest (tight) or as much as it needs (loose). */
@Composable
private fun ScaffoldColumn(hugs: Boolean, loose: Boolean = hugs, content: @Composable () -> Unit) {
    Layout(content) { ms, c ->
        if (ms.isEmpty()) return@Layout layout(c.minWidth, c.minHeight) {}
        val fixed = ms.dropLast(1).map { it.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity)) }
        val used = fixed.sumOf { it.height }
        val left = if (c.hasBoundedHeight) (c.maxHeight - used).coerceAtLeast(0) else Constraints.Infinity
        val last = ms.last().measure(c.copy(minHeight = if (loose || !c.hasBoundedHeight) 0 else left, maxHeight = left))
        val all = fixed + last
        val h = if (hugs || !c.hasBoundedHeight) all.sumOf { it.height } else c.maxHeight
        layout(c.maxWidth.takeIf { c.hasBoundedWidth } ?: all.maxOf { it.width }, h.coerceIn(c.minHeight, c.maxHeight)) {
            var y = 0
            for (p in all) { p.place(0, y); y += p.height }
        }
    }
}

/** The surface a page or sheet lays out on, the bar over the top of the body. */
@Composable
private fun ScaffoldFrame(
    modifier: Modifier,
    bar: (@Composable () -> Unit)?,
    barToolbarHeight: Float,
    resizeToAvoidBottomInset: Boolean?,
    backgroundColor: Color?,
    overlay: (@Composable () -> Unit)?,
    body: @Composable () -> Unit,
) {
    val padding = mediaPadding
    val background = backgroundColor ?: Theme.data.scaffoldBackgroundColor
    val insets = viewInsets
    val resize = resizeToAvoidBottomInset ?: true
    val barHeight = if (bar == null) 0f else padding.top + barToolbarHeight
    Surface(modifier.fillMaxSize(), color = background) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize().layout { m, c ->
                    val bottom = if (resize) (insets.bottom * density).roundToInt() else 0
                    val h = (c.maxHeight - bottom).coerceAtLeast(0)
                    val p = m.measure(Constraints(0, c.maxWidth, 0, h).let { Constraints.fixed(c.maxWidth, h) })
                    layout(c.maxWidth, c.maxHeight) { p.place(0, 0) }
                },
            ) {
                CompositionLocalProvider(
                    LocalMediaPadding provides padding.copy(top = if (bar != null) barHeight else padding.top),
                    LocalViewInsets provides if (resize) insets.copy(bottom = 0f) else insets,
                ) {
                    // The body, on the page's surface, is the backdrop of the bar's and the foot's panes.
                    GlassOrder(0) { GlassBackdrop(underlay = background) { m -> Box(Modifier.fillMaxSize().then(m)) { body() } } }
                    if (overlay != null) GlassOrder(2) { overlay() }
                }
            }
            if (bar != null) GlassOrder(1) {
                Box(Modifier.fillMaxWidth().layout { m, c ->
                    val p = m.measure(c.copy(minHeight = 0, maxHeight = (barHeight * density).roundToInt()))
                    layout(p.width, p.height) { p.place(0, 0) }
                }) {
                    CompositionLocalProvider(LocalMediaPadding provides padding.copy(bottom = 0f)) { bar() }
                }
            }
        }
    }
}

/** The bar a scaffold lays out: [content], floating over a page, above a loading line. */
@Composable
fun ScaffoldBar(
    isCompact: Boolean,
    loading: Boolean = false,
    backgroundColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val top = mediaPadding.top
    Box(contentAlignment = Alignment.BottomCenter) {
        if (isCompact) content()
        else FloatingHeader(
            backgroundColor = backgroundColor ?: SurfaceLevel.Page.colorOf(Theme.colorScheme),
            fadeStart = top / (top + pageToolbarHeight),
            overhang = HEADER_OVERHANG,
        ) { content() }
        Box(Modifier.matchParentSize().wrapContentHeightBottom()) {
            Box(Modifier.fillMaxWidth().offset(y = LoadingBarDefaults.extent.dp)) { LoadingBar(active = loading) }
        }
    }
}

private fun Modifier.wrapContentHeightBottom() = this.layout { m, c ->
    val p = m.measure(c.copy(minHeight = 0))
    layout(c.maxWidth, c.maxHeight) { p.place(0, c.maxHeight - p.height) }
}

/** The height a [ScaffoldBar] asks for below the top padding. */
fun scaffoldBarHeight(isCompact: Boolean) = if (isCompact) sheetToolbarHeight else pageToolbarHeight

/** Keeps content clear of the app bar, for a body built outside the scaffold's. */
@Composable
fun AppBarClearance(content: @Composable () -> Unit) {
    Padded(EdgeInsets(top = appBarInset)) {
        RemovePadding(top = true) {
            CompositionLocalProvider(LocalFloatingBarInset provides 0f, content = content)
        }
    }
}

private const val MAX_TITLE_TEXT_SCALE = 1.34f

/**
 * A page's or a sheet's bar: the toolbar Material 3's app bar lays out, on no
 * surface of its own. Below the top padding it is [toolbarHeight] tall.
 */
@Composable
fun AppBar(
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    actions: List<@Composable () -> Unit> = emptyList(),
    centerTitle: Boolean = false,
    titleSpacing: Float? = null,
    toolbarHeight: Float? = null,
    titleTextStyle: TextStyle? = null,
    clip: Boolean = true,
) {
    val cs = Theme.colorScheme
    val compact = isCompactBar(isMobileView)
    val leadingWidth = appBarLeadingWidth(compact)
    val density = LocalDensity.current
    val titleSlot: (@Composable () -> Unit)? = title?.let { t ->
        {
            val clamped = Density(density.density, min(density.fontScale, MAX_TITLE_TEXT_SCALE))
            CompositionLocalProvider(LocalDensity provides clamped) {
                DefaultTextStyle(
                    titleTextStyle ?: AppTextStyle.Title3.of().copy(color = cs.onSurface),
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                ) { t() }
            }
        }
    }
    val bar = toolbarHeight ?: pageToolbarHeight
    Surface(modifier, color = null) {
        ExactBox(Modifier.fillMaxWidth()) {
            SafeArea(bottom = false) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(bar.dp)
                        .exactSizeDp(heightDp = bar)
                        .then(if (clip) Modifier.clipToBounds() else Modifier),
                ) {
                    IconTheme(IconThemeData(color = cs.onSurface, size = 24f)) {
                        DefaultTextStyle(AppTextStyle.Subheadline.of().copy(color = cs.onSurface)) {
                            NavigationToolbar(
                                leading = leading?.let { l -> { ExactBox(Modifier.width(leadingWidth.dp).exactSizeDp(widthDp = leadingWidth)) { l() } } },
                                middle = titleSlot,
                                trailing = if (actions.isEmpty()) null else ({
                                    IconTheme(IconThemeData(color = cs.onSurfaceVariant, size = 24f)) {
                                        FlutterRow { actions.forEach { it() } }
                                    }
                                }),
                                centerMiddle = centerTitle,
                                middleSpacing = titleSpacing ?: 16f,
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class ToolbarSlot { Leading, Middle, Trailing }

/** Flutter's NavigationToolbar layout, fractional as Flutter's. */
@Composable
fun NavigationToolbar(
    leading: (@Composable () -> Unit)?,
    middle: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    centerMiddle: Boolean = true,
    middleSpacing: Float = 16f,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Layout(
        content = {
            if (leading != null) ExactBox(tag = ToolbarSlot.Leading) { leading() }
            if (middle != null) ExactBox(tag = ToolbarSlot.Middle, propagateMinConstraints = false) { AppBarTitleBox(middle) }
            if (trailing != null) ExactBox(tag = ToolbarSlot.Trailing, propagateMinConstraints = false) { trailing() }
        },
        modifier = Modifier.fillMaxSize(),
    ) { ms, c ->
        val w = c.maxWidth.toFloat(); val h = c.maxHeight.toFloat()
        val spacing = middleSpacing * density
        var leadingWidth = 0f; var trailingWidth = 0f
        val places = mutableListOf<Triple<androidx.compose.ui.layout.Placeable, Float, Float>>()
        ms.firstOrNull { it.exactTag == ToolbarSlot.Leading }?.let {
            val p = it.measure(Constraints(0, c.maxWidth, c.maxHeight, c.maxHeight))
            leadingWidth = p.exactWidth(p.width)
            places += Triple(p, if (rtl) w - leadingWidth else 0f, 0f)
        }
        ms.firstOrNull { it.exactTag == ToolbarSlot.Trailing }?.let {
            val p = it.measure(Constraints(0, c.maxWidth, 0, c.maxHeight))
            trailingWidth = p.exactWidth(p.width)
            places += Triple(p, if (rtl) 0f else w - trailingWidth, (h - p.exactHeight(p.height)) / 2)
        }
        ms.firstOrNull { it.exactTag == ToolbarSlot.Middle }?.let {
            val maxW = max(w - leadingWidth - trailingWidth - spacing * 2, 0f)
            val p = it.measure(Constraints(0, maxW.roundToInt(), 0, c.maxHeight))
            val mw = p.exactWidth(p.width); val mh = p.exactHeight(p.height)
            val margin = leadingWidth + spacing
            var start = margin
            if (centerMiddle) {
                start = (w - mw) / 2
                if (start + mw > w - trailingWidth) start = w - trailingWidth - mw - spacing
                else if (start < margin) start = margin
            }
            places += Triple(p, if (rtl) w - mw - start else start, (h - mh) / 2)
        }
        layout(c.maxWidth, c.maxHeight) { for ((p, x, y) in places) placeExact(p, x, y) }
    }
}

/** Centres the title in its slot without capping its height. */
@Composable
private fun AppBarTitleBox(content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content, Modifier.exactSize(exact)) { ms, c ->
        val p = ms[0].measure(c.copy(maxHeight = Constraints.Infinity, minHeight = 0, minWidth = 0))
        val w = p.width.coerceIn(c.minWidth, c.maxWidth); val h = p.height.coerceIn(c.minHeight, c.maxHeight)
        exact.width = if (w == p.width) p.exactWidth(p.width) else w.toFloat()
        exact.height = if (h == p.height) p.exactHeight(p.height) else h.toFloat()
        layout(w, h) { placeExact(p, (exact.width - p.exactWidth(p.width)) / 2, (exact.height - p.exactHeight(p.height)) / 2) }
    }
}

// --- sheet_header.dart ---

object SheetDragHandleDefaults {
    const val topPadding = 6f
    const val thickness = 4f
    const val width = 28f
    const val height = topPadding + thickness
}

@Composable
fun SheetDragHandle() {
    val color = Theme.colorScheme.onSurfaceVariant
    Padded(EdgeInsets(top = SheetDragHandleDefaults.topPadding)) {
        Box(
            Modifier.width(SheetDragHandleDefaults.width.dp).height(SheetDragHandleDefaults.thickness.dp)
                .exactSizeDp(SheetDragHandleDefaults.width, SheetDragHandleDefaults.thickness)
                .shapeDecoration(AppShape.all(SheetDragHandleDefaults.thickness / 2), color),
        )
    }
}

/** True on a page inside a paged sheet's own navigator. */
val LocalIsSheetPage = compositionLocalOf { false }

/** A drag handle, or its space, over [appBar], together exactly [sheetAppBarHeight] tall. */
@Composable
fun SheetToolBar(appBar: @Composable () -> Unit, dragHandle: Boolean = true) {
    val trailing = sheetAppBarHeight - SheetDragHandleDefaults.height - sheetToolbarHeight
    val bar: @Composable () -> Unit = {
        FlutterColumn(crossAxisAlignment = Alignment.CenterHorizontally, stretch = false) {
            if (dragHandle && !LocalIsSheetPage.current) SheetDragHandle()
            else androidx.compose.foundation.layout.Spacer(Modifier.height(SheetDragHandleDefaults.height.dp).exactSizeDp(heightDp = SheetDragHandleDefaults.height))
            appBar()
            androidx.compose.foundation.layout.Spacer(Modifier.height(trailing.dp).exactSizeDp(heightDp = trailing))
        }
    }
    if (dragHandle) ExactBox(Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) { bar() } else bar()
}

private const val HEADER_ALPHA = 0.9f
private const val FADE_STEPS = 8

/** Fades the surface behind [content] toward its foot so what scrolls under reads through. */
@Composable
fun FloatingHeader(backgroundColor: Color, fadeStart: Float = 0.5f, overhang: Float = 0f, content: @Composable () -> Unit) {
    ExactBox(
        Modifier.drawBehind {
            val height = size.height + overhang * density
            val start = (height - overhang * density) * fadeStart / height
            val stops = mutableListOf(0f to backgroundColor.copy(alpha = HEADER_ALPHA))
            for (i in 0..FADE_STEPS) {
                val t = i.toFloat() / FADE_STEPS
                stops += (start + (1 - start) * t) to backgroundColor.copy(alpha = HEADER_ALPHA * (1 - Curves.easeInOut.transform(t.toDouble()).toFloat()))
            }
            drawRect(
                Brush.verticalGradient(colorStops = stops.toTypedArray(), startY = 0f, endY = height),
                size = androidx.compose.ui.geometry.Size(size.width, height),
            )
        },
    ) { content() }
}

/** Floats [header] over [body], fading it out as content scrolls past; [footer] on its own surface. */
@Composable
fun FloatingHeaderBody(
    backgroundColor: Color,
    header: @Composable () -> Unit,
    body: @Composable () -> Unit,
    footer: (@Composable () -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize()) {
        body()
        Box(Modifier.fillMaxWidth().align(Alignment.TopStart)) { FloatingHeader(backgroundColor) { header() } }
        if (footer != null) {
            val overhang = LocalSheetOverhang.current?.overhang
            Box(
                Modifier.fillMaxWidth().align(Alignment.BottomStart)
                    .layout { m, c -> val p = m.measure(c); layout(p.width, p.height) { p.placeWithLayer(0, 0) { translationY = -(overhang?.value ?: 0f) * density } } },
            ) { Surface(color = null) { footer() } }
        }
    }
}

/** The foot of a scaffold, riding a push but resting out of a zoom. */
@Composable
fun BarItemPresenceFoot(content: @Composable () -> Unit) = BarItemPresence(BarItemKind.Foot, content = content)

@Suppress("unused") private val unusedOffset = Offset.Zero
@Suppress("unused") private val unusedConstraints = BoxConstraints()
