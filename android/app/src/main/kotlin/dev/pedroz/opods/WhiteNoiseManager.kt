package dev.pedroz.opods

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.VolumeShaper
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

// A new request for the same track after reconnect must not revive the old one.
internal class WhiteNoiseQueue {
    class Request(val track: String, var autoPlay: Boolean, var selectDefault: Boolean)
    @Volatile private var playback: Request? = null
    @Volatile private var cache: Request? = null
    val current get() = playback ?: cache

    fun select(track: String) {
        // A previously requested preview may finish after a new explicit choice.
        playback?.selectDefault = false
        if (cache?.track != track) cache = null
    }

    // A default and a preview can share a transfer. Only new transfers need a worker.
    fun begin(track: String, autoPlay: Boolean, selectDefault: Boolean = true): Request? {
        val existing = cache?.takeIf { it.track == track } ?: playback?.takeIf { it.track == track }
        val request = existing ?: Request(track, autoPlay, selectDefault)
        if (autoPlay) {
            request.autoPlay = true
            request.selectDefault = selectDefault
            playback = request
        } else {
            cache = request
        }
        return if (existing == null) request else null
    }

    fun cancelPlayback() {
        playback?.autoPlay = false
        playback = null
    }

    fun clear(track: String? = null) {
        if (track == null || playback?.track == track) playback = null
        if (track == null || cache?.track == track) cache = null
    }

    fun active(request: Request) = playback === request || cache === request

    fun finish(request: Request): Boolean {
        if (!active(request)) return false
        clear(request.track)
        return true
    }
}

/**
 * Fetches HeyMelody's official white-noise catalog (`v1/earphone/meditate`),
 * caches downloaded MP3/M4A tracks and user-imported audio locally, and drives
 * looping playback (including background earbud gesture triggers).
 */
internal object WhiteNoiseManager {
    private val APPROVED_HOSTS = setOf(
        "sdk-smarthome.nearme.com.cn",
        "pic-smarthome.nearme.com.cn",
        "iot-earbuds-cn.heytapimage.com",
        "iot-heythings-cn.heytapimage.com",
    )
    internal const val PREFS = "opods_whitenoise"
    private const val CATALOG = "phoneCatalog"
    private const val MAX_AUDIO_BYTES = 30 * 1024 * 1024L
    private const val MAX_CUSTOM_BYTES = 50 * 1024 * 1024L
    private const val TIMER_FADE_MS = 30_000L

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var player: MediaPlayer? = null
    private var focusRequest: AudioFocusRequest? = null
    private var activeTrackId: String? = null
    private var preparing = false
    private val downloads = WhiteNoiseQueue()
    private var sessionToken = Any()
    private var ducked = false
    private var syncing = false
    private var lastError: String? = null
    private var timerMinutes = 0
    private var timerEndsAt = 0L
    private var activeDeviceKey: String? = null
    private var earbudPlaying = false
    private var appContext: Context? = null

    private val stopTimerRunnable = Runnable { stop(notify = true) }
    private var timerShape: VolumeShaper? = null
    private var fallbackDeadline = 0L
    private val fallbackFade = object : Runnable {
        override fun run() {
            if (fallbackDeadline == 0L) return
            val left = fallbackDeadline - SystemClock.elapsedRealtime()
            if (left <= 0L) return stop()
            applyVolume()
            main.postDelayed(this, minOf(left, 100L))
        }
    }
    private var fadeStep = 0
    private val fadeRunnable = object : Runnable {
        override fun run() {
            if (player == null || preparing) return
            fadeStep++
            applyVolume()
            if (fadeStep < 9) main.postDelayed(this, 50L)
        }
    }

    private fun backgroundMode(context: Context) = prefs(context).getBoolean("backgroundMode", false)

    private fun releaseFocus(context: Context) {
        val previous = focusRequest ?: return
        focusRequest = null
        ducked = false
        runCatching { context.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(previous) }
    }

