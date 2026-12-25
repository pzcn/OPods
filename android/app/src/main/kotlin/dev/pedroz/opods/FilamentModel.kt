package dev.pedroz.opods

import android.os.Handler
import android.os.Looper
import android.view.Surface
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.PixelBufferDescriptor
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.KTX1Loader
import com.google.android.filament.utils.Utils
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin

/** All Filament objects are created, drawn and destroyed on the same render thread. */
internal class FilamentModel private constructor(private val engine: Engine) : AutoCloseable {
    companion object {
        const val HOME_PITCH = Math.PI / 12

        fun create(document: ModelDocument, width: Int, height: Int = width, refreshRate: Float = 60f): FilamentModel {
            Gltfio.init()
            Utils.init()
            val engine = Engine.create()
            val model = try {
                FilamentModel(engine)
            } catch (e: Throwable) {
                engine.destroy()
                throw e
            }
            try {
                model.load(document, width, height, refreshRate)
                return model
            } catch (e: Throwable) {
                model.close()
                throw e
            }
        }
    }

    private val entities = EntityManager.get()
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val cameraId = entities.create()
    private val camera = engine.createCamera(cameraId)
    private val view = engine.createView()
    private val materials = UbershaderProvider(engine)
    private val loader = AssetLoader(engine, materials, entities)
    private val resources = ResourceLoader(engine)
    private var asset: FilamentAsset? = null
    private var swap: SwapChain? = null
    private var environment: IndirectLight? = null
    private var reflections: Texture? = null
    private var sun: Int? = null
    private lateinit var center: FloatArray
    private var radius = 1.0

    private fun load(document: ModelDocument, width: Int, height: Int, refreshRate: Float) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val model = checkNotNull(loader.createAsset(document.renderBuffer()))
        asset = model
        resources.loadResources(model)
        model.releaseSourceData()
        scene.addEntities(model.entities)
        center = model.boundingBox.center
        val extent = model.boundingBox.halfExtent
        radius = extent.max().toDouble()
        require(center.all { it.isFinite() } && radius.isFinite() && radius > 0)
        camera.setProjection(32.0, w.toDouble() / h.toDouble(), radius * 0.1, radius * 14.0, Camera.Fov.VERTICAL)
        camera.setExposure(16f, 1f / 125f, 100f)
        view.camera = camera
        view.scene = scene
        view.viewport = Viewport(0, 0, w, h)
        view.blendMode = View.BlendMode.TRANSLUCENT
        renderer.setDisplayInfo(
            Renderer.DisplayInfo().apply {
                this.refreshRate = refreshRate.coerceIn(60f, 144f)
            },
        )
        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            setClearColor(0.0, 0.0, 0.0, 0.0)
        }

        document.environment?.let { source ->
            val ktx = ByteBuffer.allocateDirect(source.remaining())
            ktx.put(source.duplicate()).flip()
            val bundle = KTX1Loader.createIndirectLight(engine, ktx)
            reflections = bundle.cubemap
            environment = bundle.indirectLight?.apply {
                intensity = document.intensity
                val angle = Math.toRadians(document.yawDegrees.toDouble())
                val c = cos(angle).toFloat()
                val s = sin(angle).toFloat()
                setRotation(floatArrayOf(c, 0f, -s, 0f, 1f, 0f, s, 0f, c))
            }
        }
        if (environment == null) {
            // Standalone GLBs do not carry VFXMS studio lighting.
            environment = IndirectLight.Builder().irradiance(1, floatArrayOf(1f, 1f, 1f))
                .intensity(20_000f).build(engine)
            val light = entities.create()
            sun = light
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .direction(0.35f, -0.8f, -0.5f).intensity(70_000f).build(engine, light)
            scene.addEntity(light)
        }
        scene.indirectLight = environment
    }

    var onHomeFrame: ((ByteBuffer, Int, Int) -> Unit)? = null

    fun resize(width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (view.viewport.width == w && view.viewport.height == h) return
        view.viewport = Viewport(0, 0, w, h)
        camera.setProjection(32.0, w.toDouble() / h.toDouble(), radius * 0.1, radius * 14.0, Camera.Fov.VERTICAL)
    }

    fun attach(surface: Surface) {
        detach()
        check(surface.isValid)
        val flags = if (onHomeFrame != null) SwapChain.CONFIG_TRANSPARENT or SwapChain.CONFIG_READABLE
            else SwapChain.CONFIG_TRANSPARENT
        swap = engine.createSwapChain(surface, flags)
    }

    fun detach() {
        swap?.let {
            engine.destroySwapChain(it)
            engine.flushAndWait()
            swap = null
        }
    }

    fun draw(yaw: Double, pitch: Double, frameTimeNanos: Long = System.nanoTime()): Boolean {
        val target = swap ?: return true
        val x = center[0].toDouble()
        val y = center[1].toDouble()
        val z = center[2].toDouble()
        val distance = radius * 5.3
        val horizontal = distance * cos(pitch)
        camera.lookAt(x - horizontal * sin(yaw), y + distance * sin(pitch),
            z + horizontal * cos(yaw), x, y, z, 0.0, 1.0, 0.0)
        if (!renderer.beginFrame(target, frameTimeNanos)) return false
        renderer.render(view)
        val w = view.viewport.width
        val h = view.viewport.height
        val capture = if (yaw == 0.0 && pitch == HOME_PITCH && w >= 320 && h >= 320) onHomeFrame else null
        if (capture != null) {
            onHomeFrame = null
            runCatching {
                val pixels = ByteBuffer.allocateDirect(w * h * 4)
                val buffer = PixelBufferDescriptor(pixels, Texture.Format.RGBA, Texture.Type.UBYTE)
                buffer.setCallback(Handler(Looper.getMainLooper()), Runnable { capture(pixels, w, h) })
                renderer.readPixels(0, 0, w, h, buffer)
            }
        }
        renderer.endFrame()
        // An offline dashboard may never request another frame to drain the readback.
        if (capture != null) engine.flushAndWait()
        return true
    }

    override fun close() {
        detach()
        engine.destroyView(view)
        engine.destroyRenderer(renderer)
        engine.destroyScene(scene)
        asset?.let(loader::destroyAsset)
        loader.destroy()
        materials.destroyMaterials()
        materials.destroy()
        resources.destroy()
        environment?.let(engine::destroyIndirectLight)
        reflections?.let(engine::destroyTexture)
        sun?.let { engine.destroyEntity(it); entities.destroy(it) }
        engine.destroyCameraComponent(cameraId)
        entities.destroy(cameraId)
        engine.destroy()
    }
}
