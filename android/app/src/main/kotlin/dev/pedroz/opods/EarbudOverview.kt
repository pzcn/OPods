package dev.pedroz.opods

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

@Composable internal fun Screen.DashboardWithOverview(
    scroll: ScrollState, bottom: Dp, position: DashboardPosition, cards: @Composable (Dp) -> Unit,
) {
    val panes = LocalPodsLayout.current
    val fixed = panes.split || panes.tabletop
    val overviewBottom = when {
        panes.tabletop -> 10.dp
        panes.split -> WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
            if (panes.rail) 20.dp else 100.dp
        else -> 0.dp
    }
    val localPlaying = s.online && s.frame.optBoolean("playing")
    val playing = (s.preview || !s.syncingControls) && (localPlaying || s.device.arr("peers").objects().any {
        !it.optBoolean("local") && it.optBoolean("connected") && it.optBoolean("playing")
    })
    val artwork = s.artwork
    val choose = artwork.str("status") == "choose" && artwork.arr("choices").length() > 0
    val thumbnail = LocalLobbyThumbnail.current
    // Fade only the title and one model. Battery, actions and cards always follow the live device.
    // The lobby already owns the shared element during navigation and predictive back.
    val skipFade = thumbnail != null || readOnly || LocalPageLeaving.current
    val current = key(s.deviceId) { rememberUpdatedState(this) }
    var displayed by remember(skipFade) { mutableStateOf(current) }
    val opacity = remember(skipFade) { Animatable(1f) }
    val exiting = !skipFade && displayed.value.s.deviceId != s.deviceId
    val hero = if (exiting) displayed.value else this
    // Cancel a pending turn if navigation or a device handoff replaces this dashboard.
    var openingLobby by remember(s.deviceId, LocalPageLeaving.current, LocalDashboardDetail.current) {
        mutableStateOf(false)
    }
    BackHandler(enabled = openingLobby) { openingLobby = false }
    fun openLobby() {
        openingLobby = false
        go(Page.Lobby)
    }
    LaunchedEffect(s.deviceId, skipFade) {
        if (exiting) opacity.animateTo(0f, tween(120))
        displayed = current
        if (opacity.value < 1f) opacity.animateTo(1f, tween(180))
    }
    if (exiting && !s.preview) {
        val still = artwork.str("modelPath").ifBlank { artwork.str("path") }
        LaunchedEffect(still) { ProductBitmapCache.load(still) }
    }
    val fade = Modifier.graphicsLayer { alpha = opacity.value }
    val heroArt = hero.s.artwork
    val hasVisual = if (thumbnail != null) thumbnail.isNotBlank()
        else hero.s.preview || heroArt.str("path").isNotBlank() || heroArt.str("modelPath").isNotBlank()
    val accent = secondaryAccent(colors.primary)
    val heroBackdrop = if (LocalGlassMode.current != GlassMode.Off && glassAvailable) {
        rememberLayerBackdrop(backgroundColor = colors.surface)
    } else null
    var heroHeight by remember { mutableFloatStateOf(0f) }
    var heroTop by remember { mutableFloatStateOf(0f) }
    var modelCenterY by remember { mutableFloatStateOf(Float.NaN) }
    val mistShiftY = if (heroHeight > 0f && !modelCenterY.isNaN()) {
        (modelCenterY - heroTop) - heroHeight * 0.505f
    } else 0f
    DashboardFeed(scroll, bottom, position = position, cards = cards, background = {
        val layer = if (heroBackdrop != null) Modifier.layerBackdrop(heroBackdrop) else Modifier
        Box(Modifier.matchParentSize().then(layer).onGloballyPositioned {
            heroHeight = it.size.height.toFloat()
            heroTop = it.positionInRoot().y
        }) {
            HeroGlow(accent, localPlaying, mistShiftY, if (panes.split) panes.leadingWidth else Dp.Unspecified)
            if (panes.split) HeroPaneFade(panes.leadingWidth)
        }
    }, overview = {
        Column(Modifier.widthIn(max = dashboardMaxWidth).fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top))
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = overviewBottom)) {
            DeviceHeader(playing, accent, heroBackdrop, hero.s.name, fade.clickable(enabled = !exiting) { go(Page.Device) }) {
                if (exiting) openLobby() else openingLobby = true
            }
            Spacer(Modifier.height(if (hasVisual) 2.dp else 10.dp))
            val stage = if (fixed) Modifier.weight(1f) else Modifier
            BoxWithConstraints(stage.align(Alignment.CenterHorizontally).widthIn(max = 568.dp).fillMaxWidth(),
                contentAlignment = Alignment.Center) {
                val side = (maxWidth * .21f).coerceIn(54.dp, 72.dp)
                // The two lines share a fixed baseline with the L/R percentages and wear state.
                val caseBand = 36.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.35f)
                val preferred = when {
                    !hasVisual -> 116.dp
                    fixed || panes.tablet -> (maxWidth * .78f).coerceAtMost(352.dp)
                    else -> (maxWidth * .68f).coerceIn(192.dp, 248.dp)
                }
                val model = preferred.coerceAtMost((maxHeight - caseBand).coerceAtLeast(0.dp))
                val breathingRoom = if (fixed) ((maxHeight - model - caseBand) / 2).coerceIn(0.dp, 72.dp) else 0.dp
                Box(Modifier.fillMaxWidth().height(model + caseBand + breathingRoom)) {
                    key(hero.s.deviceId) {
                        Box(Modifier.align(Alignment.TopCenter).size(model)
                            .onGloballyPositioned { modelCenterY = it.positionInRoot().y + it.size.height / 2f }
                            .earbudHero(hero.s.deviceId.lowercase(), dashboard = true).then(fade)) {
                            hero.ProductStage(hasVisual, choose, exiting, scroll, position, if (openingLobby) ::openLobby else null)
                        }
                    }
                    key(s.deviceId) {
                        BatteryRing(0, Modifier.align(Alignment.BottomStart).width(side))
                        BatteryRing(1, Modifier.align(Alignment.BottomEnd).width(side))
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = side + 4.dp).padding(bottom = 2.dp)
                        .clickable { go(Page.Power) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        key(s.deviceId) {
                            RemainingCharge()
                            CaseCharge()
                        }
                    }
                }
            }
            if (choose && s.phase !in connectingPhases) {
                Spacer(Modifier.height(10.dp))
                kit.Action(tr("选择你的配色", "Choose your color"), Modifier.align(Alignment.CenterHorizontally)) {
                    go(Page.Device)
                }
            }
        }
    })
}

