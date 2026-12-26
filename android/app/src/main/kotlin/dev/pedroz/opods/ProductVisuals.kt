package dev.pedroz.opods

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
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
import kotlinx.coroutines.delay
import org.json.JSONObject

internal object ProductBitmapCache {
    // Catalog downloads have unique paths and ModelStill names include the model revision.
    // Avoid filesystem metadata calls during composition and budget decoded bytes, not files.
    private const val MAX_EDGE = 1536
    private val cache = object : android.util.LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun clear() {
        cache.evictAll()
        HeroModelMemory.clear()
    }

    fun peek(file: String) = if (file.isBlank()) null else cache.get(file)?.takeUnless { it.isRecycled }

    suspend fun load(file: String): Bitmap? {
        if (file.isBlank()) return null
        peek(file)?.let { return it }
        return withContext(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return@withContext null
            opts.inJustDecodeBounds = false
            opts.inSampleSize = 1
            val longest = maxOf(opts.outWidth, opts.outHeight)
            while (longest / opts.inSampleSize > MAX_EDGE) opts.inSampleSize *= 2
            BitmapFactory.decodeFile(file, opts)?.also { cache.put(file, it) }
        }
    }
}

@Composable internal fun Screen.ProductPhoto(fullBleed: Boolean = false) {
    val file = s.artwork.str("modelPath").ifBlank { s.artwork.str("path") }
    ProductImage(s.name, s.product, if (s.preview) "" else file, fullBleed, s.preview)
}

@Composable internal fun ProductImage(name: String?, product: String, file: String = "", fullBleed: Boolean = true,
    bundled: Boolean = true, scaleIcon: Boolean = false) {
    val cached = remember(file) { ProductBitmapCache.peek(file) }
    // Keep the previous still while a higher quality image for the same device decodes.
    // The lobby and dashboard key the image by device. Other uses are scoped to the file.
    val state by key(if (scaleIcon) product else file) {
        produceState(cached to (cached != null || file.isBlank()), file) {
            value = (cached ?: ProductBitmapCache.load(file)) to true
        }
    }
    val (current, settled) = state
    val asset = when (product) {
        "06E010" -> R.drawable.enco_clip2
        "067410" -> R.drawable.enco_x3
        else -> null
    }
    if (current != null) Image(current.asImageBitmap(), name, Modifier.fillMaxSize().padding(if (fullBleed) 0.dp else 12.dp))
    else if (!settled) Spacer(Modifier.fillMaxSize())
    else if (bundled && asset != null) Image(painterResource(asset), name, Modifier.fillMaxSize().padding(if (fullBleed) 0.dp else 6.dp))
    else Image(painterResource(R.drawable.ic_pods_buds), name,
        if (scaleIcon) Modifier.fillMaxSize(46f / 72f) else Modifier.size(if (fullBleed) 46.dp else 118.dp),
        colorFilter = ColorFilter.tint(colors.primary))
}

/** Same ramp and friction as the original turntable. Angular speeds are in turns per second. */
internal fun spinStep(elapsed: Double, dt: Double, speed: Double): Double {
    val t = (elapsed / .65).coerceIn(0.0, 1.0)
    return 2 * PI * speed * dt.coerceIn(0.0, .1) * (3 - 2 * t) * t * t
}

internal object HeroModelMemory {
    data class Entry(
        val paths: List<String>,
        val index: Int,
        val angle: Double,
        val speed: Double,
        val frame: Bitmap?,
    )