    // In background sound mode leave the other app's focus and transport controls alone.
    // MonitorService still stops us for calls, a noisy route, and earbud-side playback.
    private fun syncFocus(context: Context): Boolean {
        if (backgroundMode(context)) {
            releaseFocus(context)
            return true
        }
        if (focusRequest != null) return true
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        lateinit var request: AudioFocusRequest
        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            // An abandoned request can still have callbacks queued on the main looper.
            if (focusRequest !== request) return@OnAudioFocusChangeListener
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> stop()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK, AudioManager.AUDIOFOCUS_GAIN -> {
                    ducked = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
                    applyVolume()
                }
            }
        }
        request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(mediaAttributes)
            .setOnAudioFocusChangeListener(listener, main)
            .build()
        if (runCatching { am.requestAudioFocus(request) }.getOrNull() != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focusRequest = request
        return true
    }

    private val mediaAttributes by lazy {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun cacheDir(context: Context): File =
        File(context.applicationContext.filesDir, "white_noise").apply { mkdirs() }

    private fun normalizeDeviceKey(deviceKey: String?): String {
        val clean = deviceKey?.trim()?.uppercase(Locale.US).orEmpty()
        return if (clean.isEmpty()) "default" else clean
    }

    private fun isApprovedUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return runCatching {
            val uri = URI(raw.trim())
            val scheme = uri.scheme?.lowercase(Locale.US)
            val host = uri.host?.lowercase(Locale.US)
            scheme == "https" && host != null && host in APPROVED_HOSTS && (uri.port == -1 || uri.port == 443)
        }.getOrDefault(false)
    }

    private fun isZh(context: Context): Boolean {
        val lang = context.prefs().getString("language", "system") ?: "system"
        return when (lang) {
            "zh" -> true
            "en" -> false
            else -> Locale.getDefault().language.lowercase(Locale.US).startsWith("zh")
        }
    }

    private fun legacyCatalog(zh: Boolean): List<JSONObject> = listOf(
        JSONObject()
            .put("id", "22")
            .put("name", if (zh) "冰岛" else "Iceland")
            .put("scene", "iceland")
            .put("audioUrl", "https://sdk-smarthome.nearme.com.cn/test-report-20210510103152324306.mp3")
            .put("custom", false),
        JSONObject()
            .put("id", "23")
            .put("name", if (zh) "夜间露营（经典）" else "Nighttime Camping (Classic)")
            .put("scene", "camping")
            .put("audioUrl", "https://sdk-smarthome.nearme.com.cn/test-report-20210510103127729866.mp3")
            .put("custom", false),
        JSONObject()
            .put("id", "24")
            .put("name", if (zh) "夏日海边（经典）" else "Summer Seashore (Classic)")
            .put("scene", "seashore")
            .put("audioUrl", "https://sdk-smarthome.nearme.com.cn/test-report-20210510103055283685.mp3")
            .put("custom", false),
        JSONObject()
            .put("id", "25")
            .put("name", if (zh) "冥想（经典）" else "Meditation (Classic)")
            .put("scene", "meditation")
            .put("audioUrl", "https://sdk-smarthome.nearme.com.cn/test-report-20210510103018165511.mp3")
            .put("custom", false),
    )

    // The phone library is shared. Only the default and earbud gesture are per device.
    // Do not reparse both catalogs during volume drags or each playback update.
    private var catalogKey: Pair<String?, Boolean>? = null
    private var catalogItems = emptyList<JSONObject>()

    private fun readOfficialCatalog(context: Context, key: String = normalizeDeviceKey(activeDeviceKey)): List<JSONObject> {
        val settings = prefs(context)
        val raw = settings.getString(CATALOG, null)
        val zh = isZh(context)
        val current = raw to zh
        if (catalogKey != current) {
            catalogItems = PhoneNoiseCatalog.tracks(raw, zh)
            catalogKey = current
        }
        // The four older phone files have different IDs and no SHA-256 in the catalog.
        // Keep saved selections and downloads usable, even across a backup restore.
        val saved = settings.getString("selected_$key", null)
        val dir = cacheDir(context)
        val legacy = legacyCatalog(zh).filter { row ->
            val id = row.getString("id")
            id == saved || id == activeTrackId || id == downloads.current?.track ||
                File(dir, "official_$id.mp3").length() > 1024
        }
        return catalogItems + legacy
    }

    private fun readCustomTracks(context: Context): MutableList<JSONObject> {
        val raw = prefs(context).getString("customTracks", null) ?: return mutableListOf()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return mutableListOf()
        val dir = cacheDir(context)
        val out = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val fileName = item.optString("fileName").trim()
            if (fileName.isNotEmpty() && File(dir, fileName).isFile) {
                out.add(item)
            }
        }
        return out
    }

    private fun writeCustomTracks(context: Context, list: List<JSONObject>) {
        val arr = JSONArray()
        for (item in list) arr.put(item)
        prefs(context).edit().putString("customTracks", arr.toString()).apply()
    }

    private fun officialFile(dir: File, track: JSONObject): File {
        val hash = track.str("audioSha256")
        val id = track.getString("id")
        if (hash.isEmpty()) {
            require(id in listOf("22", "23", "24", "25"))
            return File(dir, "official_$id.mp3")
        }
        val ext = if (track.str("audioUrl").endsWith(".m4a", true)) "m4a" else "mp3"
        return File(dir, "sound_$hash.$ext")
    }

    private fun cachedTrack(file: File, track: JSONObject): Boolean {
        val size = track.optLong("audioDownloadSize")
        return file.isFile && if (size > 0L) file.length() == size else file.length() > 1024
    }

    private fun localFileFor(context: Context, trackId: String): File? {
        val custom = readCustomTracks(context).firstOrNull { it.optString("id") == trackId }
        val dir = cacheDir(context)
        if (custom != null) return File(dir, custom.getString("fileName")).takeIf { it.isFile }
        val entry = readOfficialCatalog(context).firstOrNull { it.str("id") == trackId } ?: return null
        return officialFile(dir, entry).takeIf { cachedTrack(it, entry) }
    }

    private fun currentVolume(context: Context): Float = if (backgroundMode(context)) {
        prefs(context).getFloat("backgroundVolume", .70f).coerceIn(0f, 1f)
    } else prefs(context).getFloat("volume", .85f).coerceIn(.05f, 1f)

    private fun applyVolume() {
        val ctx = appContext ?: return
        val mp = player ?: return
        if (preparing) return
        val timerGain = if (fallbackDeadline == 0L) 1f else fadeGain(fallbackDeadline - SystemClock.elapsedRealtime())
        val output = currentVolume(ctx) * (if (ducked) .25f else 1f) * (fadeStep / 9f).coerceIn(0f, 1f) * timerGain
        runCatching { mp.setVolume(output, output) }
    }

    private fun selectedTrackId(
        context: Context, key: String, official: List<JSONObject> = readOfficialCatalog(context, key),
        custom: List<JSONObject> = readCustomTracks(context),
    ): String {
        val saved = prefs(context).getString("selected_$key", null)
        if (!saved.isNullOrBlank() && (official.any { it.str("id") == saved } || custom.any { it.str("id") == saved })) return saved
        return official.firstOrNull()?.str("id") ?: "640"
    }

    private fun isGestureEnabled(context: Context, deviceKey: String): Boolean {
        val key = normalizeDeviceKey(deviceKey)
        return prefs(context).getBoolean("gesture_$key", true)
    }

    fun resetSession() {
        if (activeDeviceKey == null) return
        stop(notify = false)
        sessionToken = Any()
        activeDeviceKey = null
        earbudPlaying = false
        downloads.clear()
        syncing = false
        lastError = null
        timerMinutes = 0
    }

    fun attach(context: Context, deviceKey: String) {
        val key = normalizeDeviceKey(deviceKey)
        if (activeDeviceKey == key) return
        resetSession()
        appContext = context.applicationContext
        activeDeviceKey = key
        publish(context, key)
    }

    // A physical squeeze may start Zen Mode Air while the phone is still
    // preparing a preview. Cancel autoplay as well as the current player.
    fun playbackChanged(address: String, playingOnBuds: Boolean, inCall: Boolean) {
        if (activeDeviceKey != normalizeDeviceKey(address)) return
        earbudPlaying = playingOnBuds
        if ((playingOnBuds || inCall) && (player != null || downloads.current?.autoPlay == true)) {
            stop()
        }
    }

    private fun playbackBlocked(context: Context) = earbudPlaying || context.zenCallActive()

    fun snapshot(context: Context, deviceKey: String? = null): JSONObject {
        val key = normalizeDeviceKey(deviceKey ?: activeDeviceKey)
        val tracks = JSONArray()
        val official = readOfficialCatalog(context, key)
        val custom = readCustomTracks(context)
        val dir = cacheDir(context)
        for (item in official) {
            val id = item.optString("id")
            val downloaded = cachedTrack(officialFile(dir, item), item)
            tracks.put(
                JSONObject()
                    .put("id", id)
                    .put("name", item.optString("name"))
                    .put("scene", item.str("scene", "ambient"))
                    .put("category", item.str("category", "legacy"))
                    .put("custom", false)
                    .put("downloaded", downloaded),
            )
        }
        for (item in custom) {
            tracks.put(
                JSONObject()
                    .put("id", item.optString("id"))
                    .put("name", item.optString("name"))
                    .put("scene", "custom")
                    .put("category", "local")
                    .put("custom", true)
                    .put("downloaded", true),
            )
        }
        return JSONObject()
            .put("deviceKey", key)
            .put("playing", !preparing && player != null && activeTrackId != null)
            .put("activeTrackId", activeTrackId ?: JSONObject.NULL)
            .put("selectedTrackId", selectedTrackId(context, key, official, custom))
            .put("downloadingId", downloads.current?.track ?: JSONObject.NULL)
            .put("pendingPlayId", activeTrackId?.takeIf { preparing }
                ?: downloads.current?.takeIf { it.autoPlay }?.track ?: JSONObject.NULL)
            .put("backgroundMode", backgroundMode(context))
            .put("volume", currentVolume(context).toDouble())
            .put("timerMinutes", timerMinutes)
            .put("timerEndsAt", timerEndsAt)
            .put("gestureEnabled", isGestureEnabled(context, key))
            .put("syncing", syncing)
            .put("error", lastError ?: JSONObject.NULL)
            .put("tracks", tracks)
    }

    private fun publish(context: Context, deviceKey: String? = null) {
        val key = activeDeviceKey ?: return
        if (deviceKey != null && normalizeDeviceKey(deviceKey) != key) return
        Live.updateWhiteNoise(snapshot(context, key))
    }

    // Refresh the active page after a restore without starting playback or changing the track.
    fun refreshPreferences(context: Context) {
        val app = context.applicationContext
        if (player != null) {
            if (!syncFocus(app)) {
                stop(notify = false)
                lastError = tr("当前无法独立播放", "Could not get audio focus")
            } else applyVolume()
        }
        publish(app)
    }

    fun setBackgroundMode(context: Context, enabled: Boolean, deviceKey: String) {
        if (normalizeDeviceKey(deviceKey) != activeDeviceKey) return
        prefs(context).edit().putBoolean("backgroundMode", enabled).apply()
        refreshPreferences(context)
    }

    fun syncCatalog(context: Context, deviceKey: String) {
        val app = context.applicationContext
        if (syncing || activeDeviceKey != normalizeDeviceKey(deviceKey)) return
        val token = sessionToken
        val cached = prefs(app).getString(CATALOG, null)
        syncing = true
        lastError = null
        publish(app, deviceKey)
        worker.execute {
            val catalog = try {
                PhoneNoiseCatalog.refresh(cached)
            } catch (e: Exception) {
                Log.w("OPods", "White noise catalog sync failed", e)
                null
            }
            main.post {
                if (token !== sessionToken) return@post
                if (catalog == null) lastError = tr("更新失败，已保留原音源", "Could not refresh. Existing sounds kept.")
                else prefs(app).edit().putString(CATALOG, catalog).apply()
                syncing = false
                publish(app, deviceKey)
            }
        }
    }

    fun downloadTrack(
        context: Context,
        trackId: String,
        deviceKey: String? = null,
        autoPlay: Boolean = false,
        selectDefault: Boolean = true,
    ) {
        val app = context.applicationContext
        appContext = app
        if (activeDeviceKey != normalizeDeviceKey(deviceKey ?: activeDeviceKey) || (autoPlay && playbackBlocked(app))) return
        val item = readOfficialCatalog(app).firstOrNull { it.optString("id") == trackId } ?: return
        val audioUrl = item.optString("audioUrl").trim()
        if (!isApprovedUrl(audioUrl)) return

        if (autoPlay) stop(notify = false)
        val request = downloads.begin(trackId, autoPlay, selectDefault)
        lastError = null
        publish(app, deviceKey)
        if (request == null) return

        worker.execute {
            if (!downloads.active(request)) return@execute
            var ok = false
            val target = officialFile(cacheDir(app), item)
            val tmp = File(target.parentFile, "${target.name}.${UUID.randomUUID()}.tmp")
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(audioUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    instanceFollowRedirects = false
                }
                if (conn.responseCode == 200) {
                    conn.inputStream.use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buf = ByteArray(16 * 1024)
                            val digest = MessageDigest.getInstance("SHA-256")
                            val size = item.optLong("audioDownloadSize")
                            var total = 0L
                            while (downloads.active(request)) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_AUDIO_BYTES || (size > 0 && total > size)) {
                                    throw IllegalStateException("Audio file too large")
                                }
                                digest.update(buf, 0, n)
                                output.write(buf, 0, n)
                            }
                            ok = downloads.active(request) && if (size > 0) {
                                total == size && digest.digest().joinToString("") { "%02x".format(it) } == item.str("audioSha256")
                            } else total > 1024L
                        }
                    }
                }
            } catch (e: Exception) {
                ok = false
                Log.w("OPods", "White noise download failed for $trackId", e)
            } finally {
                conn?.disconnect()
                main.post {
                    if (!downloads.finish(request)) {
                        tmp.delete()
                        return@post
                    }
                    if (!ok || !tmp.renameTo(target)) {
                        tmp.delete()
                        lastError = tr("下载失败，请重试", "Download failed. Try again.")
                    } else if (request.autoPlay) {
                        play(app, trackId, deviceKey, selectDefault = request.selectDefault)
                        return@post
                    }
                    publish(app, deviceKey)
                }
            }
        }
    }

    fun deleteTrack(context: Context, trackId: String, deviceKey: String? = null) {
        val app = context.applicationContext
        appContext = app
        downloads.clear(trackId)
        if (activeTrackId == trackId) stop(notify = false)
        val customs = readCustomTracks(app)
        val idx = customs.indexOfFirst { it.optString("id") == trackId }
        if (idx >= 0) {
            val removed = customs.removeAt(idx)
            File(cacheDir(app), removed.optString("fileName")).delete()
            writeCustomTracks(app, customs)
        } else {
            readOfficialCatalog(app).firstOrNull { it.str("id") == trackId }?.let {
                officialFile(cacheDir(app), it).delete()
            }
        }
        publish(app, deviceKey)
    }

    fun importLocalAudio(
        context: Context,
        uri: Uri,
        deviceKey: String? = null,
        done: (Boolean) -> Unit,
    ) {
        val app = context.applicationContext
        appContext = app
        val token = sessionToken
        worker.execute {
            var imported: JSONObject? = null
            var destination: File? = null
            try {
                var displayName = tr("自定义白噪音", "Imported sound")
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val raw = c.getString(0)?.trim().orEmpty()
                        if (raw.isNotEmpty()) displayName = raw
                    }
                }
                val cleanTitle = displayName.substringBeforeLast('.').trim().ifEmpty { tr("自定义白噪音", "Imported sound") }.take(32)
                val ext = displayName.substringAfterLast('.', "mp3").lowercase(Locale.US)
                    .takeIf { it in setOf("mp3", "m4a", "aac", "ogg", "wav", "flac", "opus") } ?: "mp3"
                val id = "custom_${UUID.randomUUID()}"
                val fileName = "$id.$ext"
                val dest = File(cacheDir(app), fileName)
                destination = dest
                app.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_CUSTOM_BYTES) {
                                throw IllegalStateException("Custom audio exceeds 50 MB")
                            }
                            output.write(buf, 0, n)
                        }
                        require(total > 1024L)
                    }
                    imported = JSONObject().put("id", id).put("name", cleanTitle).put("fileName", fileName)
                }
            } catch (e: Exception) {
                imported = null
                Log.w("OPods", "Import local audio failed", e)
            }
            main.post {
                val item = imported
                if (token !== sessionToken || item == null) {
                    destination?.delete()
                    if (token === sessionToken) {
                        lastError = tr("导入音频失败", "Could not import audio")
                        publish(app, deviceKey)
                    }
                    done(false)
                    return@post
                }
                // Serialize catalog edits with deletion and selection on the main thread.
                val customs = readCustomTracks(app)
                customs.add(0, item)
                writeCustomTracks(app, customs)
                lastError = null
                setSelectedTrack(app, deviceKey, item.getString("id"))
                done(true)
            }
        }
    }

    fun setSelectedTrack(context: Context, deviceKey: String?, trackId: String) {
        val app = context.applicationContext
        val key = normalizeDeviceKey(deviceKey ?: activeDeviceKey)
        if (key != activeDeviceKey || trackId.isBlank()) return
        val cached = localFileFor(app, trackId) != null
        if (!cached && readOfficialCatalog(app).none { it.optString("id") == trackId }) return
        appContext = app
        downloads.select(trackId)
        prefs(app).edit().putString("selected_$key", trackId).apply()
        lastError = null
        if (cached) publish(app, key)
        else downloadTrack(app, trackId, key, autoPlay = false, selectDefault = false)
    }

    fun setGestureEnabled(context: Context, deviceKey: String?, enabled: Boolean) {
        val app = context.applicationContext
        appContext = app
        val key = normalizeDeviceKey(deviceKey ?: activeDeviceKey)
        prefs(app).edit().putBoolean("gesture_$key", enabled).apply()
        publish(app, key)
    }

    fun setVolume(context: Context, volume: Float, deviceKey: String? = null) {
        val app = context.applicationContext
        appContext = app
        if (backgroundMode(app)) prefs(app).edit().putFloat("backgroundVolume", volume.coerceIn(0f, 1f)).apply()
        else prefs(app).edit().putFloat("volume", volume.coerceIn(.05f, 1f)).apply()
        applyVolume()
        publish(app, deviceKey)
    }

    private fun fadeGain(remainingMs: Long): Float {
        val t = (remainingMs.toFloat() / TIMER_FADE_MS).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    // Schedule the whole envelope in the audio engine, so a sleeping display or busy
    // main looper doesn't interrupt the fade. It multiplies the player's own volume.
    private fun startTimerFade(mp: MediaPlayer, duration: Long) {
        val times = FloatArray(10)
        val gains = FloatArray(times.size)
        gains[0] = 1f
        for (i in 1..times.lastIndex) {
            val remaining = TIMER_FADE_MS * (times.lastIndex - i) / (times.lastIndex - 1)
            times[i] = 1f - remaining.toFloat() / duration
            gains[i] = fadeGain(remaining)
        }
        val curve = VolumeShaper.Configuration.Builder()
            .setDuration(duration)
            .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_CUBIC_MONOTONIC)
            .setCurve(times, gains)
            .build()
        val shape = mp.createVolumeShaper(curve)
        timerShape = shape
        shape.apply(VolumeShaper.Operation.PLAY)
    }

    private fun closeTimerShape() {
        val shape = timerShape ?: return
        timerShape = null
        runCatching { shape.close() }
    }

    private fun clearTimer() {
        main.removeCallbacks(stopTimerRunnable)
        main.removeCallbacks(fallbackFade)
        timerEndsAt = 0L
        fallbackDeadline = 0L
        closeTimerShape()
    }

    fun setTimer(context: Context, minutes: Int, deviceKey: String? = null) {
        if (deviceKey != null && normalizeDeviceKey(deviceKey) != activeDeviceKey) return
        val app = context.applicationContext
        appContext = app
        timerMinutes = minutes.coerceIn(0, 180)
        clearTimer()
        val mp = player
        if (timerMinutes > 0 && mp != null && !preparing) {
            val duration = timerMinutes * 60_000L
            timerEndsAt = System.currentTimeMillis() + duration
            val deadline = SystemClock.elapsedRealtime() + duration
            main.postDelayed(stopTimerRunnable, duration)
            runCatching { startTimerFade(mp, duration) }.onFailure {
                // Some output paths reject volume shapers. Only tick during the final 30 seconds.
                closeTimerShape()
                fallbackDeadline = deadline
                main.postDelayed(fallbackFade, duration - TIMER_FADE_MS)
            }
        }
        // Cancelling or extending a timer also removes any software attenuation immediately.
        applyVolume()
        publish(app, deviceKey)
    }

    fun play(context: Context, trackId: String, deviceKey: String? = null, selectDefault: Boolean = true) {
        val app = context.applicationContext
        appContext = app
        if (playbackBlocked(app)) return
        val key = normalizeDeviceKey(deviceKey ?: activeDeviceKey)
        if (key != activeDeviceKey) return
        if (selectDefault) prefs(app).edit().putString("selected_$key", trackId).apply()

        val file = localFileFor(app, trackId)
        if (file == null) {
            downloadTrack(app, trackId, key, autoPlay = true, selectDefault = selectDefault)
            return
        }

        stop(notify = false)
        lastError = null
        try {
            check(syncFocus(app))
            val mp = MediaPlayer()
            player = mp
            mp.apply {
                setAudioAttributes(mediaAttributes)
                setDataSource(file.absolutePath)
                isLooping = true
                setVolume(0f, 0f)
                setOnErrorListener { failed, _, _ ->
                    if (player === failed) {
                        stop(notify = false)
                        lastError = tr("音频播放失败", "Could not play audio")
                        publish(app, key)
                    }
                    true
                }
                setOnPreparedListener { ready ->
                    if (player !== ready) return@setOnPreparedListener
                    if (playbackBlocked(app)) {
                        stop()
                        return@setOnPreparedListener
                    }
                    preparing = false
                    try {
                        ready.start()
                        fadeStep = 0
                        main.postDelayed(fadeRunnable, 50L)
                        setTimer(app, timerMinutes, key)
                    } catch (e: RuntimeException) {
                        Log.w("OPods", "White noise start failed", e)
                        stop(notify = false)
                        lastError = tr("音频播放失败", "Could not play audio")
                        publish(app, key)
                    }
                }
                activeTrackId = trackId
                preparing = true
                prepareAsync()
            }
        } catch (e: Exception) {
            Log.w("OPods", "White noise playback failed", e)
            stop(notify = false)
            lastError = tr("音频播放失败", "Could not play audio")
        }
        publish(app, key)
    }

    fun stop(notify: Boolean = true) {
        downloads.cancelPlayback()
        ducked = false
        main.removeCallbacks(fadeRunnable)
        val mp = player
        player = null
        preparing = false
        activeTrackId = null
        if (mp != null) {
            runCatching { mp.release() }
        }
        clearTimer()
        val ctx = appContext
        if (ctx != null) releaseFocus(ctx)
        if (notify && ctx != null) {
            publish(ctx)
        }
    }

    /** Called by MonitorService on 0x0204 event 0xF1 (0x12) or 0x0A — works in background! */
    fun onEarbudTrigger(context: Context, address: String, kind: String) {
        val app = context.applicationContext
        appContext = app
        val key = normalizeDeviceKey(address)
        if (activeDeviceKey != key || !isGestureEnabled(app, key)) return
        if (kind == "stop" || player != null || downloads.current?.autoPlay == true) {
            stop(notify = true)
            return
        }
        if (kind != "toggle") return
        val targetId = selectedTrackId(app, key)
        play(app, targetId, key)
    }

    fun removeDevice(context: Context, deviceKey: String) {
        val key = normalizeDeviceKey(deviceKey)
        prefs(context).edit()
            .remove("selected_$key")
            .remove("gesture_$key")
            .apply()
    }
}
