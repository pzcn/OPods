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
internal class ModelTexture(context: Context, private val file: File, private val onFirstFrame: () -> Unit = {}, private val onError: () -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var renderer: Renderer? = null
    private var firstFrame = true

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun pose(yaw: Double, pitch: Double) { renderer?.pose(yaw, pitch) }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val size = minOf(width, height).coerceIn(320, 1280)
        texture.setDefaultBufferSize(size, size)
        renderer = Renderer(context.applicationContext, texture, file, size, display?.refreshRate ?: 60f) { sender ->
            if (renderer === sender) onError()
        }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        val old = renderer ?: return true
        renderer = null
        old.close()
        return false
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (firstFrame) {
            firstFrame = false
            onFirstFrame()
        }
    }

    private class Renderer(app: Context, private val texture: SurfaceTexture, file: File, size: Int,
        rate: Float, private val error: (Renderer) -> Unit) {
        private val thread = HandlerThread("OPods-Filament", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        private val worker = Handler(thread.looper)
        private val main = Handler(app.mainLooper)
        private val surface = Surface(texture)
        private val scheduled = AtomicBoolean()
        private var model: FilamentModel? = null
        @Volatile private var closed = false
        @Volatile private var yaw = 0.0
        @Volatile private var pitch = FilamentModel.HOME_PITCH

        fun pose(x: Double, y: Double) {
            if (closed || (x == yaw && y == pitch)) return
            yaw = x
            pitch = y
            draw()
        }

        private val callback = Choreographer.FrameCallback { time ->
            scheduled.set(false)
            if (!closed) runCatching {
                if (model?.draw(yaw, pitch, time) == false) draw()
            }.onFailure { main.post { if (!closed) error(this) } }
        }

        init {
            worker.post {
                if (!closed) runCatching {
                    require(ModelStill.validSource(File(app.filesDir, "artwork"), file))
                    require(file.length() in 28L..HeyMelodyArtwork.MAX_MODEL.toLong())
                    val document = checkNotNull(ModelDocument.parse(file.readBytes()))
                    val scene = FilamentModel.create(document, size, rate.coerceIn(60f, 144f))
                    model = scene
                    scene.onHomeFrame = ArtworkStore.homeFrameWriter(app, file, size)
                    scene.attach(surface)
                    draw()
                }.onFailure { main.post { if (!closed) error(this) } }
            }
        }

        private fun draw() {
            if (!closed && scheduled.compareAndSet(false, true)) worker.post {
                if (!closed) Choreographer.getInstance().postFrameCallback(callback)
            }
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
