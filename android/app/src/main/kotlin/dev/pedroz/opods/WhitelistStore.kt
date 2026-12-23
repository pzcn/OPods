package dev.pedroz.opods

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors

/**
 * Mirrors HeyMelody's layered whitelist repository:
 * 1. Built-in offline baseline bundled in the Rust engine.
 * 2. Cloud sync from HeyMelody (`v1/earphone/new/latestWhiteList`) cached atomically on disk.
 * 3. Merged in-memory catalog in Rust combined with each headset's live capability bitmap.
 */
object WhitelistStore {
    private const val PREF_AUTO = "whitelistAuto"
    private const val SYNC_INTERVAL_MS = 24L * 60 * 60 * 1000
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    @Volatile private var loaded = false
    @Volatile private var inFlight = false
    @Volatile private var lastError = ""
    @Volatile private var cachedStatus: JSONObject? = null
    private var generation = 0L

    fun isAutoEnabled(c: Context): Boolean = c.prefs().getBoolean(PREF_AUTO, true)

    fun setAutoEnabled(c: Context, enabled: Boolean) {
        c.prefs().edit().putBoolean(PREF_AUTO, enabled).apply()
        refreshCachedStatus(c)
    }

    private fun dir(c: Context): File = File(c.filesDir, "melody-whitelist").apply { mkdirs() }
    private fun snapshotFile(c: Context): File = File(dir(c), "whitelist.json")
    private fun metaFile(c: Context): File = File(dir(c), "meta.json")

