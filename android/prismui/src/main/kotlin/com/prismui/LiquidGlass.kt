package com.prismui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.IntSize
import com.prismui.animation.Curves
import com.prismui.animation.animateTween
import com.prismui.foundation.BoxShadow
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.drawBoxShadows
import com.prismui.foundation.roundedSuperellipsePath
import com.prismui.navigation.LocalRoute
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val GLOW_IN = 120L
private const val GLOW_OUT = 360L
private const val GLOW_SPREAD = 3f
private const val HAIRLINE_WIDTH = 0.67f
private const val RIM_REACH = 10f
private const val CORNER_GAP = 0.03f
private const val SHINE_SLOTS = 12
private const val GOO_PILLS = 6
private const val UNSEEN_LIFT = 1f / 255f

private class ShineAround(val along: Float, val down: Float, val lit: Float)
private class ShineBand(val depth: Float, val width: Float, val lit: Float)

private val shineAround = listOf(
    ShineAround(1.53f, 0f, 0.68f), ShineAround(1f, 0f, 0.48f), ShineAround(0.3f, 0.3f, 0.38f),
    ShineAround(0f, 1f, 0.17f), ShineAround(0f, 1.5f, 0.07f), ShineAround(0f, 2f, 0.03f),
)
private val shineBands = listOf(
    ShineBand(0f, 1f / 3, 1f), ShineBand(1f / 3, 1f / 3, 0.7f), ShineBand(2f / 3, 1f / 3, 0.47f),
    ShineBand(1f, 2f / 3, 0.18f), ShineBand(5f / 3, 2f / 3, 0.12f), ShineBand(7f / 3, 2f / 3, 0.085f),
    ShineBand(3f, 2f / 3, 0.065f), ShineBand(11f / 3, 2f / 3, 0.045f), ShineBand(13f / 3, 2f / 3, 0.035f),
)
private val noShine = FloatArray(2 * (6 + 2) + 2 * SHINE_SLOTS)
private val noGoo = FloatArray(10 * GOO_PILLS + 8)

