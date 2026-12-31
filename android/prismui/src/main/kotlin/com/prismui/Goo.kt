package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.prismui.foundation.BoxShadow
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.addRoundedSuperellipse
import com.prismui.foundation.drawBoxShadows
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val REST_BLEND = 8f
private const val PRESS_BLEND = 8f
private const val NECK_STEP = 0.5f
private const val SEED_TURNS = 4

private fun Rect.shortestSide() = min(width, height)
private fun Rect.longestSide() = max(width, height)

private fun pillPath(r: Rect, radius: Float) = Path().apply { addRoundedSuperellipse(r, CornerRadii.all(radius)) }

private fun union(a: Path, b: Path) = Path().apply { op(a, b, PathOperation.Union) }

private fun roundedDistance(rect: Rect, radius: Float, p: Offset): Float {
    val round = min(radius, rect.shortestSide() / 2)
    val qx = abs(p.x - rect.center.x) - rect.width / 2 + round
    val qy = abs(p.y - rect.center.y) - rect.height / 2 + round
    return hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - round
}

private fun pillDistance(pill: Rect, p: Offset) = roundedDistance(pill, pill.shortestSide() / 2, p)

private fun smoothMin(a: Float, b: Float, blend: Float): Float {
    val h = (0.5f + 0.5f * (b - a) / blend).coerceIn(0f, 1f)
    return b + (a - b) * h - blend * h * (1 - h)
}

/** The outline of [pills], as the shader's goo geometry blends their distances. */
fun gooOutline(pills: List<Rect>, blends: List<Float>): Path {
    var outline = Path()
    for (pill in pills) outline.addRoundedSuperellipse(pill, CornerRadii.all(pill.shortestSide() / 2))
    for (i in 1 until pills.size) {
        val neck = neck(pills[i - 1], pills[i], blends[i - 1])
        if (neck != null) outline = union(outline, neck)
    }
    return outline
}

/** How far inside [a] (rounded by [radius]) all of [b] lies past where [blend] swells [a] toward it; negative while it does. */
fun gooPairDepth(a: Rect, radius: Float, b: Rect, blend: Float): Float {
    val outermost = listOf(b.topLeft, b.topRight, b.bottomLeft, b.bottomRight).maxOf { roundedDistance(a, radius, it) }
    return -outermost - blend
}

/** [a], rounded by [radius], and the pill [b] flowing together either way they lie. */
fun gooPairOutline(a: Rect, radius: Float, b: Rect, blend: Float, coarse: Boolean = false): Path {
    val platter = pillPath(a, radius)
    val pillRadius = b.shortestSide() / 2
    val pill = pillPath(b, pillRadius)
    if (gooPairDepth(a, radius, b, blend) >= 0) return platter
    if (gooPairDepth(b, pillRadius, a, blend) >= 0) return pill
    val bridge = if (coarse) bridge(a, radius, b, blend, 64, 0.15f) else bridge(a, radius, b, blend, 128, 0.05f)
    return if (bridge == null) union(platter, pill)
    else union(Path().apply { addPath(platter); addPath(pill) }, bridge)
}

private enum class Reach { Deep, Flowing, Clear }

