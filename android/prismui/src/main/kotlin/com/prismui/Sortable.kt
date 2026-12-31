package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.animation.AnimationController
import com.prismui.animation.animateColorTween
import com.prismui.animation.Curves
import com.prismui.animation.Interval
import com.prismui.animation.SpringCurve
import com.prismui.animation.SpringDescription
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import kotlin.math.max
import kotlin.math.roundToInt

/** The sort mode a page's scaffold keeps for its body, or a section for its own rows. */
val LocalSortMode = compositionLocalOf<Boolean?> { null }

@Composable
fun SortModeScope(sorting: Boolean, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalSortMode provides sorting, content = content)

/** A row of a sortable list: its index and whether the list sorts now. */
@Immutable
data class SortableItemData(val index: Int, val sorting: Boolean)

val LocalSortableItem = compositionLocalOf<SortableItemData?> { null }

/** The sorting list a [SortHandle] moves its row in. */
class ReorderController(val itemCount: () -> Int, val onReorder: (from: Int, to: Int) -> Unit)

val LocalReorderController = compositionLocalOf<ReorderController?> { null }

/**
 * While the [SortModeScope] above sorts, [DecorationListItem] and
 * [ContextMenuRegion] below give up their taps and menus, and the trailing
 * turns into a [SortHandle].
 */
@Composable
fun SortableItem(index: Int, content: @Composable () -> Unit) {
    val sorting = LocalSortMode.current ?: false
    CompositionLocalProvider(LocalSortableItem provides SortableItemData(index, sorting), content = content)
}

/** Marks a row whose tap opens a page, sized like the handle that replaces it in sort mode. */
@Composable
fun DisclosureIndicator() {
    SizedBoxExact(widthDp = kMinInteractiveDimension, heightDp = kMinInteractiveDimension) {
        ExactAlign { GlyphIcon(Glyphs.chevronForward) }
    }
}

/** The trailing button of a row whose tap does something else, held to the [DisclosureIndicator]'s box. */
@Composable
fun DetailButton(glyph: Glyph, tooltip: String, onPressed: (() -> Unit)?) {
    SizedBoxExact(widthDp = kMinInteractiveDimension, heightDp = kMinInteractiveDimension) {
        ExactAlign { IconButton(onPressed = onPressed, icon = { GlyphIcon(glyph) }, tooltip = tooltip) }
    }
}

/** Its row drags; with focus, a select key lifts the row and up and down move it. */
@Composable
fun SortHandle(index: Int) {
    val cs = Theme.colorScheme
    var focused by remember { mutableStateOf(false) }
    var lifted by remember { mutableStateOf(false) }
    val reorder = LocalReorderController.current
    val strings = UiStrings.current
    val alpha = animateColorTween(
        cs.onSurface.copy(alpha = if (lifted) 0.16f else if (focused) 0.12f else 0f),
        motionDuration(kThemeAnimationDuration),
    ).value
    val d = kMinInteractiveDimension
    Box(
        Modifier
            .semantics { role = Role.Button; contentDescription = strings.sort }
            .onFocusChanged { focused = it.isFocused; lifted = lifted && it.isFocused }
            .onKeyEvent { e ->
                when {
                    e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.Spacebar -> {
                        if (e.type == KeyEventType.KeyDown) lifted = !lifted
                        true
                    }
                    !lifted || e.type == KeyEventType.KeyUp -> false
                    e.key == Key.Escape -> { lifted = false; true }
                    else -> {
                        val offset = when (e.key) {
                            Key.DirectionUp -> -1
                            Key.DirectionDown -> 1
                            Key.DirectionLeft, Key.DirectionRight -> 0
                            else -> null
                        }
                        if (offset == null) false else {
                            val target = index + offset
                            if (offset != 0 && reorder != null && target in 0 until reorder.itemCount()) reorder.onReorder(index, target)
                            true
                        }
                    }
                }
            }
            .size(d.dp)
            .exactSizeDp(d, d),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size((d - 8).dp).shapeDecoration(AppShape.circle, alpha),
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(Glyphs.dragHandle, color = if (lifted) cs.primary else null) }
    }
}

