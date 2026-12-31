package com.prismui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt


/**
 * Switches the theme in one frame and fades the frame before it out on top,
 * instead of lerping the theme and recomposing everything each frame.
 * Compose has no layer to read back synchronously, so the new theme shows
 * once the window's current frame is copied (a frame later).
 */
@Composable
fun ThemeCrossFade(
    theme: ThemeData,
    durationMillis: Long = kThemeAnimationDuration,
    content: @Composable (ThemeData) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val disable = LocalDisableAnimations.current
    var shown by remember { mutableStateOf(theme) }
    var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val controller = remember { AnimationController(scope, 1.0, durationMillis) }
    DisposableEffect(Unit) {
        val l: (AnimationStatus) -> Unit = { if (it == AnimationStatus.Completed) snapshot = null }
        controller.addStatusListener(l)
        onDispose { controller.removeStatusListener(l); controller.dispose() }
    }
    if (theme != shown) {
        LaunchedEffect(theme) {
            val window = (view.context as? Activity)?.window
            val b = bounds
            val image = if (!disable && window != null && view.isAttachedToWindow && b.width > 0 && b.height > 0) {
                capture(window, b)
            } else null
            snapshot = image
            shown = theme
            if (image != null) controller.forward(from = 0.0)
        }
    }
    androidx.compose.foundation.layout.Box(
        Modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val image = snapshot ?: return@drawWithContent
                val weight = (1 - controller.value).toFloat()
                if (weight <= 0f || image.width != size.width.roundToInt() || image.height != size.height.roundToInt()) return@drawWithContent
                // dstOut then plus mixes premultiplied pixels, so a translucent
                // window keeps its opacity through the fade.
                drawRect(Color.Black.copy(alpha = weight), blendMode = BlendMode.DstOut)
                drawImage(
                    image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(image.width, image.height),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    alpha = weight,
                    blendMode = BlendMode.Plus,
                )
            },
        propagateMinConstraints = true,
    ) { content(shown) }
}

private suspend fun capture(window: android.view.Window, b: Rect): ImageBitmap? {
    val w = b.width.roundToInt()
    val h = b.height.roundToInt()
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val src = android.graphics.Rect(b.left.roundToInt(), b.top.roundToInt(), b.left.roundToInt() + w, b.top.roundToInt() + h)
    return suspendCancellableCoroutine { cont ->
        try {
            PixelCopy.request(window, src, bitmap, { result ->
                cont.resume(if (result == PixelCopy.SUCCESS) bitmap.asImageBitmap() else null)
            }, Handler(Looper.getMainLooper()))
        } catch (e: IllegalArgumentException) {
            cont.resume(null)
        }
    }
}

@Suppress("unused") private val unusedOffset = Offset.Zero
