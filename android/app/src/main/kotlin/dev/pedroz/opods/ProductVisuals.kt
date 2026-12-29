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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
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

// Both renderers integrate the actual vsync timestamps, not a fixed per-frame increment.
internal const val HOME_MESH_SPIN = 1.0 / 14.0

/** Angular speeds are in turns per second. */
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
    var speed by remember(memKey) { mutableDoubleStateOf(cached?.speed ?: HOME_MESH_SPIN) }
    var loaded by remember(path) { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<Float?>(null) }
    val mesh = path?.endsWith(".mesh") == true
    var frozenFrame by remember(memKey) { mutableStateOf(cached?.frame) }
    var textureRef by remember(memKey) { mutableStateOf<ModelTexture?>(null) }
    var turntableFrame by remember(memKey) { mutableStateOf<TurntableImage?>(null) }
    fun captureLiveFrame(): Bitmap? {
        val live = if (mesh) {
            val view = textureRef
            if (loaded && view != null && view.isAvailable && view.width > 0 && view.height > 0) {
                runCatching { view.bitmap }.getOrNull()
            } else null
        } else {
            turntableFrame?.snapshot()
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
                                onFirstFrame = { speed = HOME_MESH_SPIN; loaded = true; frozenFrame = null },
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
                    ready = { rate -> speed = rate; loaded = true; frozenFrame = null },
                    onFrame = { turntableFrame = it },
                    fail = fail,
                )
            }
        }
    }
}

