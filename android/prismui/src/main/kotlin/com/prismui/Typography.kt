package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.Font
import java.io.File

/**
 * Apple's iOS Dynamic Type scale at its default size, a dp per point, with
 * two steps it lacks: [Display] for a dashboard figure, [PageTitle] for an app bar.
 */
enum class AppTextStyle(
    val size: Float,
    val leading: Float,
    val weight: FontWeight = FontWeight.W400,
    val emphasizedWeight: FontWeight = FontWeight.W600,
) {
    Display(40f, 44f, emphasizedWeight = FontWeight.W700),
    LargeTitle(34f, 41f, emphasizedWeight = FontWeight.W700),
    Title1(28f, 34f, emphasizedWeight = FontWeight.W700),
    PageTitle(24f, 30f, weight = FontWeight.W600, emphasizedWeight = FontWeight.W700),
    Title2(22f, 28f, emphasizedWeight = FontWeight.W700),
    Title3(20f, 25f),
    Headline(17f, 22f, weight = FontWeight.W600),
    Body(17f, 22f),
    Callout(16f, 21f),
    Subheadline(15f, 20f),
    Footnote(13f, 18f),
    Caption1(12f, 16f),
    Caption2(11f, 13f);

    @Composable
    @ReadOnlyComposable
    fun of(emphasized: Boolean = false): TextStyle {
        val theme = Theme.data
        return apply(if (size < Title3.size) theme.bodyTextStyle else theme.displayTextStyle, emphasized)
    }

    fun of(theme: ThemeData, emphasized: Boolean = false): TextStyle =
        apply(if (size < Title3.size) theme.bodyTextStyle else theme.displayTextStyle, emphasized)

    private fun apply(base: TextStyle, emphasized: Boolean) = base.copy(
        fontSize = size.sp,
        lineHeight = (leading / size).em,
        fontWeight = if (emphasized) emphasizedWeight else weight,
        letterSpacing = 0.sp,
    )

    companion object {
        /** For a span inside body-sized text: keeps its size and color, takes the emphasized weight. */
        val emphasis = TextStyle(fontWeight = FontWeight.W600)

        /** For text sized to the shape it marks, such as a letter in an icon. */
        @Composable
        @ReadOnlyComposable
        fun custom(size: Float, leading: Float, weight: FontWeight = FontWeight.W400): TextStyle {
            val theme = Theme.data
            val base = if (size < Title3.size) theme.bodyTextStyle else theme.displayTextStyle
            return base.copy(
                fontSize = size.sp,
                lineHeight = (leading / size).em,
                fontWeight = weight,
                letterSpacing = 0.sp,
            )
        }
    }
}

val TextStyle.toLight: TextStyle get() = copy(color = color.opacity80)
val TextStyle.toLighter: TextStyle get() = copy(color = color.opacity60)
val TextStyle.toTabular: TextStyle get() = copy(fontFeatureSettings = "tnum")

private val robotoFile: File? by lazy {
    listOf("/system/fonts/Roboto-Regular.ttf", "/system/fonts/RobotoStatic-Regular.ttf").map(::File).firstOrNull { it.exists() }
}

/** Float ascent and descent per pixel of font size, as Skia reads the font. */
internal val robotoMetrics: Pair<Float, Float>? by lazy {
    val f = robotoFile ?: return@lazy null
    val p = android.graphics.Paint().apply {
        typeface = android.graphics.Typeface.createFromFile(f)
        textSize = 1000f
    }
    val m = p.fontMetrics
    (-m.ascent / 1000f) to (m.descent / 1000f)
}

internal val robotoFamily: FontFamily by lazy {
    // Flutter asks Skia for 'Roboto', which on Android resolves to the system
    // Roboto file whatever the system's chosen UI font, so take that file.
    val file = robotoFile
    if (file == null) {
        FontFamily.SansSerif
    } else {
        val weights = listOf(100, 200, 300, 400, 500, 600, 700, 800, 900)
        FontFamily(
            weights.map { w ->
                Font(
                    file,
                    weight = FontWeight(w),
                    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
                )
            },
        )
    }
}

/** The system font a platform draws text in, before the app's own. */
fun systemFontOf(platform: TargetPlatform, @Suppress("UNUSED_PARAMETER") display: Boolean = false): FontFamily =
    when (platform) {
        TargetPlatform.Android, TargetPlatform.Fuchsia, TargetPlatform.Linux -> robotoFamily
        else -> FontFamily.SansSerif
    }
