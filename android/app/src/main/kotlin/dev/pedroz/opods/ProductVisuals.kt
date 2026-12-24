package dev.pedroz.opods

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable internal fun Screen.ProductPhoto() {
    if (s.preview) {
        val asset = if (s.deviceId == "preview:clip2") R.drawable.enco_clip2 else R.drawable.enco_x3
        Image(painterResource(asset), s.name, Modifier.fillMaxSize().padding(6.dp))
        return
    }
    val file = s.artwork.str("modelPath").ifBlank { s.artwork.str("path") }
    val bitmap by produceState<Bitmap?>(null, file) {
        value = null
        if (file.isNotBlank()) value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file) }
    }
    val current = bitmap
    if (current != null) Image(current.asImageBitmap(), s.name, Modifier.fillMaxSize().padding(12.dp))
    else Image(painterResource(R.drawable.ic_pods_buds), s.name, Modifier.size(118.dp), colorFilter = ColorFilter.tint(colors.primary))
}

@Composable internal fun Screen.ModelViewer() = key(s.deviceId, s.color) {
    var paths by remember { mutableStateOf<List<String>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    var yaw by remember { mutableDoubleStateOf(0.0) }
    var pitch by remember { mutableDoubleStateOf(FilamentModel.HOME_PITCH) }
    LaunchedEffect(attempt) {
        paths = null
        index = 0
        request("modelFetch", json("product" to s.product, "color" to s.color, "force" to (attempt > 0))) {
            paths = (it as? List<*>)?.filterIsInstance<String>().orEmpty()
        }
    }
    val path = paths?.getOrNull(index)
    Box(Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(path) {
        detectDragGestures { event, delta ->
            event.consume()
            yaw += delta.x * 2 * PI / size.width
            pitch = (pitch + delta.y * PI / size.height).coerceIn(-1.35, 1.35)
        }
    }, contentAlignment = Alignment.Center) {
        when {
            path == null -> ProductPhoto()
            path.endsWith(".mesh") -> key(path) {
                AndroidView(factory = { ctx -> ModelTexture(ctx, File(path)) { index++ } },
                    modifier = Modifier.fillMaxSize(), update = { it.pose(yaw, pitch) })
            }
            else -> Turntable(path, yaw) { index++ }
        }
    }
    Hint(when {
        paths == null -> tr("正在加载…", "Loading…")
        path == null -> tr("模型不可用，显示静态图片", "Model unavailable. Showing still image.")
        else -> tr("拖动旋转耳机", "Drag to rotate")
    })
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        kit.Action(tr("复位", "Reset")) { yaw = 0.0; pitch = FilamentModel.HOME_PITCH }
        kit.Action(tr("重新下载", "Download again"), enabled = paths != null) { attempt++ }
    }
}

/** Independent WebP frame rectangles, indexed without decoding the full turntable. */
internal class TurntableFrames(private val data: ByteArray) {
    private val bytes = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    private fun tag(i: Int) = String(data, i, 4, Charsets.US_ASCII)
    private fun u24(i: Int) = bytes.getInt(i) and 0xFFFFFF
    val width: Int
    val height: Int
    private val frames = mutableListOf<Pair<Int, Int>>()
    val count get() = frames.size
    init {
        require(data.size in 44..24*1024*1024 && tag(0) == "RIFF" && bytes.getInt(4) == data.size - 8)
        require(tag(8) == "WEBP" && tag(12) == "VP8X" && bytes.getInt(16) == 10 && data[20].toInt() and 2 != 0)
        width = u24(24) + 1
        height = u24(27) + 1
        require(width <= 2048 && height <= 2048)
        var pos = 30
        var animated = false
        while (pos < data.size) {
            val body = pos + 8
            require(body <= data.size)
            val length = bytes.getInt(pos + 4)
            require(length in 0..data.size - body)
            val end = body + length + (length and 1)
            require(end <= data.size)
            when (tag(pos)) {
                "ANIM" -> { require(!animated && length == 6); animated = true }
                "ANMF" -> {
                    require(animated && count < 720 && length >= 24 && data[body + 15].toInt() and 2 != 0)
                    require(2 * u24(body) + u24(body + 6) < width && 2 * u24(body + 3) + u24(body + 9) < height)
                    frames.add(body to length)
                }
            }
            pos = end
        }
        require(count >= 2)
    }

    fun decode(index: Int): Bitmap {
        val (body, length) = frames[index]
        val size = length - 16
        val image = ByteBuffer.allocate(30 + size).order(ByteOrder.LITTLE_ENDIAN)
        image.put(data, 0, 30).put(data, body + 16, size)
        image.putInt(4, image.capacity() - 8).put(20, (data[20].toInt() and 16).toByte())
        data.copyInto(image.array(), 24, body + 6, body + 12)
        val frame = checkNotNull(BitmapFactory.decodeByteArray(image.array(), 0, image.capacity()))
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bitmap).drawBitmap(frame, 2f * u24(body), 2f * u24(body + 3), null)
        frame.recycle()
        return bitmap
    }
}

