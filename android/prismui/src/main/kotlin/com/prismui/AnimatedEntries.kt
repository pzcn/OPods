package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.Curves
import com.prismui.animation.DoubleAnimation
import com.prismui.animation.Interval
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Each entry runs on a controller of its own, so a change made while another
 * entry still moves leaves that one running.
 */
@Stable
class EntryTransitions<K>(private val scope: CoroutineScope, private val onLeft: (K) -> Unit) {
    private val controllers = HashMap<K, AnimationController>()
    private val leavingKeys = LinkedHashSet<K>()
    private val positions = HashMap<K, ItemPosition>()

    fun animationOf(key: K): DoubleAnimation? = controllers[key]
    fun isLeaving(key: K) = key in leavingKeys
    val leaving: Set<K> get() = leavingKeys

    /** Moves [entries] to [next], keeping the ones it drops while they leave. */
    fun <T> sync(entries: List<T>, next: List<T>, keyOf: (T) -> K, durationMillis: Long): List<T> {
        val keys = next.map(keyOf).toSet()
        val shown = entries.map(keyOf).filter { !isLeaving(it) }.toSet()
        for (k in shown) if (k !in keys) leave(k, durationMillis)
        for (k in keys) if (k !in shown) enter(k, durationMillis)
        return keepLeaving(entries, next, keyOf)
    }

    /** Places the staying [keys] in one run of rounded rows, ahead of [trailing] rows that close it. */
    fun place(keys: Iterable<K>, trailing: Int = 0) {
        val staying = keys.filter { !isLeaving(it) }
        val count = staying.size + trailing
        staying.forEachIndexed { i, k -> positions[k] = ItemPosition.get(i, count) }
    }

    fun positionOf(key: K): ItemPosition = positions[key] ?: ItemPosition.Middle

    fun enter(key: K, durationMillis: Long) {
        leavingKeys.remove(key)
        val c = controllers.getOrPut(key) { create(key, 0.0) }
        c.durationMillis = durationMillis
        c.forward()
    }

    fun leave(key: K, durationMillis: Long) {
        if (!leavingKeys.add(key)) return
        val c = controllers.getOrPut(key) { create(key, 1.0) }
        c.durationMillis = durationMillis
        c.reverse()
    }

    private fun create(key: K, value: Double): AnimationController {
        val c = AnimationController(scope, value)
        c.addStatusListener { s ->
            if (s != AnimationStatus.Dismissed || !leavingKeys.remove(key)) return@addStatusListener
            controllers.remove(key)
            scope.launch {
                c.dispose()
                positions.remove(key)
                onLeft(key)
            }
        }
        return c
    }

    fun dispose() {
        controllers.values.forEach { it.dispose() }
        controllers.clear()
    }
}

/** [next] with the items [previous] had and [next] dropped kept where they were. */
fun <T, K> keepLeaving(previous: List<T>, next: List<T>, keyOf: (T) -> K): List<T> {
    val keys = next.map(keyOf).toSet()
    val before = HashMap<K, List<T>>()
    var pending = ArrayList<T>()
    for (item in previous) {
        val k = keyOf(item)
        if (k !in keys) pending.add(item)
        else if (pending.isNotEmpty()) { before[k] = pending; pending = ArrayList() }
    }
    val out = ArrayList<T>()
    for (item in next) { before[keyOf(item)]?.let { out.addAll(it) }; out.add(item) }
    out.addAll(pending)
    return out
}

private val entryFade = Interval(0.5, 1.0)
private val entrySize = Curves.easeInOutCubic

/** Grows an entry in from its top and fades it in late; reversed as it leaves. */
@Composable
fun EntryTransition(animation: DoubleAnimation?, leaving: Boolean = false, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    val m = if (leaving) modifier.absorbHits() else modifier
    Layout(
        content = {
            ExactBox(Modifier.graphicsLayer { alpha = entryFade.transform(animation?.value ?: 1.0).toFloat().coerceIn(0f, 1f) }) { content() }
        },
        modifier = m.exactSize(exact).then(if ((animation?.value ?: 1.0) < 1.0) Modifier.clipToBounds() else Modifier),
    ) { ms, c ->
        val ec = ExactConstraints.take(c)
        val p = ms.first().measureExact(ExactConstraints(ec.minWidth, ec.maxWidth, 0f, Float.POSITIVE_INFINITY))
        val f = max(0.0, entrySize.transform(animation?.value ?: 1.0)).toFloat()
        val ch = p.exactHeight(p.height)
        val h = ch * f
        exact.width = p.exactWidth(p.width)
        exact.height = h
        layout(p.width, h.roundToInt()) { placeExact(p, 0f, 0f) }
    }
}

/** One child of [AnimatedEntries], keyed. */
@Immutable
class Entry(val key: Any, val content: @Composable () -> Unit)

/**
 * A column whose children grow in and collapse out as they come and go.
 * With [grouped], a child collapsing out keeps its place in the run of
 * rounded rows while the others close up around it.
 */
@Composable
fun AnimatedEntries(children: List<Entry>, modifier: Modifier = Modifier, grouped: Boolean = false) {
    val scope = rememberCoroutineScope()
    val entries = remember { mutableStateOf(children) }
    val latest = remember { arrayOf(children) }
    latest[0] = children
    val transitions = remember {
        EntryTransitions<Any>(scope) { key ->
            if (latest[0].none { it.key == key }) entries.value = entries.value.filter { it.key != key }
        }
    }
    DisposableEffect(Unit) { onDispose { transitions.dispose() } }
    val duration = motionDuration(commonDuration)
    val previous = remember { arrayOf(children) }
    if (previous[0] !== children) {
        previous[0] = children
        entries.value = transitions.sync(entries.value, children, { it.key }, duration)
    }
    // The newest content for each entry still present.
    val byKey = children.associateBy { it.key }
    val shown = entries.value.map { byKey[it.key] ?: it }
    if (grouped) transitions.place(shown.map { it.key })
    val lead = LocalLeadSection.current ?: true
    FlutterColumn(modifier, crossAxisAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        shown.forEachIndexed { index, e ->
            key(e.key) {
                val entry: @Composable () -> Unit = {
                    EntryTransition(transitions.animationOf(e.key), transitions.isLeaving(e.key)) {
                        if (grouped) CompositionLocalProvider(LocalItemPosition provides transitions.positionOf(e.key)) { e.content() }
                        else e.content()
                    }
                }
                if (grouped) entry()
                else CompositionLocalProvider(LocalLeadSection provides (lead && index == 0)) { entry() }
            }
        }
    }
}

/** A list section whose rows come and go with [AnimatedEntries]. */
@Composable
fun AnimatedSection(items: List<Entry>, title: String? = null, footer: String? = null, last: Boolean = false) {
    FlutterColumn(crossAxisAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        if (items.isNotEmpty()) {
            if (title != null) ListHeader(title) else ListSectionGap()
        }
        AnimatedEntries(items, grouped = true)
        if (items.isNotEmpty() && footer != null) ListFooter(footer, last = last)
    }
}
