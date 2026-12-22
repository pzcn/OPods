package dev.pedroz.opods

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.view.Choreographer
import android.view.Display
import android.view.Surface
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.view.TextureRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** A model sheet owns one Flutter texture. Frames are requested only as its pose changes. */
internal class ModelTextures(context: Context, engine: FlutterEngine) : AutoCloseable {
    private val app = context.applicationContext
    private val root = File(context.filesDir, "artwork")
    private val registry = engine.renderer
    private val channel = MethodChannel(engine.dartExecutor.binaryMessenger, "opods/model")
    private val main = Handler(Looper.getMainLooper())
    private val supported = context.getSystemService(ActivityManager::class.java)
        ?.deviceConfigurationInfo?.reqGlEsVersion?.let { it >= 0x30000 } == true
    private val refreshRate = runCatching {
        context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate
    }.getOrNull()?.takeIf { it.isFinite() && it >= 30f }?.coerceIn(60f, 144f) ?: 60f
    private var current: Session? = null

    init {
        channel.setMethodCallHandler(::handle)
    }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        try {
            val session = current?.takeIf { it.id == call.argument<Number>("id")?.toLong() }
            when (call.method) {
                "open" -> {
                    check(supported)
                    val file = File(requireNotNull(call.argument<String>("path")))
                    require(ModelStill.validSource(root, file) && file.extension == "mesh")
                    val size = (call.argument<Int>("size") ?: 768).coerceIn(320, 1280)
                    current?.close()
                    val next = Session(registry.createSurfaceProducer())
                    current = next
                    try {
                        next.open(file, size, result)
                    } catch (e: Exception) {
                        next.close()
                        throw e
                    }
                }
                "webpStillVersion", "saveWebpStill" -> {
                    val file = File(requireNotNull(call.argument<String>("path")))
                    require(ModelStill.validSource(root, file) && file.extension == "webp")
                    val still = ModelStill(file)
                    if (!still.current() || still.file.length() > 0) {
                        result.success(null)
                    } else if (call.method == "webpStillVersion") {
                        result.success(still.file.name)
                    } else {
                        if (call.argument<String>("version") == still.file.name) {
                            val png = requireNotNull(call.argument<ByteArray>("png"))
                            ArtworkStore.saveStill(app, still) { it.write(png) }
                        }
                        result.success(null)
                    }
                }
                "pose" -> {
                    val yaw = requireNotNull(call.argument<Double>("yaw"))
                    val pitch = requireNotNull(call.argument<Double>("pitch"))
                    require(yaw.isFinite() && pitch.isFinite())
                    if (session != null) session.pose(yaw, pitch.coerceIn(-1.35, 1.35), result)
                    else result.error("closed", tr("模型已关闭", "Model closed"), null)
                }
                "close" -> {
                    session?.close()
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        } catch (_: Exception) {
            result.error("unavailable", tr("无法打开模型", "Unable to open the model"), null)
        }
    }

    private inner class Session(
        private val producer: TextureRegistry.SurfaceProducer,
    ) : TextureRegistry.SurfaceProducer.Callback {
        val id = producer.id()
        private val thread = HandlerThread("OPods-Filament", Process.THREAD_PRIORITY_DISPLAY).apply {
            start()
        }
        private val worker = Handler(thread.looper)
        private val postQueued = AtomicBoolean(false)
        @Volatile private var closed = false
        @Volatile private var failed = false
        @Volatile private var pendingYaw = 0.0
        @Volatile private var pendingPitch = FilamentModel.HOME_PITCH
        @Volatile private var dirty = false
        private var frameScheduled = false
        private var choreographer: Choreographer? = null
        private var scene: FilamentModel? = null

        private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
            frameScheduled = false
            if (closed || !dirty) return@FrameCallback
            val model = scene ?: return@FrameCallback
            val x = pendingYaw
            val y = pendingPitch
            dirty = false
            val drawn = runCatching { model.draw(x, y, frameTimeNanos) }.getOrElse {
                failed = true
                main.post { close() }
                return@FrameCallback
            }
            if (!drawn) {
                // SwapChain is busy; retry cleanly on the next hardware vsync without blocking.
                dirty = true
            }
            if (dirty && !closed) {
                scheduleOnWorker()
            }
        }

        fun open(file: File, size: Int, result: MethodChannel.Result) {
            producer.setSize(size, size)
            producer.setCallback(this)
            val surface = producer.surface
            submit(result, id) {
                require(file.length() in 28L..HeyMelodyArtwork.MAX_MODEL.toLong())
                val capture = ArtworkStore.homeFrameWriter(app, file, size)
                val document = checkNotNull(ModelDocument.parse(file.readBytes()))
                choreographer = Choreographer.getInstance()
                scene = FilamentModel.create(document, size, refreshRate).also { it.onHomeFrame = capture }
                attach(surface)
            }
        }

        fun pose(x: Double, y: Double, result: MethodChannel.Result) {
            if (closed || failed) {
                result.error("closed", tr("模型已关闭", "Model closed"), null)
                return
            }
            pendingYaw = x
            pendingPitch = y
            dirty = true
            requestFrame()
            result.success(null)
        }

        private fun requestFrame() {
            if (closed || !postQueued.compareAndSet(false, true)) return
            worker.post {
                postQueued.set(false)
                if (!closed && dirty) scheduleOnWorker()
            }
        }

        private fun scheduleOnWorker() {
            if (closed || frameScheduled) return
            val target = choreographer ?: return
            frameScheduled = true
            target.postFrameCallback(frameCallback)
        }

        private fun attach(surface: Surface) {
            val model = scene ?: return
            model.attach(surface)
            val x = pendingYaw
            val y = pendingPitch
            dirty = false
            val drawn = model.draw(x, y)
            if ((!drawn || dirty) && !closed) {
                dirty = true
                scheduleOnWorker()
            }
        }

        private fun submit(result: MethodChannel.Result?, value: Any?, task: () -> Unit) {
            worker.post {
                val success = !closed && runCatching(task).isSuccess
                main.post {
                    if (success && !closed) result?.success(value) else {
                        failed = true
                        close()
                        result?.error("render", tr("模型渲染失败", "Unable to render the model"), null)
                    }
                }
            }
        }

        override fun onSurfaceCleanup() {
            if (!closed) {
                submit(null, null) {
                    choreographer?.removeFrameCallback(frameCallback)
                    frameScheduled = false
                    scene?.detach()
                }
            }
        }

        override fun onSurfaceAvailable() {
            if (closed) return
            val surface = producer.surface
            submit(null, null) { attach(surface) }
        }

        fun close() {
            if (closed) return
            closed = true
            if (current === this) current = null
            producer.setCallback(null)
            worker.post {
                try {
                    choreographer?.removeFrameCallback(frameCallback)
                    frameScheduled = false
                    scene?.close()
                } finally {
                    main.post { producer.release() }
                    thread.quitSafely()
                }
            }
        }
    }

    override fun close() {
        channel.setMethodCallHandler(null)
        current?.close()
    }
}
