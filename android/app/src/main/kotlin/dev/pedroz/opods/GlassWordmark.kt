package dev.pedroz.opods

import android.animation.ValueAnimator
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Gainmap
import android.graphics.Matrix
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import kotlin.math.cos
import kotlin.math.sin
import top.yukonga.miuix.kmp.blur.Backdrop

private const val SignatureWidth = 328f
private const val SignatureHeight = 108f
private const val StrokeWidth = 13.8f
private const val HighlightGain = 1.6f

/**
 * Subtract a shifted silhouette to light the rim without tracing joints inside the letters.
 * Three soft reflections drift independently, leaving the body of the lens transparent.
 */
private class RimLight(private val zoom: Float, dark: Boolean) {
    private val radius = 52f * zoom
    private val falloff = RadialGradient(0f, 0f, radius, 0xFFFFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
    private val matrix = Matrix()
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        shader = falloff
        alpha = if (dark) 120 else 245
    }

    fun draw(canvas: android.graphics.Canvas, rim: android.graphics.Path, seconds: Float) {
        for (i in 0..2) {
            val phase = seconds * (.72f + i * .1f) + i * 2.3f
            val x = (53f + 102f * i + 42f * sin(phase)) * zoom
            val y = (54f + 31f * cos(phase * 1.29f)) * zoom
            val angle = .85f + .92f * sin(phase * .81f) + i * 2.1f
            matrix.setTranslate(x, y)
            falloff.setLocalMatrix(matrix)
            canvas.withSave {
                translate(4.3f * zoom * cos(angle), 4.3f * zoom * sin(angle))
                clipRect(x - radius, y - radius, x + radius, y + radius)
                clipOutPath(rim)
                drawCircle(x, y, radius, paint)
            }
        }
    }
}

// The lossless texture has just two inks, white reflections and black shadow,
// with varying coverage. Multiplying the white light leaves black and clear pixels alone.
@RequiresApi(34)
internal fun Bitmap.addSignatureHighlights() {
    val gain = createBitmap(1, 1, Bitmap.Config.ALPHA_8).apply { eraseColor(android.graphics.Color.WHITE) }
    gainmap = Gainmap(gain).apply {
        setRatioMin(1f, 1f, 1f)
        setRatioMax(HighlightGain, HighlightGain, HighlightGain)
        setDisplayRatioForFullHdr(HighlightGain)
        setMinDisplayRatioForHdrTransition(1f)
    }
}

@Composable
private fun signatureTexture(visible: Boolean): Bitmap {
    val view = LocalView.current
    val resources = LocalResources.current
    val window = LocalActivity.current?.window
    val hdr = Build.VERSION.SDK_INT >= 34 && window != null &&
        view.isHardwareAccelerated && view.display?.isHdr == true
    val bitmap = remember(resources, hdr) {
        BitmapFactory.decodeResource(resources, R.drawable.opods_signature).apply {
            if (Build.VERSION.SDK_INT >= 34 && hdr) addSignatureHighlights()
        }
    }
    if (hdr && visible) {
        DisposableEffect(window) {
            val mode = window.colorMode
            val headroom = if (Build.VERSION.SDK_INT >= 35) window.desiredHdrHeadroom else 0f
            window.colorMode = ActivityInfo.COLOR_MODE_HDR
            if (Build.VERSION.SDK_INT >= 35) window.desiredHdrHeadroom = HighlightGain
            onDispose {
                if (Build.VERSION.SDK_INT >= 35) window.desiredHdrHeadroom = headroom
                window.colorMode = mode
            }
        }
    }
    return bitmap
}

