package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

internal enum class InterfaceStyle(val id: String, val label: String, val renderer: PodsKit) {
    Prism("prism", "Prism", PrismKit),
    Material("md3e", "M3E", Md3eKit),
    Miuix("miuix", "Miuix", MiuixKit);

    companion object {
        // Keep Prism available to renderer tests while its UI is under development.
        val available = listOf(Material, Miuix).associateBy { it.id }
    }
}

@Composable internal fun InterfaceStylePicker(select: (String) -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    val styles = InterfaceStyle.available.values
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        // Keep the name and indicator together, even in a narrow split pane.
        if (maxWidth < (40.dp + 44.dp * fontScale) * styles.size + 8.dp * (styles.size - 1)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (style in styles) {
                    StyleCard(style, Modifier.fillMaxWidth(), horizontal = true, select)
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (style in styles) {
                    StyleCard(style, Modifier.weight(1f), horizontal = false, select)
                }
            }
        }
    }
}

@Composable private fun StyleCard(
    style: InterfaceStyle, modifier: Modifier, horizontal: Boolean, select: (String) -> Unit,
) {
    val active = kit === style.renderer
    val shape = RoundedCornerShape(20.dp)
    val edge by animateColorAsState(if (active) colors.primary else colors.divider.copy(alpha = .28f))
    val fill by animateColorAsState(if (active) colors.primarySoft else colors.card)
    val card = modifier.clip(shape).background(fill).border(if (active) 2.dp else 1.dp, edge, shape)
        .radioChoice(active) { select(style.id) }
    val indicator: @Composable () -> Unit = {
        Box(
            Modifier.size(17.dp).then(
                if (active) Modifier.background(colors.primary, CircleShape)
                else Modifier.border(1.5.dp, colors.muted.copy(.6f), CircleShape)
            ), contentAlignment = Alignment.Center,
        ) {
            if (active) Glyph(R.drawable.ic_card_check, colors.onPrimary, 13.dp)
        }
    }
    if (horizontal) {
        Row(card.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StyleArtwork(style, Modifier.size(72.dp))
            kit.Label(style.label, Modifier.weight(1f), size = 15, bold = active)
            indicator()
        }
    } else {
        Column(card.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            StyleArtwork(style, Modifier.fillMaxWidth().height(120.dp))
            Row(Modifier.padding(top = 10.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                indicator()
                kit.Label(style.label, size = 14, bold = active)
            }
        }
    }
}

/** Decorative samples share one canvas per option. Only the whole card is interactive. */
@Composable private fun StyleArtwork(style: InterfaceStyle, modifier: Modifier) {
    val buds = painterResource(R.drawable.ic_pods_buds)
    val check = painterResource(R.drawable.ic_card_check)
    val icons = listOf(
        painterResource(R.drawable.ic_dash_stars),
        painterResource(R.drawable.ic_dash_sliders),
        painterResource(R.drawable.ic_dash_settings),
    )
    val dark = colors.surface.luminance() < .5f
    val accent = when (style) {
        InterfaceStyle.Prism -> if (dark) Color(0xFFB7AFFF) else Color(0xFF6350DE)
        InterfaceStyle.Material -> if (dark) Color(0xFFD8B9FF) else Color(0xFF7041A4)
        InterfaceStyle.Miuix -> if (dark) Color(0xFF409AFF) else Color(0xFF087AFC)
    }
    val paper = if (dark) Color(0xFF242530) else Color.White
    val base = lerp(paper, accent, if (style == InterfaceStyle.Material) .15f else .09f)
    val ink = if (dark) Color(0xFFE1E2F3) else Color(0xFF47465A)
    Canvas(modifier.clip(RoundedCornerShape(15.dp)).background(base)) {
        // A 100 × 100 design grid keeps the samples proportional in either layout.
        val unit = size.minDimension / 100f
        withTransform({
            translate(center.x - 50f * unit, center.y - 50f * unit)
            scale(unit, unit, Offset.Zero)
        }) {
            when (style) {
                InterfaceStyle.Prism -> prismSample(accent, paper)
                InterfaceStyle.Material -> materialSample(accent, paper, ink)
                InterfaceStyle.Miuix -> miuixSample(accent, paper, ink)
            }
        }
        // Draw the vectors at display resolution so small details stay sharp.
        fun icon(painter: Painter, x: Float, y: Float, width: Float, tint: Color) {
            val side = unit * width
            translate(center.x + (x - 50) * unit - side / 2, center.y + (y - 50) * unit - side / 2) {
                with(painter) { draw(Size(side, side), colorFilter = ColorFilter.tint(tint)) }
            }
        }
        val material = style == InterfaceStyle.Material
        icon(buds, 27f, 25f, 25f, if (material) paper else accent)
        if (material) icon(check, 79f, 25f, 10f, accent)
        icons.forEachIndexed { i, painter ->
            val tint = when {
                i != 1 -> ink.copy(.8f)
                style == InterfaceStyle.Prism -> paper
                else -> accent
            }
            icon(painter, 50f + (i - 1) * 27f, 59f, 13f, tint)
        }
    }
}

private fun DrawScope.pill(x: Float, y: Float, w: Float, h: Float, color: Color) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(h / 2))

