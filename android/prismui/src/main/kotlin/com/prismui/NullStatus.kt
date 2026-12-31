package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.star
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.Curve
import com.prismui.animation.Curves
import com.prismui.animation.DoubleAnimation
import com.prismui.animation.Easings
import com.prismui.animation.ElasticOutCurve
import com.prismui.animation.Interval
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.roundedSuperellipsePath
import com.prismui.icons.Glyph
import com.prismui.icons.Glyphs
import com.prismui.icons.drawGlyph
import com.prismui.navigation.LocalRoute
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What an [EmptyIllustration] draws, on a shape and among accent marks it picks at random. */
interface Illustration {
    val glyph: Glyph

    /** Whether it is drawn in the error colors. */
    val isError: Boolean

    companion object {
        val search: Illustration = object : Illustration {
            override val glyph get() = Glyphs.search
            override val isError = false
        }
    }
}

/** How long a shown loading state stays, so a quick load never flashes it. */
const val minimumLoadingDuration = 400L

private const val NULL_EXIT = 150L

private enum class NullStatusSlot { Loading, Empty, NoResults, Content }

/** Whether the route this page is on is still coming in. */
@Composable
internal fun isRouteArriving(): Boolean {
    val route = LocalRoute.current ?: return false
    return route.animation.status.isAnimating
}

/**
 * Shows a first load at once; on a pushed page the content follows once the
 * load has shown for [minimumLoadingDuration] and the route has settled.
 */
@Composable
fun NullStatusSwitcher(
    isLoading: Boolean = false,
    isEmpty: Boolean = false,
    isSearching: Boolean = false,
    loadingStatus: (@Composable () -> Unit)? = null,
    nullStatus: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    require(!isEmpty || nullStatus != null)
    val route = LocalRoute.current
    val scope = rememberCoroutineScope()
    var revealed by remember { mutableStateOf(!isLoading) }
    // A caller may drop its status once loaded; the one shown leaves as it came.
    val shownStatus = remember { arrayOfNulls<@Composable () -> Unit>(1) }
    if (loadingStatus != null) shownStatus[0] = loadingStatus
    val arrives = route != null && (route.animation.status.isAnimating || !route.isFirst)
    val shownLongEnough = remember {
        if (!revealed && arrives) CompletableDeferred<Unit>().also {
            scope.launch { delay(minimumLoadingDuration); it.complete(Unit) }
        } else null
    }
    var revealing by remember { mutableStateOf(false) }
    if (!isLoading && !revealed) {
        if (shownLongEnough == null) {
            revealed = true
        } else if (!revealing) {
            revealing = true
            LaunchedEffect(Unit) {
                shownLongEnough.await()
                if (route != null) {
                    while (route.animation.status.isAnimating) androidx.compose.runtime.withFrameNanos { }
                    androidx.compose.runtime.withFrameNanos { }
                }
                val leaving = route != null && (!route.isActive ||
                    (!route.isCurrent && (route.animation.status == AnimationStatus.Reverse || route.animation.status == AnimationStatus.Dismissed)))
                if (!leaving) revealed = true
            }
        }
    }
    val slot = when {
        !revealed -> NullStatusSlot.Loading
        isEmpty && isSearching -> NullStatusSlot.NoResults
        isEmpty -> NullStatusSlot.Empty
        else -> NullStatusSlot.Content
    }
    val status = shownStatus[0]
    val strings = UiStrings.current
    AnimatedSwitcher(
        targetKey = slot,
        durationMillis = motionDuration(commonDuration),
        reverseDurationMillis = motionDuration(NULL_EXIT),
        switchInCurve = Easings.emphasizedDecelerate,
        switchOutCurve = Curves.easeIn,
        modifier = modifier.fillMaxSize(),
        liveBelow = { it == NullStatusSlot.Content },
        transition = { animation, child ->
            androidx.compose.runtime.CompositionLocalProvider(LocalSwitcherAnimation provides animation) {
                Box(Modifier.fillMaxSize()) { child() }
            }
        },
    ) {
        // The slot this content was built for decides its transition.
        val animation = LocalSwitcherAnimation.current
        when (slot) {
            NullStatusSlot.Content -> SurfaceVeil(animation) { content() }
            NullStatusSlot.Loading -> if (status == null) {
                ActivityPresence(animation) { Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { ActivityIndicator(page = true) } }
            } else NullEnter(animation) { status() }
            NullStatusSlot.NoResults -> NullEnter(animation) {
                NullStatus(label = strings.noSearchResults, illustration = Illustration.search)
            }
            NullStatusSlot.Empty -> NullEnter(animation) { nullStatus!!() }
        }
    }
}

