package dev.pedroz.opods

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Each texture owns one render queue. Release the texture only after Filament detaches. */
internal class ModelTexture(
    context: Context,
    private val file: File,
    initialYaw: Double = 0.0,
    initialPitch: Double = FilamentModel.HOME_PITCH,
    private val onFirstFrame: () -> Unit = {},
    private val onError: () -> Unit,
) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var renderer: Renderer? = null
    private var firstFrame = true

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    // Compose can deliver the initial pose before TextureView has a surface.
    private var requestedYaw = initialYaw
    private var requestedPitch = initialPitch
    fun pose(yaw: Double, pitch: Double) {
        requestedYaw = yaw
        requestedPitch = pitch
        renderer?.pose(yaw, pitch)
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        texture.setDefaultBufferSize(w, h)
        firstFrame = true
        renderer = Renderer(context.applicationContext, texture, file, w, h, display?.refreshRate ?: 60f,
            requestedYaw, requestedPitch) { sender ->
            if (renderer === sender) onError()
        }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        val old = renderer ?: return true
        renderer = null
        old.close()
        return false
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        texture.setDefaultBufferSize(w, h)
        renderer?.resize(w, h)
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (firstFrame) {
            firstFrame = false
            onFirstFrame()
        }
    }

    private class Renderer(app: Context, private val texture: SurfaceTexture, file: File, initialWidth: Int, initialHeight: Int,
        rate: Float, initialYaw: Double, initialPitch: Double, private val error: (Renderer) -> Unit) {
        private val thread = HandlerThread("OPods-Filament", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        private val worker = Handler(thread.looper)
        private val main = Handler(app.mainLooper)
        private val surface = Surface(texture)
        private val scheduled = AtomicBoolean()
        private var model: FilamentModel? = null
        @Volatile private var closed = false
        @Volatile private var yaw = initialYaw
        @Volatile private var pitch = initialPitch
        @Volatile private var width = initialWidth
        @Volatile private var height = initialHeight

        fun pose(x: Double, y: Double) {
            if (closed || (x == yaw && y == pitch)) return
            yaw = x
            pitch = y
            draw()
        }

        fun resize(w: Int, h: Int) {
            if (closed || (w == width && h == height)) return
            width = w
            height = h
            // The frame callback applies the latest size once, inside its error handler.
            draw()
        }

        private val callback = Choreographer.FrameCallback { time ->
            scheduled.set(false)
            if (!closed) runCatching {
                model?.resize(width, height)
                if (model?.draw(yaw, pitch, time) == false) draw()
            }.onFailure { main.post { if (!closed) error(this) } }
        }

        private val scheduleFrame = Runnable {
            if (!closed) Choreographer.getInstance().postFrameCallback(callback)
        }

        init {
            worker.post {
                if (!closed) runCatching {
                    require(ModelStill.validSource(File(app.filesDir, "artwork"), file))
                    require(file.length() in 28L..HeyMelodyArtwork.MAX_MODEL.toLong())
                    val document = checkNotNull(ModelDocument.parse(file.readBytes()))
                    val scene = FilamentModel.create(document, width, height, rate.coerceIn(60f, 144f))
                    model = scene
                    scene.onHomeFrame = ArtworkStore.homeFrameWriter(app, file)
                    scene.attach(surface)
                    draw()
                }.onFailure { main.post { if (!closed) error(this) } }
            }
        }

        private fun draw() {
            if (!closed && scheduled.compareAndSet(false, true)) worker.post(scheduleFrame)
        }

        fun close() {
            closed = true
            worker.post {
                try {
                    Choreographer.getInstance().removeFrameCallback(callback)
                    model?.close()
                } finally {
                    surface.release()
                    texture.release()
                    thread.quitSafely()
                }
            }
        }
    }
}
