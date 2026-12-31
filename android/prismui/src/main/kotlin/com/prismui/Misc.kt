package com.prismui

import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.prismui.foundation.BorderSide

/** The hairline that separates what sits on one surface. */
@Composable
fun Divider(modifier: Modifier = Modifier, height: Float = 16f, thickness: Float = 0f) {
    val color = DividerDefaults.color()
    Canvas(modifier.fillMaxWidth().height(height.dp).exactSizeDp(heightDp = height)) {
        // A Container of [thickness] centered in [height], bordered at its
        // bottom; a zero thickness is a hairline.
        val boxTop = (this.size.height - thickness * density) / 2
        val y = boxTop + thickness * density - (if (thickness == 0f) 0f else thickness * density / 2)
        drawLine(color, Offset(0f, y), Offset(this.size.width, y), strokeWidth = if (thickness == 0f) 0f else thickness * density)
    }
}

object DividerDefaults {
    @Composable
    @ReadOnlyComposable
    fun color(): Color = Theme.colorScheme.onSurface.copy(alpha = 0.14f)

    @Composable
    @ReadOnlyComposable
    fun borderSide(): BorderSide = BorderSide(color = color(), width = 0f)
}

/** Greys its content out, as Flutter's luminance color matrix does. */
@Composable
fun DisabledMask(status: Boolean = true, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val m = if (status && Build.VERSION.SDK_INT >= 31) Modifier.graphicsLayer {
        val matrix = android.graphics.ColorMatrix(
            floatArrayOf(
                0.2126f, 0.7152f, 0.0722f, 0f, 30f,
                0.2126f, 0.7152f, 0.0722f, 0f, 30f,
                0.2126f, 0.7152f, 0.0722f, 0f, 30f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        renderEffect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix)).asComposeRenderEffect()
    } else Modifier
    ExactBox(modifier.then(m)) { content() }
}

/** Lets hits through to its content only while [active]. */
@Composable
fun ActivateBox(active: Boolean = false, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val m = if (active) Modifier else Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                e.changes.forEach { it.consume() }
            }
        }
    }
    ExactBox(modifier.then(m)) { content() }
}