/** Lengths are dp. The shader shrinks [bevel] and [refraction] to fit a pane too small for them. */
@Immutable
data class LiquidGlassStyle(
    val tint: Color,
    val contrast: Float = 0f,
    val blur: Float = 2.5f,
    val haze: Float = 0f,
    val hazeBlur: Float = 0f,
    val refraction: Float = 60f,
    val bevel: Float = 20f,
    val saturation: Float = 1.5f,
    val brightness: Float = 1f,
    val rim: Float = 0.6f,
    val rimWidth: Float = 1.3f,
    val rimTail: Float = 0f,
    val rimFocus: Float = 0f,
    val rimAdded: Float = 0f,
    val endShade: Float = 0f,
    val dispersion: Float = 0f,
    /** The opaque color under a pane that reads content drawn alone: where [dispersion] reaches past that content, the channels it left show this. */
    val ground: Color = Color(0xFF000000),
    val rimBlur: Float = 0f,
    val hairline: Float = 0f,
    val hairlineSide: Float? = null,
) {
    internal val hairlineSideOrLine get() = hairlineSide ?: hairline

    /** Eases in from bare air, as glass materializes by bending, not fading. */
    fun scale(t: Float): LiquidGlassStyle {
        val a = t.coerceIn(0f, 1f)
        return copy(
            tint = tint.copy(alpha = tint.alpha * a), contrast = contrast * a, blur = blur * a, haze = haze * a,
            refraction = refraction * a, saturation = 1 + (saturation - 1) * a, brightness = 1 + (brightness - 1) * a,
            rim = rim * a, endShade = endShade * a, dispersion = dispersion * a, rimBlur = rimBlur * a,
            hairline = hairline * a, hairlineSide = hairlineSide?.let { it * a },
        )
    }

    /** The standard tier's: no colors parted, and a haze for the whole frost. */
    internal val standard: LiquidGlassStyle
        get() = if (haze == 0f && dispersion == 0f) this
        else copy(blur = if (haze > 0) hazeBlur else blur, haze = 0f, hazeBlur = 0f, dispersion = 0f)

    companion object {
        fun regular(cs: ColorScheme): LiquidGlassStyle = if (cs.brightness == Brightness.Dark) LiquidGlassStyle(
            tint = darkGlassTint(cs).copy(alpha = 0.62f), contrast = -0.4f, saturation = 2.84f, rim = 0.28f,
            rimWidth = 1.2f, rimTail = 0.17f, rimFocus = 1f, rimAdded = 0.38f, hairlineSide = 0.75f,
        ) else LiquidGlassStyle(
            tint = Color(0x8AFDFDFD), contrast = 0.4f, saturation = 2.08f, rim = 0.28f, rimWidth = 1.2f,
            rimTail = 0.17f, rimFocus = 1f, rimAdded = 0.38f, hairline = 0.25f, hairlineSide = 0.75f,
        )

        fun pill(cs: ColorScheme): LiquidGlassStyle = if (cs.brightness == Brightness.Dark) LiquidGlassStyle(
            tint = darkGlassTint(cs).copy(alpha = 0.48f), contrast = -0.4f, blur = 0f, haze = 0.72f,
            hazeBlur = 15.6f, saturation = 1.925f, rim = 0.35f,
        ) else LiquidGlassStyle(
            tint = Color(0x93F4F4F4), contrast = 0.4f, blur = 0f, haze = 0.72f, hazeBlur = 15.6f,
            saturation = 2.1f, hairline = 0.35f,
        )

        /** iOS 27's notification banner. */
        fun banner(cs: ColorScheme, fill: Color? = null): LiquidGlassStyle {
            val dark = cs.brightness == Brightness.Dark
            val r = regular(cs)
            return LiquidGlassStyle(
                tint = fill?.copy(alpha = BANNER_FILL_ALPHA)
                    ?: (if (dark) cs.surfaceContainer.shiftTone(DARK_BANNER_TINT_OVER_CARD).copy(alpha = 0.42f) else Color(0x86F9F9F9)),
                blur = 0f, haze = 0.72f, hazeBlur = 15.6f, saturation = if (dark) 1.925f else 2.1f,
                rim = r.rim, rimWidth = r.rimWidth, rimTail = r.rimTail, rimFocus = r.rimFocus, rimAdded = r.rimAdded,
                hairline = r.hairline, hairlineSide = r.hairlineSide,
            )
        }

        /** Thicker than [regular], for rows that read over anything; it takes its rim from a [LiquidGlassRim]. */
        fun menu(cs: ColorScheme): LiquidGlassStyle = if (cs.brightness == Brightness.Dark) LiquidGlassStyle(
            tint = darkGlassTint(cs).copy(alpha = 0.63f), contrast = -0.53f, blur = 12f, saturation = 1.75f,
            brightness = 1.8f, rim = 0f,
        ) else LiquidGlassStyle(
            tint = cs.surfaceBright.copy(alpha = 0.55f), blur = 12f, saturation = 2f, brightness = 1.1f, rim = 0f,
        )

        /** iOS 27's edit menu, far clearer than a menu card. */
        fun editMenu(cs: ColorScheme): LiquidGlassStyle = if (cs.brightness == Brightness.Dark) LiquidGlassStyle(
            tint = Color(0x85454545), contrast = -0.33f, blur = 0f, haze = 0.71f, hazeBlur = 15.6f, saturation = 1.8f,
            brightness = 1.55f, rim = 0.28f, rimWidth = 1.2f, rimTail = 0.17f, rimFocus = 1f, rimAdded = 0.38f, hairlineSide = 0.75f,
        ) else LiquidGlassStyle(
            tint = Color(0x85FFFFFF), blur = 0f, haze = 0.71f, hazeBlur = 15.6f, saturation = 1.97f, brightness = 0.98f,
            rim = 0.28f, rimWidth = 1.2f, rimTail = 0.17f, rimFocus = 1f, rimAdded = 0.38f, hairline = 0.25f, hairlineSide = 0.75f,
        )

        fun alert(cs: ColorScheme) = menu(cs).copy(blur = 16f)

        fun tinted(cs: ColorScheme, color: Color): LiquidGlassStyle {
            val dark = cs.brightness == Brightness.Dark
            return LiquidGlassStyle(
                tint = color.copy(alpha = 0.82f), saturation = 1.2f, rim = if (dark) 0.14f else 0.2f, rimWidth = 1.2f,
                rimTail = 0.17f, rimFocus = 1f, rimAdded = 0.38f, hairline = if (dark) 0f else 0.34f,
                hairlineSide = if (dark) 0.73f else 0.5f,
            )
        }

        fun lens(cs: ColorScheme): LiquidGlassStyle {
            val dark = cs.brightness == Brightness.Dark
            return LiquidGlassStyle(
                tint = Color.Transparent, blur = 0f, refraction = -4.3f, bevel = 5.5f, saturation = 1f,
                brightness = if (dark) 1.33f else 1f, rim = if (dark) 0.3f else 0.6f, rimWidth = 1.1f, endShade = 0.045f,
                dispersion = 6.5f, rimBlur = 1.5f, hairline = 0.42f,
            )
        }

        fun lensContent(cs: ColorScheme): LiquidGlassStyle {
            val dark = cs.brightness == Brightness.Dark
            return LiquidGlassStyle(
                tint = Color.Transparent, blur = 0f, refraction = 14f, bevel = 11.2f, saturation = 1f,
                brightness = if (dark) 1.33f else 1f, rim = 0f, dispersion = 3.6f, rimBlur = 2.5f,
            )
        }

        fun lerp(a: LiquidGlassStyle, b: LiquidGlassStyle, t: Float): LiquidGlassStyle {
            fun l(x: Float, y: Float) = x + (y - x) * t
            return LiquidGlassStyle(
                tint = androidx.compose.ui.graphics.lerp(a.tint, b.tint, t), contrast = l(a.contrast, b.contrast),
                blur = l(a.blur, b.blur), haze = l(a.haze, b.haze), hazeBlur = l(a.hazeBlur, b.hazeBlur),
                refraction = l(a.refraction, b.refraction), bevel = l(a.bevel, b.bevel),
                saturation = l(a.saturation, b.saturation), brightness = l(a.brightness, b.brightness),
                rim = l(a.rim, b.rim), rimWidth = l(a.rimWidth, b.rimWidth), rimTail = l(a.rimTail, b.rimTail),
                rimFocus = l(a.rimFocus, b.rimFocus), rimAdded = l(a.rimAdded, b.rimAdded),
                endShade = l(a.endShade, b.endShade), dispersion = l(a.dispersion, b.dispersion),
                ground = androidx.compose.ui.graphics.lerp(a.ground, b.ground, t),
                rimBlur = l(a.rimBlur, b.rimBlur), hairline = l(a.hairline, b.hairline),
                hairlineSide = l(a.hairlineSideOrLine, b.hairlineSideOrLine),
            )
        }
    }
}

private const val DARK_GLASS_TINT_OVER_CARD = 7.0
private const val DARK_BANNER_TINT_OVER_CARD = 18.0
private const val BANNER_FILL_ALPHA = 0.8f

private fun darkGlassTint(cs: ColorScheme): Color = cs.surfaceContainer.shiftTone(DARK_GLASS_TINT_OVER_CARD)

/** An iOS 27 menu's or alert's shadow: one wide drop, glass or not. */
fun menuShadowsOf(cs: ColorScheme, depth: Float = 1f): List<BoxShadow> {
    val strength = if (cs.brightness == Brightness.Dark) 1.5f else 1f
    return listOf(BoxShadow(cs.shadow.copy(alpha = 0.118f * strength * depth), Offset(0f, 8f), 29f))
}

fun glassFillOf(cs: ColorScheme): Color =
    (if (cs.brightness == Brightness.Dark) Color.White else Color.Black).copy(alpha = 0.13f)

/** iOS 27's rim around a menu's or an alert's glass. */
@Immutable
data class LiquidGlassRim(val side: Float, val corner: Float, val flat: Float, val shine: Float) {
    fun scale(t: Float): LiquidGlassRim {
        val a = t.coerceIn(0f, 1f)
        return LiquidGlassRim(side * a, corner * a, flat * a, shine * a)
    }

