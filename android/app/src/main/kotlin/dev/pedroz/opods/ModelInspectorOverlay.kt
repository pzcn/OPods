package dev.pedroz.opods

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Stable
internal class ModelInspectState {
    var active by mutableStateOf(false)
        private set
    var open by mutableStateOf(false)
        private set
    var origin by mutableStateOf<Rect?>(null)
        private set
    var initialYaw by mutableDoubleStateOf(0.0)
        private set
    var initialPaths by mutableStateOf<List<String>?>(null)
        private set
    var initialSnapshot by mutableStateOf<Bitmap?>(null)
        private set
    private var onDismissed: (() -> Unit)? = null
    var releaseSpeed = 0f
        private set
    val progress = Animatable(0f)
    // Cancelling a back gesture must not cancel the animation that finishes dismissal.
    val backProgress = Animatable(0f)
    val expansion: Float get() = progress.value.coerceIn(0f, 1f) * (1f - backProgress.value.coerceIn(0f, 1f) * .45f)

    fun show(bounds: Rect?, yaw: Double, paths: List<String> = emptyList(), snapshot: Bitmap? = null) {
        if (active) return
        origin = bounds
        initialYaw = yaw
        initialPaths = paths.takeIf { it.isNotEmpty() }
        initialSnapshot = snapshot?.takeUnless { it.isRecycled }
        releaseSpeed = 0f
        active = true
        open = true
    }

    // Folding or resizing can move the dashboard while its model is hidden.
    fun updateOrigin(bounds: Rect) {
        if (active && !bounds.isEmpty) origin = bounds
    }

    fun dismiss(speed: Float = 0f, after: (() -> Unit)? = null) {
        if (!open) return
        releaseSpeed = speed
        onDismissed = after
        open = false
    }

    internal fun finishClose() {
        val cb = onDismissed
        onDismissed = null
        initialSnapshot = null
        initialPaths = null
        active = false
        cb?.invoke()
    }
}

internal val LocalModelInspect = staticCompositionLocalOf<ModelInspectState?> { null }

// Seek the same short arc while dragging, cancelling and settling. The user's yaw stays intact.
internal fun modelReturnYaw(yaw: Double, home: Double, expansion: Float): Double =
    if (expansion >= 1f) yaw else yaw - Math.IEEEremainder(yaw - home, 2 * PI) * (1f - expansion)

internal fun modelCloseMillis(expansion: Float, speed: Float): Int =
    (290f * expansion / (1f + speed * .1f)).roundToInt().coerceIn(100, 290)

