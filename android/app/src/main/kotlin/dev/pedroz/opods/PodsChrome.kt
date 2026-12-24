package dev.pedroz.opods

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable internal fun Glyph(@DrawableRes icon: Int, tint: Color, size: Dp = 20.dp) {
    Image(painterResource(icon), null, Modifier.size(size), colorFilter = ColorFilter.tint(tint))
}

@Composable internal fun PodsHeader(title: String, home: Boolean, actions: @Composable RowScope.() -> Unit) {
    val primary = colors.primary
    Box(Modifier.fillMaxWidth().background(colors.surface)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(start = 19.dp, end = 10.dp)
            .heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
            if (home) {
                Canvas(Modifier.size(24.dp)) {
                    val u = size.width / 24f
                    drawArc(primary, -1f, 278f, false, Offset(2.1f*u,2.1f*u), Size(19.8f*u,19.8f*u),
                        style = Stroke(3.8f*u, cap = StrokeCap.Round))
                    drawCircle(lerp(primary, Color(0xff5886ad), .48f), 3.35f*u, Offset(19.2f*u,4.8f*u))
                }
                Spacer(Modifier.width(9.dp))
            }
            kit.Label(title, Modifier.weight(1f), 24, colors.text, true)
            actions()
        }
    }
}

@Composable internal fun HeaderIcon(@DrawableRes icon: Int, label: String, click: () -> Unit) {
    Box(Modifier.size(46.dp, 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = click)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(37.dp).shadow(3.dp, CircleShape, ambientColor = Color.Black.copy(.16f),
                spotColor = Color.Black.copy(.18f))
            .background(lerp(colors.card, colors.surface, .25f), CircleShape)
            .border(1.dp, colors.text.copy(.06f), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(icon, colors.text, 19.dp)
        }
    }
}

@Composable internal fun PodsDock(tabs: List<Tab>, selected: Int, select: (Int) -> Unit) {
    val dark = colors.surface.luminance() < .4f
    val shape = RoundedCornerShape(50)
    val width = if (LocalDensity.current.fontScale > 1.12f || NativeLanguage.english) 322.dp else 276.dp
    Box(Modifier.fillMaxWidth()
        .navigationBarsPadding().padding(start = 10.dp, end = 10.dp, top = 11.dp, bottom = 14.dp),
        contentAlignment = Alignment.Center) {
        Row(Modifier.width(width).shadow(8.dp, shape, ambientColor = Color.Black.copy(.18f),
                spotColor = Color.Black.copy(.16f))
            .background(lerp(colors.card, colors.surface, if (dark) .18f else .58f).copy(.97f), shape)
            .border(1.dp, colors.text.copy(.105f), shape).padding(4.dp).selectableGroup(),
            verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, tab ->
                val active = selected == i
                val tint by animateColorAsState(if (active) colors.primary else colors.text.copy(.78f))
                val fill by animateColorAsState(if (active) colors.primary.copy(if (dark) .15f else .13f) else Color.Transparent)
                Column(Modifier.weight(1f).clip(shape).background(fill)
                    .selectable(active, role = Role.Tab, onClick = { select(i) })
                    .semantics { contentDescription = tab.title }
                    .heightIn(min = 51.dp).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                    Image(tab.icon, null, Modifier.size(23.dp), colorFilter = ColorFilter.tint(tint))
                    kit.Label(tab.title, size = 11, color = tint, bold = active)
                }
            }
        }
    }
}