private val chargingColor = Color(0xFFE59819)
private val connectingPhases = setOf("connecting", "identifying", "reconnecting")
internal val PodsState.canReconnect get() = !online && saved != null && phase !in connectingPhases

/** Shift the seed toward its neighboring hue, retaining neutral themes. */
private fun secondaryAccent(primary: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(primary.toArgb(), hsv)
    return Color.hsv((hsv[0] + 35f) % 360f, hsv[1] * .72f, hsv[2])
}

// The fade starts behind the inner battery ring and finishes under the cards.
@Composable private fun BoxScope.HeroPaneFade(leadingWidth: Dp) {
    val surface = colors.surface
    Spacer(Modifier.fillMaxSize().padding(start = leadingWidth * .8f).drawWithCache {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val fade = Brush.horizontalGradient(
            0f to surface.copy(0f), .2f to surface.copy(.08f), .48f to surface.copy(.5f),
            .76f to surface.copy(.92f), .96f to surface,
            startX = if (rtl) size.width else 0f,
            endX = if (rtl) 0f else size.width,
        )
        onDrawBehind { drawRect(fade) }
    })
}

@Composable private fun Screen.HeroGlow(
    secondary: Color, localPlaying: Boolean, mistShiftY: Float, modelWidth: Dp,
) {
    val c = colors
    val (intensity, tint) = when {
        !s.online -> .36f to .28f
        else -> when (s.effective("anc")) {
            2, 6 -> .96f to .68f
            7, 10, in adaptiveLevels -> 1f to .52f
            4 -> 1f to .28f
            3, 5, 8 -> .92f to .34f
            else -> .88f to .44f
        }
    }
    val alpha = (if (c.surface.luminance() < .35f) .28f else .20f) * intensity
    // Only some artwork records carry an actual color. A protocol color ID is not an RGB value.
    val swatch = s.artwork.takeUnless { it.optBoolean("defaultImage") }?.str("colorHex")
        ?.takeIf { s.color != null && it.length == 7 && it.startsWith('#') }?.drop(1)?.toIntOrNull(16)
    val glow = if (swatch == null) secondary else lerp(secondary, Color(swatch or 0xFF000000.toInt()), .35f)
    val left by animateColorAsState(lerp(c.primary, glow, tint * .32f).copy(alpha),
        tween(520, easing = EaseOutCubic), label = "Left glow")
    val right by animateColorAsState(lerp(glow, c.primary, (1f - tint) * .30f).copy(alpha),
        tween(520, easing = EaseOutCubic), label = "Right glow")
    Canvas(Modifier.fillMaxSize()) {
        inModelPane(modelWidth) { origin, canvasSize ->
            val radius = size.minDimension * .78f
            drawRect(Brush.radialGradient(listOf(left, left.copy(0f)),
                Offset(.21f * size.width, .50f * size.height), radius), origin, canvasSize)
            drawRect(Brush.radialGradient(listOf(right, right.copy(0f)),
                Offset(.82f * size.width, .62f * size.height), radius), origin, canvasSize)
        }
    }
    var inView by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { inView = it.boundsInWindow().height > 0f }
        .graphicsLayer { translationY = mistShiftY }) {
        if (inView && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            AnimatedVisibility(localPlaying && env.optBoolean("playbackEffects", true),
                enter = fadeIn(tween(720)), exit = fadeOut(tween(if (env.optBoolean("musicReactive")) 1250 else 520))) {
                Mist(env, false, s.address, modelWidth)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        .72f to c.surface.copy(0f), 1f to c.surface)))
}