@Composable private fun Turntable(path: String, yaw: Double, fail: () -> Unit) {
    val app = LocalContext.current.applicationContext
    var frame by remember(path) { mutableStateOf<Bitmap?>(null) }
    val angle by rememberUpdatedState(yaw)
    LaunchedEffect(path) {
        val file = File(path)
        val frames = withContext(Dispatchers.IO) {
            runCatching {
                require(ModelStill.validSource(File(app.filesDir, "artwork"), file) && file.length() in 44..24L * 1024 * 1024)
                TurntableFrames(file.readBytes())
            }.getOrNull()
        } ?: return@LaunchedEffect fail()
        snapshotFlow { Math.floorMod((angle / (2 * PI) * frames.count).roundToInt(), frames.count) }.collect { index ->
            val image = withContext(Dispatchers.Default) { runCatching { frames.decode(index) }.getOrNull() }
            if (image == null) fail() else {
                frame = image
                if (index == 0) ArtworkStore.saveStill(app, ModelStill(file)) { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
    frame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
}

@Composable internal fun Mist(env: JSONObject, preview: Boolean, address: String? = null) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val reactive = env.optBoolean("musicReactive")
    var spectrum by remember(address) { mutableStateOf(emptyList<Double>()) }
    DisposableEffect(reactive, address) {
        val meter = Live.music?.takeIf { reactive && !preview && address != null }
        meter?.listen(address) { spectrum = it }
        onDispose { meter?.listen(null, null) }
    }
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(owner) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val start = withFrameMillis { it }
            while (true) {
                withFrameMillis { time = (it - start) / 1000f }
                kotlinx.coroutines.delay(26)
            }
        }
    }
    val primary = colors.primary
    val dark = colors.surface.luminance() < 0.35f
    val style = env.optInt("mistStyle")
    val mist = remember { if (Build.VERSION.SDK_INT >= 33) createMist(context) else null }
    Canvas(Modifier.fillMaxSize()) {
        val t = time
        val levels = if (reactive && preview) List(4) { (sin(t * 4.0 + it * 0.8) + 1) / 2 } else if (reactive) spectrum else emptyList()
        if (mist != null) {
            mist.draw(this, primary, dark, style, t, levels)
        } else {
            val sizeBase = size.minDimension * (0.52f + (levels.maxOrNull()?.toFloat() ?: 0f) * .2f)
            for (i in 0..2) {
                val a = t * (.6f + style * .15f) + i * 2.09f
                val pos = center + Offset(cos(a) * size.width * .19f, sin(a) * size.height * .12f)
                drawCircle(Brush.radialGradient(listOf(primary.copy(.24f), Color.Transparent), pos, sizeBase), sizeBase, pos)
            }
        }
    }
}

private fun interface MistPainter {
    fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope, primary: Color, dark: Boolean, style: Int, time: Float, levels: List<Double>)
}

@RequiresApi(33)
private fun createMist(context: android.content.Context): MistPainter? = runCatching {
    val shader = RuntimeShader(context.resources.openRawResource(R.raw.mist).bufferedReader().use { it.readText() })
    val paint = android.graphics.Paint().apply { this.shader = shader }
    MistPainter { scope, primary, dark, style, time, bands ->
        shader.setFloatUniform("uSize", scope.size.width, scope.size.height)
        shader.setFloatUniform("uTime", time)
        shader.setFloatUniform("uStyle", style.toFloat())
        shader.setFloatUniform("uDark", if (dark) 1f else 0f)
        shader.setFloatUniform("uKey", primary.red, primary.green, primary.blue)
        shader.setFloatUniform("uFill", primary.green, primary.blue, primary.red)
        shader.setFloatUniform("uCount", if (bands.isEmpty()) 0f else 4f)
        if (bands.isNotEmpty()) {
            val a = FloatArray(4) { time * .34f + it * 1.57f }
            shader.setFloatUniform("uX0", FloatArray(4) { cos(a[it]) })
            shader.setFloatUniform("uY0", FloatArray(4) { sin(a[it]) })
            shader.setFloatUniform("uRadius0", FloatArray(4) { .12f + ((time + it * .22f) % .9f) * .46f })
            shader.setFloatUniform("uFocus0", FloatArray(4) { 6f })
            val levels = bands.chunked(max(1, bands.size / 4))
            shader.setFloatUniform("uPower0", FloatArray(4) { levels.getOrNull(it)?.average()?.toFloat() ?: 0f })
        }
        scope.drawContext.canvas.nativeCanvas.drawRect(0f, 0f, scope.size.width, scope.size.height, paint)
    }
}.getOrNull()