    private val entries = object : LinkedHashMap<String, Entry>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > 4
    }

    fun key(deviceId: String, product: String, color: Int?): String = "$deviceId|$product|$color"

    fun get(key: String): Entry? = synchronized(entries) {
        entries[key]?.let { e ->
            val bmp = e.frame?.takeUnless { it.isRecycled }
            if (bmp === e.frame) e else e.copy(frame = bmp)
        }
    }

    fun put(key: String, paths: List<String>, index: Int, angle: Double, speed: Double, frame: Bitmap?) = synchronized(entries) {
        entries[key] = Entry(paths, index, angle, speed, frame?.takeUnless { it.isRecycled })
    }

    fun clear() = synchronized(entries) { entries.clear() }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable internal fun Screen.HeroProduct(
    modifier: Modifier,
    paused: Boolean,
    onClick: (Double, List<String>, Bitmap?) -> Unit,
) = key(s.deviceId, s.product, s.color) {
    val color = s.color
    val thumbnail = LocalLobbyThumbnail.current
    val memKey = HeroModelMemory.key(s.deviceId, s.product, color)
    val cached = remember(memKey) { if (thumbnail != null) null else HeroModelMemory.get(memKey) }
    var paths by remember(memKey) { mutableStateOf(cached?.paths.orEmpty()) }
    var index by remember(memKey) { mutableIntStateOf(cached?.index ?: 0) }
    val stillFile = s.artwork.str("modelPath").ifBlank { s.artwork.str("path") }
    val auto = env.optBoolean("artworkAuto", true)
    LaunchedEffect(auto) {
        if (color != null && s.product.isNotBlank()) {
            request("modelFetch", json("product" to s.product, "color" to color)) { result ->
                val fetched = (result as? List<*>)?.filterIsInstance<String>().orEmpty()
                if (fetched != paths) {
                    paths = fetched
                    index = 0
                }
            }
        }
    }
    val path = paths.getOrNull(index)
    val owner = LocalLifecycleOwner.current
    val leaving = LocalPageLeaving.current
    val sharedTransitioning = LocalSharedScope.current?.isTransitionActive == true
    var visible by remember { mutableStateOf(true) }
    var width by remember { mutableFloatStateOf(1f) }
    var angle by remember(memKey) { mutableDoubleStateOf(cached?.angle ?: 0.0) }
    var speed by remember(memKey) { mutableDoubleStateOf(cached?.speed ?: (1.0 / 18)) }
    var loaded by remember(path) { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<Float?>(null) }
    val mesh = path?.endsWith(".mesh") == true
    var frozenFrame by remember(memKey) { mutableStateOf(cached?.frame) }
    var textureRef by remember(memKey) { mutableStateOf<ModelTexture?>(null) }
    var turntableFrame by remember(memKey) { mutableStateOf<Bitmap?>(null) }
    fun captureLiveFrame(): Bitmap? {
        val live = if (mesh) {
            val view = textureRef
            if (loaded && view != null && view.isAvailable && view.width > 0 && view.height > 0) {
                runCatching { view.bitmap }.getOrNull()
            } else null
        } else {
            turntableFrame?.takeUnless { it.isRecycled }
        }
        val chosen = live ?: frozenFrame?.takeUnless { it.isRecycled }
        if (chosen != null) frozenFrame = chosen
        return chosen
    }
    val drag = rememberDraggableState { dx -> angle += dx / width * 2 * PI }
    val freezeTexture = leaving || sharedTransitioning || thumbnail != null
    val snap = remember(freezeTexture, loaded, frozenFrame) {
        if (freezeTexture && mesh && loaded) {
            captureLiveFrame()
        } else {
            frozenFrame?.takeUnless { it.isRecycled }
        }
    }
    DisposableEffect(memKey) {
        onDispose {
            val frame = captureLiveFrame()
            if (paths.isNotEmpty() || frame != null) {
                HeroModelMemory.put(memKey, paths, index, angle, speed, frame)
            }
        }
    }
    LaunchedEffect(owner, path, loaded, visible, s.online, dragging, paused, freezeTexture) {
        if (paused || freezeTexture || !loaded || !visible || dragging || !android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            release?.let { velocity ->
                release = null
                var v = (velocity / width).coerceIn(-3f, 3f).toDouble()
                if (abs(v) >= .15) {
                    var last = withFrameNanos { it }
                    while (abs(v) > .01) {
                        val now = withFrameNanos { it }
                        val dt = ((now - last) * 1e-9).coerceAtMost(.1)
                        last = now
                        val next = v * .002.pow(dt)
                        angle += (next - v) / ln(.002) * 2 * PI
                        v = next
                    }
                }
                delay(2200)
            }
            if (s.online) {
                var last = withFrameNanos { it }
                val start = last
                while (true) {
                    val now = withFrameNanos { it }
                    angle = (angle + spinStep((now - start) * 1e-9, (now - last) * 1e-9, speed)) % (2 * PI)
                    last = now
                }
            }
        }
    }
    Box(modifier.onGloballyPositioned {
        width = it.size.width.coerceAtLeast(1).toFloat()
        visible = !it.boundsInWindow().isEmpty
    }.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = !paused && !leaving,
    ) {
        val live = captureLiveFrame()
        HeroModelMemory.put(memKey, paths, index, angle, speed, live)
        onClick(angle, paths, live)
    }
        .draggable(drag, Orientation.Horizontal, enabled = loaded && !paused && !freezeTexture,
            onDragStarted = { dragging = true }, onDragStopped = { release = it; dragging = false }),
        contentAlignment = Alignment.Center) {
        // WebP keeps its current frame while paused. Only a detached mesh needs a still.
        if (!loaded || (mesh && freezeTexture)) {
            if (thumbnail == null && snap != null && !snap.isRecycled) {
                Image(snap.asImageBitmap(), s.name, Modifier.fillMaxSize())
            } else {
                ProductImage(s.name, s.product, thumbnail ?: if (s.preview) "" else stillFile,
                    bundled = s.preview, scaleIcon = true)
            }
        } else if (mesh && !s.preview && stillFile.isNotBlank()) {
            LaunchedEffect(stillFile) { ProductBitmapCache.load(stillFile) }
        }
        // Decode the first turntable frame at its final size, never at thumbnail resolution.
        if (path != null && (loaded || !freezeTexture)) key(path) {
            val fail = { if (paths.getOrNull(index) == path) index++ }
            if (mesh) {
                // Unmount Filament TextureView during shared-element transitions so GL swapchain resizes cannot fight Compose bounds morphing.
                if (!freezeTexture) {
                    AndroidView(
                        factory = { ctx ->
                            ModelTexture(
                                ctx,
                                File(path),
                                initialYaw = angle,
                                initialPitch = FilamentModel.HOME_PITCH,
                                onFirstFrame = { loaded = true; frozenFrame = null },
                                onError = fail,
                            ).also { textureRef = it }
                        },
                        modifier = Modifier.fillMaxSize(),
                        update = { it.pose(angle, FilamentModel.HOME_PITCH) },
                        onRelease = { view ->
                            if (loaded && frozenFrame == null && view.isAvailable && view.width > 0 && view.height > 0) {
                                frozenFrame = runCatching { view.bitmap }.getOrNull()
                            }
                            if (textureRef === view) textureRef = null
                            loaded = false
                        },
                    )
                }
            } else {
                Turntable(
                    path,
                    { angle },
                    width.roundToInt(),
                    ready = { rate -> speed = rate; loaded = true },
                    onFrame = { turntableFrame = it },
                    fail = fail,
                )
            }
        }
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
    private var durationMs = 0L
    val spinRate: Double get() {
        val smooth = 16.0 / count
        val authored = if (durationMs > 0) 1000.0 / (durationMs * 1.4) else smooth
        return min(smooth, authored).coerceIn(1.0 / 12, 1.0 / 3.5)
    }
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
                    durationMs += u24(body + 12)
                    frames.add(body to length)
                }
            }
            pos = end
        }
        require(count >= 2)
    }

    fun decode(index: Int, displaySize: Int = 0): Bitmap {
        val (body, length) = frames[index]
        val frameX = 2 * u24(body)
        val frameY = 2 * u24(body + 3)
        val frameW = u24(body + 6) + 1
        val frameH = u24(body + 9) + 1
        val size = length - 16
        val image = ByteBuffer.allocate(30 + size).order(ByteOrder.LITTLE_ENDIAN)
        image.put(data, 0, 30).put(data, body + 16, size)
        image.putInt(4, image.capacity() - 8).put(20, (data[20].toInt() and 16).toByte())
        data.copyInto(image.array(), 24, body + 6, body + 12)
        // The dashboard is much smaller than the inspector. Decode only the resolution
        // the card can show, keeping the WebP rectangle and canvas at the same scale.
        var sample = 1
        if (displaySize > 1) {
            while (max(width, height) / (sample * 2) >= displaySize) sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val frame = checkNotNull(BitmapFactory.decodeByteArray(image.array(), 0, image.capacity(), options))
        val w = (width + sample - 1) / sample
        val h = (height + sample - 1) / sample
        if (frameX == 0 && frameY == 0 && frameW == width && frameH == height && frame.width == w && frame.height == h) {
            return frame
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val scaleX = w.toFloat() / width
        val scaleY = h.toFloat() / height
        val dst = android.graphics.RectF(
            frameX * scaleX,
            frameY * scaleY,
            (frameX + frameW) * scaleX,
            (frameY + frameH) * scaleY,
        )
        android.graphics.Canvas(bitmap).drawBitmap(frame, null, dst, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        frame.recycle()
        return bitmap
    }
}

@Composable internal fun Turntable(
    path: String, yaw: () -> Double, displaySize: Int = 0, ready: (Double) -> Unit = {}, onFrame: (Bitmap) -> Unit = {}, fail: () -> Unit,
) {
    val app = LocalContext.current.applicationContext
    var frame by remember(path) { mutableStateOf<Bitmap?>(null) }
    val angle by rememberUpdatedState(yaw)
    val targetSize by rememberUpdatedState(displaySize)
    val frameSink by rememberUpdatedState(onFrame)
    LaunchedEffect(path) {
        val file = File(path)
        val frames = withContext(Dispatchers.IO) {
            runCatching {
                require(ModelStill.validSource(File(app.filesDir, "artwork"), file) && file.length() in 44..24L * 1024 * 1024)
                TurntableFrames(file.readBytes())
            }.getOrNull()
        } ?: return@LaunchedEffect fail()
        var first = true
        snapshotFlow { Math.floorMod((angle() / (2 * PI) * frames.count).roundToInt(), frames.count) }.collect { index ->
            val size = targetSize
            val image = withContext(Dispatchers.Default) { runCatching { frames.decode(index, size) }.getOrNull() }
            if (image == null) { fail(); return@collect } else {
                frame = image
                frameSink(image)
                if (first) ready(frames.spinRate)
                if (first && index == 0) ArtworkStore.saveStill(app, ModelStill(file)) { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                first = false
            }
        }
    }
    frame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
}

@Composable internal fun Mist(env: JSONObject, preview: Boolean, address: String? = null) {
    val reactive = env.optBoolean("musicReactive")
    var spectrum by remember(address) { mutableStateOf(emptyList<Double>()) }
    DisposableEffect(reactive, address) {
        val meter = Live.music?.takeIf { reactive && !preview && address != null }
        meter?.listen(address) { spectrum = it }
        onDispose { meter?.listen(null, null) }
    }
    MistLayer(style = env.optInt("mistStyle")) { t ->
        when {
            !reactive -> emptyList()
            preview -> List(4) { (sin(t * 4.0 + it * 0.8) + 1) / 2 }
            else -> spectrum
        }
    }
}

/** Read in the draw phase. Pause off screen and continue from the same phase on return. */
@Composable
internal fun rememberAmbientTime(enabled: Boolean = true, speed: Float = 1f): FloatState {
    val owner = LocalLifecycleOwner.current
    val time = remember { mutableFloatStateOf(0f) }
    val leaving = LocalPageLeaving.current
    LaunchedEffect(owner, leaving, enabled, speed) {
        if (!enabled || leaving || !android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val initial = time.floatValue
            val start = withFrameMillis { it }
            while (true) {
                withFrameMillis { time.floatValue = initial + (it - start) * speed / 1000f }
                kotlinx.coroutines.delay(26)
            }
        }
    }
    return time
}

@Composable internal fun MistLayer(
    style: Int,
    speed: Float = 1f,
    active: Boolean = true,
    bands: (Float) -> List<Double> = { emptyList() },
) {
    val context = LocalContext.current
    val time by rememberAmbientTime(enabled = active, speed = speed)
    val primary = colors.primary
    val dark = colors.surface.luminance() < 0.35f
    val mist = remember { if (Build.VERSION.SDK_INT >= 33) createMist(context) else null }
    Canvas(Modifier.fillMaxSize()) {
        val t = time
        val levels = bands(t)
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

internal fun mistTint(color: Color, hueShift: Float, dark: Boolean): Color {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(color.toArgb(), hsl)
    hsl[0] = (hsl[0] + hueShift + 360f) % 360f
    hsl[1] = (hsl[1] * 1.8f).coerceIn(0f, 0.78f)
    hsl[2] = if (dark) 0.45f else 0.56f
    return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
}

@RequiresApi(33)
private fun createMist(context: android.content.Context): MistPainter? = runCatching {
    val shader = RuntimeShader(context.resources.openRawResource(R.raw.mist).bufferedReader().use { it.readText() })
    val paint = android.graphics.Paint().apply { this.shader = shader }
    MistPainter { scope, primary, dark, style, time, bands ->
        val key = mistTint(primary, -8f, dark)
        val fill = mistTint(primary, 32f, dark)
        shader.setFloatUniform("uSize", scope.size.width, scope.size.height)
        shader.setFloatUniform("uTime", time)
        shader.setFloatUniform("uStyle", style.toFloat())
        shader.setFloatUniform("uDark", if (dark) 1f else 0f)
        shader.setFloatUniform("uKey", key.red, key.green, key.blue)
        shader.setFloatUniform("uFill", fill.red, fill.green, fill.blue)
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
