package dev.pedroz.opods

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.*
import org.json.JSONObject

internal fun JSONObject.mistStyle() = MistStyle.from(optInt("mistStyle"))

internal fun JSONObject.tuning(style: MistStyle) = MistTuning(
    optInt(style.strengthKey, MistTuning.DEFAULT).coerceIn(MistTuning.steps),
    optInt(style.inertiaKey, MistTuning.DEFAULT).coerceIn(MistTuning.steps),
)

@Composable internal fun Mist(
    env: JSONObject, preview: Boolean, address: String? = null, modelWidth: Dp = Dp.Unspecified,
) {
    val style = env.mistStyle()
    val reactive = env.optBoolean("musicReactive")
    val spectrum = remember(reactive, address) { mutableStateOf(emptyList<Double>()) }
    DisposableEffect(reactive, preview, address) {
        val meter = Live.music?.takeIf { reactive && !preview && address != null }
        meter?.listen(address) { spectrum.value = it }
        onDispose { meter?.listen(null, null) }
    }
    MistLayer(style, modelWidth = modelWidth, tuning = env.tuning(style),
        sample = reactive && preview, spectrum = spectrum.takeIf { reactive && !preview })
}

@Composable internal fun MistLayer(
    style: MistStyle = MistStyle.Drift,
    speed: Float = 1f,
    active: Boolean = true,
    modelWidth: Dp = Dp.Unspecified,
    tuning: MistTuning = MistTuning(),
    sample: Boolean = false,
    spectrum: State<List<Double>>? = null,
    thumbnail: Boolean = false,
) {
    var visible by remember { mutableStateOf(true) }
    val resources = LocalResources.current
    val motion = remember(style) { MistMotion(style) }
    val primary = colors.primary
    val dark = colors.surface.luminance() < .35f
    val key = remember(primary, dark) { mistTint(primary, -8f, dark) }
    val fill = remember(primary, dark) { mistTint(primary, 32f, dark) }
    val painter = remember(resources, motion, key, fill, dark) {
        val gpu = if (Build.VERSION.SDK_INT >= 33) {
            runCatching { MistShader(resources, motion, key, fill, dark) }.getOrNull()
        } else null
        gpu ?: MistRaster(motion, key, fill, dark)
    }
    val fps = when {
        thumbnail -> 20
        sample || spectrum != null -> 0 // Follow vsync between FFT samples.
        else -> 30
    }
    val time by rememberAmbientTime(active && visible, speed, fps)
    Canvas(Modifier.fillMaxSize().onGloballyPositioned {
        visible = !it.boundsInWindow().isEmpty
    }) {
        val t = time
        motion.advance(t, spectrum?.value.orEmpty(), sample, tuning)
        inModelPane(modelWidth) { origin, canvasSize ->
            if (size.minDimension <= 0f) return@inModelPane
            painter.draw(this, origin.x, canvasSize.width, t)
            motion.stars?.let { drawStars(it, key, fill, dark, thumbnail) }
        }
    }
}

internal fun mistTint(color: Color, hueShift: Float, dark: Boolean): Color {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(color.toArgb(), hsl)
    hsl[0] = (hsl[0] + hueShift + 360f) % 360f
    hsl[1] = (hsl[1] * 1.8f).coerceIn(0f, 0.78f)
    hsl[2] = if (dark) 0.45f else 0.56f
    return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
}

private fun DrawScope.drawStars(field: StarField, key: Color, fill: Color, dark: Boolean, thumbnail: Boolean) {
    val scale = size.width / (size.width / size.height).coerceIn(.82f, 1.35f)
    val dot = (if (thumbnail) .72.dp else 1.18.dp).toPx()
    val tint = if (dark) lerp(key, Color.White, .73f) else lerp(key, fill, .68f)
    val limit = if (thumbnail) 30 else field.stars.size
    for (i in 0 until limit) {
        val star = field.stars[i]
        val position = Offset(center.x + star.x * scale, size.height * (.505f + star.y))
        val alpha = star.opacity * if (dark) .88f else .69f
        val radius = dot * (.31f + .78f * star.depth)
        if (star.depth > .8f) drawCircle(tint, radius * 2.5f, position, alpha * .14f)
        drawCircle(tint, radius, position, alpha)
    }
}

private interface MistPainter {
    fun draw(scope: DrawScope, left: Float, width: Float, time: Float)
}

@RequiresApi(33)
internal fun createMistShader(resources: Resources, style: MistStyle): RuntimeShader {
    val material = when (style) {
        MistStyle.Drift -> R.raw.mist_drift
        MistStyle.Tide -> R.raw.mist_tide
        MistStyle.Aurora -> R.raw.mist_aurora
        MistStyle.Nebula -> R.raw.mist_nebula
    }
    fun read(id: Int) = resources.openRawResource(id).bufferedReader().use { it.readText() }
    return RuntimeShader(read(R.raw.mist) + "\n" + read(material))
}