/** The animation of the switcher child being built, for its own transition. */
internal val LocalSwitcherAnimation = compositionLocalOf<DoubleAnimation> { com.prismui.animation.StoppedAnimation(1.0) }

@Composable
private fun NullEnter(animation: DoubleAnimation, content: @Composable () -> Unit) {
    ActivityPresence(animation) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val t = animation.value.toFloat()
                alpha = t.coerceIn(0f, 1f)
                val s = 0.92f + 0.08f * t
                scaleX = s; scaleY = s
            },
        ) { content() }
    }
}

@Composable
private fun SurfaceVeil(animation: DoubleAnimation, content: @Composable () -> Unit) {
    val color = surfaceLevel.colorOf(Theme.colorScheme)
    Box(Modifier.fillMaxSize()) {
        content()
        Canvas(Modifier.fillMaxSize()) {
            val v = animation.value.toFloat()
            if (v < 1f) drawRect(color.copy(alpha = color.alpha * (1 - v).coerceIn(0f, 1f)))
        }
    }
}

private const val COMPACT_HEIGHT = 560f
private const val STAGGER_STEP = 60L
private const val ENTER_RISE = 12f

/** MediaQuery.sizeOf(context).height, in dp. */
@Composable
private fun screenHeightDp(): Float = LocalWindowInfo.current.containerSize.height / LocalDensity.current.density

@Composable
private fun skipsEntrance(): Boolean = LocalDisableAnimations.current || isRouteArriving()

/** An empty or failed state: an illustration over a label, a description and an action. */
@Composable
fun NullStatus(
    illustration: Illustration,
    modifier: Modifier = Modifier,
    label: String? = null,
    description: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val cs = Theme.colorScheme
    val compact = screenHeightDp() < COMPACT_HEIGHT
    // Align(0, -0.2) over a padded scroll view of a column at most 320 wide.
    Layout(
        modifier = modifier,
        content = {
            ExactBox(Modifier.verticalScroll(rememberScrollState())) {
                Padded(EdgeInsets(32f, 24f, 32f, 24f)) {
                    val colExact = remember { ExactSize() }
                    Layout(modifier = Modifier.exactSize(colExact), content = {
                        FlutterColumn(crossAxisAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            EnterItem(0) { EmptyIllustration(illustration, EmptyIllustration.dimensionOf()) }
                            if (label != null) {
                                Gap(if (compact) 12f else 16f)
                                EnterItem(STAGGER_STEP) {
                                    Text(label, textAlign = TextAlign.Center, style = AppTextStyle.Headline.of().copy(color = cs.onSurface))
                                }
                            }
                            if (description != null) {
                                Gap(8f)
                                EnterItem(STAGGER_STEP * 2) {
                                    Text(description, textAlign = TextAlign.Center, style = AppTextStyle.Subheadline.of().copy(color = cs.onSurfaceVariant))
                                }
                            }
                            if (action != null) {
                                Gap(24f)
                                EnterItem(STAGGER_STEP * (if (description != null) 3 else 2)) {
                                    action()
                                }
                            }
                        }
                    }) { ms, c ->
                        val maxW = min(c.maxWidth, (320 * density).roundToInt())
                        val p = ms.first().measure(Constraints(0, maxW, 0, c.maxHeight))
                        colExact.width = p.exactWidth(p.width)
                        colExact.height = p.exactHeight(p.height)
                        layout(p.width, p.height) { p.place(0, 0) }
                    }
                }
            }
        },
    ) { ms, c ->
        val p = ms.first().measure(c.copy(minWidth = 0, minHeight = 0))
        val w = if (c.hasBoundedWidth) c.maxWidth else p.width
        val h = if (c.hasBoundedHeight) c.maxHeight else p.height
        layout(w, h) {
            placeExact(p, (w - p.exactWidth(p.width)) / 2f, (h - p.exactHeight(p.height)) / 2f * 0.8f)
        }
    }
}

@Composable
private fun Gap(dp: Float) = Box(Modifier.size(0.dp, dp.dp).exactSizeDp(0f, dp))

