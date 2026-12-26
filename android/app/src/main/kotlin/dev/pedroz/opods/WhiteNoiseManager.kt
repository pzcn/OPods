package dev.pedroz.opods

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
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
 * caches downloaded MP3 tracks & user-imported audio locally, and drives
 * looping playback (including background earbud gesture triggers).
 */
internal object WhiteNoiseManager {
    const val MEDITATE_URL = "https://iot-earbuds-cn.heytapmobi.com/v1/earphone/meditate"
    private val APPROVED_HOSTS = setOf(
        "sdk-smarthome.nearme.com.cn",
        "pic-smarthome.nearme.com.cn",
        "iot-earbuds-cn.heytapimage.com",
        "iot-heythings-cn.heytapimage.com",
    )
    internal const val PREFS = "opods_whitenoise"
    private const val MAX_META_BYTES = 256 * 1024
    private const val MAX_AUDIO_BYTES = 30 * 1024 * 1024L
    private const val MAX_CUSTOM_BYTES = 50 * 1024 * 1024L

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
    private var fadeStep = 0
    private val fadeRunnable = object : Runnable {
        override fun run() {
            val mp = player ?: return
            fadeStep++
            val target = playbackVolume()
            val factor = (fadeStep / 9.0f).coerceIn(0.1f, 1.0f)
            val vol = (target * factor).coerceIn(0f, 1f)
            runCatching { mp.setVolume(vol, vol) }
            if (fadeStep < 9) {
                main.postDelayed(this, 50L)
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> stop(notify = true)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                ducked = true
                val vol = playbackVolume()
                if (!preparing) runCatching { player?.setVolume(vol, vol) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                ducked = false
                val vol = playbackVolume()
                if (!preparing) runCatching { player?.setVolume(vol, vol) }
            }
        }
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

    private fun defaultCatalog(zh: Boolean): List<JSONObject> = listOf(
        JSONObject()
            .put("id", "22")
            .put("name", if (zh) "冰岛" else "Iceland")
            .put("scene", "iceland")
            .put("audioUrl", "https://sdk-smarthome.nearme.com.cn/test-report-20210510103152324306.mp3")
            .put("imgUrl", "https://pic-smarthome.nearme.com.cn/20210510103159867314.png")
            .put("custom", false),
        JSONObject()
            .put("id", "23")
            .put("name", if (zh) "夜间露营" else "Nighttime camping")
            .put("scene", "camping")
            .put("audioUrl", "https://sdk-smarthome.nearme.com.cn/test-report-20210510103127729866.mp3")
            .put("imgUrl", "https://pic-smarthome.nearme.com.cn/20210510103123799209.png")
            .put("custom", false),
        JSONObject()
            .put("id", "24")
            .put("name", if (zh) "夏日海边" else "Summer seashore")
            .put("scene", "seashore")
            .put("audioUrl", "https://sdk-smarthome.nearme.com.cn/test-report-20210510103055283685.mp3")
            .put("imgUrl", "https://pic-smarthome.nearme.com.cn/20210510103055901272.png")
            .put("custom", false),
        JSONObject()
            .put("id", "25")
            .put("name", if (zh) "冥想" else "Meditation")
            .put("scene", "meditation")
            .put("audioUrl", "https://sdk-smarthome.nearme.com.cn/test-report-20210510103018165511.mp3")
            .put("imgUrl", "https://pic-smarthome.nearme.com.cn/20210510103009139298.png")
            .put("custom", false),
    )

    private fun sceneFor(id: String, name: String): String = when {
        id == "22" || name.contains("冰") || name.contains("iceland", true) -> "iceland"
        id == "23" || name.contains("露营") || name.contains("camp", true) -> "camping"
        id == "24" || name.contains("海") || name.contains("sea", true) || name.contains("ocean", true) -> "seashore"
        id == "25" || name.contains("冥想") || name.contains("meditat", true) -> "meditation"
        name.contains("雨") || name.contains("rain", true) -> "rain"
        else -> "ambient"
    }

    private fun readOfficialCatalog(context: Context): List<JSONObject> {
        val raw = prefs(context).getString("catalog", null)
        val zh = isZh(context)
        if (raw.isNullOrBlank()) return defaultCatalog(zh)
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return defaultCatalog(zh)
        val out = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            val url = item.optString("audioUrl").trim()
            if (id.isNotEmpty() && isApprovedUrl(url)) {
                out.add(item)
            }
        }
        return if (out.isEmpty()) defaultCatalog(zh) else out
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

    private fun officialFile(context: Context, id: String): File {
        val safeId = id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "track" }
        return File(cacheDir(context), "official_$safeId.mp3")
    }

    private fun localFileFor(context: Context, trackId: String): File? {
        val custom = readCustomTracks(context).firstOrNull { it.optString("id") == trackId }
        if (custom != null) {
            val f = File(cacheDir(context), custom.optString("fileName"))
            return if (f.isFile) f else null
        }
        val f = officialFile(context, trackId)
        return if (f.isFile && f.length() > 1024) f else null
    }

    private fun currentVolume(): Float {
        val ctx = appContext ?: return 0.85f
        return prefs(ctx).getFloat("volume", 0.85f).coerceIn(0.05f, 1.0f)
    }

    private fun playbackVolume() = currentVolume() * if (ducked) 0.25f else 1f

    private fun selectedTrackId(context: Context, deviceKey: String): String {
        val key = normalizeDeviceKey(deviceKey)
        val saved = prefs(context).getString("selected_$key", null)
        if (!saved.isNullOrBlank() && (readOfficialCatalog(context).any { it.optString("id") == saved } ||
                readCustomTracks(context).any { it.optString("id") == saved })) return saved
        return readOfficialCatalog(context).firstOrNull()?.optString("id") ?: "22"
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
        val official = readOfficialCatalog(context)
        for (item in official) {
            val id = item.optString("id")
            val file = officialFile(context, id)
            val downloaded = file.isFile && file.length() > 1024
            tracks.put(
                JSONObject()
                    .put("id", id)
                    .put("name", item.optString("name"))
                    .put("scene", item.optString("scene", sceneFor(id, item.optString("name"))))
                    .put("audioUrl", item.optString("audioUrl"))
                    .put("imgUrl", item.optString("imgUrl"))
                    .put("custom", false)
                    .put("downloaded", downloaded),
            )
        }
        for (item in readCustomTracks(context)) {
            tracks.put(
                JSONObject()
                    .put("id", item.optString("id"))
                    .put("name", item.optString("name"))
                    .put("scene", "custom")
                    .put("custom", true)
                    .put("downloaded", true),
            )
        }
        return JSONObject()
            .put("deviceKey", key)
            .put("playing", !preparing && player != null && activeTrackId != null)
            .put("activeTrackId", activeTrackId ?: JSONObject.NULL)
            .put("selectedTrackId", selectedTrackId(context, key))
            .put("downloadingId", downloads.current?.track ?: JSONObject.NULL)
            .put("pendingPlayId", activeTrackId?.takeIf { preparing }
                ?: downloads.current?.takeIf { it.autoPlay }?.track ?: JSONObject.NULL)
            .put("volume", currentVolume().toDouble())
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
    fun refreshPreferences(context: Context) = publish(context)

    fun syncCatalog(context: Context, productId: String, deviceKey: String? = null) {
        val app = context.applicationContext
        appContext = app
        if (syncing) return
        val pid = productId.trim().uppercase(Locale.US).ifEmpty { "067410" }
        val lang = if (isZh(app)) "zh-CN" else "en-US"
        val token = sessionToken
        syncing = true
        lastError = null
        publish(app, deviceKey)

        worker.execute {
            var error: String? = null
            var catalog: String? = null
            try {
                val bodyJson = JSONObject()
                    .put("platform", "android")
                    .put("channel", HeyMelodyArtwork.CHANNEL)
                    .put("versionCode", HeyMelodyArtwork.VERSION_CODE)
                    .put("productId", pid)
                    .put("language", lang)
                    .toString()
                val body = bodyJson.toByteArray(Charsets.UTF_8)
                val headers = HeyMelodyArtwork.requestHeaders(HeyMelodyArtwork.DEFAULT_KEY, body)
                val reply = HeyMelodyArtwork.postJson(MEDITATE_URL, body, headers, MAX_META_BYTES)
                val bytes = reply.bytes
                if (bytes == null) {
                    error = reply.status
                } else {
                    val root = JSONObject(String(bytes, Charsets.UTF_8))
                    val code = root.optInt("code", -1)
                    if (code != 0) {
                        error = tr("音源同步失败", "Could not sync audio") + if (code == -1) "" else " ($code)"
                    } else {
                        val data = root.optJSONArray("data")
                        val parsed = JSONArray()
                        if (data != null) {
                            for (i in 0 until data.length()) {
                                val row = data.optJSONObject(i) ?: continue
                                val id = row.optString("resourceId", row.optString("id")).trim()
                                val name = row.optString("name").trim()
                                val audioUrl = row.optString("audioUrl").trim()
                                val imgUrl = row.optString("imgUrl").trim()
                                if (id.isNotEmpty() && name.isNotEmpty() && isApprovedUrl(audioUrl)) {
                                    parsed.put(
                                        JSONObject()
                                            .put("id", id)
                                            .put("name", name)
                                            .put("scene", sceneFor(id, name))
                                            .put("audioUrl", audioUrl)
                                            .put("imgUrl", if (isApprovedUrl(imgUrl)) imgUrl else "")
                                            .put("custom", false),
                                    )
                                }
                            }
                        }
                        if (parsed.length() > 0) {
                            catalog = parsed.toString()
                        } else {
                            error = tr("未找到可用音源", "No audio available")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("OPods", "White noise catalog sync failed", e)
                error = tr("无法连接音源库", "Could not connect to the audio library")
            } finally {
                main.post {
                    if (token !== sessionToken) return@post
                    catalog?.let { prefs(app).edit().putString("catalog", it).apply() }
                    syncing = false
                    lastError = error
                    publish(app, deviceKey)
                }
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
        if (autoPlay && playbackBlocked(app)) return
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
            val target = officialFile(app, trackId)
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
                            var total = 0L
                            while (downloads.active(request)) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_AUDIO_BYTES) {
                                    throw IllegalStateException("Audio file too large")
                                }
                                output.write(buf, 0, n)
                            }
                            if (total > 1024L) ok = true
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
                        lastError = "下载失败，请检查网络"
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
            officialFile(app, trackId).delete()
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
                var displayName = "自定义白噪音"
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val raw = c.getString(0)?.trim().orEmpty()
                        if (raw.isNotEmpty()) displayName = raw
                    }
                }
                val cleanTitle = displayName.substringBeforeLast('.').trim().ifEmpty { "自定义白噪音" }.take(32)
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
                        lastError = "导入音频失败"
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
        val clamped = volume.coerceIn(0.05f, 1.0f)
        prefs(app).edit().putFloat("volume", clamped).apply()
        main.removeCallbacks(fadeRunnable)
        val output = playbackVolume()
        if (!preparing) runCatching { player?.setVolume(output, output) }
        publish(app, deviceKey)
    }

    fun setTimer(context: Context, minutes: Int, deviceKey: String? = null) {
        val app = context.applicationContext
        appContext = app
        timerMinutes = minutes.coerceIn(0, 180)
        main.removeCallbacks(stopTimerRunnable)
        if (timerMinutes > 0 && player != null && !preparing) {
            timerEndsAt = System.currentTimeMillis() + timerMinutes * 60_000L
            main.postDelayed(stopTimerRunnable, timerMinutes * 60_000L)
        } else {
            timerEndsAt = 0L
        }
        publish(app, deviceKey)
    }

    fun play(context: Context, trackId: String, deviceKey: String? = null, selectDefault: Boolean = true) {
        val app = context.applicationContext
        appContext = app
        if (playbackBlocked(app)) return
        val key = normalizeDeviceKey(deviceKey ?: activeDeviceKey)
        if (selectDefault) prefs(app).edit().putString("selected_$key", trackId).apply()

        val file = localFileFor(app, trackId)
        if (file == null) {
            downloadTrack(app, trackId, key, autoPlay = true, selectDefault = selectDefault)
            return
        }

        stop(notify = false)
        lastError = null
        try {
            val am = app.getSystemService(AudioManager::class.java)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            if (am != null) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusListener, main)
                    .build()
                focusRequest = req
                check(am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            }
            val mp = MediaPlayer()
            player = mp
            mp.apply {
                setAudioAttributes(attrs)
                setDataSource(file.absolutePath)
                isLooping = true
                setVolume(0.05f, 0.05f)
                setOnErrorListener { failed, _, _ ->
                    if (player === failed) {
                        stop(notify = false)
                        lastError = "音频播放失败"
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
                        lastError = "音频播放失败"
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
            lastError = "音频播放失败"
        }
        publish(app, key)
    }

    fun stop(notify: Boolean = true) {
        downloads.cancelPlayback()
        ducked = false
        main.removeCallbacks(fadeRunnable)
        main.removeCallbacks(stopTimerRunnable)
        val mp = player
        player = null
        preparing = false
        activeTrackId = null
        timerEndsAt = 0L
        if (mp != null) {
            runCatching { mp.release() }
        }
        val ctx = appContext
        if (ctx != null) {
            val am = ctx.getSystemService(AudioManager::class.java)
            focusRequest?.let { req -> runCatching { am?.abandonAudioFocusRequest(req) } }
            focusRequest = null
        }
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
