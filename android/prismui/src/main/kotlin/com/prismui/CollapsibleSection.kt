package com.prismui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import com.prismui.animation.AnimationController
import com.prismui.animation.DoubleAnimation
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringSimulation
import com.prismui.animation.StoppedAnimation
import com.prismui.animation.Tolerance
import com.prismui.foundation.BorderSide
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How a group's entries unfold from under its header and fold back, as
 * iOS 27's outline list moves them: one block from behind the header,
 * clipped at its bottom edge, its bottom showing first; the chevron turns
 * from pointing at the label to pointing down.
 */
object UnfoldMotion {
    /** UIKit's spring for the outline: critically damped, a 0.25 s response. */
    val spring = SpringDescription(mass = 1.0, stiffness = 631.65, damping = 50.27)

    /** Ends the motion where UIKit's animation ends, 0.367 s from rest. */
    private val tolerance = Tolerance(distance = 1e-3, velocity = 0.03)

    /** The chevron's turns at an unfold value t. */
    fun chevronTurns(t: Double) = -0.25 + 0.25 * t

    /**
     * Moves [controller] toward [open] from where it stands and as fast as it
     * moves, so a tap during the motion turns it around without a jolt.
     */
    fun run(controller: AnimationController, open: Boolean, animate: Boolean = true) {
        val target = if (open) 1.0 else 0.0
        if (!animate) {
            controller.value = target
            return
        }
        if (!controller.isAnimating && controller.value == target) return
        val sim = SpringSimulation(spring, controller.value, target, controller.velocity, snapToEnd = true, tolerance = tolerance)
        if (open) controller.animateWith(sim) else controller.animateBackWith(sim)
    }
}

/** One group of [CollapsibleGroups]. */
@Immutable
class CollapsibleGroup(
    /** Keeps whether the group is open while the groups around it change. */
    val key: Any,
    val label: String,
    val itemCount: Int,
    /** Takes the gap before the label only while it lays out wider than nothing. */
    val leading: (@Composable () -> Unit)? = null,
    val trailing: (@Composable () -> Unit)? = null,
)

/** A titled section whose header folds its entries away. */
@Composable
fun CollapsibleSection(
    label: String,
    itemCount: Int,
    modifier: Modifier = Modifier,
    collapsible: Boolean = true,
    initiallyExpanded: Boolean = true,
    itemContent: @Composable (index: Int) -> Unit,
) {
    val key = remember { Any() }
    CollapsibleGroups(
        groups = listOf(CollapsibleGroup(key, label, itemCount)),
        modifier = modifier,
        collapsible = collapsible,
        initiallyExpanded = initiallyExpanded,
    ) { _, index -> itemContent(index) }
}

/**
 * Folds each of [groups] under its header. (Flutter builds this as a sliver;
 * here it is a column, for pages that hold a few groups.)
 */
@Composable
fun CollapsibleGroups(
    groups: List<CollapsibleGroup>,
    modifier: Modifier = Modifier,
    collapsible: Boolean = true,
    initiallyExpanded: Boolean = false,
    itemContent: @Composable (group: Int, index: Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val toggled = remember { mutableStateOf(setOf<Any>()) }
    val controllers = remember { mutableStateOf(mapOf<Any, AnimationController>()) }
    val disableAnimations = LocalDisableAnimations.current
    val screenHeight = LocalConfiguration.current.screenHeightDp
    DisposableEffect(Unit) { onDispose { controllers.value.values.forEach { it.dispose() } } }

    fun isOpen(key: Any) = !collapsible || initiallyExpanded != (key in toggled.value)

    fun drop(key: Any) {
        controllers.value[key]?.dispose()
        controllers.value = controllers.value - key
    }

    fun move(key: Any, open: Boolean) {
        if (disableAnimations) { drop(key); return }
        val c = controllers.value[key] ?: AnimationController(scope, if (open) 0.0 else 1.0, lowerBound = 0.0, upperBound = 1.0).also { c ->
            c.addStatusListener { s -> if (!s.isAnimating && controllers.value[key] === c) drop(key) }
            controllers.value = controllers.value + (key to c)
        }
        UnfoldMotion.run(c, open)
    }

    fun toggle(key: Any) {
        toggled.value = if (key in toggled.value) toggled.value - key else toggled.value + key
        move(key, isOpen(key))
    }

    FlutterColumn(modifier, stretch = true) {
        groups.forEachIndexed { gi, group ->
            val controller = controllers.value[group.key]
            val unfold: DoubleAnimation = controller ?: StoppedAnimation(if (isOpen(group.key)) 1.0 else 0.0)
            CollapsibleHeader(
                label = group.label,
                count = group.itemCount,
                leading = group.leading,
                trailing = group.trailing,
                unfold = unfold,
                onToggle = if (collapsible) ({ toggle(group.key) }) else null,
            )
            if (controller != null) {
                // An entry is at least 48 tall, so these fill the screen; they
                // move as one block, its bottom showing first.
                val unfolding = min(group.itemCount, (screenHeight / kMinInteractiveDimension).toInt() + 1)
                SizeReveal(controller) {
                    FlutterColumn(stretch = true) {
                        for (i in 0 until unfolding) Entry(gi, i, group.itemCount, itemContent)
                    }
                }
            } else if (isOpen(group.key)) {
                for (i in 0 until group.itemCount) Entry(gi, i, group.itemCount, itemContent)
            }
        }
    }
}

@Composable
private fun Entry(group: Int, index: Int, count: Int, itemContent: @Composable (Int, Int) -> Unit) {
    CompositionLocalProvider(LocalItemPosition provides ItemPosition.get(index, count)) {
        itemContent(group, index)
    }
}

/** SizeTransition(alignment: bottomCenter): shows [factor] of the child's height, its bottom first. */
@Composable
private fun SizeReveal(factor: DoubleAnimation, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content, Modifier.exactSize(exact).clipToBounds()) { ms, c ->
        val p = ms.first().measureExact(ExactConstraints.take(c).loosen().let { ExactConstraints(it.maxWidth, it.maxWidth, 0f, Float.POSITIVE_INFINITY) })
        val ch = p.exactHeight(p.height)
        val h = ch * max(0.0, factor.value).toFloat()
        exact.width = p.exactWidth(p.width)
        exact.height = h
        layout(p.width, h.roundToInt()) { placeExact(p, 0f, h - ch) }
    }
}