    /** The line, outside the pane; the pane given this rim draws the highlight. rect px, radius dp. */
    fun DrawScope.paintLine(rect: Rect, radius: Float) {
        if (rect.isEmpty) return
        val d = density
        val round = roundOf(rect.size / d, radius) * d
        val across = min(round / rect.width, 0.4f)
        fun dark(a: Float) = Color.Black.copy(alpha = a)
        val w = HAIRLINE_WIDTH * d
        val shape = roundedSuperellipsePath(rect.inflate(w / 2), CornerRadii.all(round + w / 2))
        drawPath(
            shape,
            Brush.horizontalGradient(
                0f to dark(side), across / 4 to dark(corner), across to dark(flat),
                1 - across to dark(flat), 1 - across / 4 to dark(corner), 1f to dark(side),
                startX = rect.left, endX = rect.right,
            ),
            style = Stroke(w),
        )
    }

    internal fun uniforms(sizeDp: Size, radius: Float): FloatArray {
        val turns = turns(sizeDp, roundOf(sizeDp, radius))
        val ends = shineBands.map { it.depth + it.width }
        val out = ArrayList<Float>()
        turns.forEach { out += it.first }
        turns.forEach { out += shine * it.second }
        for (i in 0 until SHINE_SLOTS) out += ends[min(i, ends.size - 1)]
        for (i in 0 until SHINE_SLOTS) out += if (i < shineBands.size) shineBands[i].lit else 0f
        return out.toFloatArray()
    }

    companion object {
        fun alert(cs: ColorScheme) = if (cs.brightness == Brightness.Dark) LiquidGlassRim(0.75f, 0.1f, 0.03f, 0.22f)
        else LiquidGlassRim(0.35f, 0.22f, 0.12f, 0.16f)

        fun menu(cs: ColorScheme) = if (cs.brightness == Brightness.Dark) LiquidGlassRim(0.27f, 0.1f, 0.02f, 0.22f)
        else LiquidGlassRim(0.25f, 0.15f, 0.09f, 0.16f)

        internal fun roundOf(size: Size, radius: Float) = min(max(0f, radius), size.minDimension / 2)

        private fun turns(size: Size, round: Float): List<Pair<Float, Float>> {
            val hw = size.width / 2
            val hh = size.height / 2
            val turns = ArrayList<Pair<Float, Float>>()
            turns += 0f to 1f
            for (s in shineAround) {
                val turn = atan2(hw - min(s.along * round, hw), hh - min(s.down * round, hh))
                turns += max(turns.last().first, turn) to s.lit
            }
            turns += (PI / 2).toFloat() to 0f
            return turns
        }
    }
}

/** Light a press casts on a pane, in its dp: [strength] at [center], falling off over [reach] to [wash] of it. */
@Immutable
data class LiquidGlassGlow(val center: Offset, val reach: Float, val strength: Float, val wash: Float = 0f) {
    companion object {
        val None = LiquidGlassGlow(Offset.Zero, 1f, 0f)
    }
}

/** What a pane is shaped as. */
sealed class LiquidGlassShape {
    /** A rounded rectangle (dp), no corner rounder than half the pane's short side. */
    data class Corners(val radii: CornerRadii) : LiquidGlassShape()

    /** GooSurface's pills (dp, pane-local), each blending into the one before; [path] px. */
    class Goo(val path: Path, val pills: List<Rect>, val blends: List<Float>, val firstRadius: Float? = null) : LiquidGlassShape()
}

// ---------------------------------------------------------------------------
// Backdrops: what lies behind the panes.
// ---------------------------------------------------------------------------

/**
 * A recorded stretch of the app panes may stand over, ordered by [order].
 * The panes within it are lifted out of it: each is recorded on a layer of
 * its own and drawn over what the source holds, in the order they came, so a
 * pane reads all that is painted before it and never itself.
 */
@Stable
class GlassBackdropSource internal constructor(val order: List<Int>, val layer: GraphicsLayer) {
    var coordinates: LayoutCoordinates? = null
    var visible: () -> Boolean = { true }
    /** Painted under the recorded content, for a surface drawn outside it. */
    var underlay: Color = Color.Transparent
    /** A modal barrier's scrim under what it holds; a pane on this source takes it from its shader instead. */
    var veil: () -> Color? = { null }
    internal val panes = ArrayList<GlassPaneEntry>()

    /** Bumped as a pane within moves, comes or goes, so this redraws where it lifts them to. */
    internal var moves by mutableIntStateOf(0)
}

/** A pane lifted onto its source: its node's drawing, and where that node lies. */
internal class GlassPaneEntry(val layer: GraphicsLayer) {
    var coordinates: LayoutCoordinates? = null
    var lastPlacement = FloatArray(0)
    var alpha: () -> Float = { 1f }
    var lastMatrix: Matrix? = null
}

/** The sources panes read; one per [LiquidGlassHost]. */
@Stable
class GlassBackdrops {
    internal val sources = ArrayList<GlassBackdropSource>()

    /** Bumped as a source comes or goes, so the panes over it redraw. */
    internal var revision by mutableIntStateOf(0)
}

val LocalGlassBackdrops = compositionLocalOf<GlassBackdrops?> { null }

/** The nearest source above: what a pane here is lifted onto and reads. */
internal val LocalGlassSource = compositionLocalOf<GlassBackdropSource?> { null }

/** Where content lies in the stack of backdrops: a route's index, then its parts. */
val LocalGlassOrder = compositionLocalOf { emptyList<Int>() }

/** Whether content here is already lifted with a pane above it, so a pane within stays in that one's layer. */
val LocalInLiftedPane = compositionLocalOf { false }

/** How opaque panes here are drawn: a [LiquidGlassFade]'s, which their lifting would otherwise escape. */
internal val LocalGlassAlpha = compositionLocalOf<() -> Float> { { 1f } }

/** Nests [content] at [part] in the glass order. */
@Composable
fun GlassOrder(part: Int, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalGlassOrder provides LocalGlassOrder.current + part, content = content)