@Composable
private fun EnterItem(delayMillis: Long, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val total = commonDuration + delayMillis
    val skipped = remember { mutableStateOf<Boolean?>(null) }
    val controller = remember { AnimationController(scope, 0.0, total) }
    val skip = skipsEntrance()
    if (skipped.value == null) {
        skipped.value = skip
        if (!skip) LaunchedEffect(Unit) { controller.forward() }
    }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }
    if (skipped.value != false) {
        content()
        return
    }
    val start = delayMillis.toDouble() / total
    val animation: DoubleAnimation = if (start == 0.0) controller else com.prismui.animation.CurvedAnimation(controller, Interval(start, 1.0))
    FadeSlideEnterTransition(animation, distance = ENTER_RISE, horizontal = false) { content() }
}

/** Overrides EmptyIllustration's random picks: entrance, shape, layout. For tests. */
val LocalIllustrationPicks = compositionLocalOf<Triple<Int, Int, Int>?> { null }

/** The shape and accents an empty state draws its glyph on. */
object EmptyIllustration {
    @Composable
    fun dimensionOf(): Float = if (screenHeightDp() < COMPACT_HEIGHT) 120f else 160f
}

@Composable
fun EmptyIllustration(type: Illustration, dimension: Float, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val controller = remember { AnimationController(scope, 1.0, 900L) }
    val picks = LocalIllustrationPicks.current
    val entrance = remember { Entrance.entries[picks?.first ?: kotlin.random.Random.nextInt(Entrance.entries.size)] }
    val shapeIndex = remember { picks?.second ?: kotlin.random.Random.nextInt(4) }
    val layout = remember { illustrationLayouts[picks?.third ?: kotlin.random.Random.nextInt(illustrationLayouts.size)] }
    val skip = skipsEntrance()
    val started = remember { booleanArrayOf(false) }
    if (!started[0]) {
        started[0] = true
        if (!skip) controller.forward(from = 0.0)
    }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }
    val cs = Theme.colorScheme
    val color = if (type.isError) cs.error else cs.primary
    val shape = illustrationShapes[shapeIndex]
    val morph = remember(shapeIndex) { Morph(illustrationShapes[0], shape) }
    val shapePath = remember(shapeIndex) { pathOf(shape.cubics) }
    Canvas(modifier.size(dimension.dp).exactSizeDp(dimension, dimension).graphicsLayer()) {
        paintIllustration(controller.value, entrance, shapePath, morph, type.glyph, color, layout)
    }
}

private enum class Entrance { Spin, Morph, Orbit }
private enum class Accent { Dot, Ring, Tile, Plus, Dash, Wave }

private class AccentSpec(val accent: Accent, val x: Float, val y: Float, val extent: Float, val rest: Float)

private fun a(accent: Accent, x: Double, y: Double, extent: Double, rest: Double) =
    AccentSpec(accent, x.toFloat(), y.toFloat(), extent.toFloat(), rest.toFloat())

private val illustrationLayouts = listOf(
    listOf(a(Accent.Dot, -0.42, -0.2, 0.05, 0.0), a(Accent.Ring, 0.43, 0.12, 0.075, 0.0), a(Accent.Tile, -0.33, 0.35, 0.12, 0.26)),
    listOf(a(Accent.Plus, 0.38, -0.36, 0.09, 0.0), a(Accent.Dot, 0.46, -0.1, 0.04, 0.0), a(Accent.Dash, -0.4, 0.3, 0.12, -0.8), a(Accent.Ring, -0.38, -0.36, 0.06, 0.0)),
    listOf(a(Accent.Wave, -0.38, -0.38, 0.15, 0.0), a(Accent.Dot, 0.4, 0.34, 0.06, 0.0), a(Accent.Dot, 0.46, 0.18, 0.035, 0.0), a(Accent.Plus, -0.43, 0.2, 0.09, 0.4)),
    listOf(a(Accent.Ring, 0.37, -0.37, 0.1, 0.0), a(Accent.Dash, 0.42, 0.28, 0.1, 1.1), a(Accent.Dot, -0.44, -0.05, 0.045, 0.0), a(Accent.Tile, -0.38, 0.36, 0.08, -0.4)),
    listOf(a(Accent.Tile, 0.38, -0.36, 0.11, 0.4), a(Accent.Wave, -0.36, 0.4, 0.16, -0.2), a(Accent.Dot, -0.42, -0.28, 0.05, 0.0)),
    listOf(a(Accent.Dot, -0.33, -0.4, 0.07, 0.0), a(Accent.Dot, -0.46, -0.22, 0.035, 0.0), a(Accent.Plus, 0.42, 0.3, 0.09, 0.3), a(Accent.Dash, 0.38, -0.38, 0.11, 0.8)),
    listOf(a(Accent.Plus, -0.4, -0.33, 0.1, 0.0), a(Accent.Ring, 0.42, 0.33, 0.085, 0.0), a(Accent.Wave, 0.36, -0.4, 0.14, 0.2), a(Accent.Dot, -0.44, 0.26, 0.04, 0.0)),
    listOf(a(Accent.Ring, -0.36, 0.38, 0.11, 0.0), a(Accent.Dot, 0.4, -0.34, 0.06, 0.0), a(Accent.Tile, 0.46, -0.12, 0.06, 0.3), a(Accent.Dash, -0.44, -0.2, 0.1, 1.4)),
)