@Composable private fun Screen.ProductStage(
    hasVisual: Boolean, choose: Boolean, exiting: Boolean, scroll: ScrollState, position: DashboardPosition,
    onFront: (() -> Unit)?,
) {
    val dark = colors.surface.luminance() < .35f
    val inspector = LocalModelInspect.current
    val inspecting = inspector?.active == true
    var heroBounds by remember { mutableStateOf<Rect?>(null) }
    var pendingZoom by remember(inspector, scroll, exiting, onFront != null) { mutableStateOf<(() -> Unit)?>(null) }
    BackHandler(enabled = pendingZoom != null) { pendingZoom = null }
    pendingZoom?.let { zoom ->
        LaunchedEffect(zoom) {
            try {
                scroll.animateScrollTo(0, tween(240, easing = EaseOutCubic))
                // Let placement publish the fully revealed origin before opening the overlay.
                withFrameNanos { }
                if (scroll.value == 0 && !scroll.isScrollInProgress && pendingZoom === zoom) zoom()
            } finally {
                pendingZoom = null
            }
        }
    }
    if (hasVisual) Canvas(Modifier.fillMaxSize()) {
        val position = Offset(center.x, size.height * .95f - 2.dp.toPx())
        scale(1f, .14f, position) {
            val radius = size.width * .36f
            drawCircle(Brush.radialGradient(listOf(Color.Black.copy(if (dark) .44f else .18f), Color.Transparent),
                position, radius), radius, position, alpha = if (inspecting) 0f else 1f)
        }
    }
    HeroProduct(Modifier.fillMaxSize()
        .onGloballyPositioned {
            val bounds = Rect(it.positionInRoot(), it.size.toSize())
            heroBounds = bounds
            if (inspecting && !readOnly) inspector.updateOrigin(bounds)
        }
        .graphicsLayer {
            alpha = if (inspecting) 0f else 1f
        }, paused = inspecting || exiting || pendingZoom != null, onFront = onFront) { yaw, paths, snapshot ->
        if (choose || (s.color == null && !s.preview)) go(Page.Device)
        else if (inspector != null) {
            val zoom = { inspector.show(heroBounds, yaw, paths, snapshot) }
            if (heroBounds?.let { position.obscuresModel(scroll, it) } == true) pendingZoom = zoom
            else zoom()
        }
    }
}

@Composable private fun <T> OverviewFade(
    value: T, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center,
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(value, modifier, contentAlignment = alignment, transitionSpec = {
        (fadeIn(tween(180, delayMillis = 80)) togetherWith fadeOut(tween(120)))
            .using(SizeTransform(clip = false) { _, _ -> tween(260) })
    }, label = "Overview status") { content(it) }
}