private fun compareOrder(a: List<Int>, b: List<Int>): Int {
    for (i in 0 until min(a.size, b.size)) if (a[i] != b[i]) return a[i].compareTo(b[i])
    return a.size.compareTo(b.size)
}

private fun isPrefix(prefix: List<Int>, of: List<Int>) = prefix.size <= of.size && of.subList(0, prefix.size) == prefix

/**
 * Records what [content] holds as a backdrop, at the glass order it is in:
 * it hands [content] the modifier for the node that holds it.
 */
@Composable
fun GlassBackdrop(
    underlay: Color = Color.Transparent,
    visible: () -> Boolean = { true },
    veil: () -> Color? = { null },
    content: @Composable (Modifier) -> Unit,
) {
    val backdrops = LocalGlassBackdrops.current
    if (backdrops == null) { content(Modifier); return }
    val order = LocalGlassOrder.current
    val layer = rememberGraphicsLayer()
    val source = remember(backdrops, layer, order) { GlassBackdropSource(order, layer) }
    source.visible = visible
    source.underlay = underlay
    source.veil = veil
    DisposableEffect(source) {
        backdrops.sources += source
        backdrops.revision++
        onDispose { backdrops.sources -= source; backdrops.revision++ }
    }
    val modifier = Modifier
        .onGloballyPositioned { source.coordinates = it }
        .drawWithContent {
            source.veil()?.let { drawRect(it) }
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
            drawLiftedPanes(source)
        }
    CompositionLocalProvider(LocalGlassSource provides source) { content(modifier) }
}

/** Draws [source]'s panes where their nodes lie, clipped as those nodes are. */
private fun DrawScope.drawLiftedPanes(source: GlassBackdropSource) {
    @Suppress("UNUSED_VARIABLE") val moves = source.moves
    val at = source.coordinates ?: return
    if (!at.isAttached) return
    for (e in source.panes) {
        val c = e.coordinates ?: continue
        if (!c.isAttached) continue
        val alpha = e.alpha().coerceIn(0f, 1f)
        if (alpha <= 0f) continue
        val m = Matrix()
        at.transformFrom(c, m)
        e.lastMatrix = m
        val clipped = at.localBoundingBoxOf(c, clipBounds = true)
        val whole = at.localBoundingBoxOf(c, clipBounds = false)
        if (clipped.isEmpty) continue
        e.layer.alpha = alpha
        val draw: DrawScope.() -> Unit = { withTransform({ transform(m) }) { drawLayer(e.layer) } }
        // A pane a scroll view clips is cut where its node is; one it does not keeps its shadows.
        if (clipped != whole) clipRect(clipped.left, clipped.top, clipped.right, clipped.bottom) { draw() }
        else draw()
    }
}

/** The sources before [order] a pane on it reads, bottom first: not those holding it, nor inside one read. */
private fun GlassBackdrops.behind(order: List<Int>): List<GlassBackdropSource> {
    val candidates = sources.filter {
        it.coordinates?.isAttached == true && it.visible() &&
            !isPrefix(it.order, order) && compareOrder(it.order, order) < 0
    }
    return candidates
        .filter { c -> candidates.none { o -> o !== c && o.order.size < c.order.size && isPrefix(o.order, c.order) } }
        .sortedWith { a, b -> compareOrder(a.order, b.order) }
}

// ---------------------------------------------------------------------------
// The pane.
// ---------------------------------------------------------------------------

private val shaderSupported = Build.VERSION.SDK_INT >= 33

/** One pane's capture and its passes, kept across frames. */
@Stable
class LiquidGlassPaneState internal constructor(
    internal val capture: GraphicsLayer,
    internal val pass: GraphicsLayer,
    internal val hazePass: GraphicsLayer,
) {
    internal var coordinates: LayoutCoordinates? = null
    internal var lastPosition = Offset.Unspecified
    internal var source: GlassBackdropSource? = null
    internal var entry: GlassPaneEntry? = null
    internal var nested = false

    /** Draws the glass last drawn, where it was drawn, for a pane over this one to read. */
    var replay: (DrawScope.() -> Unit)? = null
        internal set
    internal var moves by mutableIntStateOf(0)
    internal val shader: RuntimeShader? = if (shaderSupported) runCatching { RuntimeShader(LIQUID_GLASS_AGSL) }.getOrNull() else null
    internal val hazeShader: RuntimeShader? = if (shaderSupported) runCatching { RuntimeShader(LIQUID_GLASS_AGSL) }.getOrNull() else null
}

@Composable
fun rememberLiquidGlassPane(): LiquidGlassPaneState {
    val a = rememberGraphicsLayer()
    val b = rememberGraphicsLayer()
    val c = rememberGraphicsLayer()
    return remember(a, b, c) { LiquidGlassPaneState(a, b, c) }
}

/**
 * Lifts the node it is on, with all it draws, onto the nearest backdrop, which
 * draws it over what it holds; [states] are the panes the node draws, which
 * read that backdrop. Without glass it leaves the node as it is.
 */
@Composable
fun Modifier.liquidGlassPane(vararg states: LiquidGlassPaneState): Modifier {
    val source = LocalGlassSource.current ?: return this.onGloballyPositioned { c -> states.forEach { it.coordinates = c } }
    if (LocalInLiftedPane.current) {
        // Already over its source in a lifted pane's layer: it reads the source as that one does.
        states.forEach { it.source = source; it.entry = null; it.nested = true }
        return this.onGloballyPositioned { c ->
            states.forEach {
                it.coordinates = c
                val at = c.positionInRoot()
                if (at != it.lastPosition) { it.lastPosition = at; it.moves++ }
            }
        }
    }
    val layer = rememberGraphicsLayer()
    val entry = remember(source, layer) { GlassPaneEntry(layer) }
    entry.alpha = LocalGlassAlpha.current
    states.forEach { it.source = source; it.entry = entry; it.nested = false }
    DisposableEffect(entry) {
        source.panes += entry
        source.moves++
        onDispose { source.panes -= entry; source.moves++ }
    }
    return this
        .onGloballyPositioned { c ->
            entry.coordinates = c
            states.forEach { it.coordinates = c }
            // The source redraws it where it now lies, and the panes read what is now behind.
            val m = Matrix()
            source.coordinates?.takeIf { it.isAttached }?.transformFrom(c, m)
            if (!m.values.contentEquals(entry.lastPlacement)) {
                entry.lastPlacement = m.values.copyOf()
                source.moves++
                states.forEach { it.moves++ }
            }
        }
        .drawWithContent { layer.record { this@drawWithContent.drawContent() } }
}

