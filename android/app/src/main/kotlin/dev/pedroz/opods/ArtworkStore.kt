package dev.pedroz.opods

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors

object ArtworkStore {
    private const val PREF_AUTO = "artworkAuto"
    private const val PREF_SOURCE = "artworkSource"
    private const val PREF_KEY = "artworkKey"
    private const val SCHEMA_VERSION = 2
    private val retryDelays = longArrayOf(3_000, 12_000)
    private val worker = Executors.newSingleThreadExecutor()
    // A model download must never block the static image for another device.
    private val modelWorker = Executors.newSingleThreadExecutor()
    private data class ModelEntry(val checkedAt: Long, val meta: HeyMelodyArtwork.ControlMeta?)
    private val models = mutableMapOf<String, ModelEntry>()
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val inFlight = mutableSetOf<String>()
    // If the index or disk is unavailable, diagnostics cannot rely on meta.json.
    private val localErrors = mutableMapOf<String, String>()
    private var generation = 0
    @Volatile private var modelNames: Map<String, String>? = null
    @Volatile private var dynamicModelNames: Map<String, String> = emptyMap()

    fun updateDynamicModelNames(names: Map<String, String>) {
        dynamicModelNames = names
    }

    fun isAutoEnabled(c: Context): Boolean = c.prefs().getBoolean(PREF_AUTO, true)

    fun sourceUrl(c: Context): String = c.prefs().getString(PREF_SOURCE, "").orEmpty()

    fun heyMelodyKey(c: Context): String = c.prefs().getString(PREF_KEY, "").orEmpty()

    fun configure(c: Context, auto: Boolean?, source: String?, key: String? = null) {
        val editor = c.prefs().edit()
        if (auto != null) editor.putBoolean(PREF_AUTO, auto)
        if (source != null) {
            val trimmed = source.trim()
            val prev = sourceUrl(c)
            if (trimmed.isEmpty()) {
                editor.remove(PREF_SOURCE)
            } else {
                require(ArtworkResolver.isValidHttpsUrl(trimmed)) { "invalid source url" }
                editor.putString(PREF_SOURCE, trimmed)
            }
            if (trimmed != prev) invalidateJobs()
        }
        if (key != null) {
            val trimmed = key.trim()
            val prev = heyMelodyKey(c)
            require(trimmed.length <= 256) { "invalid key" }
            if (trimmed.isEmpty()) {
                editor.remove(PREF_KEY)
            } else {
                editor.putString(PREF_KEY, trimmed)
            }
            if (trimmed != prev) invalidateJobs()
        }
        if (auto == false) invalidateJobs()
        editor.apply()
    }

    private fun invalidateJobs() = synchronized(lock) {
        generation++
        inFlight.clear()
        models.clear()
        localErrors.clear()
    }

    private fun dir(c: Context): File = File(c.filesDir, "artwork").apply { mkdirs() }
    private fun metaFile(c: Context): File = File(dir(c), "meta.json")

