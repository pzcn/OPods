package com.prismui


import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Flutter's DefaultTextStyle. Outside any surface it is the app's loud
 * fallback, as WidgetsApp's, so unstyled text shows.
 */
val LocalTextStyle = compositionLocalOf {
    TextStyle(
        color = Color(0xD0FF0000),
        fontFamily = FontFamily.Monospace,
        fontSize = 48.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.W900,
    )
}

/** What Flutter's DefaultTextStyle carries beside the style. */
@androidx.compose.runtime.Immutable
data class TextLayoutDefaults(
    val maxLines: Int = Int.MAX_VALUE,
    val overflow: TextOverflow = TextOverflow.Clip,
    val softWrap: Boolean = true,
    val textAlign: TextAlign? = null,
)

val LocalTextLayoutDefaults = compositionLocalOf { TextLayoutDefaults() }

/** Flutter's DefaultTextStyle(style:) — replaces the style and its layout defaults beneath. */
@Composable
fun DefaultTextStyle(
    style: TextStyle,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    textAlign: TextAlign? = null,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(
    LocalTextStyle provides style,
    LocalTextLayoutDefaults provides TextLayoutDefaults(maxLines, overflow, softWrap, textAlign),
    content = content,
)

/** Flutter's DefaultTextStyle.merge. */
@Composable
fun MergeTextStyle(style: TextStyle?, content: @Composable () -> Unit) =
    if (style == null) content()
    else CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.merge(style), content = content)

/** Flutter's Text: the style merges onto the default; it clips by default. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle? = null,
    color: Color = Color.Unspecified,
    maxLines: Int? = null,
    overflow: TextOverflow? = null,
    softWrap: Boolean? = null,
    textAlign: TextAlign? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val defaults = LocalTextLayoutDefaults.current
    var merged = LocalTextStyle.current.merge(style)
    (textAlign ?: defaults.textAlign)?.let { merged = merged.copy(textAlign = it) }
    if (color != Color.Unspecified) merged = merged.copy(color = color)
    if (fontSize != TextUnit.Unspecified) merged = merged.copy(fontSize = fontSize)
    val exact = remember { ExactSize() }
    BasicText(
        text = text,
        modifier = modifier.exactSize(exact).snapBaseline(exact, text),
        style = merged,
        maxLines = maxLines ?: defaults.maxLines,
        overflow = overflow ?: defaults.overflow,
        softWrap = softWrap ?: defaults.softWrap,
        onTextLayout = { r -> exact.record(r); onTextLayout?.invoke(r) },
    )
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle? = null,
    maxLines: Int? = null,
    overflow: TextOverflow? = null,
    softWrap: Boolean? = null,
    textAlign: TextAlign? = null,
    inlineContent: Map<String, InlineTextContent> = emptyMap(),
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val defaults = LocalTextLayoutDefaults.current
    var merged = LocalTextStyle.current.merge(style)
    (textAlign ?: defaults.textAlign)?.let { merged = merged.copy(textAlign = it) }
    val exact = remember { ExactSize() }
    BasicText(
        text = text,
        modifier = modifier.exactSize(exact).snapBaseline(exact, text.text),
        style = merged,
        maxLines = maxLines ?: defaults.maxLines,
        overflow = overflow ?: defaults.overflow,
        softWrap = softWrap ?: defaults.softWrap,
        inlineContent = inlineContent,
        onTextLayout = { r -> exact.record(r); onTextLayout?.invoke(r) },
    )
}

/** Flutter's paragraph size: the true height, and one line's true width. */
internal fun ExactSize.record(r: TextLayoutResult) {
    val mp = r.multiParagraph
    // Compose ceils each line to whole pixels; Flutter's lines are exactly
    // fontSize × height tall.
    val style = r.layoutInput.style
    val d = r.layoutInput.density
    val fontPx = with(d) { if (style.fontSize.isSp) style.fontSize.toPx() else 14.sp.toPx() }
    val lh = style.lineHeight
    val linePx = when {
        lh.isEm -> fontPx * lh.value
        lh.isSp -> with(d) { lh.toPx() }
        else -> -1f
    }
    height = if (linePx > 0) linePx * mp.lineCount else mp.height
    // Android rounds the font's metrics to whole pixels before spreading the
    // leading; Flutter spreads it over the exact ones. Nudge to Flutter's baseline.
    val metrics = robotoMetrics
    baselineShift = if (linePx > 0 && metrics != null && style.fontFamily == robotoFamily) {
        val a = metrics.first * fontPx
        val dsc = metrics.second * fontPx
        (linePx - (a + dsc)) / 2 + a - r.firstBaseline
    } else 0f
    firstBaseline = r.firstBaseline
    // Compose ceils intrinsic widths; Flutter's line is as wide as its advances.
    width = if (mp.lineCount == 1) minOf(mp.getLineWidth(0), r.size.width.toFloat()) else r.size.width.toFloat()
}

/**
 * Draws the text [ExactSize.baselineShift] off its box, on Flutter's baseline.
 * (Impeller then snaps each glyph's hinted bounds to the pixel grid; hwui
 * draws unhinted glyphs, so ink can differ within a pixel per glyph.)
 */
internal fun Modifier.snapBaseline(exact: ExactSize, @Suppress("UNUSED_PARAMETER") label: Any? = null): Modifier = this
    .graphicsLayer { translationY = exact.baselineShift }