@Composable private fun Screen.DeviceHeader(
    playing: Boolean, secondary: Color, heroBackdrop: Backdrop?, name: String, titleModifier: Modifier, openLobby: () -> Unit,
) {
    val c = colors
    val working = !s.online && s.phase in connectingPhases
    val charging = (0..2).any { s.parts.optJSONObject(it)?.optBoolean("charging") == true }
    val lightColor = when {
        playing && (s.effective("anc") in listOf(2, 6) || s.product == "06E010") -> secondary
        playing -> c.primary
        charging -> chargingColor
        s.preview -> secondary
        s.online -> c.primary
        else -> c.muted
    }
    val led by animateColorAsState(lightColor, tween(260), label = "Connection light")
    val statusColor by animateColorAsState(when {
        playing -> lightColor
        s.online -> c.text.copy(.82f)
        else -> c.muted
    }, tween(260), label = "Connection text")
    val status = when {
        playing -> tr("正在播放", "Playing")
        s.preview -> tr("模拟预览", "Demo")
        s.syncingControls -> tr("正在同步…", "Syncing…")
        s.online -> tr("已连接", "Connected")
        working -> tr("正在连接", "Connecting")
        else -> tr("未连接", "Disconnected")
    }
    val action = when {
        s.preview -> tr("退出演示", "Exit demo")
        s.canReconnect -> tr("重新连接", "Reconnect")
        else -> null
    }
    val tap = if (action == null) Modifier else Modifier.semantics { contentDescription = action }
        .clickable(role = Role.Button) {
            if (s.preview) {
                command("endPreview")
                root(Page.Lobby)
            } else command("selectDevice", "address" to s.selected)
        }
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            BasicText(name.removePrefix("OPPO "), titleModifier,
                style = TextStyle(color = c.text, fontSize = 23.sp, lineHeight = 30.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-.6).sp),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Row(tap, verticalAlignment = Alignment.CenterVertically) {
                OverviewFade(playing) { showSound ->
                    if (showSound) Glyph(R.drawable.ic_card_sound, led, 14.dp)
                    else Box(Modifier.size(7.5.dp).background(led, CircleShape))
                }
                Spacer(Modifier.width(5.dp))
                val autoOff = !s.preview && !s.online && !working && !env.optBoolean("autoConnect", true)
                val text = if (autoOff) status + tr(" · 自动连接已关闭", " · Auto-connect off") else status
                OverviewFade(text, Modifier.weight(1f, fill = false), Alignment.CenterStart) {
                    kit.Label(it, size = 12, bold = true, color = statusColor)
                }
                if (s.preview) {
                    Spacer(Modifier.width(4.dp))
                    Glyph(R.drawable.ic_dash_close, c.muted, 12.dp)
                }
            }
        }
        HeaderIcon(R.drawable.ic_dash_devices, tr("切换耳机", "Switch earbuds"), heroBackdrop, openLobby)
        Spacer(Modifier.width(8.dp))
        HeaderIcon(R.drawable.ic_dash_edit, tr("编辑", "Edit"), heroBackdrop) { go(Page.Board) }
    }
}

/** Keep short battery values on one line without shrinking normal text. */
private fun Modifier.fitWidth() = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
    val factor = (constraints.maxWidth.toFloat() / p.width.coerceAtLeast(1)).coerceAtMost(1f)
    layout((p.width * factor).roundToInt(), (p.height * factor).roundToInt()) {
        p.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = factor
            scaleY = factor
        }
    }
}