    private fun readMeta(c: Context): JSONObject {
        val file = metaFile(c)
        if (!file.isFile) return JSONObject()
        return runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }
    }

    private fun loadModelName(c: Context, product: String): String? {
        dynamicModelNames[product]?.let { return it }
        val cached = modelNames ?: runCatching {
            c.assets.open("artwork-models.txt").bufferedReader().useLines { lines ->
                lines.mapNotNull { line ->
                    val parts = line.split('|', limit = 2)
                    val id = parts.getOrNull(0)?.trim()?.uppercase()
                    val name = parts.getOrNull(1)?.trim()
                    if (!id.isNullOrEmpty() && !name.isNullOrEmpty()) id to name else null
                }.toMap()
            }
        }.getOrDefault(emptyMap()).also { modelNames = it }
        return cached[product]
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    fun stats(c: Context): Pair<Int, Long> = synchronized(lock) {
        val root = File(c.filesDir, "artwork")
        if (!root.isDirectory) return 0 to 0L
        var count = 0
        var total = 0L
        root.listFiles()?.forEach { f ->
            if (f.isFile) {
                total += f.length()
                if (f.name.endsWith(".img")) count++
            }
        }
        count to total
    }

    private fun validPath(entry: JSONObject?): String? =
        entry?.optString("path")?.takeIf { it.isNotEmpty() && File(it).length() > 0 }

    // Background monitoring can start before the activity attaches.
    internal fun notificationFile(c: Context, key: String): File? = synchronized(lock) {
        NotificationArtwork.file(dir(c), readMeta(c), key)
    }

    internal fun bluetoothPartFile(c: Context, key: String, part: String): File? = synchronized(lock) {
        val entry = readMeta(c).optJSONObject(key) ?: return null
        ArtworkParts.find(dir(c), entry, key, part)
    }

    fun snapshot(c: Context): JSONObject = synchronized(lock) {
        val meta = readMeta(c)
        val keys = meta.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = meta.optJSONObject(key) ?: continue
            val legacy = entry.optInt("schema", 1) < SCHEMA_VERSION
            if (ArtworkResolver.isFallbackForColor(key, entry)) {
                meta.put(key, JSONObject().put("status", "none"))
            } else if (validPath(entry) != null) {
                entry.put("status", "ready")
                if (legacy && !entry.optBoolean("userSelected", false)) {
                    entry.put("needsUpgrade", true)
                }
            } else {
                entry.remove("path")
                if (legacy || entry.optString("status") !in setOf("missing", "error", "choose")) {
                    entry.put("status", "none")
                }
            }
        }
        for ((key, reason) in localErrors) {
            val entry = meta.optJSONObject(key) ?: JSONObject()
            meta.put(key, entry.put("status", "error").put("localError", reason))
        }
        for (key in inFlight) {
            val entry = meta.optJSONObject(key) ?: JSONObject()
            meta.put(key, entry.put("status", "loading"))
        }
        ModelStill.appendTo(dir(c), meta)
        if (NativeLanguage.english) {
            for (key in meta.keys()) meta.optJSONObject(key)?.let(ArtworkText::translate)
        }
        meta
    }

    fun clear(c: Context) {
        synchronized(lock) {
            invalidateJobs()
            dir(c).listFiles()?.forEach { it.delete() }
        }
        ProductBitmapCache.clear()
        main.post { NotificationArtwork.invalidate(null) }
    }

    internal fun homeFrameWriter(c: Context, source: File): ((ByteBuffer, Int, Int) -> Unit)? {
        val still = ModelStill(source)
        if (still.file.length() > 0) return null
        return { pixels, width, height ->
            saveStill(c, still) { out ->
                // Filament delivers top-down, premultiplied RGBA. Keep the full
                // transparent canvas so the thumbnail has the same framing.
                pixels.rewind()
                check(ModelStill.hasSubject(pixels))
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.copyPixelsFromBuffer(pixels)
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    internal fun saveStill(c: Context, still: ModelStill, encode: (OutputStream) -> Unit) {
        val token = synchronized(lock) { generation }
        modelWorker.execute {
            // A failed preview must never interrupt the live model.
            runCatching {
                if (!still.current() || still.file.length() > 0) return@execute
                val tmp = File.createTempFile("home", ".png", c.cacheDir)
                try {
                    tmp.outputStream().use(encode)
                    synchronized(lock) {
                        if (token != generation || !still.current()) return@execute
                        check(tmp.length() > 0 && tmp.renameTo(still.file))
                    }
                } finally {
                    tmp.delete()
                }
                main.post {
                    NotificationArtwork.invalidate(still.key)
                    Live.publish(snapshot(c))
                }
            }
        }
    }

    /** A metadata check is cheap. Only opening the viewer downloads the package. */
    fun model(
        c: Context,
        productRaw: String,
        color: Int,
        download: Boolean,
        force: Boolean,
        done: (List<String>?) -> Unit,
    ) {
        val product = ArtworkResolver.normalizeProduct(productRaw)
        if (product == null || color !in 0..255) return done(null)
        val app = c.applicationContext
        val key = ArtworkResolver.cacheKey(product, color)
        val token = synchronized(lock) { generation }
        modelWorker.execute {
            fun complete(files: List<File>? = null) {
                main.post { done(if (synchronized(lock) { token == generation }) files?.map { it.absolutePath } else null) }
            }
            try {
                val files = mapOf(
                    "model3D" to File(dir(app), "$key.model.mesh"),
                    "modelWebp" to File(dir(app), "$key.model.webp"),
                )
                val valid = files.values.filter { it.length() in 28L..HeyMelodyArtwork.MAX_MODEL.toLong() }
                if (!force && valid.isNotEmpty()) return@execute complete(valid)
                if (!isAutoEnabled(app)) return@execute complete()
                val now = android.os.SystemClock.elapsedRealtime()
                val cached = synchronized(lock) {
                    if (token != generation) return@execute complete()
                    models[key]?.takeIf { !force && now - it.checkedAt < 600_000L }
                }
                val entry = cached ?: run {
                    val result = HeyMelodyArtwork.queryModel(product, color, heyMelodyKey(app))
                    if (result is HeyMelodyArtwork.MetaParse.Invalid) return@execute complete()
                    val info = ModelEntry(now, (result as? HeyMelodyArtwork.MetaParse.Found)?.meta)
                    synchronized(lock) {
                        if (token != generation) return@execute complete()
                        models[key] = info
                    }
                    info
                }
                val meta = entry.meta ?: return@execute complete()
                if (!download) return@execute complete(emptyList())
                val assets = HeyMelodyArtwork.downloadModel(meta)
                if (assets.isEmpty()) return@execute complete()
                // Write off the UI lock. Only publish the completed file if the cache
                // wasn't cleared or reconfigured during the download.
                val temps = mutableMapOf<File, File>()
                try {
                    for (asset in assets) {
                        val temp = File.createTempFile(key, ".tmp", app.cacheDir)
                        temps[files.getValue(asset.role)] = temp
                        temp.writeBytes(asset.bytes)
                    }
                    synchronized(lock) {
                        if (token != generation) return@execute complete()
                        val previous = files.values.map { ModelStill(it).file }
                        for ((file, temp) in temps) check(temp.renameTo(file))
                        files.values.filterNot { it in temps }.forEach { it.delete() }
                        previous.forEach { it.delete() }
                    }
                    main.post {
                        NotificationArtwork.invalidate(key)
                        Live.publish(snapshot(app))
                    }
                } finally {
                    temps.values.forEach { it.delete() }
                }
                complete(temps.keys.toList())
            } catch (_: Exception) {
                complete()
            }
        }
    }

    // Check Android can actually decode the response before replacing a working image.
    private fun decodable(bytes: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return false
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return false
        bitmap.recycle()
        return true
    }

    fun ensure(
        c: Context,
        productRaw: String?,
        color: Int?,
        force: Boolean = false,
        allowMissingColor: Boolean = false,
        onUpdated: (JSONObject) -> Unit,
    ) {
        val product = ArtworkResolver.normalizeProduct(productRaw) ?: return
        val key = ArtworkResolver.cacheKey(product, color)
        // A battery response can make the device ready before its color arrives.
        // Once the initial read sequence finishes (allowMissingColor), older models
        // that never report 0x10b may proceed without a color ID.
        if (!force && ((color == null && !allowMissingColor) || !isAutoEnabled(c))) return
        val app = c.applicationContext
        val custom = sourceUrl(app)
        val hmKey = heyMelodyKey(app)
        val token = synchronized(lock) {
            if (key in inFlight) return
            val old = readMeta(app).optJSONObject(key)
            val legacy = old != null && old.optInt("schema", 1) < SCHEMA_VERSION
            if (!force && old != null && !ArtworkResolver.isFallbackForColor(key, old)) {
                if (validPath(old) != null && (!legacy || old.optBoolean("userSelected", false))) return
                if (!legacy && old.optString("status") == "choose" && (old.optJSONArray("choices")?.length() ?: 0) > 0) return
                val age = System.currentTimeMillis() - old.optLong("updatedAt")
                val ttl = if (legacy) 0L else when (old.optString("status")) {
                    "missing" -> 600_000L
                    "error" -> 30_000L
                    else -> 0L // Ignore legacy misses that had no failure reason.
                }
                if (age in 0L until ttl) return
            }
            localErrors.remove(key)
            inFlight.add(key)
            generation
        }
        runJob(app, product, color, key, custom, hmKey, token, selection = null, onUpdated = onUpdated)
    }

    fun select(
        c: Context,
        productRaw: String?,
        color: Int?,
        imageUrl: String,
        onUpdated: (JSONObject) -> Unit,
    ) {
        val product = ArtworkResolver.normalizeProduct(productRaw) ?: return
        val trimmed = imageUrl.trim()
        require(ArtworkResolver.isValidHttpsUrl(trimmed)) { "invalid artwork url" }
        val key = ArtworkResolver.cacheKey(product, color)
        val app = c.applicationContext
        val custom = sourceUrl(app)
        val hmKey = heyMelodyKey(app)
        val token = synchronized(lock) {
            if (key in inFlight) return
            localErrors.remove(key)
            inFlight.add(key)
            generation
        }
        runJob(app, product, color, key, custom, hmKey, token, selection = trimmed, onUpdated = onUpdated)
    }

    private fun runJob(
        app: Context,
        product: String,
        color: Int?,
        key: String,
        custom: String,
        hmKey: String,
        token: Int,
        selection: String?,
        onUpdated: (JSONObject) -> Unit,
    ) {
        fun attempt(round: Int) {
            worker.execute {
                if (synchronized(lock) { token != generation }) return@execute
                var retry = false
                var stage = "读取图片地址表"
                try {
                    val catalog = app.assets.open("artwork.json").bufferedReader().use { JSONObject(it.readText()) }
                    val model = loadModelName(app, product)
                    val previous = synchronized(lock) { readMeta(app).optJSONObject(key) }
                    stage = "解析或下载图片"
                    val result = ArtworkLoader(
                        catalog = catalog,
                        decode = ::decodable,
                        cloud = { pid, col ->
                            HeyMelodyArtwork.fetchControlImage(
                                productId = pid,
                                color = col,
                                key = hmKey,
                                decode = ::decodable,
                            )
                        },
                    ).load(
                        product = product,
                        color = color,
                        custom = custom,
                        model = model,
                        previous = previous,
                        selection = selection,
                    )
                    synchronized(lock) {
                        if (generation != token) return@execute
                        result.info.put("round", round + 1)
                        stage = "写入图片缓存"
                        save(app, key, result)
                        retry = result.retryable && round < retryDelays.size
                    }
                } catch (e: Exception) {
                    synchronized(lock) {
                        if (generation == token) localErrors[key] = "$stage 失败 · " + e.javaClass.simpleName
                    }
                }
                main.post {
                    synchronized(lock) {
                        if (generation != token) return@post
                        if (!retry) inFlight.remove(key)
                    }
                    onUpdated(snapshot(app))
                    if (retry) main.postDelayed({ attempt(round + 1) }, retryDelays[round])
                }
            }
        }

        main.post { onUpdated(snapshot(app)) }
        attempt(0)
    }

    private fun save(c: Context, key: String, result: ArtworkLoader.Result) {
        val meta = readMeta(c)
        val old = meta.optJSONObject(key)
        val previous = validPath(old)
        val info = result.info.put("updatedAt", System.currentTimeMillis()).put("schema", SCHEMA_VERSION)
        val status = info.optString("status")
        if (result.bytes != null) {
            // A new path also invalidates the Compose image cache on a forced refresh.
            val file = File.createTempFile(key + "_", ".img", dir(c))
            file.writeBytes(result.bytes)
            ArtworkParts.save(file, result.parts)
            info.put("path", file.absolutePath)
        } else if (status != "choose" && previous != null && old != null && !ArtworkResolver.isFallbackForColor(key, old)) {
            info.put("path", previous).put("keptCache", true)
            for (field in listOf("colorName", "colorHex", "defaultImage", "choices", "selectedImage", "userSelected", "verifiedColor", "source", "sha256", "role")) {
                if (!info.has(field)) old.opt(field)?.let { info.put(field, it) }
            }
        }
        meta.put(key, info)
        writeAtomic(metaFile(c), meta.toString().toByteArray(Charsets.UTF_8))
        if (previous != info.optString("path").ifEmpty { null }) {
            main.post { NotificationArtwork.invalidate(key) }
        }
        if (previous != null && info.optString("path") != previous &&
            meta.keys().asSequence().none { meta.optJSONObject(it)?.optString("path") == previous }
        ) {
            val file = File(previous)
            if (file.parentFile == dir(c) && file.extension == "img") {
                ArtworkParts.remove(file)
                file.delete()
            }
        }
    }
}

/** Part files share the primary image's random revision. Switching meta.json switches
 * the entire set, even if the new package only contains a subset of the old parts. */
internal object ArtworkParts {
    private val names = setOf("left", "right", "case")
    private val keyPattern = Regex("[0-9A-F]{4,12}_(0|[1-9][0-9]{0,2})")
    private fun File.part(name: String) = resolveSibling("${this.name}.$name")

    fun validKey(key: String) = keyPattern.matches(key) && key.substringAfter('_').toInt() <= 255

    fun find(root: File, entry: JSONObject, key: String, part: String): File? {
        if (part !in names || !validKey(key)) return null
        if (entry.optString("source") != "heymelody" || !entry.optBoolean("verifiedColor") ||
            ArtworkResolver.isFallbackForColor(key, entry)) return null
        val image = File(entry.optString("path"))
        if (image.parentFile != root || image.extension != "img" ||
            (image.name != "$key.img" && !image.name.startsWith("${key}_")) ||
            !image.isFile || image.length() == 0L) return null
        val file = if (part == "case" && entry.optString("role") == "boxImageRes") image else image.part(part)
        return file.takeIf { it.isFile && it.length() > 0 && it.canonicalFile == root.canonicalFile.resolve(it.name) }
    }

    fun save(image: File, parts: Map<String, ByteArray>) {
        for ((name, bytes) in parts) {
            if (name !in names) continue
            val part = image.part(name)
            // Optional artwork must never prevent the main picture from being cached.
            runCatching { part.writeBytes(bytes) }.onFailure { part.delete() }
        }
    }

    fun remove(image: File) = names.forEach { image.part(it).delete() }
}