private fun bridge(a: Rect, radius: Float, b: Rect, blend: Float, turns: Int, tolerance: Float): Path? {
    if (blend <= 0f || b.width <= 0f || b.height <= 0f) return null
    fun toA(p: Offset) = roundedDistance(a, radius, p)
    fun field(p: Offset) = smoothMin(toA(p), pillDistance(b, p), blend)
    val center = b.center
    val limit = b.longestSide() / 2 + a.longestSide() + blend
    fun reach(dir: Offset): Offset {
        var inside = 0f
        var distance = 0f
        while (distance < limit) {
            val point = center + dir * distance
            val platter = toA(point)
            if (platter < -blend) return point
            val depth = smoothMin(platter, pillDistance(b, point), blend)
            if (depth >= 0) {
                var outside = distance
                repeat(4) {
                    val middle = (inside + outside) / 2
                    if (field(center + dir * middle) < 0) inside = middle else outside = middle
                }
                break
            }
            inside = distance
            distance += max(0.5f, min(-depth, platter + blend))
        }
        return center + dir * inside
    }
    val ends = arrayOfNulls<Offset>(turns)
    val depths = FloatArray(turns)
    fun reachOf(turn: Int): Reach {
        val d = depths[turn % turns]
        return if (d < -blend) Reach.Deep else if (d < blend) Reach.Flowing else Reach.Clear
    }
    fun cast(turn: Int) {
        val ang = turn.toDouble() / turns * 2 * PI
        val end = reach(Offset(cos(ang).toFloat(), sin(ang).toFloat()))
        ends[turn] = end
        depths[turn] = toA(end)
    }
    fun skip(from: Int, to: Int) { for (t in from + 1 until to) if (ends[t] == null) depths[t] = depths[from] }
    fun refine(from: Int, to: Int) {
        if (to - from < 2) return
        val alike = reachOf(from) == reachOf(to)
        if (alike && reachOf(from) != Reach.Flowing) { skip(from, to); return }
        val middle = (from + to) / 2
        cast(middle)
        if (alike && reachOf(middle) == reachOf(from) && offChord(ends[from]!!, ends[to % turns]!!, ends[middle]!!) <= tolerance) {
            skip(from, to); return
        }
        refine(from, middle)
        refine(middle, to)
    }
    var t = 0
    while (t < turns) { cast(t); t += SEED_TURNS }
    t = 0
    while (t < turns) { refine(t, t + SEED_TURNS); t += SEED_TURNS }
    val flows = BooleanArray(turns) { depths[it] < blend }
    if (!flows.contains(true)) return null
    fun deep(turn: Int) = depths[turn] < -blend
    val first = if (flows.contains(false)) flows.indexOf(false) else 0
    val path = Path()
    var fan = mutableListOf<Int>()
    fun close() {
        if (fan.size > 1) {
            val rim = mutableListOf<Offset>()
            for ((index, turn) in fan.withIndex()) {
                val end = ends[turn] ?: continue
                if (index == 0 || index == fan.size - 1 || !deep(fan[index - 1]) || !deep(turn) || !deep(fan[index + 1])) rim += end
            }
            val pts = listOf(center) + douglasPeucker(rim, tolerance)
            path.moveTo(pts[0].x, pts[0].y)
            for (p in pts.drop(1)) path.lineTo(p.x, p.y)
            path.close()
        }
        fan = mutableListOf()
    }
    for (index in 0..turns) {
        val turn = (first + index) % turns
        if (flows[turn]) fan.add(turn) else close()
    }
    close()
    return path
}

private fun offChord(from: Offset, to: Offset, point: Offset): Float {
    val chord = to - from
    val length = chord.getDistance()
    val o = point - from
    return if (length == 0f) o.getDistance() else abs(o.x * chord.y - o.y * chord.x) / length
}

private fun douglasPeucker(points: List<Offset>, tolerance: Float): List<Offset> {
    if (points.size < 3) return points
    val kept = BooleanArray(points.size).also { it[0] = true; it[points.size - 1] = true }
    fun split(from: Int, to: Int) {
        var farthest = 0f
        var at = -1
        for (i in from + 1 until to) {
            val off = offChord(points[from], points[to], points[i])
            if (off > farthest) { farthest = off; at = i }
        }
        if (at >= 0 && farthest > tolerance) { kept[at] = true; split(from, at); split(at, to) }
    }
    split(0, points.size - 1)
    return points.filterIndexed { i, _ -> kept[i] }
}

