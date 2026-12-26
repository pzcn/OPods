package dev.pedroz.opods

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.drawBackdrop

/** The parent clips the refracted backdrop to the portion of the signature already written. */
@Composable
internal fun SignatureLens(backdrop: Backdrop, modifier: Modifier) {
    val resources = LocalResources.current
    val accelerated = LocalView.current.isHardwareAccelerated
    val lens = remember(resources, accelerated) {
        if (Build.VERSION.SDK_INT >= 33 && accelerated) createSignatureLens(resources) else null
    }
    if (lens != null) {
        Box(modifier.drawBackdrop(backdrop, shape = { RectangleShape }, effects = lens))
    } else {
        // The effects modifier is disabled before Android 13. Replay the same layer directly
        // through the ink mask so the simpler magnifier still follows the live mist.
        var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Box(modifier.onGloballyPositioned { coordinates = it }.drawBehind {
            val target = coordinates?.takeIf { it.isAttached } ?: return@drawBehind
            val density = this
            scale(1.32f) {
                with(backdrop) { drawBackdrop(density, target, null, 1f) }
            }
        })
    }
}

@RequiresApi(33)
private fun createSignatureLens(resources: Resources): (BackdropEffectScope.() -> Unit)? = runCatching {
    val normals = BitmapFactory.decodeResource(resources, R.drawable.opods_normals)
    val field = BitmapShader(normals, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
    val shader = RuntimeShader(resources.openRawResource(R.raw.signature_lens).bufferedReader().use { it.readText() })
    // This is vector data. Colour management of the normal components would bend the light
    // differently in an HDR window.
    shader.setInputBuffer("normals", field)
    val effect: BackdropEffectScope.() -> Unit = {
        val reach = size.width * .14f
        padding = reach
        val scale = downscaleFactor.coerceAtLeast(1f)
        shader.setFloatUniform("fieldScale", normals.width * scale / size.width, normals.height * scale / size.height)
        shader.setFloatUniform("reach", reach / scale)
        renderEffect = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "mist").asComposeRenderEffect()
    }
    effect
}.getOrNull()