@Composable private fun Screen.BatteryRing(index: Int, modifier: Modifier) {
    val part = s.parts.optJSONObject(index)
    val state = LivePart.read(part)
    val percent = part?.number("percent")?.takeIf { it in 0..100 }
    val charging = part?.optBoolean("charging") == true
    val docked = !charging && state.docked
    val c = colors
    val dark = c.surface.luminance() < .35f
    val tint by animateColorAsState(when {
        percent == null -> c.muted.copy(.25f)
        charging -> chargingColor
        percent <= 15 -> if (dark) Color(0xFFFF8783) else Color(0xFFC82E28)
        percent <= 30 -> Color(0xFFD9820B)
        else -> c.primary
    }, tween(260), label = "Battery color")
    val status = when {
        !s.online -> "—"
        charging -> tr("充电中", "Charging")
        state.worn -> tr("佩戴", "In ear")
        docked -> tr("入盒", "In case")
        state.wear != null -> tr("取出", "Out of case")
        else -> tr("在线", "Online")
    }
    val side = if (index == 0) tr("左耳", "Left") else tr("右耳", "Right")
    val lift by animateFloatAsState(when { state.worn -> -.1f; docked -> .08f; else -> 0f },
        tween(360, easing = EaseOutCubic), label = "Wearing position")
    val opacity by animateFloatAsState(when { !s.online -> .58f; docked -> .72f; else -> 1f },
        tween(260), label = "Earbud opacity")
    val charge = remember { Animatable((percent ?: 0) * 3.6f) }
    LaunchedEffect(percent) {
        charge.animateTo((percent ?: 0) * 3.6f, tween(400, easing = EaseOutCubic))
    }
    Column(modifier.clickable { go(Page.Power) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(50.dp).graphicsLayer {
            translationY = size.height * lift
            alpha = opacity
        }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round)
                // The translucent offline and docked layers clip anything outside their bounds.
                // A stroke straddles its path, so keep its outer edge inside the layer.
                inset(stroke.width / 2f) {
                    drawCircle(c.muted.copy(.16f), style = stroke)
                    if (charge.value > 0f) drawArc(tint, -90f, charge.value, false, style = stroke)
                }
            }
            val fill by animateColorAsState(if (state.worn) c.primary.copy(.14f) else c.card.copy(if (dark) .78f else .90f),
                tween(260), label = "Earbud fill")
            val letter by animateColorAsState(when { !s.online -> c.muted; state.worn -> c.primary; else -> c.text },
                tween(260), label = "Earbud letter")
            Box(Modifier.size(34.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
                BasicText(if (index == 0) "L" else "R", Modifier.semantics { contentDescription = side },
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold,
                        color = letter))
            }
            androidx.compose.animation.AnimatedVisibility(charging, Modifier.align(Alignment.TopEnd),
                enter = fadeIn(tween(180)), exit = fadeOut(tween(120))) {
                Box(Modifier.size(16.dp).background(chargingColor, CircleShape),
                    contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_dash_bolt, Color.White, 10.dp) }
            }
        }
        Spacer(Modifier.height(4.dp))
        val reading = if (s.online) percent?.let { "$it%" } ?: "—" else null
        OverviewFade(reading, Modifier.fitWidth()) { value ->
            if (value != null) kit.Label(value, size = 13, bold = true,
                color = when { percent == null -> c.muted; charging || percent <= 15 -> tint; else -> c.text })
        }
        OverviewFade(status, Modifier.fitWidth()) { caption ->
            kit.Label(caption, size = 11, bold = state.worn || charging,
                color = when { charging -> chargingColor; state.worn -> c.primary; else -> c.muted })
        }
    }
}

@Composable private fun Screen.RemainingCharge() {
    val minutes = currentForecast()?.minutes
    var last by remember { mutableStateOf(minutes) }
    if (minutes != null) SideEffect { last = minutes }
    AnimatedVisibility(minutes != null, enter = fadeIn(tween(180)), exit = fadeOut(tween(120))) {
        val duration = healthDuration((minutes ?: last ?: return@AnimatedVisibility) * 60)
        Row(Modifier.fitWidth(), verticalAlignment = Alignment.CenterVertically) {
            kit.Label(tr("预计还能听 ", "Est. playback "), size = 12, color = colors.muted)
            kit.Label(duration, size = 13, bold = true, color = colors.text)
        }
    }
}

private data class CaseReading(val percent: Int?, val charging: Boolean, val cached: Boolean, val online: Boolean)

@Composable private fun Screen.CaseCharge() {
    val part = s.parts.optJSONObject(2)
    val current = part?.number("percent")?.takeIf { it in 0..100 }
    var lastCase by remember(s.deviceId) { mutableStateOf<Int?>(null) }
    if (current != null && current > 0) SideEffect { lastCase = current }
    val percent = current ?: lastCase ?: s.saved?.number("lastCasePercent")?.takeIf { it in 1..100 }
    val charging = current != null && part.optBoolean("charging")
    val cached = current == null && percent != null
    OverviewFade(CaseReading(percent, charging, cached, s.online), Modifier.fitWidth()) { CaseLabel(it) }
}