/** What [a] and [b] add to their outlines between the centers of their facing ends. */
private fun neck(a: Rect, b: Rect, blend: Float): Path? {
    val from = a.right - a.shortestSide() / 2
    val to = b.left + b.shortestSide() / 2
    if (blend <= 0 || to <= from || b.left - a.right >= blend) return null
    fun field(p: Offset) = smoothMin(pillDistance(a, p), pillDistance(b, p), blend)
    fun axisAt(x: Float) = a.center.y + (b.center.y - a.center.y) * ((x - from) / (to - from))
    val reach = max(a.height, b.height) / 2 + blend
    fun edge(x: Float, toward: Float): Float {
        val axis = axisAt(x)
        var inside = 0f; var outside = reach
        repeat(16) {
            val middle = (inside + outside) / 2
            if (field(Offset(x, axis + toward * middle)) < 0) inside = middle else outside = middle
        }
        return axis + toward * (inside + outside) / 2
    }
    fun tip(i0: Float, o0: Float): Float {
        var inside = i0; var outside = o0
        repeat(16) {
            val middle = (inside + outside) / 2
            if (field(Offset(middle, axisAt(middle))) < 0) inside = middle else outside = middle
        }
        return (inside + outside) / 2
    }
    val path = Path()
    val steps = max(2, ceil((to - from) / NECK_STEP).toInt())
    var top = mutableListOf<Offset>()
    var bottom = mutableListOf<Offset>()
    fun close() {
        if (top.isEmpty()) return
        val pts = top + bottom.reversed()
        path.moveTo(pts[0].x, pts[0].y)
        for (p in pts.drop(1)) path.lineTo(p.x, p.y)
        path.close()
        top = mutableListOf(); bottom = mutableListOf()
    }
    fun flows(p: Offset) = abs(pillDistance(a, p) - pillDistance(b, p)) < blend
    var previous: Float? = null
    var wasInside = false
    for (index in 0..steps) {
        val x = from + (to - from) * index / steps
        val inside = field(Offset(x, axisAt(x))) < 0
        val upper = if (inside) Offset(x, edge(x, -1f)) else null
        val lower = if (inside) Offset(x, edge(x, 1f)) else null
        if (upper != null && lower != null && (flows(upper) || flows(lower))) {
            if (top.isEmpty() && previous != null && !wasInside) {
                val start = tip(x, previous)
                top.add(Offset(start, axisAt(start)))
            }
            top.add(upper); bottom.add(lower)
        } else if (top.isNotEmpty()) {
            if (!inside) { val end = tip(previous!!, x); top.add(Offset(end, axisAt(end))) }
            close()
        }
        previous = x
        wasInside = inside
    }
    close()
    return path
}

@Stable
internal class GooPaneEntry(var coords: LayoutCoordinates? = null, var press: ElasticPressHandle? = null)

@Stable
internal class GooSurfaceState {
    val panes = mutableStateListOf<GooPaneEntry>()
    var coords: LayoutCoordinates? = null
    var touch: Offset? = null
}

internal val LocalGooSurfaceState = androidx.compose.runtime.compositionLocalOf<GooSurfaceState?> { null }

/**
 * Draws the [GooPane]s below, pills in rows, as one surface that flows
 * together where neighbors in a row come close, as iOS 27 draws controls
 * whose glass shares a container.
 */
@Composable
fun GooSurface(
    color: Color,
    modifier: Modifier = Modifier,
    /** Cast only outside the surface. */
    shadows: List<BoxShadow> = emptyList(),
    /** Glass for the surface in place of [color]. */
    glass: LiquidGlassStyle? = null,
    content: @Composable () -> Unit,
) {
    val state = remember { GooSurfaceState() }
    val pane = rememberLiquidGlassPane()
    val glassCtx = rememberGlassContext()
    ExactBox(
        modifier
            .onGloballyPositioned { state.coords = it }
            .then(if (glass != null) Modifier.liquidGlassPane(pane).pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        e.changes.firstOrNull()?.let { if (it.pressed) state.touch = it.position }
                    }
                }
            } else Modifier)
            .drawWithContent {
                drawGoo(state, color, shadows, glass, pane, glassCtx)
                drawContent()
            },
    ) {
        CompositionLocalProvider(LocalGooSurfaceState provides state, LocalGooSurface provides true, content = content)
    }
}