/** What the pane needs from its composition to draw. */
@Immutable
class GlassContext internal constructor(
    internal val backdrops: GlassBackdrops?,
    internal val order: List<Int>,
    internal val quality: LiquidGlassQuality,
    internal val veil: () -> Color?,
)

@Composable
fun rememberGlassContext(): GlassContext {
    val backdrops = LocalGlassBackdrops.current
    val order = LocalGlassOrder.current
    val quality = LocalLiquidGlass.current.quality
    val route = LocalRoute.current
    return remember(backdrops, order, quality, route) {
        // An even scrim over what the pane reads: its own route's barrier, which lies under it.
        GlassContext(backdrops, order, quality) { null }
    }
}

/**
 * Draws a pane of glass over [rect] (px, local), shaped by [shape], from what
 * lies behind it, with [shadows] outside it only.
 */
fun DrawScope.drawLiquidGlass(
    state: LiquidGlassPaneState,
    context: GlassContext,
    rect: Rect,
    shape: LiquidGlassShape,
    style: LiquidGlassStyle,
    shadows: List<BoxShadow> = emptyList(),
    glow: LiquidGlassGlow = LiquidGlassGlow.None,
    rim: LiquidGlassRim? = null,
    under: (DrawScope.() -> Unit)? = null,
    isolated: Boolean = false,
    opacity: Float = 1f,
    /** Whether the pane keeps a capture as it moves, as Flutter's held panes do: its shadows lie over the capture, not in it. */
    hold: Boolean = false,
) {
    state.replay = null
    if (rect.isEmpty) return
    val d = density
    @Suppress("UNUSED_VARIABLE") val revision = context.backdrops?.revision
    @Suppress("UNUSED_VARIABLE") val moves = state.moves
    val used = if (context.quality == LiquidGlassQuality.Standard) style.standard else style
    val sizeDp = Size(rect.width / d, rect.height / d)
    // The pane's outline, in px.
    val corners: CornerRadii
    val outline: Path
    var shadowDraw: DrawScope.() -> Unit = {}
    when (shape) {
        is LiquidGlassShape.Corners -> {
            val limit = sizeDp.minDimension / 2
            corners = CornerRadii.only(
                min(shape.radii.topLeft.x, limit), min(shape.radii.topRight.x, limit),
                min(shape.radii.bottomRight.x, limit), min(shape.radii.bottomLeft.x, limit),
            )
            outline = roundedSuperellipsePath(rect, corners.scaled(d))
            if (shadows.isNotEmpty()) {
                val outside = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(rect.inflate(shadows.maxOf { it.offset.getDistance() + it.spreadRadius + it.blurRadius * 2 } * d))
                    addPath(outline)
                }
                shadowDraw = { clipPath(outside) { drawBoxShadows(com.prismui.foundation.RoundedSuperellipseBorder(corners), rect, shadows, d) } }
                shadowDraw.invoke(this)
            }
        }
        is LiquidGlassShape.Goo -> { corners = CornerRadii.ZERO; outline = Path().apply { addPath(shape.path, rect.topLeft) } }
    }

    val shader = state.shader
    val bend = max(0f, -used.refraction) + used.dispersion
    val margin = ceil((3 * (used.blur + used.rimBlur + used.hazeBlur) + bend + 2) * d)
    val region = Rect(rect.left - margin, rect.top - margin, rect.right + margin, rect.bottom + margin)
    val regionSize = IntSize(region.width.roundToInt(), region.height.roundToInt())
    // A pane that holds no capture paints its shadows first, so they lie behind it too.
    val behind: (DrawScope.() -> Unit)? = if (hold || shadows.isEmpty()) under else ({ under?.invoke(this); shadowDraw() })
    recordBackdrop(state, context, region, regionSize, behind, isolated)

    val veil = state.source?.veil?.invoke() ?: context.veil() ?: Color.Transparent
    val clampedOpacity = opacity.coerceIn(0f, 1f)
    if (shader == null) {
        // Without the shader the pane frosts but does not bend.
        drawFrostFallback(state, region, regionSize, outline, used, veil, corners, rect, rim, clampedOpacity)
        return
    }
    val passes = if (used.haze > 0f) listOf(used.copy(haze = 0f) to 1f, used.copy(blur = used.hazeBlur, haze = 0f) to used.haze)
    else listOf(used to 1f)
    passes.forEachIndexed { i, (pass, alpha) ->
        val layer = if (i == 0) state.pass else state.hazePass
        val sh = (if (i == 0) state.shader else state.hazeShader) ?: return@forEachIndexed
        setUniforms(sh, state, rect, region, regionSize, shape, corners, pass, glow, rim, veil, d)
        val blurPx = pass.blur * d
        val effect = RenderEffect.createRuntimeShaderEffect(sh, "uTexture").let { glass ->
            if (blurPx > 0.5f) {
                val radius = (blurPx - 0.5f) / 0.57735f
                RenderEffect.createChainEffect(glass, RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
            } else glass
        }
        layer.renderEffect = effect.asComposeRenderEffect()
        layer.record(regionSize) { drawLayer(state.capture) }
        clipPath(outline) {
            translate(region.left, region.top) {
                layer.alpha = alpha * clampedOpacity
                drawLayer(layer)
            }
        }
    }
    if (rim != null && clampedOpacity > 0f) {
        // The rim's line lies outside the pane, over the backdrop.
        with(if (clampedOpacity < 1f) rim.scale(clampedOpacity) else rim) { paintLine(rect, corners.topLeft.x) }
    }
    val hazed = passes.size > 1
    state.replay = {
        clipPath(outline) {
            translate(region.left, region.top) {
                drawLayer(state.pass)
                if (hazed) drawLayer(state.hazePass)
            }
        }
    }
}