private fun rotatedStar(n: Int): RoundedPolygon {
    val r = -90 * PI / 180
    val c = cos(r).toFloat()
    val s = sin(r).toFloat()
    return RoundedPolygon.star(numVerticesPerRadius = n, innerRadius = 0.8f, rounding = CornerRounding(0.5f))
        .transformed { x, y -> androidx.collection.FloatFloatPair(c * x - s * y, s * x + c * y) }
        .normalized()
}

/** Shapes that leave the glyph a margin all round; a freer one cuts in too close. */
private val illustrationShapes: List<RoundedPolygon> by lazy {
    listOf(
        RoundedPolygon.circle(numVertices = 10, radius = 0.5f, centerX = 0.5f, centerY = 0.5f),
        rotatedStar(9),
        rotatedStar(12),
        // Inset so its corners do not make it read larger than the others.
        RoundedPolygon.rectangle(width = 0.9f, height = 0.9f, rounding = CornerRounding(0.28f, 1f), centerX = 0.5f, centerY = 0.5f),
    )
}

private fun pathOf(cubics: List<androidx.graphics.shapes.Cubic>): Path {
    val p = Path()
    p.moveTo(cubics.first().anchor0X, cubics.first().anchor0Y)
    for (c in cubics) p.cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
    p.close()
    return p
}

private val wavePath = Path().apply {
    moveTo(-0.5f, 0f)
    quadraticTo(-0.25f, -0.5f, 0f, 0f)
    quadraticTo(0.25f, 0.5f, 0.5f, 0f)
}

private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t

private fun phase(t: Double, begin: Double, end: Double, curve: Curve = Curves.linear) =
    curve.transform(((t - begin) / (end - begin)).coerceIn(0.0, 1.0))

private class ShapePose(val scale: Double, val turn: Double, val morph: Double)
private class GlyphPose(val scale: Double, val rise: Double, val fill: Double, val alpha: Double)
private class AccentPose(val scale: Double, val drift: Double, val orbit: Double, val turn: Double)

private fun poseAt(entrance: Entrance, t: Double): Pair<ShapePose, GlyphPose> = when (entrance) {
    Entrance.Spin -> {
        val settle = phase(t, 0.0, 0.65, Curves.easeOutBack)
        ShapePose(lerp(0.6, 1.0, settle), -PI / 3 * (1 - settle), 1.0) to GlyphPose(
            scale = lerp(0.5, 1.0, phase(t, 0.1, 0.55, Curves.easeOutBack)) + sin(PI * phase(t, 0.55, 0.85)) * 0.08,
            rise = 0.0,
            fill = phase(t, 0.2, 0.6, Curves.easeInOutCubic),
            alpha = phase(t, 0.1, 0.3),
        )
    }
    Entrance.Morph -> {
        val morph = phase(t, 0.05, 0.65, Curves.easeInOutCubic)
        val rise = phase(t, 0.2, 0.6, Curves.easeOutBack)
        ShapePose(lerp(0.5, 1.0, phase(t, 0.05, 0.55, Curves.easeOutBack)), PI / 2 * (1 - morph), morph) to GlyphPose(
            scale = lerp(0.8, 1.0, rise),
            rise = 0.14 * (1 - rise),
            fill = phase(t, 0.3, 0.7, Curves.easeInOutCubic),
            alpha = phase(t, 0.2, 0.35),
        )
    }
    Entrance.Orbit -> ShapePose(lerp(0.3, 1.0, phase(t, 0.0, 0.6, ElasticOutCurve(0.6))), 0.0, 1.0) to GlyphPose(
        scale = phase(t, 0.15, 0.7, ElasticOutCurve(0.5)),
        rise = 0.0,
        fill = phase(t, 0.3, 0.7, Curves.easeInOutCubic),
        alpha = phase(t, 0.15, 0.25),
    )
}

