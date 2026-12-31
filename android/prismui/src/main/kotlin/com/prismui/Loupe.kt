package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalDensity
import com.prismui.animation.AnimationController
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringSimulation
import com.prismui.foundation.BoxShadow
import com.prismui.foundation.drawBoxShadows
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

// text_loupe.dart, measured on iOS 27.
private val loupeSizeDp = Size(115f, 85f)
private const val GAP_ABOVE_LINE_CENTER = 75f
private const val EDGE_PADDING = 8f
private const val MAX_GROWTH = 1.2
private const val OUT_DURATION = 276L
private const val MAGNIFICATION = 1.25f
private val growSpring = SpringDescription(mass = 1.0, stiffness = 70.0, damping = 10.0)
private val followSpring = SpringDescription(mass = 1.0, stiffness = 506.0, damping = 37.8)

/**
 * The app's one loupe: where the text being dragged sits (window px), and its
 * motions. A text field's magnifier, swapped for this, feeds it.
 */
@Stable
class LoupeState internal constructor(scope: CoroutineScope) {
    internal val grow = AnimationController(scope, 0.0, lowerBound = 0.0, upperBound = MAX_GROWTH, reverseDurationMillis = OUT_DURATION)
    internal val x = AnimationController(scope, 0.0, lowerBound = Double.NEGATIVE_INFINITY, upperBound = Double.POSITIVE_INFINITY)
    internal var caret by mutableStateOf<Rect?>(null)
    internal var gestureX = Float.NaN
    private var targetX: Double? = null
    internal var shown = false
    internal var screenWidth = 0f
    internal var density = 1f

    /** Shows or moves the loupe over [caret] (window px), following [gestureX] across. */
    fun update(caret: Rect, gestureX: Float) {
        this.caret = caret
        if (!shown) {
            shown = true
            grow.animateWith(SpringSimulation(growSpring, grow.value, 1.0, grow.velocity))
        }
        val inset = (EDGE_PADDING + loupeSizeDp.width / 2) * density
        val target = gestureX.coerceIn(inset, max(inset, screenWidth - inset)).toDouble()
        val t = targetX
        if (t == null) x.value = target
        else if (t != target) x.animateWith(SpringSimulation(followSpring, x.value, target, x.velocity))
        targetX = target
    }

    /** Plays the loupe back into the caret before it goes. */
    fun hide() {
        if (!shown) return
        shown = false
        targetX = null
        grow.animateBack(0.0, OUT_DURATION)
    }
}

val LocalLoupe = compositionLocalOf<LoupeState?> { null }

/**
 * Hosts the loupe over [content]: content is recorded as it draws, and the
 * loupe magnifies that recording 1.25× in a 115×85 pill 75 dp above the
 * line, as Flutter's RawMagnifier reads the backdrop.
 */
