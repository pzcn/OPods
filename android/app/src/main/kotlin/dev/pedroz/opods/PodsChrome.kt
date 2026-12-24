package dev.pedroz.opods

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import kotlin.math.roundToInt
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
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

@Composable internal fun Screen.PodsHeader(page: Page) {
    Row(Modifier.fillMaxWidth().padding(start = 2.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val title = when (page) {
            Page.Home -> "OPods"
            Page.Control -> tr("耳机控制", "Earbud controls")
            else -> page.title
        }
        kit.Label(title, Modifier.weight(1f), 24, colors.text, true)
        if (page != Page.Settings) {
            HeaderIcon(R.drawable.ic_dash_devices, tr("切换耳机", "Switch earbuds")) { go(Page.Lobby) }
        }
    }
}

@Composable internal fun HeaderIcon(@DrawableRes icon: Int, label: String, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .86f else 1f, spring(.62f, 640f))
    val feedback = LocalHapticFeedback.current
    Box(Modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(CircleShape).clickable(interactionSource = interaction, indication = null, role = Role.Button) {
            feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            click()
        }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(46.dp)
            .background(lerp(colors.card, colors.surface, .56f).copy(.80f), CircleShape)
            .border(1.dp, colors.text.copy(.08f), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(icon, colors.text.copy(.80f), 20.dp)
        }
    }
}

@Composable internal fun PodsDock(tabs: List<Tab>, selected: Int, select: (Int) -> Unit) {
    val dark = colors.surface.luminance() < .4f
    val shape = RoundedCornerShape(50)
    val width = if (LocalDensity.current.fontScale > 1.25f || NativeLanguage.english) 312.dp else 274.dp
    val feedback = LocalHapticFeedback.current
    var cell by remember { mutableFloatStateOf(1f) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val maxIndex = tabs.lastIndex.toFloat()
    val target = drag?.roundToInt()?.coerceIn(tabs.indices) ?: selected
    val position by animateFloatAsState(drag ?: selected.toFloat(),
        if (drag == null) spring(.73f, 360f) else spring(1f, 2400f), label = "Dock position")
    val lift by animateFloatAsState(if (drag != null) 1f else 0f, spring(.7f, 440f), label = "Dock lift")
    val state = rememberDraggableState { dx ->
        val next = ((drag ?: selected.toFloat()) + dx / cell).coerceIn(-.15f, maxIndex + .15f)
        if (next.roundToInt() != drag?.roundToInt()) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        drag = next
    }
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp).padding(bottom = 21.dp),
        contentAlignment = Alignment.Center) {
        Box(Modifier.width(width).shadow(7.dp, shape, ambientColor = Color.Black.copy(.13f),
                spotColor = Color.Black.copy(.14f))
            .background(lerp(colors.card, colors.surface, if (dark) .22f else .58f).copy(.93f), shape)
            .border(1.dp, colors.text.copy(if (dark) .25f else .10f), shape)
            .padding(4.dp).onSizeChanged { cell = it.width.toFloat() / tabs.size }
            .draggable(state, Orientation.Horizontal, onDragStarted = {
                drag = (it.x / cell - .5f).coerceIn(0f, maxIndex)
            }, onDragStopped = { velocity ->
                val next = ((drag ?: selected.toFloat()) + velocity * .1f / cell).roundToInt().coerceIn(tabs.indices)
                drag = null
                if (next != selected) select(next)
            })) {
            val tint = if (dark) lerp(colors.surface, colors.primary, .025f) else lerp(colors.card, colors.primary, .18f)
            Box(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxWidth(1f / tabs.size).fillMaxHeight().graphicsLayer {
                    translationX = cell * position
                    val travel = abs((drag ?: selected.toFloat()) - position).coerceAtMost(1f)
                    scaleX = 1.05f + .23f * travel + .08f * lift
                    scaleY = 1f - .1f * travel + .07f * lift
                }.background(tint, shape))
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup()) {
                tabs.forEachIndexed { i, tab ->
                    val active = target == i
                    val ink by animateColorAsState(if (active) colors.primary else colors.text.copy(.78f), tween(170))
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    val scale by animateFloatAsState(when {
                        pressed -> .86f
                        active -> 1.08f
                        else -> 1f
                    }, spring(.55f, 470f))
                    Column(Modifier.weight(1f).fillMaxHeight()
                        .selectable(selected == i, interactionSource = source, indication = null, role = Role.Tab) {
                            if (selected != i) {
                                feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                select(i)
                            }
                        }.semantics { contentDescription = tab.title }
                        .heightIn(min = 54.dp).padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Image(tab.icon, null, Modifier.size(25.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                            colorFilter = ColorFilter.tint(ink))
                        kit.Label(tab.title, size = 10, color = ink, bold = active, maxLines = 1)
                    }
                }
            }
        }
    }
}