@RequiresApi(33)
private class MistShader(
    resources: Resources, val motion: MistMotion, key: Color, fill: Color, dark: Boolean,
) : MistPainter {
    private val shader = createMistShader(resources, motion.style)
    private val paint = Paint().also { it.shader = shader }
    private val data = motion.field?.let { Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888) }
    private var revision = -1

    init {
        shader.setFloatUniform("uDark", if (dark) 1f else 0f)
        shader.setFloatUniform("uKey", key.red, key.green, key.blue)
        shader.setFloatUniform("uFill", fill.red, fill.green, fill.blue)
        motion.field?.let { shader.setFloatUniform("uGrid", it.width.toFloat(), it.height.toFloat()) }
    }

    override fun draw(scope: DrawScope, left: Float, width: Float, time: Float) {
        shader.setFloatUniform("uSize", scope.size.width, scope.size.height)
        shader.setFloatUniform("uTime", time)
        with(motion.sound) { shader.setFloatUniform("uBands", bass, mid, high) }
        motion.field?.let { field ->
            if (revision != field.revision) {
                val bitmap = checkNotNull(data)
                bitmap.setPixels(field.pixels, 0, field.width, 0, 0, field.width, field.height)
                val input = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                input.filterMode = BitmapShader.FILTER_MODE_LINEAR
                shader.setInputBuffer("uField", input)
                revision = field.revision
            }
            shader.setFloatUniform("uBlend", field.blend)
        }
        if (motion.style == MistStyle.Tide) shader.setFloatUniform("uTide", motion.swell, motion.wake)
        motion.stars?.let { shader.setFloatUniform("uExpansion", it.expansion) }
        scope.drawContext.canvas.nativeCanvas.drawRect(left, 0f, left + width, scope.size.height, paint)
    }
}

/** Android 8–12 and shader failures use the same motion states at lower spatial resolution. */
private class MistRaster(val motion: MistMotion, key: Color, fill: Color, dark: Boolean) : MistPainter {
    private val w = 84
    private val h = 48
    private val pixels = IntArray(w * h)
    private val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()
    private val colors = IntArray(w) { lerp(key, fill, it.toFloat() / w).toArgb() and 0xffffff }
    private val alpha = if (dark) 94f else 73f

    override fun draw(scope: DrawScope, left: Float, width: Float, time: Float) {
        val aspect = (scope.size.width / scope.size.height).coerceIn(.82f, 1.35f)
        val field = motion.field
        val expansion = motion.stars?.expansion ?: 0f
        for (i in 0 until w) {
            val x = ((i + .5f) / w - .5f) * 1.6f
            val side = ((.8f - abs(x)) * 3.8f).coerceIn(0f, 1f)
            val wave = sin(6f * x + time * .72f)
            for (j in 0 until h) {
                val y = (j + .5f) / h - .5f
                val density = when (motion.style) {
                    MistStyle.Drift -> checkNotNull(field).sampleAt(i, j)
                    MistStyle.Tide -> {
                        val r = sqrt(x * x * .71f + y * y * 1.46f) - .019f * wave
                        val front = (r - .22f - .066f * motion.swell) * 17f
                        val wake = (r - .31f - .077f * motion.wake) * 14f
                        exp(-front * front) + .73f * exp(-wake * wake)
                    }
                    MistStyle.Aurora -> {
                        val lift = (checkNotNull(field).sampleAt(i, j) - .5f) * .31f
                        val a = (y + lift + x * .125f - .108f * wave) * 13f
                        val b = (y + lift * .62f + .10f * cos(7f * x + time * .62f)) * 10f
                        exp(-a * a) + .74f * exp(-b * b)
                    }
                    MistStyle.Nebula -> {
                        val d = (y + .21f * x + .055f * wave) * 7f / (1f + expansion * .31f)
                        (.75f + .24f * sin(17f * x + time)) * exp(-d * d)
                    }
                }
                val fade = ((.41f - abs(y)) * 5f).coerceIn(0f, 1f) * side
                pixels[j * w + i] = colors[i] or ((density * fade * alpha).toInt() shl 24)
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        val radius = scope.size.width / aspect * .8f
        bounds.set(scope.center.x - radius, 0f, scope.center.x + radius, scope.size.height)
        scope.drawContext.canvas.nativeCanvas.drawBitmap(bitmap, null, bounds, paint)
    }

    private fun MistField.sampleAt(x: Int, y: Int): Float {
        val row = (((y + .5f) / h - .05f) * height / .9f).toInt().coerceIn(0, height - 1)
        val pixel = pixels[row * width + x * width / w]
        val a = (pixel ushr 16) and 255
        val b = (pixel ushr 8) and 255
        return (a + (b - a) * blend) / 255f
    }
}