private fun DrawScope.drawGoo(
    state: GooSurfaceState,
    color: Color,
    shadows: List<BoxShadow>,
    glass: LiquidGlassStyle? = null,
    pane: LiquidGlassPaneState? = null,
    glassCtx: GlassContext? = null,
) {
    val surface = state.coords ?: return
    if (!surface.isAttached) return
    data class Placed(val rect: Rect, val lift: Float)
    val placed = state.panes.mapNotNull { p ->
        val c = p.coords ?: return@mapNotNull null
        if (!c.isAttached || c.size.width == 0 || c.size.height == 0) return@mapNotNull null
        val r = surface.localBoundingBoxOf(c, clipBounds = false)
        Placed(r, (p.press as? ElasticPressLift)?.liftValue?.toFloat() ?: 0f)
    }.filter { it.rect.width > 0 && it.rect.height > 0 }
    if (placed.isEmpty()) return
    fun inRow(a: Rect, b: Rect) = abs(a.center.y - b.center.y) < min(a.height, b.height) / 2
    val rows = mutableListOf<MutableList<Placed>>()
    for (p in placed.sortedBy { it.rect.center.y }) {
        if (rows.isNotEmpty() && inRow(rows.last().first().rect, p.rect)) rows.last().add(p) else rows.add(mutableListOf(p))
    }
    val panes = rows.flatMap { r -> r.sortedBy { it.rect.center.x } }
    val pills = panes.map { it.rect }
    val d = density
    val blends = (1 until panes.size).map { i ->
        if (inRow(panes[i - 1].rect, panes[i].rect)) (REST_BLEND + PRESS_BLEND * max(panes[i - 1].lift, panes[i].lift)) * d else 0f
    }
    val path = gooOutline(pills, blends)
    var shadowsDraw: DrawScope.() -> Unit = {}
    if (shadows.isNotEmpty()) {
        val bounds = pills.reduce { a, b -> Rect(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom)) }
        val reach = shadows.maxOf { it.offset.getDistance() + it.blurRadius * 2 } * d
        val clip = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(bounds.inflate(reach))
            addPath(path)
        }
        val whole = Rect(Offset.Zero, size)
        shadowsDraw = {
            clipPath(clip) {
                for (s in shadows) {
                    translate(s.offset.x * d, s.offset.y * d) {
                        drawBoxShadows(PathShape(path), whole, listOf(s.copy(offset = Offset.Zero)), d)
                    }
                }
            }
        }
        shadowsDraw()
    }
    if (glass == null || pane == null || glassCtx == null) {
        drawPath(path, color)
        return
    }
    val bounds = pills.reduce { a, b -> Rect(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom)) }
    val pressed = panes.maxBy { it.lift }
    val touch = state.touch
    val center = (if (touch != null && pressed.rect.contains(touch)) touch else pressed.rect.center) - bounds.topLeft
    fun dp(r: Rect) = Rect((r.left - bounds.left) / d, (r.top - bounds.top) / d, (r.right - bounds.left) / d, (r.bottom - bounds.top) / d)
    // The shadows lie under the glass, painted first, as the surface's own do.
    val shadowsUnder = shadowsDraw
    drawLiquidGlass(
        pane, glassCtx, bounds,
        LiquidGlassShape.Goo(Path().apply { addPath(path, -bounds.topLeft) }, pills.map(::dp), blends.map { it / d }),
        glass,
        glow = LiquidGlassGlow(center / d, pressed.rect.height / d / kotlin.math.sqrt(2f), pressed.lift * 0.16f),
        under = shadowsUnder,
    )
}

/** A ShapeBorder that is a fixed path, for shadows of an outline. */
private class PathShape(val path: Path) : com.prismui.foundation.ShapeBorder() {
    override val side = com.prismui.foundation.BorderSide.None
    override fun getOuterPath(rect: Rect, density: Float): Path = path
    override fun copyWith(side: com.prismui.foundation.BorderSide) = this
    override fun paint(scope: DrawScope, rect: Rect) {}
}

/** A pill of the [GooSurface] above, swelling with the presses around it. */
@Composable
fun GooPane(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val surface = LocalGooSurfaceState.current
    val entry = remember { GooPaneEntry() }
    entry.press = LocalElasticPress.current
    DisposableEffect(surface) {
        surface?.panes?.add(entry)
        onDispose { surface?.panes?.remove(entry) }
    }
    ExactBox(modifier.onGloballyPositioned { entry.coords = it }) { content() }
}

/** Stands a button's content on a pane of the goo surface. */
val gooButtonBackground: ButtonLayerBuilder = { _, child -> GooPane { child() } }

@Suppress("unused") private fun unusedSqrt() = sqrt(0.0)