/** Records into [state]'s capture what lies behind the pane over [region] (pane-local px). */
private fun DrawScope.recordBackdrop(
    state: LiquidGlassPaneState,
    context: GlassContext,
    region: Rect,
    size: IntSize,
    under: (DrawScope.() -> Unit)?,
    isolated: Boolean,
) {
    val pane = state.coordinates
    val own = state.source
    val sources = if (pane?.isAttached == true && !isolated) {
        val below = context.backdrops?.behind(own?.order ?: context.order).orEmpty()
        if (own != null) below + own else below
    } else emptyList()
    state.capture.record(size) {
        translate(-region.left, -region.top) {
            for (s in sources) {
                val c = s.coordinates ?: continue
                if (!c.isAttached) continue
                val m = Matrix()
                pane!!.transformFrom(c, m)
                withTransform({ transform(m) }) {
                    if (s.underlay.alpha > 0f) drawRect(s.underlay, size = c.size.toSize())
                    if (s !== own) s.veil()?.let { drawRect(it, size = c.size.toSize()) }
                    drawLayer(s.layer)
                    if (s === own && !state.nested) {
                        // The panes lifted onto it before this one, as they are drawn.
                        for (e in s.panes) {
                            if (e === state.entry) break
                            val em = e.lastMatrix ?: continue
                            if (e.coordinates?.isAttached != true) continue
                            withTransform({ transform(em) }) { drawLayer(e.layer) }
                        }
                    }
                }
            }
            under?.invoke(this)
        }
    }
}

private fun DrawScope.drawFrostFallback(
    state: LiquidGlassPaneState,
    region: Rect,
    size: IntSize,
    outline: Path,
    style: LiquidGlassStyle,
    veil: Color,
    corners: CornerRadii,
    rect: Rect,
    rim: LiquidGlassRim?,
    opacity: Float = 1f,
) {
    if (opacity <= 0f) return
    val d = density
    val blur = max(style.blur, style.hazeBlur * style.haze) * d
    if (Build.VERSION.SDK_INT >= 31 && blur > 0.5f) {
        val r = (blur - 0.5f) / 0.57735f
        state.pass.renderEffect = RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP).asComposeRenderEffect()
    }
    state.pass.colorFilter = ColorFilter.colorMatrix(ColorMatrix(optics(style.saturation, style.brightness)))
    state.pass.alpha = opacity
    state.pass.record(size) { drawLayer(state.capture) }
    clipPath(outline) {
        translate(region.left, region.top) { drawLayer(state.pass) }
        if (veil.alpha > 0f) drawRect(veil.copy(alpha = veil.alpha * opacity))
        drawPath(outline, style.tint.copy(alpha = style.tint.alpha * opacity))
        val rimAlpha = style.rim * opacity
        drawPath(
            outline,
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = rimAlpha), Color.White.copy(alpha = rimAlpha * 0.15f), Color.White.copy(alpha = rimAlpha * 0.5f)),
                start = rect.topLeft, end = rect.bottomRight,
            ),
            style = Stroke(style.rimWidth * 2 * d),
        )
    }
    if (rim != null) with(if (opacity < 1f) rim.scale(opacity) else rim) { paintLine(rect, corners.topLeft.x) }
}

private fun setUniforms(
    sh: RuntimeShader,
    state: LiquidGlassPaneState,
    rect: Rect,
    region: Rect,
    regionSize: IntSize,
    shape: LiquidGlassShape,
    corners: CornerRadii,
    style: LiquidGlassStyle,
    glow: LiquidGlassGlow,
    rim: LiquidGlassRim?,
    veil: Color,
    d: Float,
) {
    val w = rect.width / d
    val h = rect.height / d
    // Layer pixels to pane dp: the region starts margin px before the pane.
    val ox = (region.left - rect.left) / d
    val oy = (region.top - rect.top) / d
    sh.setFloatUniform("uSize", regionSize.width.toFloat(), regionSize.height.toFloat())
    sh.setFloatUniform("uFrame", ox, oy, 1 / d, 1 / d)
    sh.setFloatUniform("uSample", ox, oy, 1 / d, 1 / d)
    sh.setFloatUniform("uClamp", 0.5f, 0.5f, regionSize.width - 0.5f, regionSize.height - 0.5f)
    sh.setFloatUniform("uTexels", 1 / d, if (style.blur * d > 0.5f) style.blur * d else 0f)
    sh.setFloatUniform("uVeil", veil.red, veil.green, veil.blue, veil.alpha)
    sh.setFloatUniform("uShape", w, h, style.bevel, style.blur)
    sh.setFloatUniform("uCorners", corners.topLeft.x, corners.topRight.x, corners.bottomRight.x, corners.bottomLeft.x)
    sh.setFloatUniform("uCurves", liquidGlassCornerCurves(Size(w, h), corners))
    sh.setFloatUniform("uOptics", style.refraction, style.saturation, style.brightness)
    sh.setFloatUniform("uTint", style.tint.red, style.tint.green, style.tint.blue, style.tint.alpha)
    sh.setFloatUniform("uLight", style.rim, style.rimWidth, style.endShade)
    sh.setFloatUniform("uGlow", glow.center.x, glow.center.y, glow.strength, style.contrast)
    sh.setFloatUniform("uGlowSpread", glow.reach, glow.wash)
    sh.setFloatUniform("uEdge", style.hairline, style.dispersion, style.rimBlur)
    sh.setFloatUniform("uGround", style.ground.red, style.ground.green, style.ground.blue)
    sh.setFloatUniform("uRim", style.rimTail, style.rimFocus, style.rimAdded, style.hairlineSideOrLine)
    val outlined = when (shape) { is LiquidGlassShape.Corners -> 0f; is LiquidGlassShape.Goo -> 1f }
    sh.setFloatUniform("uOutlined", outlined)
    val shine = rim?.uniforms(Size(w, h), corners.topLeft.x) ?: noShine
    sh.setFloatUniform("uShineTurns", shine.copyOfRange(0, 8))
    sh.setFloatUniform("uShineLit", shine.copyOfRange(8, 16))
    sh.setFloatUniform("uShineEnds", shine.copyOfRange(16, 28))
    sh.setFloatUniform("uShineShares", shine.copyOfRange(28, 40))
    val goo = if (shape is LiquidGlassShape.Goo) gooUniforms(shape) else noGoo
    sh.setFloatUniform("uPills", goo.copyOfRange(0, 24))
    sh.setFloatUniform("uGoo", goo.copyOfRange(24, 32))
    sh.setFloatUniform("uPillCurves", goo.copyOfRange(32, 56))
    sh.setFloatUniform("uPillCenters", goo.copyOfRange(56, 68))
    val inner = innerOf(shape, corners, Size(w, h), style, rim != null)
    sh.setFloatUniform("uInner", inner.left, inner.top, inner.right, inner.bottom)
}