@Composable private fun CaseLabel(reading: CaseReading) {
    val (percent, charging, cached, online) = reading
    val c = colors
    val labelColor = if (charging) chargingColor else c.muted
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (charging || cached) {
            Glyph(if (charging) R.drawable.ic_dash_bolt else R.drawable.ic_dash_history, labelColor, 15.dp)
            Spacer(Modifier.width(2.dp))
        }
        kit.Label(tr("充电盒", "Case"), size = 12, color = labelColor, bold = charging)
        if (charging || cached) {
            kit.Label(" · ", size = 12, color = labelColor)
            kit.Label(if (charging) tr("充电中", "Charging") else tr("上次", "Last known"),
                size = 12, color = labelColor, bold = charging)
        }
        if (percent != null || online) {
            Spacer(Modifier.width(6.dp))
            kit.Label(percent?.let { "$it%" } ?: "—", size = 14, bold = true, color = when {
                cached || percent == null -> c.muted
                charging -> chargingColor
                percent <= 15 -> if (c.surface.luminance() < .35f) Color(0xFFFF8783) else Color(0xFFC82E28)
                else -> c.text
            })
        }
    }
}

@Composable internal fun Screen.ControlOverview() {
    kit.Panel {
        val refreshing = s.device.optBoolean("refreshing")
        val working = !s.online && s.phase in connectingPhases
        Row(Modifier.fillMaxWidth().detailSelection(Page.Device).clickable { go(Page.Device) }
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(colors.primary.copy(.1f), RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_control_phones, colors.primary) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    kit.Label(s.name.removePrefix("OPPO "), Modifier.weight(1f, fill = false).clickable { go(Page.Device) },
                        17, bold = true, maxLines = 2)
                    if (s.preview) {
                        val exit = tr("退出演示", "Exit demo")
                        Box(Modifier.padding(start = 6.dp).size(22.dp).clip(CircleShape)
                            .semantics { contentDescription = exit }.clickable(role = Role.Button) {
                                command("endPreview")
                                root(Page.Lobby)
                            }, contentAlignment = Alignment.Center) {
                            Glyph(R.drawable.ic_dash_close, colors.muted, 14.dp)
                        }
                    }
                }
                when {
                    !s.online -> kit.Label(if (working) tr("正在连接…", "Connecting…") else tr("未连接", "Disconnected"),
                        size = 12, color = colors.muted)
                    s.syncingControls || refreshing -> kit.Label(tr("正在同步…", "Syncing…"), size = 12, color = colors.muted)
                    else -> FlowRow(Modifier.clickable { go(Page.Power) },
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MiniBattery(0, tr("左", "L"))
                        MiniBattery(2, tr("盒", "Case"))
                        MiniBattery(1, tr("右", "R"))
                    }
                }
            }
            Glyph(R.drawable.ic_card_go, colors.muted, 18.dp)
        }
        kit.DetailLink(Page.Power, s.fullPlayback()?.summary, icon = R.drawable.ic_control_trend) { go(Page.Power) }
        kit.DetailLink(Page.Listening, icon = R.drawable.ic_card_wear) { go(Page.Listening) }
        if (s.device.optJSONObject("posture") != null || "posture" in s.keys || "postureMonitor" in s.keys)
            kit.DetailLink(Page.Posture, icon = R.drawable.ic_card_posture) { go(Page.Posture) }
        val white = s.frame.obj("whiteNoise")
        val whitePlaying = white.str("deviceKey") == s.deviceId.uppercase() && white.optBoolean("playing")
        kit.DetailLink(Page.White, if (whitePlaying) tr("播放中", "Playing") else null, enabled = s.online, icon = R.drawable.ic_control_lotus) { go(Page.White) }
        if ("eco" in s.keys) Setting("eco", icon = R.drawable.ic_dash_power)
    }
}

@Composable private fun Screen.MiniBattery(index: Int, label: String) {
    val part = s.parts.optJSONObject(index)
    val percent = part?.number("percent")?.takeIf { it in 0..100 }
    val low = percent != null && percent <= 15
    val tint = if (low) {
        if (colors.surface.luminance() < .35f) Color(0xFFFF8783) else Color(0xFFB42424)
    } else colors.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (part?.optBoolean("charging") == true) Glyph(R.drawable.ic_dash_bolt, colors.primary, 12.dp)
        val value = percent?.let { "$it%" } ?: "—"
        kit.Label("$label $value", Modifier.background(tint.copy(.14f), RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp), 12, if (low) tint else colors.text.copy(.8f), true)
    }
}