private const val ENTER_DURATION = 650L
private const val EXIT_DURATION = 420L
private const val HANDLE_TRAVEL = 1f
private val handleSpring = SpringCurve(SpringDescription.withDurationAndBounce(350, bounce = 0.55), 0.65)
private val widthIn = Interval(0.0, 0.5, Curves.easeOutCubic)
private val widthOut = Interval(0.2, 0.8, Curves.easeInOutCubic)
private val handleOut = Interval(0.55, 1.0, Curves.easeOut)
private val trailingIn = Interval(0.0, 0.2, Curves.easeIn)
private val trailingOut = Interval(0.4, 1.0, Curves.easeOutBack)

/**
 * The handle springs in from the row's trailing edge, where the card clips
 * it, while the trailing it replaces shrinks away and the title gives up the
 * width; leaving, the handle slides back out before the trailing pops back.
 */
@Composable
fun SortableTrailing(item: SortableItemData, child: (@Composable () -> Unit)?) {
    val scope = rememberCoroutineScope()
    val controller = remember { AnimationController(scope, if (item.sorting) 1.0 else 0.0) }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }
    var last by remember { mutableStateOf(item.sorting) }
    if (last != item.sorting) {
        last = item.sorting
        controller.animateTo(if (item.sorting) 1.0 else 0.0, motionDuration(if (item.sorting) ENTER_DURATION else EXIT_DURATION))
    }
    val sorting = item.sorting
    fun widthProgress(v: Double) = if (sorting) widthIn.transform(v) else 1 - widthOut.transform(1 - v)
    fun handleProgress(v: Double) = if (sorting) handleSpring.transform(v) else handleOut.transform(v)
    fun trailingScale(v: Double) = if (sorting) 1 - trailingIn.transform(v) else trailingOut.transform(1 - v)
    val showsHandle = sorting || controller.isAnimating
    val exact = remember { ExactSize() }
    Layout(
        modifier = Modifier.exactSize(exact),
        content = {
            ExactBox(
                (if (sorting) Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false } else Modifier)
                    .graphicsLayer {
                        val s = trailingScale(controller.value).toFloat()
                        scaleX = s; scaleY = s
                        alpha = if (s <= 0f) 0f else 1f
                    }
                    .then(if (sorting) Modifier.absorbHits() else Modifier),
            ) { child?.invoke() }
            if (showsHandle) {
                val rtlNow = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
                ExactBox(
                    Modifier.graphicsLayer {
                        val dir = if (rtlNow) -1 else 1
                        translationX = dir * HANDLE_TRAVEL * (1 - handleProgress(controller.value).toFloat()) * size.width
                    },
                ) { SortHandle(item.index) }
            }
        },
    ) { ms, c ->
        val ec = ExactConstraints.take(c)
        val loose = ec.loosen()
        val t = ms[0].measureExact(loose)
        val h = ms.getOrNull(1)?.measureExact(loose)
        val tw = t.exactWidth(t.width)
        val hw = h?.exactWidth(h.width)
        val wp = widthProgress(controller.value).toFloat()
        val w = (if (hw == null) tw else tw + (hw - tw) * wp).coerceIn(ec.minWidth, ec.maxWidth)
        val height = max(t.exactHeight(t.height), h?.exactHeight(h.height) ?: 0f).coerceIn(ec.minHeight, ec.maxHeight)
        exact.width = w
        exact.height = height
        val rtl = layoutDirection == LayoutDirection.Rtl
        layout(w.roundToInt(), height.roundToInt()) {
            for (p in listOfNotNull(t, h)) {
                val pw = p.exactWidth(p.width)
                placeExact(p, if (rtl) 0f else w - pw, (height - p.exactHeight(p.height)) / 2)
            }
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = Rect(Offset.Zero, Offset.Zero)
}