/** The transparent margins are implicit. Only shared transitions and saved stills need a full bitmap. */
internal class TurntableImage(
    private val pixels: Bitmap, private val bounds: android.graphics.RectF,
    private val width: Int, private val height: Int,
) {
    private var still: Bitmap? = null

    fun draw(canvas: android.graphics.Canvas, targetWidth: Float, targetHeight: Float, paint: android.graphics.Paint) {
        val scale = min(targetWidth / width, targetHeight / height)
        val save = canvas.save()
        canvas.translate((targetWidth - width * scale) * .5f, (targetHeight - height * scale) * .5f)
        canvas.scale(scale, scale)
        canvas.drawBitmap(pixels, null, bounds, paint)
        canvas.restoreToCount(save)
    }

    // A tap can be followed by disposal and a background still save of the very same frame.
    @Synchronized fun snapshot(): Bitmap {
        still?.let { return it }
        if (pixels.width == width && pixels.height == height && bounds.width() == width.toFloat() &&
            bounds.height() == height.toFloat()) return pixels
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bitmap).drawBitmap(pixels, null, bounds, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        still = bitmap
        return bitmap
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
        // Clip2 has 180 views. At 20 fps each view lasts three vsyncs at 60 Hz or six at 120 Hz.
        val smooth = 20.0 / count
        val authored = if (durationMs > 0) 1000.0 / (durationMs * 1.12) else smooth
        return min(smooth, authored).coerceIn(1.0 / 9.6, 1.0 / 2.8)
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

    fun index(yaw: Double) = Math.floorMod((yaw / (2 * PI) * count).roundToInt(), count)

    fun sampleSize(displaySize: Int): Int {
        var sample = 1
        if (displaySize > 1) {
            while (max(width, height) / (sample * 2) >= displaySize) sample *= 2
        }
        return sample
    }

    fun nextIndex(previous: Int, current: Int): Int? = when {
        previous < 0 -> null
        (previous + 1) % count == current -> (current + 1) % count
        (current + 1) % count == previous -> (current + count - 1) % count
        else -> null // Fast movement or a stopped gesture. Skip speculative work.
    }

    // Serialized by the turntable's single decoder coroutine. Keep just one encoded-frame buffer.
    private val image by lazy { ByteBuffer.allocate(14 + frames.maxOf { it.second }).order(ByteOrder.LITTLE_ENDIAN) }
    private val options by lazy { BitmapFactory.Options() }

    fun decode(index: Int, sample: Int): TurntableImage {
        val (body, length) = frames[index]
        val frameX = 2 * u24(body)
        val frameY = 2 * u24(body + 3)
        val frameW = u24(body + 6) + 1
        val frameH = u24(body + 9) + 1
        val size = length - 16
        image.clear()
        image.put(data, 0, 30).put(data, body + 16, size)
        image.putInt(4, 30 + size - 8).put(20, (data[20].toInt() and 16).toByte())
        data.copyInto(image.array(), 24, body + 6, body + 12)
        // The dashboard is much smaller than the inspector. Decode only the resolution
        // the card can show, keeping the WebP rectangle and canvas at the same scale.
        options.inSampleSize = sample
        val frame = checkNotNull(BitmapFactory.decodeByteArray(image.array(), 0, 30 + size, options))
        frame.prepareToDraw()
        val w = (width + sample - 1) / sample
        val h = (height + sample - 1) / sample
        val scaleX = w.toFloat() / width
        val scaleY = h.toFloat() / height
        val dst = android.graphics.RectF(
            frameX * scaleX,
            frameY * scaleY,
            (frameX + frameW) * scaleX,
            (frameY + frameH) * scaleY,
        )
        return TurntableImage(frame, dst, w, h)
    }
}

@Composable internal fun Turntable(
    path: String, yaw: () -> Double, displaySize: Int = 0, ready: (Double) -> Unit = {}, onFrame: (TurntableImage) -> Unit = {}, fail: () -> Unit,
) {
    val app = LocalContext.current.applicationContext
    var frame by remember(path) { mutableStateOf<TurntableImage?>(null) }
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
        var previous = -1
        var prefetched: TurntableImage? = null
        var next: Int? = null
        var lastSample = 0
        suspend fun decode(index: Int, sample: Int) = withContext(Dispatchers.Default) {
            runCatching { frames.decode(index, sample) }.getOrNull()
        }
        snapshotFlow { frames.index(angle()) to frames.sampleSize(targetSize) }.collect { (index, sample) ->
            val image = prefetched?.takeIf { index == next && sample == lastSample } ?: decode(index, sample)
            if (image == null) {
                fail()
                return@collect
            }
            frame = image
            frameSink(image)
            if (previous < 0) {
                ready(frames.spinRate)
                if (index == 0) ArtworkStore.saveStill(app, ModelStill(file)) {
                    image.snapshot().compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            // Decode one adjacent view ahead, after displaying the requested view. A skipped or
            // reversed index never displays an old frame. The cache is bounded regardless of duration.
            next = frames.nextIndex(previous, index)
            previous = index
            lastSample = sample
            prefetched = next?.let { decode(it, sample) }
        }
    }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
    Canvas(Modifier.fillMaxSize()) {
        frame?.draw(drawContext.canvas.nativeCanvas, size.width, size.height, paint)
    }
}

// Use the model pane as the coordinate space even when painting beyond it. Inset
// translates the origin without clipping, so the shader can sample past the fold.
internal inline fun DrawScope.inModelPane(width: Dp, paint: DrawScope.(Offset, Size) -> Unit) {
    val canvasSize = size
    val extra = if (width.isSpecified) (size.width - width.roundToPx()).coerceAtLeast(0f) else 0f
    if (extra == 0f) {
        paint(Offset.Zero, canvasSize)
        return
    }
    val left = if (layoutDirection == LayoutDirection.Rtl) extra else 0f
    inset(left, 0f, extra - left, 0f) { paint(Offset(-left, 0f), canvasSize) }
}

@Composable internal fun Mist(
    env: JSONObject, preview: Boolean, address: String? = null, modelWidth: Dp = Dp.Unspecified,
) {
    val reactive = env.optBoolean("musicReactive")
    var spectrum by remember(address) { mutableStateOf(emptyList<Double>()) }
    DisposableEffect(reactive, address) {
        val meter = Live.music?.takeIf { reactive && !preview && address != null }
        meter?.listen(address) { spectrum = it }
        onDispose { meter?.listen(null, null) }
    }
    MistLayer(style = env.optInt("mistStyle"), modelWidth = modelWidth) { t ->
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
    modelWidth: Dp = Dp.Unspecified,
    bands: (Float) -> List<Double> = { emptyList() },
) {
    val context = LocalContext.current
    val time by rememberAmbientTime(enabled = active, speed = speed)
    val primary = colors.primary
    val dark = colors.surface.luminance() < 0.35f
    val mist = remember { if (Build.VERSION.SDK_INT >= 33) createMist(context) else null }
    val gradient = remember(primary) { listOf(primary.copy(.24f), Color.Transparent) }
    Canvas(Modifier.fillMaxSize()) {
        val t = time
        val levels = bands(t)
        inModelPane(modelWidth) { origin, canvasSize ->
            if (mist != null) {
                mist.draw(this, origin.x, canvasSize.width, primary, dark, style, t, levels)
            } else {
                val sizeBase = size.minDimension * (0.52f + (levels.maxOrNull()?.toFloat() ?: 0f) * .2f)
                for (i in 0..2) {
                    val a = t * (.6f + style * .15f) + i * 2.09f
                    val pos = center + Offset(cos(a) * size.width * .19f, sin(a) * size.height * .12f)
                    drawCircle(Brush.radialGradient(gradient, pos, sizeBase), sizeBase, pos)
                }
            }
        }
    }
}

private fun interface MistPainter {
    fun draw(
        scope: DrawScope, left: Float, width: Float, primary: Color, dark: Boolean, style: Int,
        time: Float, levels: List<Double>,
    )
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
    val x = FloatArray(4)
    val y = FloatArray(4)
    val radius = FloatArray(4)
    val power = FloatArray(4)
    shader.setFloatUniform("uFocus0", FloatArray(4) { 6f })
    var previousSize = androidx.compose.ui.geometry.Size.Unspecified
    var previousColor = Color.Unspecified
    var previousDark = false
    var previousStyle = Int.MIN_VALUE
    var previousCount = -1
    MistPainter { scope, left, width, primary, dark, style, time, bands ->
        if (scope.size != previousSize) {
            previousSize = scope.size
            shader.setFloatUniform("uSize", scope.size.width, scope.size.height)
        }
        if (style != previousStyle) {
            previousStyle = style
            shader.setFloatUniform("uStyle", style.toFloat())
        }
        if (primary != previousColor || dark != previousDark) {
            previousColor = primary
            previousDark = dark
            val key = mistTint(primary, -8f, dark)
            val fill = mistTint(primary, 32f, dark)
            shader.setFloatUniform("uDark", if (dark) 1f else 0f)
            shader.setFloatUniform("uKey", key.red, key.green, key.blue)
            shader.setFloatUniform("uFill", fill.red, fill.green, fill.blue)
        }
        shader.setFloatUniform("uTime", time)
        val count = if (bands.isEmpty()) 0 else 4
        if (count != previousCount) {
            previousCount = count
            shader.setFloatUniform("uCount", count.toFloat())
        }
        if (bands.isNotEmpty()) {
            // The meter reports 16 bands, the preview 4. Group in place without per-frame lists.
            val step = max(1, bands.size / 4)
            for (i in 0..3) {
                val angle = time * .34f + i * 1.57f
                x[i] = cos(angle)
                y[i] = sin(angle)
                radius[i] = .12f + ((time + i * .22f) % .9f) * .46f
                val first = i * step
                val end = min(bands.size, first + step)
                var sum = 0.0
                for (j in first until end) sum += bands[j]
                power[i] = if (end > first) (sum / (end - first)).toFloat() else 0f
            }
            shader.setFloatUniform("uX0", x)
            shader.setFloatUniform("uY0", y)
            shader.setFloatUniform("uRadius0", radius)
            shader.setFloatUniform("uPower0", power)
        }
        scope.drawContext.canvas.nativeCanvas.drawRect(left, 0f, left + width, scope.size.height, paint)
    }
}.getOrNull()
