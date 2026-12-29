package dev.pedroz.opods

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** One local thumbnail for the active session. Only the worker touches files. */
internal object NotificationArtwork {
    private const val SIZE = 192
    private val worker = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private data class Request(val session: Long, val key: String)
    private var request: Request? = null
    private var bitmap: Bitmap? = null

    internal fun key(snapshot: JSONObject): String? {
        val product = ArtworkResolver.normalizeProduct(snapshot.optString("product")) ?: return null
        val color = snapshot.optInt("color", -1).takeIf { it in 0..255 } ?: return null
        return ArtworkResolver.cacheKey(product, color)
    }

    internal fun file(root: File, index: JSONObject, key: String): File? {
        ModelStill.find(root, key)?.let { return it }
        val entry = index.optJSONObject(key) ?: return null
        if (ArtworkResolver.isFallbackForColor(key, entry)) return null
        val path = entry.optString("path").takeIf { it.isNotBlank() } ?: return null
        val local = File(path).canonicalFile
        if (local.parentFile != root.canonicalFile || local.extension != "img") return null
        if (local.name != "$key.img" && !local.name.startsWith("${key}_")) return null
        return local.takeIf { it.isFile && it.length() > 0 }
    }

    private fun active(): Request? {
        if (Live.status != "connected") return null
        return key(Live.snapshot)?.let { Request(Live.session, it) }
    }

    // All request and bitmap state lives on the service's main thread. A miss
    // is cached too; a completed download or a changed device invalidates it.
    fun current(c: Context, savedKey: String? = null): Bitmap? {
        val wanted = if (savedKey != null) Request(0L, savedKey) else active() ?: return null
        if (request == wanted) return bitmap
        // Keep the exact product/finish thumbnail when the new socket confirms it.
        val reuse = request?.key == wanted.key && bitmap != null
        request = wanted
        if (reuse) return bitmap
        bitmap = null
        val app = c.applicationContext
        worker.execute {
            val result = runCatching {
                ArtworkStore.notificationFile(app, wanted.key)?.let(::thumbnail)
            }.getOrNull() ?: return@execute
            main.post {
                // A forced refresh can replace the image at the same key.
                if (request !== wanted || (savedKey == null && wanted != active())) {
                    if (request === wanted) request = null
                    result.recycle()
                    return@post
                }
                bitmap = result
                if (savedKey == null || (Live.status != "connected" && Live.service != null &&
                    Live.address.equals(DeviceStore.selectedAddress(app), true))) {
                    Live.service?.render()
                } else Cards.surfaces(app)
            }
        }
        return null
    }

    fun invalidate(key: String?) {
        Live.service?.refreshBluetoothArtwork(key)
        val prior = request ?: return
        if (key != null && key != prior.key) return
        request = null
        bitmap = null
        if (prior == active()) Live.service?.render()
    }

    internal fun thumbnail(file: File): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        file.inputStream().use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth !in 1..4096 || opts.outHeight !in 1..4096) return null
        opts.inJustDecodeBounds = false
        opts.inSampleSize = Integer.highestOneBit((maxOf(opts.outWidth, opts.outHeight) / SIZE).coerceAtLeast(1))
        val image = file.inputStream().use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        if (image.width == image.height && image.width <= SIZE) return image
        // Fit the complete case within a transparent square, including wide models.
        val edge = maxOf(image.width, image.height)
        val side = minOf(edge, SIZE)
        val scale = side.toFloat() / edge
        val x = (side - image.width * scale) / 2
        val y = (side - image.height * scale) / 2
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(image, null, RectF(x, y, side - x, side - y), Paint(Paint.FILTER_BITMAP_FLAG))
        image.recycle()
        return out
    }
}