@Composable
fun LoupeHost(content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember { LoupeState(scope) }
    val d = LocalDensity.current.density
    state.density = d
    state.screenWidth = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * d
    DisposableEffect(Unit) { onDispose { state.grow.dispose(); state.x.dispose() } }
    val layer = rememberGraphicsLayer()
    val cs = Theme.colorScheme
    var origin by remember { mutableStateOf(Offset.Zero) }
    CompositionLocalProvider(LocalLoupe provides state) {
        Box(
            Modifier.fillMaxSize()
                .onGloballyPositioned { origin = it.positionInWindow() }
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                    drawLoupe(state, layer, origin, cs)
                },
        ) { content() }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLoupe(state: LoupeState, layer: GraphicsLayer, origin: Offset, cs: ColorScheme) {
    val t = state.grow.value.toFloat()
    if (t <= 0f) return
    val caretWin = state.caret ?: return
    val caret = caretWin.translate(-origin.x, -origin.y)
    val d = density
    val travel = min(t, 1f)
    val size = Size(
        caret.width + (loupeSizeDp.width * d - caret.width) * t,
        caret.height + (loupeSizeDp.height * d - caret.height) * t,
    )
    val gap = GAP_ABOVE_LINE_CENTER * d * travel
    val cx = caret.center.x + (state.x.value.toFloat() - origin.x - caret.center.x) * travel
    val center = Offset(cx, caret.center.y - gap)
    val lens = Rect(center.x - size.width / 2, center.y - size.height / 2, center.x + size.width / 2, center.y + size.height / 2)
    val radius = min(lens.width, lens.height) / 2
    val opacity = min(t * 2, 1f)
    val shape = AppShape.full.getOuterPath(lens, d)
    // BoxShadow(0x0F000000, blur 12, outer): only outside the pill.
    drawBoxShadows(
        AppShape.full,
        lens,
        listOf(BoxShadow(Color(0f, 0f, 0f, 15 / 255f * opacity), Offset.Zero, 12f, outer = true)),
    )
    clipPath(shape) {
        // The focal point is the lens's center moved down by the gap: the caret's line.
        val focal = Offset(center.x, center.y + gap)
        layer.alpha = opacity
        translate(center.x, center.y) {
            scale(MAGNIFICATION, MAGNIFICATION, Offset.Zero) {
                translate(-focal.x, -focal.y) { drawLayer(layer) }
            }
        }
        drawRect(Color(0x0AFFFFFF).copy(alpha = 0x0A / 255f * opacity), lens.topLeft, lens.size)
    }
    layer.alpha = 1f
    drawPath(shape, cs.onSurface.copy(alpha = 0.08f * opacity), style = Stroke(1f))
}

/**
 * Hands the magnifier Compose draws for the text this modifies to the app's
 * loupe: the platform magnifier node in its chain gets a factory whose
 * magnifier drives [LoupeState]. [lineHeightPx] sizes the caret's line,
 * which the loupe grows out of.
 */
fun Modifier.prismLoupe(loupe: LoupeState?, lineHeightPx: () -> Float): Modifier =
    if (loupe == null) this else this.then(LoupeElement(loupe, lineHeightPx))

private class LoupeElement(val loupe: LoupeState, val lineHeightPx: () -> Float) : ModifierNodeElement<LoupeNode>() {
    override fun create() = LoupeNode(loupe, lineHeightPx)
    override fun update(node: LoupeNode) { node.loupe = loupe; node.lineHeightPx = lineHeightPx }
    override fun equals(other: Any?) = other is LoupeElement && other.loupe === loupe
    override fun hashCode() = loupe.hashCode()
}

private class LoupeNode(var loupe: LoupeState, var lineHeightPx: () -> Float) : Modifier.Node() {
    override fun onAttach() {
        coroutineScope.launch {
            // The text's own nodes attach with this one; take their magnifier once they have.
            androidx.compose.runtime.withFrameNanos { }
            MagnifierSwap.install(this@LoupeNode) { loupe to lineHeightPx }
        }
    }
}

/** Finds Compose's MagnifierNode beside a node and swaps its platform factory for one driving the loupe. */
internal object MagnifierSwap {
    private val nodeClass = runCatching { Class.forName("androidx.compose.foundation.MagnifierNode") }.getOrNull()
    private val factoryClass = runCatching { Class.forName("androidx.compose.foundation.PlatformMagnifierFactory") }.getOrNull()
    private val magnifierClass = runCatching { Class.forName("androidx.compose.foundation.PlatformMagnifier") }.getOrNull()

    fun install(from: Modifier.Node, target: () -> Pair<LoupeState, () -> Float>) {
        val nc = nodeClass ?: return
        val fc = factoryClass ?: return
        val mc = magnifierClass ?: return
        val found = ArrayList<Any>()
        val seen = HashSet<Any>()
        search(from, nc, found, seen, 0)
        // The text's core lies in a layout node below the decorator's: walk its descendants' node chains.
        layoutNodeOf(from)?.let { root -> descendants(root, 0) { ln -> headOf(ln)?.let { search(it, nc, found, seen, 0) } } }
        if (found.isEmpty()) return
        val factory = java.lang.reflect.Proxy.newProxyInstance(fc.classLoader, arrayOf(fc)) { _, method, args ->
            when {
                method.name.startsWith("getCanUpdateZoom") -> true
                method.name.startsWith("create") -> magnifier(mc, target)
                method.name == "hashCode" -> System.identityHashCode(this)
                method.name == "equals" -> args?.get(0) === this
                method.name == "toString" -> "PrismLoupeFactory"
                else -> null
            }
        }
        val setter = nc.methods.firstOrNull { it.name.startsWith("setPlatformMagnifierFactory") } ?: return
        for (n in found) {
            val unused = runCatching { setter.invoke(n, factory) }
        }
    }

    private fun magnifier(mc: Class<*>, target: () -> Pair<LoupeState, () -> Float>): Any =
        java.lang.reflect.Proxy.newProxyInstance(mc.classLoader, arrayOf(mc)) { proxy, method, args ->
            val (loupe, lineHeight) = target()
            when {
                method.name.startsWith("getSize") -> {
                    val w = (loupeSizeDp.width * loupe.density).toLong()
                    val h = (loupeSizeDp.height * loupe.density).toLong()
                    (w shl 32) or (h and 0xffffffffL)
                }
                method.name.startsWith("update") && args != null && args.size >= 2 -> {
                    // update(sourceCenter, magnifierCenter, zoom): the source is where the finger drags the text.
                    val packed = args[0] as Long
                    val sx = java.lang.Float.intBitsToFloat((packed ushr 32).toInt())
                    val sy = java.lang.Float.intBitsToFloat((packed and 0xffffffffL).toInt())
                    if (!sx.isNaN() && !sy.isNaN()) {
                        // The caret's line about the source: 2 dp wide, the line's height tall.
                        val h = lineHeight()
                        loupe.update(Rect(sx - loupe.density, sy - h / 2, sx + loupe.density, sy + h / 2), sx)
                    }
                    null
                }
                method.name == "dismiss" -> { loupe.hide(); null }
                method.name == "updateContent" -> null
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "equals" -> args?.get(0) === proxy
                method.name == "toString" -> "PrismLoupe"
                else -> null
            }
        }

    private fun field(o: Any, name: String): Any? {
        var c: Class<*>? = o.javaClass
        while (c != null) {
            c.declaredFields.firstOrNull { it.name == name }?.let { it.isAccessible = true; return it.get(o) }
            c = c.superclass
        }
        return null
    }

    private fun layoutNodeOf(n: Modifier.Node): Any? = runCatching {
        val coordinator = field(n, "coordinator") ?: return null
        field(coordinator, "layoutNode")
    }.getOrNull()

    private fun headOf(layoutNode: Any): Any? = runCatching { field(field(layoutNode, "nodes") ?: return null, "head") }.getOrNull()

    private fun descendants(layoutNode: Any, depth: Int, visit: (Any) -> Unit) {
        if (depth > 12) return
        visit(layoutNode)
        val children = runCatching {
            layoutNode.javaClass.methods.firstOrNull { it.name.startsWith("getChildren") && it.parameterCount == 0 }?.invoke(layoutNode) as? List<*>
        }.getOrNull() ?: return
        for (c in children) if (c != null) descendants(c, depth + 1, visit)
    }

    /** Walks the node links (child, delegate, parent's delegates) near [n] for MagnifierNodes. */
    private fun search(n: Any, nc: Class<*>, out: MutableList<Any>, seen: MutableSet<Any>, depth: Int) {
        if (depth > 64 || !seen.add(n)) return
        if (nc.isInstance(n)) { out += n; return }
        var c: Class<*>? = n.javaClass
        while (c != null && c != Any::class.java) {
            for (f in c.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                if (!Modifier.Node::class.java.isAssignableFrom(f.type)) continue
                if (f.name == "parent") continue
                f.isAccessible = true
                val v = runCatching { f.get(n) }.getOrNull() ?: continue
                search(v, nc, out, seen, depth + 1)
            }
            c = c.superclass
        }
    }
}

@Suppress("unused") private fun unusedCoords(c: LayoutCoordinates) = c.size