@Composable
internal fun Screen.ModelInspectorOverlay(state: ModelInspectState) {
    if (!state.active) return

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val c = colors
    val dark = c.surface.luminance() < .35f
    var resetJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(state.open) {
        if (state.open) {
            state.progress.animateTo(1f, tween(380, easing = EaseOutCubic))
        } else {
            resetJob?.cancel()
            state.backProgress.stop()
            val duration = modelCloseMillis(state.expansion, state.releaseSpeed)
            val easing = if (state.backProgress.value > 0f) EaseOutCubic else EaseInOutCubic
            state.progress.animateTo(0f, tween(duration, easing = easing))
            state.backProgress.snapTo(0f)
            state.finishClose()
        }
    }

    // Consume repeated back events until the closing model has landed on the dashboard.
    PredictiveBackHandler(enabled = state.active) { events ->
        val speed = BackGestureSpeed()
        val animate = android.animation.ValueAnimator.areAnimatorsEnabled()
        try {
            events.collect { event ->
                if (state.open && animate) {
                    speed.add(event)
                    state.backProgress.snapTo(event.progress.coerceIn(0f, 1f))
                }
            }
            state.dismiss(speed.release())
        } catch (_: CancellationException) {
            if (state.open) scope.launch { state.backProgress.animateTo(0f, spring(0.8f, 450f)) }
        }
    }

    var paths by remember { mutableStateOf<List<String>?>(state.initialPaths) }
    var attempt by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    var yaw by remember { mutableDoubleStateOf(state.initialYaw) }
    var pitch by remember { mutableDoubleStateOf(FilamentModel.HOME_PITCH) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var spinning by remember { mutableStateOf(false) }
    var spinSpeed by remember { mutableDoubleStateOf(1.0 / 5.6) }

    LaunchedEffect(attempt) {
        if (attempt == 0 && paths != null) return@LaunchedEffect
        paths = null
        index = 0
        if (s.color != null && s.product.isNotBlank()) {
            request("modelFetch", json("product" to s.product, "color" to s.color, "force" to (attempt > 0))) {
                paths = (it as? List<*>)?.filterIsInstance<String>().orEmpty()
            }
        } else {
            paths = emptyList()
        }
    }

    val path = paths?.getOrNull(index)
    val hasModel = path != null
    val hasColors = s.artwork.arr("choices").length() > 1

    LaunchedEffect(spinning, path, state.open) {
        if (!spinning || !hasModel || !state.open) return@LaunchedEffect
        val startYaw = yaw
        val turn = 2 * PI
        var rotated = 0.0
        var last = withFrameNanos { it }
        val start = last
        while (rotated < turn) {
            val now = withFrameNanos { it }
            if (state.backProgress.value <= 0f) {
                rotated += spinStep((now - start) * 1e-9, (now - last) * 1e-9, spinSpeed)
            }
            yaw = startYaw + rotated.coerceAtMost(turn)
            last = now
        }
        yaw = startYaw
        spinning = false
    }

    fun resetPose() {
        spinning = false
        val startYaw = yaw
        val startPitch = pitch
        val startZoom = zoom
        val targetYaw = (startYaw / (2 * PI)).roundToInt() * 2 * PI
        resetJob?.cancel()
        resetJob = scope.launch {
            val anim = Animatable(0f)
            anim.animateTo(1f, tween(300, easing = EaseOutCubic)) {
                val k = value
                yaw = startYaw + (targetYaw - startYaw) * k
                pitch = startPitch + (FilamentModel.HOME_PITCH - startPitch) * k
                zoom = lerp(startZoom, 1f, k)
            }
        }
    }

    val t = state.expansion
    val reveal = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f)
    val scrimAlpha = (if (dark) 0.34f else if (Build.VERSION.SDK_INT >= 31) 0.16f else 0.42f) * t

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { if (state.open) state.dismiss() }
            .semantics { contentDescription = tr("耳机模型预览", "Earbud model preview") },
    ) {
        val fullW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val fullH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val edgePx = with(density) { 84.dp.toPx() } + WindowInsets.navigationBars.getBottom(density)
        // Allow room for the toolbar on nearly square inner displays. Preserve a usable
        // model on short landscape windows, where the controls can overlap empty corners.
        val shortEdge = min(fullW, fullH)
        val side = min(shortEdge * .86f, (fullH - 2f * edgePx) / 1.14f)
            .coerceAtLeast(shortEdge * .64f).coerceAtLeast(1f)
        val origin = state.origin
        val displayPitch = FilamentModel.HOME_PITCH + (pitch - FilamentModel.HOME_PITCH) * t
        // Only the renderer consumes the turn angle. Do not recompose the toolbar on every vsync.
        val displayYaw = { modelReturnYaw(yaw, state.initialYaw, t) }

        // Keep one square texture. Layout would clamp a zoomed width to the viewport
        // while still applying its full offset, moving the model out of the center.
        Box(
            Modifier
                .align(Alignment.Center)
                .size(with(density) { side.toDp() })
                .graphicsLayer {
                    val scale = lerp((origin?.width ?: side) / side, 1.14f * zoom, t)
                    scaleX = scale
                    scaleY = scale
                    translationX = ((origin?.center?.x ?: fullW / 2) - fullW / 2) * (1f - t)
                    translationY = ((origin?.center?.y ?: fullH / 2) - fullH / 2) * (1f - t)
                }
                .pointerInput(hasModel) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (hasModel) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                resetPose()
                            } else if (zoom != 1f) {
                                resetPose()
                            }
                        },
                        onTap = { /* consume tap on the earbud itself so it doesn't dismiss */ },
                    )
                }
                .pointerInput(path, side) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        resetJob?.cancel()
                        if (gestureZoom != 1f) {
                            zoom = (zoom * gestureZoom).coerceIn(1f, 2.5f)
                        }
                        if (hasModel) {
                            spinning = false
                            yaw += pan.x * 2.0 * PI / side
                            if (path.endsWith(".mesh")) {
                                pitch = (pitch + pan.y * PI / side).coerceIn(-1.35, 1.35)
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            var ready by remember(path) { mutableStateOf(false) }
            val snap = state.initialSnapshot?.takeUnless { it.isRecycled }
            if (!ready) {
                if (snap != null) Image(snap.asImageBitmap(), s.name, Modifier.fillMaxSize())
                else ProductPhoto(fullBleed = true)
            }
            if (path != null) key(path) {
                val fail = { if (paths?.getOrNull(index) == path) index++ }
                if (path.endsWith(".mesh")) {
                    AndroidView(
                        factory = { ctx ->
                            ModelTexture(
                                ctx,
                                File(path),
                                initialYaw = displayYaw(),
                                initialPitch = displayPitch,
                                onFirstFrame = { ready = true },
                                onError = fail,
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                        update = { it.pose(displayYaw(), displayPitch) },
                    )
                } else {
                    Turntable(
                        path = path,
                        yaw = displayYaw,
                        ready = { rate -> spinSpeed = rate; ready = true },
                        fail = fail,
                    )
                }
            }
        }

        // Floating glass toolbar at the bottom.
        if (reveal > 0.01f) {
            val pillSurface = c.card.copy(alpha = if (dark) 0.78f else 0.88f)
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 26.dp)
                    .graphicsLayer {
                        alpha = reveal
                        translationY = (1f - reveal) * with(density) { 18.dp.toPx() }
                    }
                    .dropShadow(
                        shape = CircleShape,
                        shadow = Shadow(radius = 14.dp, color = Color.Black, alpha = if (dark) 0.30f else 0.14f),
                    )
                    .clip(CircleShape)
                    .background(pillSurface, CircleShape)
                    .border(.8.dp, Color.White.copy(alpha = if (dark) 0.16f else 0.65f), CircleShape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasModel) {
                    if (android.animation.ValueAnimator.areAnimatorsEnabled()) InspectToolButton(
                        icon = if (spinning) R.drawable.ic_card_stop else R.drawable.ic_card_play,
                        label = if (spinning) tr("暂停旋转", "Pause rotation") else tr("旋转一周", "Rotate once"),
                        tint = if (spinning) c.primary else c.text,
                    ) {
                        resetJob?.cancel()
                        haptic.toggle(!spinning)
                        spinning = !spinning
                    }
                    InspectToolButton(
                        icon = R.drawable.ic_dash_refresh,
                        label = tr("回到正面", "Reset view"),
                    ) {
                        haptic.tick()
                        resetPose()
                    }
                } else if (paths != null && s.color != null && !s.preview) {
                    InspectToolButton(
                        icon = R.drawable.ic_dash_refresh,
                        label = tr("重新加载模型", "Reload model"),
                    ) { attempt++ }
                }
                if (hasColors) {
                    InspectToolButton(
                        icon = R.drawable.ic_dash_theme,
                        label = tr("切换配色", "Change color"),
                    ) { state.dismiss { go(Page.Device) } }
                }
                InspectToolButton(
                    icon = R.drawable.ic_dash_close,
                    label = tr("关闭预览", "Close preview"),
                ) { state.dismiss() }
            }
        }
    }
}

@Composable
private fun InspectToolButton(
    icon: Int,
    label: String,
    tint: Color = colors.text,
    click: () -> Unit,
) {
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = click)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, tint.copy(alpha = 0.90f), 20.dp)
    }
}
