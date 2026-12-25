package dev.pedroz.opods

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private val state by viewModels<PodsViewModel>()
    private val listener: (JSONObject) -> Unit = { state.accept(it) }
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
    private var permission: ActionResult? = null
    private var companionResult: ActionResult? = null
    private var audioImportResult: ActionResult? = null
    private var audioImportDeviceKey: String? = null
    private var audioImportSession = 0L
    private var resumed = false
    private var pendingShortcut: String? = null
    private val lobby by lazy {
        DeviceLobby(this) { target ->
            DeviceStore.setSelectedAddress(this, target)
            startMonitor(target, silent = true, onLaunch = true)
        }
    }
    private var routeCheckToken = 0L
    private var navigationReady = false
    private var launchPending = true

    // Wait for Compose to report the restored page before starting either connection path.
    private fun resumeConnection() {
        if (!prefs().getBoolean(ONBOARDING_COMPLETE, false)) return
        val onLaunch = launchPending
        launchPending = false
        if (lobby.visible) {
            lobby.resume()
            return
        }
        if (Live.preview) return
        val service = Live.service
        if (service != null) {
            Live.publish()
            val device = Live.snapshot
            if (Live.status == "connected" && device.optBoolean("controlsReady") &&
                !device.optBoolean("refreshing") && QuickActions.activeTask(device) == null &&
                QuickActions.pendingKeys(device).isEmpty()) {
                service.command(JSONObject().put("op", "refresh"))
            }
            return
        }
        val target = DeviceStore.selectedAddress(this) ?: return
        if (!canAutoConnect(target, onLaunch = onLaunch)) return
        // A single saved pair can be probed before Android has populated its profile lists.
        if ((onLaunch && DeviceStore.savedDevices(this).length() == 1) ||
            getSystemService(AudioManager::class.java).bluetoothOutputs().any { it.equals(target, true) }) {
            startMonitor(target, silent = true, onLaunch = onLaunch)
        } else {
            connectIfRouted(target, onLaunch)
        }
    }

    @Suppress("MissingPermission")
    private fun connectIfRouted(target: String, onLaunch: Boolean) {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) return
        val token = ++routeCheckToken
        val profiles = buildList {
            add(BluetoothProfile.A2DP)
            add(BluetoothProfile.HEADSET)
            if (Build.VERSION.SDK_INT >= 33 &&
                runCatching { adapter.isLeAudioSupported == BluetoothStatusCodes.FEATURE_SUPPORTED }.getOrDefault(false)
            ) {
                add(BluetoothProfile.LE_AUDIO)
            }
        }
        for (profileId in profiles) {
            val callback = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    try {
                        if (routeCheckToken != token) return
                        val matched = runCatching {
                            proxy.connectedDevices.any { it.address.equals(target, true) }
                        }.getOrDefault(false)
                        if (matched && canAutoConnect(target, onLaunch = onLaunch)) {
                            routeCheckToken++
                            startMonitor(target, silent = true, onLaunch = onLaunch)
                        }
                    } finally {
                        runCatching { adapter.closeProfileProxy(profile, proxy) }
                    }
                }
                override fun onServiceDisconnected(profile: Int) = Unit
            }
            runCatching { adapter.getProfileProxy(this, callback, profileId) }
        }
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
        refreshEnvironment()
        Live.music?.resumed = true
        if (navigationReady) resumeConnection()
    }

    override fun onPause() {
        resumed = false
        Live.music?.resumed = false
        lobby.pause()
        routeCheckToken++
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        launchPending = savedInstanceState == null
        if (savedInstanceState == null) pendingShortcut = SystemShortcuts.read(intent)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        CompanionBridge.syncPresence(this)
        Live.music = MusicMeter(applicationContext)
        Live.sink = listener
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
        refreshEnvironment()
        Live.publish(ArtworkStore.snapshot(this))
        setContent { OPodsApp(state, ::dispatch, renderer = MiuixKit) }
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
            sink(JSONObject().put("shortcut", target))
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
        }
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
        pending?.success(environment())
    }

    private fun refreshEnvironment() {
        dispatch("status", JSONObject()) {}
    }

    // Keep Activity-bound requests (permissions, pickers, companion pairing) out of the ViewModel.
    private fun dispatch(method: String, j: JSONObject, done: (Any?) -> Unit) {
        val result = ActionResult { value, error ->
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                if (error != null) state.notify(error)
                if (value is JSONObject && value.has("savedDevices")) state.environment(value)
                if (method.startsWith("whiteNoise") && value is JSONObject && value.has("deviceKey")) {
                    state.accept(json("id" to j.optLong("id"), "whiteNoise" to value))
                }
                if (method == "backupRestore" && value == true) refreshEnvironment()
                done(value)
            }
        }
        try {
            if (method.startsWith("whiteNoise")) {
                val key = j.getString("deviceKey")
                val current = if (Live.preview) key.startsWith("PREVIEW:") else
                    Live.status == "connected" && key.equals(Live.address, ignoreCase = true)
                if (!current || j.optLong("session", -1L) != Live.session) {
                    result.error("session", tr("耳机连接已变化", "Earbuds changed"))
                    return
                }
                WhiteNoiseManager.attach(this, key)
            }
            when (method) {
                "status" -> LivePromotion.recheck(this)
                "completeOnboarding" -> prefs().edit().putBoolean(ONBOARDING_COMPLETE, true).apply()
                "featureUnlockDisclaimer" -> prefs().edit().putBoolean(FEATURE_UNLOCK_ACCEPTED, j.getBoolean("accepted")).apply()
                "lobby" -> {
                    routeCheckToken++
                    val showLobby = j.getBoolean("visible")
                    lobby.show(showLobby, j.optBoolean("automatic", true), resumed && navigationReady)
                    if (!navigationReady) {
                        navigationReady = true
                        if (resumed) resumeConnection()
                    }
                    result.success(null)
                    return
                }
                "appIcons" -> {
                    val app = applicationContext
                    thread(name = "opods-icon-previews") {
                        try {
                            result.success(LauncherIcons.previews(app))
                        } catch (e: Exception) {
                            result.error("icons", e.javaClass.simpleName)
                        }
                    }
                    return
                }
                "setAppIcon" -> {
                    val id = j.getString("icon")
                    val selected = LauncherIcons.select(this, id)
                    if (selected) SystemShortcuts.sync(this, id)
                    result.success(selected)
                    return
                }
                "backupExport", "backupInspect", "backupRestore", "backupCancel" -> {
                    backup.handle(method, result) {
                        NativeLanguage.refresh(this, force = true)
                        Live.service?.syncFastPair()
                        CompanionBridge.syncPresence(this)
                    }
                    return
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
                        if (rows == null) result.error("history", tr("无法读取电量记录", "Unable to load battery history"))
                        else result.success(rows)
                    }
                    return
                }
                "postureHistory" -> {
                    val address = j.getString("address")
                    require(DeviceStore.hasDevice(this, address))
                    PostureLog.history(this, address) { rows ->
                        if (rows == null) result.error("history", tr("无法读取颈椎健康记录", "Unable to load posture history"))
                        else result.success(rows)
                    }
                    return
                }
                "listeningHistory" -> {
                    val address = j.getString("address")
                    require(DeviceStore.hasDevice(this, address))
                    ListeningHealthLog.history(this, address) { rows ->
                        if (rows == null) result.error("history", tr("无法读取听音健康记录", "Unable to load listening history"))
                        else result.success(rows)
                    }
                    return
                }
                "listeningClear" -> {
                    val address = j.getString("address")
                    require(DeviceStore.hasDevice(this, address))
                    // Queue playback up to this point before the delete, even between ticks.
                    Live.service?.flushListening(address)
                    ListeningHealthLog.clear(this, address) { ok ->
                        result.success(ok)
                    }
                    return
                }
                "ringSide" -> {
                    val side = j.optString("side")
                    val id = j.optLong("id", -1)
                    val current = state.state.value
                    if (id != Live.session || id != current.session || !current.canRingSide(side) ||
                        !Live.canRingSide(side)) {
                        result.success(false)
                    } else if (Live.preview) {
                        Live.updateRingSide(side)
                        result.success(true)
                    } else {
                        result.success(EarbudFinderAudio.start(this, side))
                    }
                    return
                }
                "stopRingSide" -> {
                    if (j.optLong("id", -1) != Live.session) {
                        result.success(false)
                        return
                    }
                    EarbudFinderAudio.stop(notify = true)
                    if (Live.preview) Live.updateRingSide(null)
                    result.success(true)
                    return
                }
                "whiteNoiseState" -> {
                    val key = j.getString("deviceKey")
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseSync" -> {
                    val key = j.getString("deviceKey")
                    val pid = j.optString("productId", Live.snapshot.optString("product", "067410"))
                    WhiteNoiseManager.syncCatalog(this, pid, key)
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseDownload" -> {
                    val key = j.getString("deviceKey")
                    val trackId = j.getString("trackId")
                    val autoPlay = j.optBoolean("autoPlay", false)
                    val selectDefault = j.optBoolean("selectDefault", true)
                    WhiteNoiseManager.downloadTrack(this, trackId, key, autoPlay = autoPlay, selectDefault = selectDefault)
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoisePlay" -> {
                    val key = j.getString("deviceKey")
                    val trackId = j.getString("trackId")
                    val selectDefault = j.optBoolean("selectDefault", true)
                    WhiteNoiseManager.play(this, trackId, key, selectDefault = selectDefault)
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseStop" -> {
                    val key = j.getString("deviceKey")
                    WhiteNoiseManager.stop(notify = true)
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseSelect" -> {
                    val key = j.getString("deviceKey")
                    WhiteNoiseManager.setSelectedTrack(this, key, j.getString("trackId"))
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseDelete" -> {
                    val key = j.getString("deviceKey")
                    WhiteNoiseManager.deleteTrack(this, j.getString("trackId"), key)
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseVolume" -> {
                    val key = j.getString("deviceKey")
                    val vol = j.getDouble("volume").toFloat()
                    WhiteNoiseManager.setVolume(this, vol, key)
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseTimer" -> {
                    val key = j.getString("deviceKey")
                    WhiteNoiseManager.setTimer(this, j.getInt("minutes"), key)
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseGesture" -> {
                    val key = j.getString("deviceKey")
                    WhiteNoiseManager.setGestureEnabled(this, key, j.getBoolean("enabled"))
                    result.success(WhiteNoiseManager.snapshot(this, key))
                    return
                }
                "whiteNoiseImport" -> {
                    if (audioImportResult != null) {
                        result.error("busy", tr("正在导入音频", "Audio import in progress"))
                        return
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
                    return
                }
                "saveMobility" -> {
                    val address = j.getString("address")
                    require(DeviceStore.hasDevice(this, address))
                    PostureLog.saveMobility(this, address, j) { ok ->
                        result.success(ok)
                    }
                    return
                }
                "openGitHub" -> {
                    val url = Uri.parse(j.getString("url"))
                    require(url.scheme == "https" && url.authority == "github.com")
                    startActivity(Intent(Intent.ACTION_VIEW, url))
                    result.success(true)
                    return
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
                    return
                }
                "authorize", "authorizeNotifications" -> {
                    if (permission != null) { result.error("busy", tr("权限请求进行中", "A permission request is already in progress")); return }
                    val needed = when {
                        method == "authorize" && !btGranted() -> Manifest.permission.BLUETOOTH_CONNECT
                        method == "authorizeNotifications" && Build.VERSION.SDK_INT >= 33 &&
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
                        return
                    }
                }
                "endPreview" -> if (Live.preview) Live.clear()
                "preview" -> {
                    Live.service?.end("idle")
                    val isClip = j.optBoolean("clip")
                    Live.demo(isClip)
                }
                "addDevice" -> {
                    val address = j.getString("address")
                    val name = j.optString("name")
                    DeviceStore.upsertDevice(this, address, name)
                    DeviceStore.setSelectedAddress(this, address)
                    lobby.select(address)
                    CompanionBridge.syncPresence(this)
                    startMonitor(address, silent = false)
                }
                "selectDevice" -> {
                    val address = j.getString("address")
                    DeviceStore.setSelectedAddress(this, address)
                    lobby.select(address)
                    if (Live.preview) Live.clear()
                    if (Live.service == null || !Live.address.equals(address, ignoreCase = true)) {
                        startMonitor(address)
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
                        result.error("busy", tr("后台授权请求进行中", "A pairing request is already in progress"))
                        return
                    }
                    companionResult = result
                    CompanionBridge.associate(this, address, 42) { _ ->
                        finishCompanion()
                    }
                    return
                }
                "companionSync" -> {
                    if (j.has("autoConnect")) {
                        prefs().edit().putBoolean("autoConnect", j.getBoolean("autoConnect")).apply()
                    }
                    CompanionBridge.syncPresence(this)
                }
                "change", "refresh", "case", "silence", "vendorProbe", "postureProbe", "syncPosture", "clearLog",
                "goldenScan", "goldenTest", "goldenTone", "goldenStopTone", "goldenApply", "goldenClear" -> {
                    // Live publishes the new device state. No settings or cache scan here.
                    Live.action(j.put("op", method))
                    result.success(null)
                    return
                }
                "goldenProfiles" -> {
                    val key = j.optString("deviceKey", Live.address ?: "preview")
                    result.success(GoldenStore.list(this, key))
                    return
                }
                "goldenProfileSave" -> {
                    val key = j.optString("deviceKey", Live.address ?: "preview")
                    result.success(GoldenStore.save(this, key, j))
                    return
                }
                "goldenProfileRename" -> {
                    val key = j.optString("deviceKey", Live.address ?: "preview")
                    val profileId = j.getLong("profileId")
                    val name = j.getString("name")
                    result.success(GoldenStore.rename(this, key, profileId, name))
                    return
                }
                "goldenProfileDelete" -> {
                    val key = j.optString("deviceKey", Live.address ?: "preview")
                    val profileId = j.getLong("profileId")
                    result.success(GoldenStore.delete(this, key, profileId))
                    return
                }
                "refreshSdp" -> {
                    Live.service?.refreshSdp()
                    result.success(null)
                    return
                }
                "fastPair" -> {
                    prefs().edit().putBoolean("fast", j.getBoolean("value")).apply()
                    Live.service?.syncFastPair()
                }
                "discover", "featureSelection" -> {
                    Live.featureAction(method, j)
                    result.success(null)
                    return
                }
                "exportDiscovery" -> {
                    backup.handle(method, result, j.getString("content")) {}
                    return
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
                    editor.apply()
                }
                "modelAvailable", "modelFetch" -> {
                    val download = method == "modelFetch"
                    ArtworkStore.model(
                        this, j.getString("product"), j.getInt("color"),
                        download, download && j.optBoolean("force"),
                    ) { paths -> result.success(if (download) paths else paths != null) }
                    return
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
                else -> { result.error("unsupported"); return }
            }
            val env = environment()
            if (method == "status") {
                SystemShortcuts.sync(this, env.str("appIcon"))
                env.put("shortcut", pendingShortcut)
                pendingShortcut = null
                Live.publish()
            }
            result.success(env)
        } catch (e: Exception) {
            result.error("android", e.javaClass.simpleName)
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
        out.put("appIcon", LauncherIcons.current(this))
        out.put("language", prefs().getString("language", "system"))
        out.put("theme", prefs().getString("theme", "system"))
        out.put("colorStyle", prefs().getString("colorStyle", "vivid"))
        out.put("seedColor", prefs().getInt("seedColor", 0xFF006D61.toInt()).toLong() and 0xFFFFFFFFL)
        out.put("pureBlack", prefs().getBoolean("pureBlack", false))
        out.put("mistStyle", prefs().getInt("mistStyle", 0))
        val audioAllowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        out.put("audioAllowed", audioAllowed)
        out.put("playbackEffects", prefs().getBoolean("playbackEffects", true))
        out.put("musicReactive", prefs().getBoolean("musicReactive", false) && audioAllowed)
        out.put("textScaleEnabled", prefs().getBoolean("textScaleEnabled", false))
        out.put("textScale", prefs().getFloat("textScale", 1.0f).toDouble())
        for (key in listOf("floatingBar", "filledIcons"))
            out.put(key, prefs().getBoolean(key, true))
        out.put("fonts", JSONArray(fontFamilies))
        out.put("fontFamily", prefs().getString("fontFamily", "")?.takeIf { it in fontFamilies }.orEmpty())
        out.put("customColors", JSONArray(prefs().getString("customColors", "[]") ?: "[]"))
        out.put("liquidGlass", prefs().getString("liquidGlass", "ultra"))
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

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 43) {
            val result = permission
            permission = null
            result?.success(results.firstOrNull() == PackageManager.PERMISSION_GRANTED)
            refreshEnvironment()
            return
        }
        if (code == 41) {
            if (Manifest.permission.BLUETOOTH_CONNECT in permissions) lobby.permissionChanged()
            val result = permission
            permission = null
            runCatching { environment() }.onSuccess { result?.success(it) }
                .onFailure { result?.error("permission", tr("权限已变化", "Permissions have changed")) }
        }
    }

    override fun onDestroy() {
        if (Live.sink === listener) {
            Live.music?.close()
            Live.music = null
        }
        backup.dispose()
        lobby.pause()
        routeCheckToken++
        if (Live.sink === listener) Live.sink = null
        permission = null
        companionResult = null
        audioImportResult = null
        audioImportDeviceKey = null
        if (isFinishing && Live.preview) Live.clear()
        super.onDestroy()
    }
}
