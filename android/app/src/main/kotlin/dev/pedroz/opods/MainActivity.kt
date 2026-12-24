package dev.pedroz.opods

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

internal fun Context.canAutoConnect(target: String, onLaunch: Boolean = false) =
    SessionPolicy.allowAuto(target, DeviceStore.selectedAddress(this),
        prefs().getBoolean("autoConnect", true),
        Live.preview || Live.service != null || (!onLaunch && Live.lobbyVisible), onLaunch) &&
        btGranted() && DeviceStore.hasDevice(this, target)

object Native {
    init { System.loadLibrary("opods") }
    @JvmStatic external fun exchange(id: Long, request: String, bytes: ByteArray, timeMs: Long): String
}

fun Context.btGranted() = Build.VERSION.SDK_INT < 31 ||
    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

// Keep the original preferences file readable by the one-time migration build.
fun Context.prefs() = getSharedPreferences("obuds", Context.MODE_PRIVATE)
internal const val ONBOARDING_COMPLETE = "onboardingComplete"
internal const val FEATURE_UNLOCK_ACCEPTED = "featureUnlockAccepted"

// All session and channel callbacks run on Android's main looper. No Activity is kept.
object Live {
    var appVisible = false
    internal var music: MusicMeter? = null
    var lobbyVisible = false
    var sink: EventChannel.EventSink? = null
    var service: MonitorService? = null
    var session = 0L
    var status = "idle"
    var address: String? = null
    var snapshot = JSONObject()
    var sdpUuids: List<String> = emptyList()
    private var discovery: FeatureDiscovery? = null
    var outputs = emptySet<String>()
    private var endurance: JSONObject? = null
    private var listeningLive: JSONObject? = null
    private var whiteNoise: JSONObject? = null
    private var powerRevision = 0L
    private var postureRevision = 0L
    private var listeningRevision = 0L
    fun expireEndurance() {
        if (expireMinutes(endurance, SystemClock.elapsedRealtime())) publish()
    }

    fun updateEndurance(value: JSONObject?) {
        endurance = value
        powerRevision++
        sink?.success(JSONObject().put("id", session).put("powerRevision", powerRevision)
            .put("endurance", endurance).toString())
    }

    fun updateListening(value: JSONObject?) {
        listeningLive = value
        sink?.success(JSONObject().put("id", session).put("listeningRevision", listeningRevision)
            .put("listeningLive", listeningLive).toString())
    }

    fun updateWhiteNoise(value: JSONObject?) {
        whiteNoise = value
        sink?.success(JSONObject().put("id", session).put("whiteNoise", whiteNoise).toString())
    }

    fun bumpPostureRevision() {
        postureRevision++
        sink?.success(JSONObject().put("id", session).put("postureRevision", postureRevision).toString())
    }

    fun bumpListeningRevision() {
        listeningRevision++
        sink?.success(JSONObject().put("id", session).put("listeningRevision", listeningRevision)
            .put("listeningLive", listeningLive).toString())
    }
    val playing get() = SessionPolicy.playing(address, status, outputs)
    val preview get() = status == "preview"
    fun publish(artwork: JSONObject? = null) {
        music?.sync()
        if (sink == null) return
        val model = snapshot.optString("model")
        val display = NativeLanguage.model(model)
        val device = if (display == model && discovery == null && !snapshot.has("discovery") && sdpUuids.isEmpty()) snapshot
            else JSONObject(snapshot, snapshot.keys().asSequence().toList().toTypedArray())
                .put("model", display).put("discovery", discovery?.view())
                .also { if (sdpUuids.isNotEmpty()) it.put("sdpUuids", JSONArray(sdpUuids)) }
        sink?.success(JSONObject().put("phase", status).put("id", session)
            .also { LivePromotion.append(it) }
            .put("address", address ?: JSONObject.NULL)
            .put("playing", playing)
            .put("powerRevision", powerRevision)
            .put("postureRevision", postureRevision)
            .put("listeningRevision", listeningRevision)
            .put("listeningLive", listeningLive)
            .put("whiteNoise", whiteNoise)
            .put("endurance", endurance)
            .put("artwork", artwork)
            .put("whitelist", WhitelistStore.lastStatus())
            .put("notifActionLabels", JSONObject(QuickActions.available(snapshot).mapValues { it.value.label }))
            .put("device", device).toString())
    }
    fun reloadWhitelist() {
        if (session == 0L) return
        val req = JSONObject().put("op", "reloadWhitelist")
        if (preview) {
            send(req)
            publish()
        } else {
            service?.command(req)
        }
    }
    fun clear(phase: String = "idle", keepAddress: Boolean = false) {
        if (endurance != null) powerRevision++
        endurance = null
        listeningLive = null
        WhiteNoiseManager.resetSession()
        whiteNoise = null
        outputs = emptySet()
        if (session != 0L) send(JSONObject().put("op", "close"))
        session = 0L
        discovery = null
        sdpUuids = emptyList()
        snapshot = JSONObject()
        if (!keepAddress) address = null
        status = phase
        publish()
    }
    fun send(request: JSONObject, bytes: ByteArray = byteArrayOf()): JSONObject {
        val out = JSONObject(Native.exchange(session, request.put("v", 1).toString(),
            bytes, SystemClock.elapsedRealtime()))
        out.optJSONObject("snapshot")?.let { snapshot = it }
        return out
    }
    fun demo(clip: Boolean) {
        if (service != null) return
        clear()
        status = "preview"
        session = SystemClock.elapsedRealtimeNanos()
        send(JSONObject().put("op", "preview").put("clip", clip))
        syncDiscovery()
        publish()
    }