    private fun readMeta(c: Context): JSONObject {
        val file = metaFile(c)
        if (!file.isFile) return JSONObject()
        return runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            tmp.writeBytes(bytes)
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            tmp.delete()
        }
    }

    private fun extractModelNames(reply: JSONObject): Map<String, String> {
        val obj = reply.optJSONObject("models") ?: return emptyMap()
        val out = LinkedHashMap<String, String>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k)
            if (k.isNotBlank() && v.isNotBlank()) out[k] = v
        }
        return out
    }

    /** Load any cached cloud snapshot into Rust synchronously before opening a session. */
    fun ensureLoaded(c: Context) {
        if (loaded) return
        val app = c.applicationContext
        synchronized(lock) {
            if (loaded) return
            val file = snapshotFile(app)
            val meta = readMeta(app)
            var applied = false
            if (file.isFile) {
                val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                if (!raw.isNullOrBlank()) {
                    val version = meta.optLong("version", 0L)
                    val reply = runCatching {
                        JSONObject(
                            Native.exchange(
                                0L,
                                JSONObject()
                                    .put("v", 1)
                                    .put("op", "loadWhitelist")
                                    .put("json", raw)
                                    .put("version", version)
                                    .toString(),
                                byteArrayOf(),
                                SystemClock.elapsedRealtime(),
                            ),
                        )
                    }.getOrNull()
                    if (reply?.optBoolean("ok") == true) {
                        applied = true
                        ArtworkStore.updateDynamicModelNames(extractModelNames(reply))
                        cachedStatus = buildStatus(app, reply.optJSONObject("whitelist"), meta)
                    }
                }
            }
            if (!applied) {
                refreshCachedStatusLocked(app, meta)
            }
            loaded = true
        }
    }

    private fun queryRustStatus(): JSONObject? = runCatching {
        JSONObject(
            Native.exchange(
                0L,
                JSONObject().put("v", 1).put("op", "whitelistStatus").toString(),
                byteArrayOf(),
                SystemClock.elapsedRealtime(),
            ),
        )
    }.getOrNull()

    private fun buildStatus(c: Context, rustInfo: JSONObject?, meta: JSONObject): JSONObject {
        val out = JSONObject()
        out.put("auto", isAutoEnabled(c))
        out.put("source", rustInfo?.optString("source", "builtin") ?: "builtin")
        out.put("version", rustInfo?.optLong("version", meta.optLong("version", 0L)) ?: 0L)
        out.put("compatVersion", rustInfo?.optLong("compatVersion", meta.optLong("compatVersion", 0L)) ?: 0L)
        out.put("fileName", meta.optString("fileName", ""))
        out.put("modelCount", rustInfo?.optInt("modelCount", 0) ?: 0)
        out.put("builtinCount", rustInfo?.optInt("builtinCount", 0) ?: 0)
        out.put("cloudCount", rustInfo?.optInt("cloudCount", 0) ?: 0)
        out.put("cloudOnlyCount", rustInfo?.optInt("cloudOnlyCount", 0) ?: 0)
        val syncedAt = meta.optLong("syncedAt", 0L)
        if (syncedAt > 0L) out.put("syncedAt", syncedAt)
        val checkedAt = meta.optLong("checkedAt", 0L)
        if (checkedAt > 0L) out.put("checkedAt", checkedAt)
        out.put("loading", inFlight)
        if (lastError.isNotEmpty()) out.put("error", lastError)
        return out
    }

    private fun refreshCachedStatusLocked(c: Context, meta: JSONObject = readMeta(c)): JSONObject {
        val reply = queryRustStatus()
        reply?.let { ArtworkStore.updateDynamicModelNames(extractModelNames(it)) }
        val st = buildStatus(c, reply?.optJSONObject("whitelist"), meta)
        cachedStatus = st
        return st
    }

    private fun refreshCachedStatus(c: Context): JSONObject = synchronized(lock) {
        refreshCachedStatusLocked(c.applicationContext)
    }

    fun status(c: Context): JSONObject {
        ensureLoaded(c)
        return synchronized(lock) {
            val base = cachedStatus ?: refreshCachedStatusLocked(c.applicationContext)
            JSONObject(base.toString())
                .put("auto", isAutoEnabled(c))
                .put("loading", inFlight)
                .also {
                    if (lastError.isNotEmpty()) it.put("error", lastError) else it.remove("error")
                }
        }
    }

    fun lastStatus(): JSONObject? = cachedStatus?.let {
        JSONObject(it.toString())
            .put("loading", inFlight)
            .also { copy ->
                if (lastError.isNotEmpty()) copy.put("error", lastError) else copy.remove("error")
            }
    }

    fun sync(c: Context, force: Boolean = false, onUpdated: () -> Unit = {}) {
        val app = c.applicationContext
        ensureLoaded(app)
        if (!force && !isAutoEnabled(app)) return
        val now = System.currentTimeMillis()
        val currentVersion: Long
        val token = synchronized(lock) {
            if (inFlight) return
            val meta = readMeta(app)
            val checkedAt = meta.optLong("checkedAt", 0L)
            val cacheLoaded = cachedStatus?.optString("source") == "heymelody"
            if (!force && cacheLoaded && checkedAt > 0L && now - checkedAt in 0L until SYNC_INTERVAL_MS) {
                return
            }
            // A present but invalid cache must be downloaded again, even if its
            // metadata claims to be current.
            currentVersion = if (cacheLoaded) cachedStatus?.optLong("version", 0L) ?: 0L else 0L
            inFlight = true
            if (force) lastError = ""
            cachedStatus = cachedStatus?.let { JSONObject(it.toString()).put("loading", true) }
            generation
        }
        main.post { onUpdated() }

        val key = ArtworkStore.heyMelodyKey(app).ifBlank { HeyMelodyArtwork.DEFAULT_KEY }
        worker.execute {
            var reloadSession = false
            try {
                val result = HeyMelodyWhitelist.fetch(
                    key = key,
                    currentVersion = currentVersion,
                    force = force,
                )
                synchronized(lock) {
                    if (token != generation) return@execute
                    val ts = System.currentTimeMillis()
                    val meta = readMeta(app)
                    when (result) {
                        is HeyMelodyWhitelist.FetchResult.Updated -> {
                            val reply = runCatching {
                                JSONObject(
                                    Native.exchange(
                                        0L,
                                        JSONObject()
                                            .put("v", 1)
                                            .put("op", "loadWhitelist")
                                            .put("json", result.json)
                                            .put("version", result.meta.version)
                                            .toString(),
                                        byteArrayOf(),
                                        SystemClock.elapsedRealtime(),
                                    ),
                                )
                            }.getOrNull()
                            if (reply?.optBoolean("ok") == true) {
                                reloadSession = true
                                lastError = ""
                                ArtworkStore.updateDynamicModelNames(extractModelNames(reply))
                                val save = runCatching {
                                    writeAtomic(snapshotFile(app), result.json.toByteArray(Charsets.UTF_8))
                                    meta.put("version", result.meta.version)
                                    meta.put("compatVersion", result.summary.compatVersionCode)
                                    meta.put("fileName", result.meta.fileName)
                                    meta.put("syncedAt", ts)
                                    meta.put("checkedAt", ts)
                                    writeAtomic(metaFile(app), meta.toString().toByteArray(Charsets.UTF_8))
                                }
                                if (save.isFailure) lastError = "白名单缓存保存失败 · ${save.exceptionOrNull()?.javaClass?.simpleName}"
                                cachedStatus = buildStatus(app, reply.optJSONObject("whitelist"), readMeta(app))
                            } else {
                                lastError = reply?.optString("error").orEmpty().ifBlank { "白名单解析失败" }
                                meta.put("checkedAt", ts)
                                runCatching { writeAtomic(metaFile(app), meta.toString().toByteArray(Charsets.UTF_8)) }
                                refreshCachedStatusLocked(app, meta)
                            }
                        }
                        is HeyMelodyWhitelist.FetchResult.NotModified -> {
                            lastError = ""
                            meta.put("checkedAt", ts)
                            runCatching { writeAtomic(metaFile(app), meta.toString().toByteArray(Charsets.UTF_8)) }
                            refreshCachedStatusLocked(app, meta)
                        }
                        is HeyMelodyWhitelist.FetchResult.Failed -> {
                            lastError = result.reason
                            meta.put("checkedAt", ts)
                            runCatching { writeAtomic(metaFile(app), meta.toString().toByteArray(Charsets.UTF_8)) }
                            refreshCachedStatusLocked(app, meta)
                        }
                    }
                }
            } catch (e: Exception) {
                synchronized(lock) {
                    if (token == generation) lastError = "白名单同步失败 · ${e.javaClass.simpleName}"
                }
            } finally {
                synchronized(lock) {
                    if (token == generation) {
                        inFlight = false
                        cachedStatus = cachedStatus?.let {
                            JSONObject(it.toString()).put("loading", false).also { s ->
                                if (lastError.isNotEmpty()) s.put("error", lastError) else s.remove("error")
                            }
                        }
                    }
                }
            }
            main.post {
                synchronized(lock) { if (token != generation) return@post }
                if (reloadSession) Live.reloadWhitelist()
                onUpdated()
            }
        }
    }

    fun reset(c: Context, onUpdated: () -> Unit = {}) {
        val app = c.applicationContext
        synchronized(lock) {
            generation++
            inFlight = false
            lastError = ""
            runCatching {
                for (file in listOf(snapshotFile(app), metaFile(app))) {
                    check(!file.exists() || file.delete()) { "Cannot remove ${file.name}" }
                }
            }.onFailure { lastError = "白名单缓存清除失败 · ${it.javaClass.simpleName}" }
            val reply = runCatching {
                JSONObject(
                    Native.exchange(
                        0L,
                        JSONObject().put("v", 1).put("op", "resetWhitelist").toString(),
                        byteArrayOf(),
                        SystemClock.elapsedRealtime(),
                    ),
                )
            }.getOrNull()
            reply?.let { ArtworkStore.updateDynamicModelNames(extractModelNames(it)) }
            cachedStatus = buildStatus(app, reply?.optJSONObject("whitelist"), JSONObject())
            loaded = true
        }
        main.post {
            Live.reloadWhitelist()
            onUpdated()
        }
    }
}
