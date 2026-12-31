package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import com.prismui.animation.AnimationController
import com.prismui.animation.Curve
import com.prismui.animation.Curves
import kotlin.math.roundToInt

/** Flutter's FontWeight.lerp: steps between the nine named weights. */
fun lerpFontWeight(a: FontWeight?, b: FontWeight?, t: Float): FontWeight? {
    if (a == null && b == null) return null
    val ai = ((a ?: FontWeight.W400).weight / 100) - 1
    val bi = ((b ?: FontWeight.W400).weight / 100) - 1
    val i = (ai + (bi - ai) * t).roundToInt().coerceIn(0, 8)
    return FontWeight((i + 1) * 100)
}

private fun lerpUnit(a: TextUnit, b: TextUnit, t: Float): TextUnit =
    if (a.isSpecified && b.isSpecified && a.type == b.type) androidx.compose.ui.unit.lerp(a, b, t) else if (t < 0.5f) a else b

/** Flutter's TextStyle.lerp for the properties prism animates. */
fun lerpTextStyle(a: TextStyle, b: TextStyle, t: Float): TextStyle = b.copy(
    color = lerp(a.color, b.color, t),
    fontSize = lerpUnit(a.fontSize, b.fontSize, t),
    lineHeight = lerpUnit(a.lineHeight, b.lineHeight, t),
    letterSpacing = lerpUnit(a.letterSpacing, b.letterSpacing, t),
    fontWeight = lerpFontWeight(a.fontWeight, b.fontWeight, t),
    fontFamily = if (t < 0.5f) a.fontFamily else b.fontFamily,
    fontFeatureSettings = if (t < 0.5f) a.fontFeatureSettings else b.fontFeatureSettings,
)

private class StyleHolder(val c: AnimationController, var begin: TextStyle, var end: TextStyle)

/** Flutter's AnimatedDefaultTextStyle. */
@Composable
fun AnimatedDefaultTextStyle(style: TextStyle, durationMillis: Long, curve: Curve = Curves.linear, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val h = remember { StyleHolder(AnimationController(scope, 1.0, durationMillis), style, style) }
    DisposableEffect(Unit) { onDispose { h.c.dispose() } }
    h.c.durationMillis = durationMillis
    if (h.end != style) {
        val t = h.c.value
        h.begin = if (t >= 1.0) h.end else lerpTextStyle(h.begin, h.end, curve.transform(t).toFloat())
        h.end = style
        h.c.forward(from = 0.0)
    }
    val t = h.c.value
    val current = if (t >= 1.0) h.end else lerpTextStyle(h.begin, h.end, curve.transform(t).toFloat())
    DefaultTextStyle(current, content = content)
}