/** Reveal by distance along the pen's path, including the turns back through the loops. */
@Composable
internal fun GlassWordmark(
    width: Dp,
    durationMillis: Int,
    modifier: Modifier = Modifier,
    animate: Boolean = ValueAnimator.areAnimatorsEnabled(),
    visible: Boolean = true,
    backdrop: Backdrop? = null,
) {
    val initial = stringResource(R.string.signature_o)
    val stem = stringResource(R.string.signature_stem)
    val bowl = stringResource(R.string.signature_bowl)
    val lower = stringResource(R.string.signature_lower)
    var onScreen by remember { mutableStateOf(false) }
    val texture = signatureTexture(visible && onScreen)
    val lightTime by rememberAmbientTime(enabled = animate && visible && onScreen)
    val dark = colors.surface.luminance() < .35f
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(animate) {
        if (!animate) progress.snapTo(1f)
        else if (progress.value < 1f) {
            progress.animateTo(1f, tween(durationMillis, easing = CubicBezierEasing(.22f, .11f, .70f, .98f)))
        }
    }

    Box(
        modifier.width(width).aspectRatio(SignatureWidth / SignatureHeight)
            .onVisibilityChanged(minFractionVisible = .1f) { onScreen = it }
            .semantics { text = AnnotatedString("OPods") }
            .drawWithCache {
                val strokes = listOf(initial, stem, bowl, lower).map {
                    val path = PathParser().parsePathString(it).toPath()
                    path to PathMeasure().apply { setPath(path, false) }
                }
                val length = strokes.fold(0f) { sum, (_, measure) -> sum + measure.length }
                val ink = Path()
                val partial = Path()
                val edge = Stroke(StrokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val zoom = size.width / SignatureWidth
                val toPixels = Matrix().apply { setScale(zoom, zoom) }
                val mask = android.graphics.Path()
                val pen = android.graphics.Paint().apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = StrokeWidth
                    strokeCap = android.graphics.Paint.Cap.ROUND
                    strokeJoin = android.graphics.Paint.Join.ROUND
                }
                val bitmapPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                val bounds = RectF(0f, 0f, SignatureWidth, SignatureHeight)
                val light = if (animate && zoom > 0f) RimLight(zoom, dark) else null
                var drawnProgress = -1f
                var tip = Offset.Zero
                onDrawWithContent {
                    val p = progress.value
                    if (p <= 0f) return@onDrawWithContent
                    // After the final pen stroke only the light moves. Reuse both paths.
                    if (drawnProgress != p) {
                        var remaining = length * p
                        ink.rewind()
                        for ((path, measure) in strokes) {
                            if (remaining <= 0f) break
                            val end = minOf(remaining, measure.length)
                            if (p == 1f || end == measure.length) {
                                ink.addPath(path)
                            } else {
                                // Some Android 16 builds replace the destination of getSegment.
                                // Isolate the moving tip so it cannot erase earlier strokes.
                                partial.rewind()
                                measure.getSegment(0f, end, partial, startWithMoveTo = true)
                                ink.addPath(partial)
                            }
                            if (p < 1f) tip = measure.getPosition(end)
                            remaining -= end
                        }
                        mask.rewind()
                        pen.getFillPath(ink.asAndroidPath(), mask)
                        mask.transform(toPixels)
                        drawnProgress = p
                    }
                    scale(zoom, pivot = Offset.Zero) {
                        translate(top = 1.4f) {
                            drawPath(ink, Color.Black, alpha = if (dark) .13f else .085f, style = edge)
                        }
                    }
                    // Clip in physical pixels so the backdrop stays aligned with its source.
                    // Only the transmitted light passes through the lens. Keep the gain map
                    // on the window's HDR canvas instead of flattening it in the filter.
                    drawContext.canvas.nativeCanvas.withSave {
                        clipPath(mask)
                        drawContent()
                        light?.draw(this, mask, lightTime)
                        scale(zoom, zoom)
                        drawBitmap(texture, null, bounds, bitmapPaint)
                    }
                    scale(zoom, pivot = Offset.Zero) {
                        if (p < 1f && tip.isSpecified) {
                            val x = p * (SignatureWidth + 150f) - 130f
                            val glint = Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(.56f), Color.Transparent),
                                start = Offset(x - 38f, 36f), end = Offset(x + 38f, 66f),
                            )
                            drawPath(ink, glint, style = edge)
                            val intensity = minOf(1f, p * 35f, (1f - p) * 18f)
                            drawCircle(Color.White, 8f, tip, alpha = intensity * .28f)
                            drawCircle(Color.White, 3.7f, tip - Offset(.6f, .8f), alpha = intensity)
                        }
                    }
                }
            },
    ) {
        if (visible && backdrop != null) SignatureLens(backdrop, Modifier.matchParentSize())
    }
}