/**
 * The header of a [CollapsibleGroups] group, its chevron turning with
 * [unfold] from pointing at the label to pointing down; without [onToggle]
 * it has no chevron.
 */
@Composable
fun CollapsibleHeader(
    label: String,
    count: Int,
    unfold: DoubleAnimation,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onToggle: (() -> Unit)? = null,
) {
    val cs = Theme.colorScheme
    val collapsible = onToggle != null
    var focused by remember { mutableStateOf(false) }
    val ring = collapsible && focused && LocalFocusMovedByKey.current
    val text = buildAnnotatedString {
        append(label)
        withStyle(SpanStyle(color = cs.onSurfaceVariant, fontWeight = FontWeight.Normal)) { append(" $count") }
    }
    val labelView: @Composable () -> Unit = {
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = AppTextStyle.Headline.of())
    }
    var m = modifier
    if (collapsible) {
        m = m.semantics(mergeDescendants = true) {
            role = Role.Button
            if (unfold.value > 0) collapse { onToggle(); true } else expand { onToggle(); true }
        }.pointerInput(onToggle) { detectTapGestures { onToggle() } }
            .onFocusChanged { focused = it.isFocused }
    }
    Padded(EdgeInsets(8f, 12f, 8f, 0f), m) {
        ExactBox(Modifier.focusRing(AppShape.md.copyWith(side = if (ring) focusRingSide(cs) else BorderSide.None))) {
            Padded(EdgeInsets.all(8f)) {
                ExpandedRow(
                    spacing = SPACING,
                    expanded = {
                        if (leading == null) labelView()
                        else ExpandedRow(leading = { LeadingGap(SPACING) { leading() } }, expanded = labelView) {}
                    },
                ) {
                    if (trailing != null) {
                        MergeTextStyle(AppTextStyle.Caption1.of().toTabular.copy(color = cs.onSurfaceVariant)) { trailing() }
                    }
                    if (collapsible) {
                        GlyphIcon(
                            Glyphs.chevronDown,
                            modifier = Modifier.graphicsLayer { rotationZ = (UnfoldMotion.chevronTurns(unfold.value) * 360).toFloat() },
                            size = 20f,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private const val SPACING = 8f

/** Lays its child out with [gap] after it in reading order, or as nothing while the child is zero wide. */
@Composable
private fun LeadingGap(gap: Float, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content, Modifier.exactSize(exact)) { ms, c ->
        val ec = ExactConstraints.take(c)
        val g = gap * density
        val p = ms.first().measureExact(ExactConstraints(0f, max(0f, ec.maxWidth - g), 0f, ec.maxHeight))
        val cw = p.exactWidth(p.width)
        val w = (if (cw > 0) cw + g else 0f).coerceIn(ec.minWidth, ec.maxWidth)
        val h = p.exactHeight(p.height).coerceIn(ec.minHeight, ec.maxHeight)
        exact.width = w
        exact.height = h
        val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
        layout(w.roundToInt(), h.roundToInt()) { placeExact(p, if (rtl) w - cw else 0f, 0f) }
    }
}

@Suppress("unused") private val unusedConstraints = Constraints()

/**
 * Which groups of a [sliverCollapsibleGroups] are open, and the motions of
 * those folding; it outlives the rows the list builds lazily.
 */
@androidx.compose.runtime.Stable
class CollapsibleGroupsState internal constructor(
    private val scope: kotlinx.coroutines.CoroutineScope,
    initiallyExpanded: Boolean,
) {
    internal var collapsible by mutableStateOf(true)
    internal var initiallyExpanded by mutableStateOf(initiallyExpanded)
    internal var disableAnimations = false
    private var toggled by mutableStateOf(setOf<Any>())
    internal var controllers by mutableStateOf(mapOf<Any, AnimationController>())
        private set

    fun isOpen(key: Any, collapsible: Boolean = this.collapsible) = !collapsible || initiallyExpanded != (key in toggled)

    private fun drop(key: Any) {
        controllers[key]?.dispose()
        controllers = controllers - key
    }

    internal fun move(key: Any, open: Boolean) {
        if (disableAnimations) { drop(key); return }
        val c = controllers[key] ?: AnimationController(scope, if (open) 0.0 else 1.0, lowerBound = 0.0, upperBound = 1.0).also { c ->
            c.addStatusListener { s -> if (!s.isAnimating && controllers[key] === c) drop(key) }
            controllers = controllers + (key to c)
        }
        UnfoldMotion.run(c, open)
    }

    fun toggle(key: Any) {
        toggled = if (key in toggled) toggled - key else toggled + key
        move(key, isOpen(key))
    }

    /** Folds or unfolds the groups whose state turns with [collapsible]. */
    internal fun updateCollapsible(groups: List<CollapsibleGroup>, collapsible: Boolean) {
        if (collapsible == this.collapsible) return
        val was = this.collapsible
        this.collapsible = collapsible
        for (g in groups) {
            val open = isOpen(g.key, collapsible)
            if (open != isOpen(g.key, was)) move(g.key, open)
        }
    }

    internal fun dispose() { controllers.values.forEach { it.dispose() } }
}

@Composable
fun rememberCollapsibleGroupsState(initiallyExpanded: Boolean = false): CollapsibleGroupsState {
    val scope = rememberCoroutineScope()
    val state = remember { CollapsibleGroupsState(scope, initiallyExpanded) }
    state.disableAnimations = LocalDisableAnimations.current
    DisposableEffect(state) { onDispose { state.dispose() } }
    return state
}

/**
 * SliverCollapsibleGroups: folds each of [groups] under its header in a
 * lazy list, building only the headers and entries in view, at Flutter's
 * exact offsets through [registry]. An unfolding group moves as one block
 * of the entries that fill the screen, its bottom showing first.
 */
fun androidx.compose.foundation.lazy.LazyListScope.sliverCollapsibleGroups(
    state: CollapsibleGroupsState,
    groups: List<CollapsibleGroup>,
    registry: PrismListRegistry,
    collapsible: Boolean = true,
    /** Entries that fill the screen: its height over 48, plus one. */
    unfoldingLimit: Int,
    itemContent: @Composable (group: Int, index: Int) -> Unit,
) {
    state.updateCollapsible(groups, collapsible)
    val HEADER = -1
    val UNFOLDING = -2
    val rows = ArrayList<Pair<Int, Int>>()
    groups.forEachIndexed { gi, g ->
        rows += gi to HEADER
        when {
            state.controllers.containsKey(g.key) -> rows += gi to UNFOLDING
            state.isOpen(g.key, collapsible) -> for (i in 0 until g.itemCount) rows += gi to i
        }
    }
    items(rows.size) { row ->
        val (gi, item) = rows[row]
        val group = groups[gi]
        PrismListItem(row, registry, gapAfter = false) {
            when (item) {
                HEADER -> {
                    val c = state.controllers[group.key]
                    CollapsibleHeader(
                        label = group.label,
                        count = group.itemCount,
                        leading = group.leading,
                        trailing = group.trailing,
                        unfold = c ?: StoppedAnimation(if (state.isOpen(group.key, collapsible)) 1.0 else 0.0),
                        onToggle = if (collapsible) ({ state.toggle(group.key) }) else null,
                    )
                }
                UNFOLDING -> {
                    val c = state.controllers[group.key]
                    if (c != null) SizeReveal(c) {
                        FlutterColumn(stretch = true) {
                            for (i in 0 until min(group.itemCount, unfoldingLimit)) Entry(gi, i, group.itemCount, itemContent)
                        }
                    }
                }
                else -> Entry(gi, item, group.itemCount, itemContent)
            }
        }
    }
}

/** SliverCollapsibleSection: one titled group of [sliverCollapsibleGroups]. */
fun androidx.compose.foundation.lazy.LazyListScope.sliverCollapsibleSection(
    state: CollapsibleGroupsState,
    key: Any,
    label: String,
    itemCount: Int,
    registry: PrismListRegistry,
    collapsible: Boolean = true,
    unfoldingLimit: Int,
    itemContent: @Composable (index: Int) -> Unit,
) = sliverCollapsibleGroups(state, listOf(CollapsibleGroup(key, label, itemCount)), registry, collapsible, unfoldingLimit) { _, i -> itemContent(i) }

/** How many entries fill the screen, for an unfolding group: its height over 48, plus one. */
val collapsibleUnfoldingLimit: Int
    @Composable get() = (LocalConfiguration.current.screenHeightDp / kMinInteractiveDimension).toInt() + 1