private fun innerOf(shape: LiquidGlassShape, corners: CornerRadii, size: Size, style: LiquidGlassStyle, shine: Boolean): Rect {
    val (bounds, radius) = when (shape) {
        is LiquidGlassShape.Corners -> Rect(Offset.Zero, size) to maxOf(corners.topLeft.x, corners.topRight.x, corners.bottomRight.x, corners.bottomLeft.x)
        is LiquidGlassShape.Goo -> {
            val first = shape.pills.firstOrNull() ?: return Rect.Zero
            val round = first.minDimension / 2
            val r = shape.firstRadius ?: 0f
            first to (if (r > 0) min(r, round) else round)
        }
    }
    return liquidGlassInner(bounds, radius, size, style, shine)
}

/** Where the shader skips the rim of a pane; nowhere in a lens or a shaded end. */
internal fun liquidGlassInner(inscribed: Rect, radius: Float, size: Size, style: LiquidGlassStyle, shine: Boolean): Rect {
    if (style.refraction < 0 || style.endShade != 0f) return Rect.Zero
    val halfMinor = size.minDimension / 2
    var rimReach = max(RIM_REACH, HAIRLINE_WIDTH + style.rimWidth)
    if (shine) rimReach = max(rimReach, shineBands.last().depth + shineBands.last().width)
    val shaderBevel = min(style.bevel, halfMinor / 2)
    val depth = max(shaderBevel, rimReach + CORNER_GAP * halfMinor) + 0.01f
    val withinArc = max(radius - depth, 0f) * (1 - sqrt(0.5f))
    val inner = inscribed.deflate(depth + withinArc)
    return if (inner.width <= 0 || inner.height <= 0) Rect.Zero else inner
}

private fun gooUniforms(g: LiquidGlassShape.Goo): FloatArray {
    val pills = g.pills
    val octants = List(GOO_PILLS) { i -> if (i < pills.size) superellipseOctant(pills[i].maxDimension / 2, pills[i].minDimension / 2) else Octant.None }
    val out = ArrayList<Float>()
    for (i in 0 until GOO_PILLS) {
        if (i < pills.size) { out += pills[i].center.x; out += pills[i].center.y; out += pills[i].width / 2; out += pills[i].height / 2 }
        else repeat(4) { out += 0f }
    }
    out += pills.size.toFloat()
    for (i in 1 until GOO_PILLS) out += if (i < pills.size) g.blends[i - 1] else 0f
    out += g.firstRadius ?: 0f
    out += 0f
    for (o in octants) { out += o.n; out += o.joint.x; out += o.joint.y; out += o.radius }
    for (o in octants) { out += o.center.x; out += o.center.y }
    return out.toFloatArray()
}

internal fun liquidGlassCornerCurves(size: Size, corners: CornerRadii): FloatArray {
    val out = ArrayList<Float>()
    for (r in listOf(corners.topLeft.x, corners.topRight.x, corners.bottomRight.x, corners.bottomLeft.x)) {
        val along = superellipseOctant(size.width / 2, r)
        val across = superellipseOctant(size.height / 2, r)
        out += listOf(along.n, along.joint.x, along.joint.y, along.radius, across.n, across.joint.x, across.joint.y, across.radius,
            along.center.x, along.center.y, across.center.x, across.center.y)
    }
    return out.toFloatArray()
}

private class Octant(val n: Float, val joint: Offset, val center: Offset, val radius: Float) {
    companion object { val None = Octant(0f, Offset.Zero, Offset.Zero, 0f) }
}

private const val OCTANT_GAP = 1 - 0.70710678118

private val octantFits = listOf(
    Triple(2.0, 2.00000000, 1.13276676), Triple(2.1, 2.18349805, 1.20311921), Triple(2.2, 2.33888662, 1.28698796),
    Triple(2.3, 2.48660575, 1.36351941), Triple(2.4, 2.62226596, 1.44717976), Triple(2.5, 2.75148990, 1.53385819),
    Triple(3.0, 3.36298265, 1.98288283), Triple(3.5, 4.08649929, 2.23811846), Triple(4.0, 4.85481134, 2.47563463),
    Triple(4.5, 5.62945551, 2.72948597), Triple(5.0, 6.43023796, 2.98020421),
)

private fun octantFit(ratio: Double): Pair<Double, Double> {
    val (lr, ln, lk) = octantFits.last()
    val past = ratio - lr
    if (past > 0) return (ln + 1.559599389 * past) to (1 - 1 / (lk + 0.522807185 * past))
    var i = 0
    while (i < octantFits.size - 2 && ratio > octantFits[i + 1].first) i++
    val (r0, n0, k0) = octantFits[i]
    val (r1, n1, k1) = octantFits[i + 1]
    val t = max(0.0, (ratio - r0) / (r1 - r0))
    return (n0 + (n1 - n0) * t) to (1 - 1 / (k0 + (k1 - k0) * t))
}