    /** Attach the matching cache before publishing the first firmware-checked snapshot. */
    fun syncDiscovery(): Boolean {
        if (!snapshot.optBoolean("verified") || !snapshot.optBoolean("ready") ||
            !snapshot.optBoolean("firmwareChecked")) return false
        val product = snapshot.getString("product")
        val firmware = snapshot.optString("firmware")
        val previous = discovery
        if (previous != null && previous.product == product && previous.firmware == firmware) {
            return previous.update(snapshot.optJSONObject("discovery"))
        }
        discovery = if (preview) FeatureDiscovery(product, firmware) else {
            val prefs = service?.prefs() ?: return false
            val key = FeatureDiscovery.storageKey(address ?: return false)
            FeatureDiscovery(product, firmware, prefs.getString(key, null)) {
                prefs.edit().putString(key, it).apply()
            }
        }
        return previous?.hasSelection == true || discovery?.hasSelection == true
    }

    fun applySelection() {
        val command = discovery?.configuration() ?: return
        val before = snapshot
        if (preview) send(command) else service?.command(command)
        // Some newly enabled keys need an asynchronous read. Publish the
        // preference immediately even if configure produced no device change.
        if (preview || before === snapshot) publish()
    }

    fun featureAction(method: String, input: JSONObject) {
        if (session == 0L || input.optLong("id", -1) != session) return
        val state = discovery ?: return
        if (method == "featureSelection") {
            val keys = input.optJSONArray("keys")
            if (keys != null) {
                state.selectAll(
                    List(keys.length()) { keys.getString(it) },
                    input.getBoolean("enabled"),
                )
            } else {
                state.select(input.getString("key"), input.getBoolean("enabled"))
            }
            applySelection()
        } else {
            val command = state.begin(input) ?: return publish()
            action(command.put("id", session))
        }
    }
    fun action(input: JSONObject) {
        if (input.optLong("id", -1) != session || session == 0L) return
        if (preview) {
            send(input)
            if (syncDiscovery()) applySelection() else publish()
        } else service?.command(input)
    }
}

class MainActivity : FlutterActivity() {
    private val backup = ConfigBackup(this)

