package dev.pedroz.opods

import android.animation.ValueAnimator
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Gainmap
import android.graphics.RectF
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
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

private const val SignatureWidth = 328f
private const val SignatureHeight = 108f
private const val HighlightGain = 1.6f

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
) {
    val initial = stringResource(R.string.signature_o)
    val stem = stringResource(R.string.signature_stem)
    val bowl = stringResource(R.string.signature_bowl)
    val lower = stringResource(R.string.signature_lower)
    var onScreen by remember { mutableStateOf(false) }
    val texture = signatureTexture(visible && onScreen)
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
                    PathMeasure().apply { setPath(PathParser().parsePathString(it).toPath(), false) }
                }
                val length = strokes.fold(0f) { sum, stroke -> sum + stroke.length }
                val ink = Path()
                val edge = Stroke(11.3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val mask = android.graphics.Path()
                val pen = android.graphics.Paint().apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 11.5f
                    strokeCap = android.graphics.Paint.Cap.ROUND
                    strokeJoin = android.graphics.Paint.Join.ROUND
                }
                val bitmapPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                val bounds = RectF(0f, 0f, SignatureWidth, SignatureHeight)
                onDrawBehind {
                    val p = progress.value
                    var remaining = length * p
                    ink.rewind()
                    var tip = Offset.Zero
                    for (stroke in strokes) {
                        if (remaining <= 0f) break
                        val end = minOf(remaining, stroke.length)
                        stroke.getSegment(0f, end, ink, startWithMoveTo = true)
                        tip = stroke.getPosition(end)
                        remaining -= end
                    }
                    scale(size.width / SignatureWidth, pivot = Offset.Zero) {
                        translate(top = 1.5f) {
                            drawPath(ink, Color.Black, alpha = if (dark) .12f else .10f, style = edge)
                        }
                        drawPath(ink, if (dark) Color.White else Color.Black, alpha = if (dark) .2f else .06f, style = edge)
                        // Use a bitmap draw so Android can apply its gain map on HDR canvases.
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.withSave {
                                if (p < 1f) {
                                    pen.getFillPath(ink.asAndroidPath(), mask)
                                    clipPath(mask)
                                }
                                drawBitmap(texture, null, bounds, bitmapPaint)
                            }
                        }
                        if (p > 0f && p < 1f && tip.isSpecified) {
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
    )
}