/** ComputeOctant in impeller/geometry/round_superellipse_param.cc. */
private fun superellipseOctant(a: Float, radius: Float): Octant {
    if (radius <= 1e-3f) return Octant.None
    val (n, jointAt) = octantFit(a * 2.0 / radius)
    val jx = jointAt * a
    val jy = (1 - jointAt.pow(n)).pow(1 / n) * a
    val tangent = (jx / jy).pow(n - 1)
    val diagonal = (jx - tangent * jy) / (1 - tangent)
    val meet = a - OCTANT_GAP * radius
    val arc = (meet - diagonal) * sqrt(2.0)
    val cx = meet - jx
    val cy = meet - jy
    val chordLen = hypot(cx, cy)
    val reach = sqrt(max(0.0, arc * arc - (cx * cx + cy * cy) / 4))
    val centerX = (jx + meet) / 2 + cy / chordLen * reach
    val centerY = (jy + meet) / 2 - cx / chordLen * reach
    return Octant(n.toFloat(), Offset(jx.toFloat(), jy.toFloat()), Offset(centerX.toFloat(), centerY.toFloat()), arc.toFloat())
}

private fun optics(saturation: Float, brightness: Float): FloatArray {
    val r = 0.2126f * brightness
    val g = 0.7152f * brightness
    val b = 0.0722f * brightness
    val rest = 1 - saturation
    val kept = saturation * brightness
    return floatArrayOf(
        r * rest + kept, g * rest, b * rest, 0f, 0f,
        r * rest, g * rest + kept, b * rest, 0f, 0f,
        r * rest, g * rest, b * rest + kept, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )
}

// ---------------------------------------------------------------------------
// The composable pane.
// ---------------------------------------------------------------------------

/**
 * A pane of glass behind [content], after iOS's Liquid Glass: a pill unless
 * [borderRadius] (dp) shapes it. It casts [shadows] only outside itself.
 * [pressed] lights it from the finger; [glow] lights it in its place.
 */
@Composable
fun LiquidGlass(
    style: LiquidGlassStyle,
    modifier: Modifier = Modifier,
    borderRadius: CornerRadii? = null,
    shadows: List<BoxShadow> = emptyList(),
    pressed: Boolean = false,
    glow: LiquidGlassGlow? = null,
    hold: Boolean = false,
    content: @Composable () -> Unit = {},
) {
    val pane = rememberLiquidGlassPane()
    val ctx = rememberGlassContext()
    val press = animateTween(if (pressed) 1.0 else 0.0, motionDuration(if (pressed) GLOW_IN else GLOW_OUT), Curves.easeOut).value.toFloat()
    var touch by remember { mutableStateOf<Offset?>(null) }
    if (press == 0f && !pressed) touch = null
    ExactBox(
        modifier
            .liquidGlassPane(pane)
            .pointerInput(Unit) {
                // It hears the presses on what it is the glass of, and lights from the finger.
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val c = e.changes.firstOrNull() ?: continue
                        if (c.pressed) touch = c.position
                    }
                }
            }
            .drawWithContent {
                val d = density
                val shape = LiquidGlassShape.Corners(borderRadius ?: CornerRadii.all(size.minDimension / 2 / d))
                val g = glow ?: LiquidGlassGlow(
                    center = (touch ?: Offset(size.width / 2, size.height / 2)) / d,
                    reach = size.height / d / sqrt(2f) * (1 + if (!pressed) GLOW_SPREAD * (1 - press) else 0f),
                    strength = press * 0.16f,
                )
                drawLiquidGlass(pane, ctx, Rect(Offset.Zero, size), shape, style, shadows, g, hold = hold)
                drawContent()
            },
    ) { CompositionLocalProvider(LocalInLiftedPane provides true) { content() } }
}

/**
 * Stands a button's content on glass, for a button with no fill. A pane tinted
 * with what [fillOf] resolves, clear where that is null.
 */
fun liquidGlassButtonBackground(
    colorScheme: ColorScheme,
    fillOf: (Set<WidgetState>) -> Color?,
): ButtonBackground = ButtonBackground(
    builder = { states, child ->
        val fill = fillOf(states)
        LiquidGlass(
            if (fill == null) LiquidGlassStyle.regular(colorScheme) else LiquidGlassStyle.tinted(colorScheme, fill),
            pressed = WidgetState.Pressed in states,
        ) { child() }
    },
    fill = fillOf,
)

/** Shared helpers for clear glass lenses (dock, switch, segmented control). */
object LensGlass {
    fun seen(lift: Double): Double = if (lift > UNSEEN_LIFT) min(lift, 1.0) else 0.0
    fun seen(lift: Float): Float = if (lift > UNSEEN_LIFT) min(lift, 1f) else 0f
}

/** Shared helpers for content seen through a lens. */
object LensContent {
    @Composable
    fun bendsIn(): Boolean = LocalLiquidGlass.current.quality == LiquidGlassQuality.Ultra

    fun lit(color: Color, brightness: Float): Color = Color(
        red = min(color.red * brightness, 1f),
        green = min(color.green * brightness, 1f),
        blue = min(color.blue * brightness, 1f),
        alpha = color.alpha,
    )
}

/** Keeps the panes below on one level, as iOS's GlassEffectContainer does. (Panes here read the backdrop alone.) */
@Composable
fun LiquidGlassGroup(@Suppress("UNUSED_PARAMETER") shared: Any? = null, content: @Composable () -> Unit) = content()

/** Draws the panes below from what lies behind them. One host serves an app. */
@Composable
fun LiquidGlassHost(enabled: Boolean, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    val backdrops = remember { GlassBackdrops() }
    CompositionLocalProvider(LocalGlassBackdrops provides backdrops) {
        // The whole app is the backdrop of the panes over it all, as banners and menus are.
        GlassBackdrop { m -> ExactBox(m) { GlassOrder(0) { content() } } }
    }
}

/** Fades [content] with its panes, as Core Animation fades a layer. */
@Composable
fun LiquidGlassFade(opacity: () -> Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val outer = LocalGlassAlpha.current
    CompositionLocalProvider(LocalGlassAlpha provides { outer() * opacity().coerceIn(0f, 1f) }) {
        ExactBox(modifier.then(Modifier.graphicsLayerAlpha(opacity))) { content() }
    }
}

private fun Modifier.graphicsLayerAlpha(opacity: () -> Float) =
    this.then(Modifier.graphicsLayer { alpha = opacity().coerceIn(0f, 1f) })

@Suppress("unused") private val unusedBlend = BlendMode.Src
