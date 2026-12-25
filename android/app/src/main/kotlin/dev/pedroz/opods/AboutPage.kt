package dev.pedroz.opods

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun Screen.AboutScreen() {
    val c = colors
    val dark = c.surface.luminance() < .35f
    val scroll = rememberScrollState()
    val haptic = LocalHapticFeedback.current
    var heroHeight by remember { mutableIntStateOf(0) }
    var taps by remember { mutableIntStateOf(0) }
    val scrollProgress by remember {
        derivedStateOf { (scroll.value.toFloat() / heroHeight.coerceAtLeast(1)).coerceIn(0f, 1f) }
    }

    val version = env.str("appVersion", BuildConfig.VERSION_NAME)
    fun open(path: String) = command("openGitHub", "url" to "https://github.com/$path")
    fun tapVersion() {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        taps++
        if (taps >= 7) {
            taps = 0
            go(Page.Debug)
        } else if (taps >= 4) {
            val n = 7 - taps
            message(tr("再点击 $n 次打开调试设置", "$n more taps for debug settings"))
        }
    }

    kit.PageFrame(
        title = Page.About.title,
        headerStyle = HeaderStyle.Compact,
        back = back,
        actions = {},
        compactTitleAlpha = { scrollProgress },
    ) { innerPadding, scrollModifier ->
        val topPad = innerPadding.calculateTopPadding()
        Box(Modifier.fillMaxSize().background(c.surface), contentAlignment = Alignment.TopCenter) {
            AboutAmbientGlow(
                primary = c.primary,
                surface = c.surface,
                dark = dark,
                alphaProvider = { (1f - scrollProgress * 1.15f).coerceIn(0f, 1f) },
            )

            Column(
                modifier = Modifier.widthIn(max = 600.dp).fillMaxSize()
                    .scrollEndHaptic()
                    .then(scrollModifier)
                    .verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, top = topPad, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // On short screens let the header scroll naturally so its links stay reachable.
                val topPx = with(LocalDensity.current) { topPad.roundToPx() }
                val pinned by remember(topPx) {
                    derivedStateOf { heroHeight > 0 && heroHeight + topPx <= scroll.viewportSize }
                }
                AboutHeader(
                    version = version,
                    modifier = Modifier.fillMaxWidth().onSizeChanged { heroHeight = it.height }
                        .offset { IntOffset(0, if (pinned) scroll.value.coerceAtMost(heroHeight) else 0) },
                    progress = { if (pinned) scrollProgress else 0f },
                    onVersion = ::tapVersion,
                    onLicense = { open("pzcn/OPods/blob/main/LICENSE") },
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Section(tr("关于", "About"))
                    kit.Panel {
                        kit.Link(
                            tr("项目主页", "Project homepage"),
                            "github.com/pzcn/OPods",
                            icon = R.drawable.ic_dash_grid,
                        ) { open("pzcn/OPods") }
                        kit.Link(
                            tr("问题反馈", "Report an issue"),
                            tr("提交 Bug 或功能建议", "Submit a bug report or feature request"),
                            icon = R.drawable.ic_control_chat,
                        ) { open("pzcn/OPods/issues") }
                        kit.Link(
                            Page.Licenses.title,
                            tr("GPL-3.0 · 第三方开源组件许可", "GPL-3.0 · Open source licenses"),
                            icon = R.drawable.ic_dash_guide,
                        ) { go(Page.Licenses) }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Section(tr("致谢", "Credits"))
                    kit.Panel {
                        kit.Link(
                            "Miuix",
                            "compose-miuix-ui/miuix",
                            icon = R.drawable.ic_dash_theme,
                        ) { open("compose-miuix-ui/miuix") }
                        kit.Link(
                            "InstallerX Revived",
                            "wxxsfxyzm/InstallerX-Revived",
                            icon = R.drawable.ic_dash_stars,
                        ) { open("wxxsfxyzm/InstallerX-Revived") }
                        kit.Link(
                            "HeyMelody for Windows",
                            "swift-lee/heymelody-windows",
                            icon = R.drawable.ic_card_laptop,
                        ) { open("swift-lee/heymelody-windows") }
                    }
                }
                Text(
                    text = tr("独立开发，与设备厂商无隶属关系。", "Independently developed. Unaffiliated with the manufacturers."),
                    fontSize = 12.sp,
                    color = c.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun AboutHeader(
    version: String,
    modifier: Modifier,
    progress: () -> Float,
    onVersion: () -> Unit,
    onLicense: () -> Unit,
) {
    val c = colors
    val dark = c.surface.luminance() < .35f
    Column(
        modifier = modifier.padding(top = 26.dp, bottom = 16.dp, start = 8.dp, end = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(88.dp)
                .graphicsLayer {
                    val p = ((progress() - 0.32f) / 0.22f).coerceIn(0f, 1f)
                    alpha = 1f - p
                    scaleX = 1f - p * 0.06f
                    scaleY = 1f - p * 0.06f
                },
        ) {
            Image(
                painter = painterResource(R.drawable.ic_opods),
                contentDescription = null,
                modifier = Modifier
                    .size(86.dp)
                    .shadow(
                        elevation = if (dark) 18.dp else 12.dp,
                        shape = RoundedCornerShape(24.dp),
                        ambientColor = c.primary,
                        spotColor = c.primary,
                    )
                    .clip(RoundedCornerShape(24.dp)),
            )
        }

        Text(
            text = "OPods",
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.8).sp,
            color = c.text,
            modifier = Modifier
                .padding(top = 16.dp, bottom = 4.dp)
                .graphicsLayer {
                    val p = ((progress() - 0.18f) / 0.20f).coerceIn(0f, 1f)
                    alpha = 1f - p
                    scaleX = 1f - p * 0.05f
                    scaleY = 1f - p * 0.05f
                },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val p = ((progress() - 0.04f) / 0.18f).coerceIn(0f, 1f)
                    alpha = 1f - p
                    scaleX = 1f - p * 0.04f
                    scaleY = 1f - p * 0.04f
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val interactive by remember(progress) { derivedStateOf { progress() < .22f } }
            FlowRow(
                horizontalArrangement = Arrangement.Center,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = version,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.muted,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = interactive, onClick = onVersion)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Text(
                    text = "GPL-3.0 ↗",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.primary,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = interactive, onClick = onLicense)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            Text(
                text = tr("OPPO 与一加耳机伴侣", "Companion for OPPO and OnePlus earbuds"),
                fontSize = 13.sp,
                color = c.muted.copy(alpha = .82f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AboutAmbientGlow(
    primary: Color,
    surface: Color,
    dark: Boolean,
    alphaProvider: () -> Float,
) {
    val visible by remember(alphaProvider) { derivedStateOf { alphaProvider() > 0f } }
    if (!visible) return

    val companion = remember(primary) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(primary.toArgb(), hsv)
        Color.hsv((hsv[0] + 38f) % 360f, (hsv[1] * 0.78f).coerceIn(0f, 1f), hsv[2])
    }
    val cool = remember(primary) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(primary.toArgb(), hsv)
        Color.hsv((hsv[0] + 322f) % 360f, (hsv[1] * 0.70f).coerceIn(0f, 1f), hsv[2])
    }
    val animate = android.animation.ValueAnimator.areAnimatorsEnabled()
    val phase = if (animate) {
        val transition = rememberInfiniteTransition(label = "AboutGlow")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
            label = "AboutGlowPhase",
        )
    } else null

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(440.dp)
            .graphicsLayer { alpha = alphaProvider() },
    ) {
        val t = ((phase?.value ?: 0f) * 2.0 * PI).toFloat()
        val strength = if (dark) 0.30f else 0.22f
        val r1 = size.minDimension * 0.85f
        val r2 = size.minDimension * 0.78f
        val r3 = size.minDimension * 0.68f
        val c1 = Offset(size.width * (0.28f + 0.08f * sin(t)), size.height * (0.28f + 0.05f * cos(t)))
        val c2 = Offset(size.width * (0.76f + 0.07f * cos(t)), size.height * (0.34f + 0.06f * sin(t)))
        val c3 = Offset(size.width * (0.50f + 0.06f * sin(t + 1.4f)), size.height * 0.14f)

        drawRect(Brush.radialGradient(listOf(primary.copy(strength), Color.Transparent), c1, r1))
        drawRect(Brush.radialGradient(listOf(companion.copy(strength * 0.85f), Color.Transparent), c2, r2))
        drawRect(Brush.radialGradient(listOf(lerp(cool, primary, 0.35f).copy(strength * 0.72f), Color.Transparent), c3, r3))
        drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1.0f to surface))
    }
}