    private val fontFamilies by lazy {
        val names = linkedSetOf("sans-serif", "serif", "monospace", "sans-serif-condensed", "cursive")
        runCatching {
            java.io.File("/system/etc/fonts.xml").inputStream().use { stream ->
                val parser = android.util.Xml.newPullParser()
                parser.setInput(stream, null)
                while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "family")
                        parser.getAttributeValue(null, "name")?.let { names.add(it) }
                }
            }
        }
        names.toList()
    }
    private var events: EventChannel? = null
    private var methods: MethodChannel? = null
    private var modelTextures: ModelTextures? = null
    private var permission: MethodChannel.Result? = null
    private var companionResult: MethodChannel.Result? = null
    private var audioImportResult: MethodChannel.Result? = null
    private var audioImportDeviceKey: String? = null
    private var audioImportSession = 0L
    private var backLayoutRefreshed = false
    private var resumed = false
    private var pendingShortcut: String? = null
    private val lobby by lazy {
        DeviceLobby(this) { target ->
            DeviceStore.setSelectedAddress(this, target)
            startMonitor(target, silent = true, onLaunch = true)
        }
    }
    private var routeCheck: BluetoothProfile.ServiceListener? = null

    // A foreground return needs one connection check. The service owns playback.
    @Suppress("MissingPermission")
    private fun connectIfRouted(target: String) {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val callback = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                try {
                    if (routeCheck !== this) return
                    routeCheck = null
                    if (canAutoConnect(target) && runCatching {
                            proxy.connectedDevices.any { it.address.equals(target, true) }
                        }.getOrDefault(false)) startMonitor(target, silent = true)
                } finally {
                    runCatching { adapter.closeProfileProxy(profile, proxy) }
                }
            }
            override fun onServiceDisconnected(profile: Int) = Unit
        }
        routeCheck = callback
        if (!runCatching { adapter.getProfileProxy(this, callback, BluetoothProfile.A2DP) }.getOrDefault(false))
            routeCheck = null
    }

    override fun onStart() {
        super.onStart()
        Live.appVisible = true
        Live.expireEndurance()
        Live.service?.refreshCapsule()
    }

    override fun onStop() {
        Live.appVisible = false
        Live.service?.refreshCapsule()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        Live.music?.resumed = true
        if (!prefs().getBoolean(ONBOARDING_COMPLETE, false)) return
        if (lobby.visible) {
            lobby.resume()
            return
        }
        val target = DeviceStore.selectedAddress(this) ?: return
        // Returning to the dashboard must not switch devices.
        if (canAutoConnect(target)) connectIfRouted(target)
    }

    override fun onPause() {
        resumed = false
        Live.music?.resumed = false
        lobby.pause()
        routeCheck = null
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) pendingShortcut = SystemShortcuts.read(intent)
        super.onCreate(savedInstanceState)
        WhitelistStore.ensureLoaded(this)
        WhitelistStore.sync(this, force = false) { Live.publish() }
        if (pendingShortcut != null) lobby.show(visible = true, automatic = false, resumed = false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val target = SystemShortcuts.read(intent) ?: return
        if (lobby.visible) lobby.show(visible = true, automatic = false, resumed = resumed)
        val sink = Live.sink
        if (sink == null) {
            pendingShortcut = target
        } else {
            Live.publish()
            sink.success(JSONObject().put("shortcut", target).toString())
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!MagicOsCompat.needsBackLayoutRefresh(Build.MANUFACTURER, Build.VERSION.SDK_INT)) return

        // MagicOS can intercept edge touches while the window is expected to
        // generate back progress. Resubmit the current layout after attachment.
        // See SorrowRain/MaimaiData-ReMaster@322d89d.
        val decor = window.decorView
        decor.post {
            if (!decor.isAttachedToWindow || isFinishing || isDestroyed) return@post
            window.attributes = window.attributes
            backLayoutRefreshed = true
        }
    }

    private fun displaySettings(): JSONObject {
        val config = resources.configuration
        val adjustment = if (Build.VERSION.SDK_INT >= 31) {
            config.fontWeightAdjustment.takeUnless { it == Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED }
        } else null
        return JSONObject()
            .put("fontWeightScale", MagicOsCompat.fontWeightScale(config.toString()))
            .put("fontWeightAdjustment", adjustment)
            .put("backLayoutRefreshed", backLayoutRefreshed)
    }

    @Suppress("MissingPermission")
    private fun startMonitor(
        address: String, silent: Boolean = false, onLaunch: Boolean = false,
    ): Boolean = runCatching {
        if (!btGranted()) return false
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return false
        if (!adapter.isEnabled) return false
        val bonded = adapter.bondedDevices?.any { it.address.equals(address, ignoreCase = true) } == true
        if (!bonded) return false
        if (Live.preview) Live.clear()
        startForegroundService(
            Intent(this, MonitorService::class.java)
                .putExtra("address", address)
                .putExtra("silent", silent)
                .putExtra("onLaunch", onLaunch),
        ) != null
    }.getOrDefault(false)

    private fun finishCompanion() {
        CompanionBridge.syncPresence(this)
        val pending = companionResult
        companionResult = null
        pending?.success(environment().toString())
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        CompanionBridge.syncPresence(this)
        val messenger = flutterEngine.dartExecutor.binaryMessenger
        Live.music = MusicMeter(applicationContext, messenger)
        modelTextures = ModelTextures(this, flutterEngine)
        events = EventChannel(messenger, "opods/events").also {
            it.setStreamHandler(object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, sink: EventChannel.EventSink) {
                    Live.sink = sink
                    Live.publish(ArtworkStore.snapshot(this@MainActivity))
                }
                override fun onCancel(arguments: Any?) { Live.sink = null }
            })
        }
        methods = MethodChannel(messenger, "opods/control").also {
            it.setMethodCallHandler { call, result ->
                try {
                    val j = JSONObject(call.arguments as? String ?: "{}")
                    if (call.method.startsWith("whiteNoise")) {
                        val key = j.getString("deviceKey")
                        val current = if (Live.preview) key.startsWith("PREVIEW:") else
                            Live.status == "connected" && key.equals(Live.address, ignoreCase = true)
                        if (!current || j.optLong("session", -1L) != Live.session) {
                            result.error("session", tr("耳机连接已变化", "Earbuds changed"), null)
                            return@setMethodCallHandler
                        }
                        WhiteNoiseManager.attach(this, key)
                    }
                    when (call.method) {
                        "status" -> LivePromotion.recheck(this)
                        "completeOnboarding" -> prefs().edit().putBoolean(ONBOARDING_COMPLETE, true).apply()
                        "featureUnlockDisclaimer" -> prefs().edit().putBoolean(FEATURE_UNLOCK_ACCEPTED, j.getBoolean("accepted")).apply()
                        "lobby" -> {
                            routeCheck = null
                            lobby.show(j.getBoolean("visible"), j.optBoolean("automatic", true), resumed)
                            result.success(null)
                            return@setMethodCallHandler
                        }
                        "appIcons" -> {
                            val app = applicationContext
                            thread(name = "opods-icon-previews") {
                                try {
                                    result.success(LauncherIcons.previews(app))
                                } catch (e: Exception) {
                                    result.error("icons", e.javaClass.simpleName, null)
                                }
                            }
                            return@setMethodCallHandler
                        }
                        "setAppIcon" -> {
                            val id = j.getString("icon")
                            val selected = LauncherIcons.select(this, id)
                            if (selected) SystemShortcuts.sync(this, id)
                            result.success(selected)
                            return@setMethodCallHandler
                        }
                        "backupExport", "backupInspect", "backupRestore", "backupCancel" -> {
                            backup.handle(call.method, result) {
                                NativeLanguage.refresh(this, force = true)
                                Live.service?.syncFastPair()
                                CompanionBridge.syncPresence(this)
                            }
                            return@setMethodCallHandler
                        }
                        "language" -> {
                            val value = j.getString("value")
                            require(value in setOf("system", "zh", "en"))
                            prefs().edit().putString("language", value).apply()
                            NativeLanguage.refresh(this)
                        }
                        "powerHistory" -> {
                            val address = j.getString("address")
                            require(DeviceStore.hasDevice(this, address))
                            PowerLog.history(this, address) { rows ->
                                if (rows == null) result.error("history", tr("无法读取电量记录", "Unable to load battery history"), null)
                                else result.success(rows)
                            }
                            return@setMethodCallHandler
                        }
                        "postureHistory" -> {
                            val address = j.getString("address")
                            require(DeviceStore.hasDevice(this, address))
                            PostureLog.history(this, address) { rows ->
                                if (rows == null) result.error("history", tr("无法读取颈椎健康记录", "Unable to load posture history"), null)
                                else result.success(rows)
                            }
                            return@setMethodCallHandler
                        }
                        "listeningHistory" -> {
                            val address = j.getString("address")
                            require(DeviceStore.hasDevice(this, address))
                            ListeningHealthLog.history(this, address) { rows ->
                                if (rows == null) result.error("history", tr("无法读取听音健康记录", "Unable to load listening history"), null)
                                else result.success(rows)
                            }
                            return@setMethodCallHandler
                        }
                        "listeningClear" -> {
                            val address = j.getString("address")
                            require(DeviceStore.hasDevice(this, address))
                            // Queue playback up to this point before the delete, even between ticks.
                            Live.service?.flushListening(address)
                            ListeningHealthLog.clear(this, address) { ok ->
                                result.success(ok)
                            }
                            return@setMethodCallHandler
                        }
                        "whiteNoiseState" -> {
                            val key = j.getString("deviceKey")
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseSync" -> {
                            val key = j.getString("deviceKey")
                            val pid = j.optString("productId", Live.snapshot.optString("product", "067410"))
                            WhiteNoiseManager.syncCatalog(this, pid, key)
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseDownload" -> {
                            val key = j.getString("deviceKey")
                            val trackId = j.getString("trackId")
                            val autoPlay = j.optBoolean("autoPlay", false)
                            WhiteNoiseManager.downloadTrack(this, trackId, key, autoPlay = autoPlay)
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoisePlay" -> {
                            val key = j.getString("deviceKey")
                            val trackId = j.getString("trackId")
                            WhiteNoiseManager.play(this, trackId, key)
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseStop" -> {
                            val key = j.getString("deviceKey")
                            WhiteNoiseManager.stop(notify = true)
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseSelect" -> {
                            val key = j.getString("deviceKey")
                            WhiteNoiseManager.setSelectedTrack(this, key, j.getString("trackId"))
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseDelete" -> {
                            val key = j.getString("deviceKey")
                            WhiteNoiseManager.deleteTrack(this, j.getString("trackId"), key)
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseVolume" -> {
                            val key = j.getString("deviceKey")
                            val vol = j.getDouble("volume").toFloat()
                            WhiteNoiseManager.setVolume(this, vol, key)
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseTimer" -> {
                            val key = j.getString("deviceKey")
                            WhiteNoiseManager.setTimer(this, j.getInt("minutes"), key)
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseGesture" -> {
                            val key = j.getString("deviceKey")
                            WhiteNoiseManager.setGestureEnabled(this, key, j.getBoolean("enabled"))
                            result.success(WhiteNoiseManager.snapshot(this, key).toString())
                            return@setMethodCallHandler
                        }
                        "whiteNoiseImport" -> {
                            if (audioImportResult != null) {
                                result.error("busy", tr("正在导入音频", "Audio import in progress"), null)
                                return@setMethodCallHandler
                            }
                            val key = j.getString("deviceKey")
                            audioImportResult = result
                            audioImportDeviceKey = key
                            audioImportSession = Live.session
                            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "audio/*"
                            }
                            runCatching {
                                @Suppress("DEPRECATION")
                                startActivityForResult(intent, 44)
                            }.onFailure {
                                audioImportResult = null
                                audioImportDeviceKey = null
                                result.success(false)
                            }
                            return@setMethodCallHandler
                        }
                        "saveMobility" -> {
                            val address = j.getString("address")
                            require(DeviceStore.hasDevice(this, address))
                            PostureLog.saveMobility(this, address, j) { ok ->
                                result.success(ok)
                            }
                            return@setMethodCallHandler
                        }
                        "openGitHub" -> {
                            val url = Uri.parse(j.getString("url"))
                            require(url.scheme == "https" && url.authority == "github.com")
                            startActivity(Intent(Intent.ACTION_VIEW, url))
                            result.success(true)
                            return@setMethodCallHandler
                        }
                        "requestMusicAccess" -> {
                            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                result.success(true)
                            } else if (!resumed || permission != null) {
                                result.success(false)
                            } else {
                                permission = result
                                runCatching { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 43) }
                                    .onFailure {
                                        permission = null
                                        result.success(false)
                                    }
                            }
                            return@setMethodCallHandler
                        }
                        "authorize", "authorizeNotifications" -> {
                            if (permission != null) { result.error("busy", tr("已有权限请求", "A permission request is already in progress"), null); return@setMethodCallHandler }
                            val needed = when {
                                call.method == "authorize" && !btGranted() -> Manifest.permission.BLUETOOTH_CONNECT
                                call.method == "authorizeNotifications" && Build.VERSION.SDK_INT >= 33 &&
                                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                                    Manifest.permission.POST_NOTIFICATIONS
                                else -> null
                            }
                            if (needed != null) {
                                permission = result
                                try {
                                    requestPermissions(arrayOf(needed), 41)
                                } catch (e: Exception) {
                                    permission = null
                                    throw e
                                }
                                return@setMethodCallHandler
                            }
                        }
                        "preview" -> {
                            Live.service?.end("idle")
                            val isClip = j.optBoolean("clip")
                            Live.demo(isClip)
                            ArtworkStore.ensure(
                                this,
                                if (isClip) "06E010" else "067410",
                                if (isClip) 1 else 2,
                                onUpdated = Live::publish,
                            )
                        }
                        "addDevice" -> {
                            val address = j.getString("address")
                            val name = j.optString("name")
                            DeviceStore.upsertDevice(this, address, name)
                            DeviceStore.setSelectedAddress(this, address)
                            lobby.select(address)
                            CompanionBridge.syncPresence(this)
                            check(startMonitor(address, silent = false))
                        }
                        "selectDevice" -> {
                            val address = j.getString("address")
                            DeviceStore.setSelectedAddress(this, address)
                            lobby.select(address)
                            if (Live.preview) Live.clear()
                            if (Live.service == null || !Live.address.equals(address, ignoreCase = true)) {
                                check(startMonitor(address))
                            }
                        }
                        "removeDevice" -> {
                            val address = j.getString("address")
                            CompanionBridge.disassociate(this, address)
                            if (Live.address.equals(address, ignoreCase = true)) {
                                Live.service?.end("idle")
                            }
                            DeviceStore.removeDevice(this, address)
                            GoldenStore.removeDevice(this, address)
                            ListeningHealthLog.remove(this, address)
                            WhiteNoiseManager.removeDevice(this, address)
                            lobby.remove(address)
                        }
                        "companionAssociate" -> {
                            val address = j.getString("address")
                            if (companionResult != null) {
                                result.error("busy", tr("已有伴随设备绑定请求", "A pairing request is already in progress"), null)
                                return@setMethodCallHandler
                            }
                            companionResult = result
                            CompanionBridge.associate(this, address, 42) { _ ->
                                finishCompanion()
                            }
                            return@setMethodCallHandler
                        }
                        "companionSync" -> {
                            if (j.has("autoConnect")) {
                                prefs().edit().putBoolean("autoConnect", j.getBoolean("autoConnect")).apply()
                            }
                            CompanionBridge.syncPresence(this)
                        }
                        "change", "refresh", "case", "silence", "vendorProbe", "postureProbe", "syncPosture", "clearLog",
                        "goldenScan", "goldenTest", "goldenTone", "goldenStopTone", "goldenApply", "goldenClear" -> {
                            // Device state arrives on opods/events. No settings or cache scan here.
                            Live.action(j.put("op", call.method))
                            result.success(null)
                            return@setMethodCallHandler
                        }
                        "goldenProfiles" -> {
                            val key = j.optString("deviceKey", Live.address ?: "preview")
                            result.success(GoldenStore.list(this, key))
                            return@setMethodCallHandler
                        }
                        "goldenProfileSave" -> {
                            val key = j.optString("deviceKey", Live.address ?: "preview")
                            result.success(GoldenStore.save(this, key, j))
                            return@setMethodCallHandler
                        }
                        "goldenProfileRename" -> {
                            val key = j.optString("deviceKey", Live.address ?: "preview")
                            val profileId = j.getLong("profileId")
                            val name = j.getString("name")
                            result.success(GoldenStore.rename(this, key, profileId, name))
                            return@setMethodCallHandler
                        }
                        "goldenProfileDelete" -> {
                            val key = j.optString("deviceKey", Live.address ?: "preview")
                            val profileId = j.getLong("profileId")
                            result.success(GoldenStore.delete(this, key, profileId))
                            return@setMethodCallHandler
                        }
                        "refreshSdp" -> {
                            Live.service?.refreshSdp()
                            result.success(null)
                            return@setMethodCallHandler
                        }
                        "fastPair" -> {
                            prefs().edit().putBoolean("fast", j.getBoolean("value")).apply()
                            Live.service?.syncFastPair()
                        }
                        "discover", "featureSelection" -> {
                            Live.featureAction(call.method, j)
                            result.success(null)
                            return@setMethodCallHandler
                        }
                        "exportDiscovery" -> {
                            backup.handle(call.method, result, j.getString("content")) {}
                            return@setMethodCallHandler
                        }
                        "notification" -> {
                            val editor = prefs().edit()
                            if (j.has("live")) editor.putBoolean("live", j.getBoolean("live"))
                            if (j.has("liveOptions")) {
                                val options = LiveOptions.fromJson(j.getJSONObject("liveOptions"))
                                editor.putString("liveOptions", options.toJson().toString())
                            }
                            if (j.has("notifTitleAnc")) editor.putBoolean("notifTitleAnc", j.getBoolean("notifTitleAnc"))
                            if (j.has("notifBuds")) editor.putBoolean("notifBuds", j.getBoolean("notifBuds"))
                            if (j.has("notifCase")) editor.putBoolean("notifCase", j.getBoolean("notifCase"))
                            if (j.has("notifWear")) editor.putBoolean("notifWear", j.getBoolean("notifWear"))
                            if (j.has("notifAnc")) editor.putBoolean("notifAnc", j.getBoolean("notifAnc"))
                            if (j.has("notifCodec")) editor.putBoolean("notifCodec", j.getBoolean("notifCodec"))
                            if (j.has("notifProgress")) editor.putBoolean("notifProgress", j.getBoolean("notifProgress"))
                            if (j.has("notifActions")) {
                                val actions = QuickActions.clean(j.getJSONArray("notifActions"))
                                editor.putString("notifActions", JSONArray(actions).toString())
                            }
                            if (j.has("low")) editor.putBoolean("low", j.getBoolean("low"))
                            if (j.has("lowThreshold")) {
                                editor.putInt("lowThreshold", j.getInt("lowThreshold").coerceIn(10, 30))
                            }
                            if (j.has("fallAlert")) editor.putBoolean("fallAlert", j.getBoolean("fallAlert"))
                            if (j.has("postureAlert")) editor.putBoolean("postureAlert", j.getBoolean("postureAlert"))
                            editor.apply()
                            Live.service?.render()
                        }
                        "dashboard" -> {
                            val deviceId = j.optString("deviceId", "default")
                            val cards = j.getJSONArray("cards")
                            val clean = JSONArray()
                            for (i in 0 until minOf(cards.length(), 32)) {
                                val id = cards.optString(i)
                                if (id.isNotEmpty()) clean.put(id)
                            }
                            DeviceStore.saveDashboard(this, deviceId, clean)
                        }
                        "playbackEffect" -> {
                            val editor = prefs().edit()
                            if (j.has("mistStyle")) editor.putInt("mistStyle", j.getInt("mistStyle").coerceIn(0, 2))
                            if (j.has("playbackEffects")) {
                                val enabled = j.getBoolean("playbackEffects")
                                editor.putBoolean("playbackEffects", enabled)
                                editor.putBoolean("musicReactive", enabled && j.optBoolean("musicReactive"))
                            }
                            editor.apply()
                            Live.music?.sync()
                        }
                        "theme" -> {
                            val editor = prefs().edit()
                            if (j.has("value")) {
                                val mode = j.getString("value")
                                require(mode in setOf("system", "light", "dark"))
                                editor.putString("theme", mode)
                            }
                            if (j.has("style")) {
                                val style = j.getString("style")
                                require(style in setOf("vivid", "tinted", "soft", "monochrome"))
                                editor.putString("colorStyle", style)
                            }
                            if (j.has("seed")) {
                                editor.putInt("seedColor", j.getLong("seed").toInt())
                            }
                            if (j.has("pureBlack")) {
                                editor.putBoolean("pureBlack", j.getBoolean("pureBlack"))
                            }
                            if (j.has("dynamic")) {
                                editor.putBoolean("dynamic", j.getBoolean("dynamic"))
                            }
                            if (j.has("textScaleEnabled")) {
                                editor.putBoolean("textScaleEnabled", j.getBoolean("textScaleEnabled"))
                            }
                            if (j.has("textScale")) {
                                val scale = j.getDouble("textScale").toFloat().coerceIn(0.85f, 1.35f)
                                editor.putFloat("textScale", scale)
                            }
                            for (key in listOf("floatingBar", "filledIcons"))
                                if (j.has(key)) editor.putBoolean(key, j.getBoolean(key))
                            if (j.has("fontFamily")) editor.putString("fontFamily", j.getString("fontFamily"))
                            if (j.has("customColors")) editor.putString("customColors", j.getJSONArray("customColors").toString())
                            if (j.has("liquidGlass")) {
                                val glass = j.getString("liquidGlass")
                                require(glass in setOf("off", "standard", "ultra"))
                                editor.putString("liquidGlass", glass)
                            }
                            if (j.has("uiStyle")) {
                                val ui = j.getString("uiStyle")
                                require(ui in setOf("prism", "miuix"))
                                editor.putString("uiStyle", ui)
                            }
                            editor.apply()
                        }
                        "modelAvailable", "modelFetch" -> {
                            val download = call.method == "modelFetch"
                            ArtworkStore.model(
                                this, j.getString("product"), j.getInt("color"),
                                download, download && j.optBoolean("force"),
                            ) { paths -> result.success(if (download) paths else paths != null) }
                            return@setMethodCallHandler
                        }
                        "artworkFetch" -> {
                            val product = j.optString("product")
                            val color = if (j.has("color") && !j.isNull("color")) j.optInt("color", -1).takeIf { it in 0..255 } else null
                            val force = j.optBoolean("force", false)
                            ArtworkStore.ensure(this, product, color, force, allowMissingColor = true, onUpdated = Live::publish)
                        }
                        "artworkSelect" -> {
                            val product = j.optString("product")
                            val color = if (j.has("color") && !j.isNull("color")) j.optInt("color", -1).takeIf { it in 0..255 } else null
                            val image = j.getString("image")
                            ArtworkStore.select(this, product, color, image, Live::publish)
                        }
                        "artworkConfig" -> {
                            val auto = if (j.has("auto")) j.getBoolean("auto") else null
                            val source = if (j.has("source")) j.optString("source") else null
                            val key = if (j.has("key")) j.optString("key") else null
                            ArtworkStore.configure(this, auto, source, key)
                        }
                        "artworkClear" -> ArtworkStore.clear(this)
                        "whitelistSync" -> WhitelistStore.sync(this, force = true) { Live.publish() }
                        "whitelistReset" -> WhitelistStore.reset(this) { Live.publish() }
                        "whitelistConfig" -> {
                            if (j.has("auto")) WhitelistStore.setAutoEnabled(this, j.getBoolean("auto"))
                            Live.publish()
                        }
                        "settings" -> {
                            val intent = when (j.optString("target")) {
                                "battery" -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                "channel" -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                                    .putExtra(Settings.EXTRA_CHANNEL_ID, Cards.MAIN)
                                "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                                "app" -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName))
                                "live" -> if (Build.VERSION.SDK_INT >= 36) Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName) else notificationSettings()
                                else -> notificationSettings()
                            }
                            runCatching { startActivity(intent) }.getOrElse {
                                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName)))
                            }
                        }
                        else -> { result.notImplemented(); return@setMethodCallHandler }
                    }
                    val env = environment()
                    if (call.method == "status") {
                        env.put("display", displaySettings())
                        val icon = LauncherIcons.current(this)
                        env.put("appIcon", icon)
                        SystemShortcuts.sync(this, icon)
                        env.put("shortcut", pendingShortcut)
                        pendingShortcut = null
                        Live.publish()
                    }
                    result.success(env.toString())
                } catch (e: Exception) { result.error("android", e.javaClass.simpleName, null) }
            }
        }
    }

    private fun notificationSettings() = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)

    @Suppress("MissingPermission")
    private fun environment(): JSONObject {
        val radio = getSystemService(BluetoothManager::class.java)?.adapter
        val enabled = btGranted() && radio?.isEnabled == true
        val list = JSONArray()
        if (enabled) {
            radio.bondedDevices.sortedBy { it.name }.forEach { d ->
                val name = d.name.orEmpty()
                val familiar = Regex("enco|oppo|oneplus|一加|o-free", RegexOption.IGNORE_CASE).containsMatchIn(name)
                if (familiar || d.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO) {
                    list.put(JSONObject().put("name", name.ifBlank { tr("蓝牙音频设备", "Bluetooth audio device") })
                        .put("address", d.address).put("suggested", familiar))
                }
            }
        }
        val nm = getSystemService(NotificationManager::class.java)!!
        val accent = if (Build.VERSION.SDK_INT >= 31) getColor(android.R.color.system_accent1_600) else 0
        val promotable = Build.VERSION.SDK_INT >= 36 && nm.canPostPromotedNotifications()
        val liveSettings = Build.VERSION.SDK_INT >= 36 &&
            packageManager.resolveActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                PackageManager.MATCH_DEFAULT_ONLY,
            ) != null
        val brand = listOf(Build.MANUFACTURER, Build.BRAND)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" ")
            .lowercase()
        val out = JSONObject().put("allowed", btGranted()).put("enabled", enabled).put("devices", list)
            .put(ONBOARDING_COMPLETE, prefs().getBoolean(ONBOARDING_COMPLETE, false))
            .put(FEATURE_UNLOCK_ACCEPTED, prefs().getBoolean(FEATURE_UNLOCK_ACCEPTED, false))
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("api", Build.VERSION.SDK_INT).put("accent", accent)
            .put("brand", brand)
            .put("notices", nm.areNotificationsEnabled())
            .put("promotable", promotable)
            .put("liveSupported", Build.VERSION.SDK_INT >= 36 && (promotable || liveSettings))
        for (key in listOf("low","live","dynamic","fast")) out.put(key, prefs().getBoolean(key, key=="low"))
        out.put("language", prefs().getString("language", "system"))
        out.put("theme", prefs().getString("theme", "system"))
        out.put("colorStyle", prefs().getString("colorStyle", "vivid"))
        out.put("seedColor", prefs().getInt("seedColor", 0xFF006D61.toInt()).toLong() and 0xFFFFFFFFL)
        out.put("pureBlack", prefs().getBoolean("pureBlack", false))
        out.put("mistStyle", prefs().getInt("mistStyle", 0))
        out.put("playbackEffects", prefs().getBoolean("playbackEffects", true))
        out.put("musicReactive", prefs().getBoolean("musicReactive", false) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        out.put("textScaleEnabled", prefs().getBoolean("textScaleEnabled", false))
        out.put("textScale", prefs().getFloat("textScale", 1.0f).toDouble())
        for (key in listOf("floatingBar", "filledIcons"))
            out.put(key, prefs().getBoolean(key, true))
        out.put("fonts", JSONArray(fontFamilies))
        out.put("fontFamily", prefs().getString("fontFamily", "")?.takeIf { it in fontFamilies }.orEmpty())
        out.put("customColors", JSONArray(prefs().getString("customColors", "[]") ?: "[]"))
        out.put("liquidGlass", prefs().getString("liquidGlass", "ultra"))
        out.put("uiStyle", prefs().getString("uiStyle", "prism"))
        val notif = Cards.config(this)
        out.put("liveOptions", LiveOptions.read(this).toJson())
        out.put("notifTitleAnc", notif.titleAnc)
        out.put("notifBuds", notif.showBuds)
        out.put("notifCase", notif.showCase)
        out.put("notifWear", notif.showWear)
        out.put("notifAnc", notif.showAnc)
        out.put("notifCodec", notif.showCodec)
        out.put("notifProgress", notif.showProgress)
        out.put("notifActions", JSONArray(notif.actions))
        out.put("lowThreshold", notif.lowThreshold)
        out.put("fallAlert", notif.fallAlert)
        out.put("postureAlert", notif.postureAlert)
        out.put("companionSupported", CompanionBridge.supported)
        out.put("autoConnect", prefs().getBoolean("autoConnect", true))
        out.put("activeAddress", Live.address ?: JSONObject.NULL)
        out.put("connectedAddresses", JSONArray(lobby.connected))
        out.put("selectedDevice", DeviceStore.selectedAddress(this) ?: JSONObject.NULL)
        val associated = CompanionBridge.associatedAddresses(this)
        val saved = DeviceStore.savedDevices(this)
        val enriched = JSONArray()
        for (i in 0 until saved.length()) {
            val item = saved.optJSONObject(i) ?: continue
            val copy = JSONObject(item.toString())
            copy.put("name", NativeLanguage.model(item.optString("name")).ifBlank { tr("我的耳机", "My earbuds") })
            copy.put("companion", associated.contains(item.optString("address").uppercase()))
            enriched.put(copy)
        }
        Diagnostics.append(this, out, nm)
        out.put("savedDevices", enriched)
        out.put("dashboards", DeviceStore.dashboards(this))
        out.put("playing", Live.playing)
        val (artCount, artBytes) = ArtworkStore.stats(this)
        out.put("artworkAuto", ArtworkStore.isAutoEnabled(this))
        out.put("artworkSource", ArtworkStore.sourceUrl(this))
        out.put("artworkKey", ArtworkStore.heyMelodyKey(this))
        out.put("artworkCount", artCount)
        out.put("artworkCacheBytes", artBytes)
        out.put("artwork", ArtworkStore.snapshot(this))
        out.put("whitelist", WhitelistStore.status(this))
        return out
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (backup.onActivityResult(requestCode, resultCode, data)) return
        if (requestCode == 42) {
            finishCompanion()
        } else if (requestCode == 44) {
            val cb = audioImportResult
            val key = audioImportDeviceKey
            audioImportResult = null
            audioImportDeviceKey = null
            val uri = if (resultCode == RESULT_OK) data?.data else null
            if (uri == null || cb == null || key == null || audioImportSession != Live.session) {
                cb?.success(false)
            } else {
                WhiteNoiseManager.importLocalAudio(this, uri, key) { ok ->
                    cb.success(ok)
                }
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 43) {
            val result = permission
            permission = null
            result?.success(results.firstOrNull() == PackageManager.PERMISSION_GRANTED)
            return
        }
        if (code == 41) {
            if (Manifest.permission.BLUETOOTH_CONNECT in permissions) lobby.permissionChanged()
            val result = permission
            permission = null
            runCatching { environment().toString() }.onSuccess { result?.success(it) }
                .onFailure { result?.error("permission", tr("权限已变化", "Permissions have changed"), null) }
        }
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        Live.music?.close()
        Live.music = null
        backup.dispose()
        lobby.pause()
        modelTextures?.close()
        modelTextures = null
        routeCheck = null
        Live.sink = null
        permission = null
        companionResult = null
        audioImportResult = null
        audioImportDeviceKey = null
        methods?.setMethodCallHandler(null)
        events?.setStreamHandler(null)
        if (Live.preview) Live.clear()
        super.cleanUpFlutterEngine(flutterEngine)
    }
}
