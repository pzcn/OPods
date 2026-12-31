package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints

/** Measures text as Flutter's TextPainter would, cached per style; sizes in dp. */
@Stable
class Measure(private val measurer: TextMeasurer, private val theme: ThemeData, private val density: Float) {
    private val heights = HashMap<AppTextStyle, Float>()
    private val sizes = HashMap<Pair<String, TextStyle>, androidx.compose.ui.geometry.Size>()

    fun textSize(text: String, style: TextStyle, maxLines: Int = Int.MAX_VALUE): androidx.compose.ui.geometry.Size =
        sizes.getOrPut(text to style) {
            if (sizes.size >= 512) sizes.clear()
            val r = measurer.measure(text, style, maxLines = maxLines, constraints = Constraints())
            val mp = r.multiParagraph
            val e = ExactSize().also { it.record(r) }
            // Compose ceils intrinsic widths; Flutter's are the lines' true advances.
            androidx.compose.ui.geometry.Size((0 until mp.lineCount).maxOf { mp.getLineWidth(it) } / density, e.height / density)
        }

    fun textHeight(style: AppTextStyle): Float = heights.getOrPut(style) { textSize("X", style.of(theme)).height }

    fun listTitleHeight(scale: ListTextScale = ListTextScale.Regular) = textHeight(scale.title)
    fun listSubtitleHeight(scale: ListTextScale = ListTextScale.Regular) = textHeight(scale.subtitle)
    val cardHeaderHeight: Float get() = textHeight(AppTextStyle.Headline)
    fun listRowHeight(scale: ListTextScale = ListTextScale.Regular) = listRowExtent(titleHeight = listTitleHeight(scale))
    fun listTwoLineRowHeight(scale: ListTextScale = ListTextScale.Regular) =
        listRowExtent(titleHeight = listTitleHeight(scale), subtitleHeight = listSubtitleHeight(scale))
}

val LocalMeasure = compositionLocalOf<Measure?> { null }

/** The app's [Measure], or one made here when outside an app. */
@Composable
fun rememberMeasure(): Measure {
    LocalMeasure.current?.let { return it }
    val measurer = rememberTextMeasurer()
    val theme = Theme.data
    val density = LocalDensity.current
    return remember(measurer, theme, density) { Measure(measurer, theme, density.density) }
}

/** The least a row stands: a padded line of its title. */
val listRowHeight: Float
    @Composable get() = rememberMeasure().listRowHeight(LocalListTextScale.current)

@Suppress("unused")
@ReadOnlyComposable
@Composable
private fun unusedRead() = Unit