private fun DrawScope.prismSample(accent: Color, paper: Color) {
    fun glow(center: Offset, color: Color) {
        drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, 60f), 60f, center)
    }
    glow(Offset(12f, 43f), Color(0xAF64DDEF))
    glow(Offset(76f, 15f), Color(0x99C291FF))
    rotate(-16f, Offset(27f, 25f)) {
        drawRoundRect(accent.copy(.47f), Offset(7f, 6f), Size(34f, 34f), CornerRadius(10f))
    }
    drawRoundRect(paper.copy(.78f), Offset(10f, 8f), Size(34f, 34f), CornerRadius(10f))
    drawRoundRect(Color.White.copy(.6f), Offset(10f, 8f), Size(34f, 34f), CornerRadius(10f), style = Stroke(1f))
    // Prism uses a round thumb and a solid, inset selection on a raised surface.
    pill(54f, 13f, 39f, 24f, accent)
    drawCircle(paper, 9f, Offset(81f, 25f))
    pill(7f, 47f, 86f, 24f, paper.copy(.72f))
    pill(36f, 49f, 28f, 20f, accent)
    splitTrack(accent, paper, 43f)
}

private fun DrawScope.materialSample(accent: Color, paper: Color, ink: Color) {
    val center = Offset(27f, 25f)
    repeat(8) { i -> rotate(45f * i, center) { drawCircle(accent, 8f, Offset(27f, 14f)) } }
    drawCircle(accent, 12f, center)
    // Material's checked thumb carries a tick. Its button group has shared outlines.
    pill(52f, 13f, 39f, 24f, accent)
    drawCircle(paper, 9f, Offset(79f, 25f))
    val outline = ink.copy(.8f)
    drawRect(accent.copy(.24f), Offset(36f, 48f), Size(28f, 22f))
    drawRoundRect(outline, Offset(8f, 48f), Size(84f, 22f), CornerRadius(11f), style = Stroke(1.2f))
    for (x in listOf(36f, 64f)) drawLine(outline, Offset(x, 48f), Offset(x, 70f), 1.2f)
    splitTrack(accent, paper, 64f)
}

private fun DrawScope.splitTrack(accent: Color, paper: Color, thumb: Float) {
    pill(9f, 82f, thumb - 13f, 7f, accent)
    pill(thumb + 4f, 82f, 87f - thumb, 7f, accent.copy(.24f))
    pill(thumb - 1.25f, 76.5f, 2.5f, 18f, accent)
    for (i in 0..4) {
        val x = 13f + i * 18.5f
        if (kotlin.math.abs(x - thumb) > 6f) drawCircle(if (x < thumb) paper else accent, 1f, Offset(x, 85.5f))
    }
}

private fun DrawScope.miuixSample(accent: Color, paper: Color, ink: Color) {
    drawRoundRect(paper, Offset(9f, 7f), Size(36f, 36f), CornerRadius(12f))
    // The liquid switch and slider have elongated white thumbs at rest.
    pill(52f, 13.75f, 40.5f, 22.5f, accent)
    pill(66.25f, 16f, 24f, 18f, Color.White)
    pill(7f, 47f, 86f, 24f, lerp(paper, ink, .1f))
    pill(35f, 50f, 30f, 20f, Color.Black.copy(.09f))
    pill(35f, 49f, 30f, 20f, lerp(paper, Color.White, .14f))
    pill(10f, 83.5f, 80f, 4f, ink.copy(.16f))
    pill(10f, 83.5f, 46f, 4f, accent)
    pill(44f, 79f, 24f, 16f, Color.Black.copy(.11f))
    pill(44f, 77.5f, 24f, 16f, Color.White)
}