private fun accentAt(entrance: Entrance, t: Double, index: Int, count: Int): AccentPose = when (entrance) {
    Entrance.Spin -> {
        val begin = 0.4 + index * 0.08
        val enter = phase(t, begin, begin + 0.35, Curves.easeOutBack)
        AccentPose(enter, lerp(0.7, 1.0, enter), 0.0, -PI / 4 * (1 - enter))
    }
    Entrance.Morph -> {
        val begin = 0.45 + (count - 1 - index) * 0.07
        val enter = phase(t, begin, begin + 0.3, Curves.easeOutBack)
        AccentPose(enter, 1.0, 0.0, -PI / 2 * (1 - enter))
    }
    Entrance.Orbit -> {
        val begin = 0.3 + index * 0.1
        val travel = phase(t, begin, begin + 0.4, Curves.easeOutCubic)
        AccentPose(phase(t, begin, begin + 0.3, Curves.easeOutBack), lerp(0.55, 1.0, travel), -PI * 0.7 * (1 - travel), -PI / 2 * (1 - travel))
    }
}

private fun DrawScope.paintIllustration(
    t: Double,
    entrance: Entrance,
    shapePath: Path,
    morph: Morph,
    glyph: Glyph,
    color: Color,
    layout: List<AccentSpec>,
) {
    val side = size.minDimension
    val center = Offset(size.width / 2, size.height / 2)
    val (body, mark) = poseAt(entrance, t)
    val path = if (body.morph >= 1) shapePath else pathOf(morph.asCubics(body.morph.toFloat()))
    val extent = side * 0.72f * body.scale.toFloat()
    withTransform({
        translate(center.x, center.y)
        rotateRad(body.turn.toFloat(), Offset.Zero)
        scale(extent, extent, Offset.Zero)
        translate(-0.5f, -0.5f)
    }) {
        drawPath(path, color.copy(alpha = color.alpha * 0.15f))
    }
    if (mark.scale > 0) {
        val ge = side * 0.4f * mark.scale.toFloat()
        val gc = center + Offset(0f, side * mark.rise.toFloat())
        val left = gc.x - ge / 2
        val top = gc.y - ge / 2
        inset(left, top, size.width - left - ge, size.height - top - ge) {
            drawGlyph(glyph, mark.fill.toFloat(), color.copy(alpha = color.alpha * mark.alpha.toFloat()))
        }
    }
    val soft = color.copy(alpha = color.alpha * 0.4f)
    layout.forEachIndexed { index, spec ->
        val pose = accentAt(entrance, t, index, layout.size)
        if (pose.scale <= 0) return@forEachIndexed
        val dir = atan2(spec.y, spec.x) + pose.orbit.toFloat()
        val dist = sqrt(spec.x * spec.x + spec.y * spec.y)
        val at = center + Offset(cos(dir) * dist, sin(dir) * dist) * side * pose.drift.toFloat()
        val k = side * spec.extent * pose.scale.toFloat()
        withTransform({
            translate(at.x, at.y)
            rotateRad(spec.rest + pose.turn.toFloat(), Offset.Zero)
            scale(k, k, Offset.Zero)
        }) {
            when (spec.accent) {
                Accent.Dot -> drawCircle(color, 0.5f, Offset.Zero)
                Accent.Ring -> drawCircle(color, 0.36f, Offset.Zero, style = Stroke(0.28f))
                Accent.Tile -> drawPath(
                    roundedSuperellipsePath(Rect(-0.5f, -0.5f, 0.5f, 0.5f), CornerRadii.all(0.3f)), soft,
                )
                Accent.Plus -> {
                    drawLine(color, Offset(-0.37f, 0f), Offset(0.37f, 0f), 0.26f, StrokeCap.Round)
                    drawLine(color, Offset(0f, -0.37f), Offset(0f, 0.37f), 0.26f, StrokeCap.Round)
                }
                Accent.Dash -> drawLine(soft, Offset(-0.38f, 0f), Offset(0.38f, 0f), 0.24f, StrokeCap.Round)
                Accent.Wave -> drawPath(wavePath, soft, style = Stroke(0.2f, cap = StrokeCap.Round))
            }
        }
    }
}
