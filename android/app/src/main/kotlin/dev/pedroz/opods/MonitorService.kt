package dev.pedroz.opods

import android.app.Service
import android.bluetooth.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.*
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.app.NotificationManager
import org.json.JSONObject
import java.io.IOException
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Owns one monitoring session. Socket operations run off the main thread.
 * Every new attempt invalidates queued events belonging to the previous socket.
 */
class MonitorService : Service() {
    private val loop = Handler(Looper.getMainLooper())
    private val writes = Executors.newSingleThreadExecutor()
    private var tone: Ringtone? = null
    private val silence = Runnable { command(JSONObject().put("op","silence")) }

    private fun syncFinder() {
        if (Live.snapshot.optBoolean("findPhone") && Live.status == "connected") {
            if (tone != null || getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() != true) return
            // Respect Android's current volume, audio routing and Do Not Disturb.
            tone = runCatching {
                RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
                    if (Build.VERSION.SDK_INT >= 28) isLooping = true
                    play()
                }
            }.getOrNull()
            loop.postDelayed(silence, 15000)
        } else {
            loop.removeCallbacks(silence)
            runCatching { tone?.stop() }
            tone = null
        }
    }
    private var endpoint: BluetoothDevice? = null
    private var radio: BluetoothSocket? = null
    private var extra: BluetoothSocket? = null
    private var attempt = 0L
    private var failures = 0
    private var active = false
    private var hasConnected = false
    private var lowAlert = false
    private var pairedName = ""
    private var services = listOf<UUID>()
    private var offeredUuids = listOf<String>()
    private var slot = 0
    private var lastPublished = 0L
    private var syncStartedAt = 0L
    private var liveDisplay: SmartLive? = null
    private var capsule: LiveChip? = null
    internal val hasLiveChip get() = capsule != null
    internal var liveHidden: String? = null
        private set
    private val capsuleDeadline = Runnable { refreshCapsule() }
    private var opened = false
    private var silent = false
    private var presenceTarget: String? = null
    private var syncedDevice: SavedDeviceInfo? = null
    private var lastFocusTriggerSeq = 0
    private lateinit var privilege: PrivilegeController
    internal var audioLink: BluetoothAudio.Session? = null
    private var cameraLink: CameraLink? = null
    private var gameLink: GameAudioLink? = null

    private var bluetoothArtworkRevision = 0

    internal fun refreshBluetoothArtwork(key: String?) {
        if (Live.service !== this || !::privilege.isInitialized || !privilege.state.value.batterySync) return
        if (key != null && key != NotificationArtwork.key(Live.snapshot)) return
        bluetoothArtworkRevision++
        privilege.updateBattery()
    }

    // Read only the current control link, never the remembered case or widget history.
    internal fun systemBatteryReport(): SystemBatteryReport? {
        if (!active || !opened || Live.service !== this || Live.status != "connected" ||
            !endpoint?.address.equals(Live.address, true)) return null
        val report = SystemBatteryReport.from(Live.session, Live.address, Live.snapshot) ?: return null
        val uri = BluetoothPanel.uri(this, report.address)
        return report.copy(artworkRevision = bluetoothArtworkRevision,
            details = report.details + (BluetoothField.SETTINGS to uri))
    }

    internal fun syncGameAudio() {
        val address = Live.address ?: return
        if (Live.service !== this || Live.status != "connected" || Live.preview || !opened ||
            Live.snapshot.obj("gamePackages").length() == 0 ||
            !Live.snapshot.obj("controls").has("gameSound")) return
        if (gameLink == null && gameAudioEnabled(this, address)) {
            val ticket = attempt
            gameLink = GameAudioLink(this, privilege, address, current = {
                ticket == attempt && opened && Live.service === this && Live.status == "connected" &&
                    SessionPolicy.currentSelection(address, DeviceStore.selectedAddress(this), Live.preview) &&
                    Live.address == address
            }) { value ->
                command(json("op" to "change", "key" to "gameSound", "value" to value))
            }
        }
        gameLink?.start()
    }

    private fun syncCamera(batch: JSONObject, receivedAt: Long) {
        fun enabled() = active && opened && Live.service === this && Live.status == "connected" &&
            Live.snapshot.obj("controls").obj("camera").number("value") == 1 &&
            20 in Live.snapshot.arr("capabilities").ints()
        if (!enabled()) {
            cameraLink?.close()
            cameraLink = null
            return
        }
        if (cameraLink == null) {
            val ticket = attempt
            fun current() = ticket == attempt && enabled() &&
                SessionPolicy.currentSelection(Live.address, DeviceStore.selectedAddress(this), Live.preview)
            lateinit var link: CameraLink
            link = CameraLink(applicationContext, privilege, ::current) { ready ->
                // Never re-enter command() while it is consuming a Bluetooth batch.
                loop.post {
                    if (cameraLink === link && ticket == attempt && (!ready || current())) {
                        command(json("op" to "cameraReady", "ready" to ready))
                    }
                }
            }
            cameraLink = link
        }
        cameraLink?.onRequest(batch.optBoolean("camera_query"), batch.optBoolean("camera_shutter"), receivedAt)
    }
    private var listening: ListeningObserver? = null
    private var listeningHealth: ListeningHealthTracker? = null
    private var power: PowerSession? = null
    private var callStopRequested = false

    private fun syncZenPlayback(inCall: Boolean) {
        val address = Live.address ?: return
        val control = Live.snapshot.obj("controls").optJSONObject("offlineZen")
        val playing = control?.number("value") == 1
        WhiteNoiseManager.playbackChanged(address, playing, inCall)
        if (!inCall || !playing) {
            callStopRequested = false
            return
        }
        if (callStopRequested || 0 !in control.arr("options").ints() ||
            "offlineZen" in QuickActions.pendingKeys(Live.snapshot)) return
        callStopRequested = true
        val ticket = attempt
        // Never nest a new Bluetooth transaction inside the current reply.
        loop.post {
            if (ticket != attempt || Live.service !== this || !callStopRequested) return@post
            val current = Live.snapshot.obj("controls").obj("offlineZen")
            if (current.number("value") == 1 && 0 in current.arr("options").ints() &&
                "offlineZen" !in QuickActions.pendingKeys(Live.snapshot) && zenCallActive()) {
                command(json("op" to "change", "key" to "offlineZen", "value" to 0))
            }
        }
    }

    fun flushListening(address: String) {
        if (Live.address.equals(address, ignoreCase = true)) listeningHealth?.flush()
    }

    private fun beginListening() {
        val address = Live.address ?: return
        val session = PowerSession(address, Live.session)
        val tracker = ListeningHealthTracker(this, address) { live ->
            if (session === power) {
                Live.updateListening(live)
            }
        }
        listeningHealth = tracker
        listening = ListeningObserver(this, address, onA2dpChanged = {
            BluetoothAudio.profile(this, it)
        }, onCallChanged = { inCall ->
            if (session === power) {
                syncZenPlayback(inCall)
                if (!inCall) BluetoothAudio.refresh(address)
            }
        }) { state ->
            if (session === power) {
                Live.outputs = if (state == "playing") setOf(address) else emptySet()
                tracker.onStateChanged(state)
                recordPower(audio = state)
                Live.publish()
            }
        }
        listening?.start()
        // start() can synchronously resolve the route. Record that state
        // with the initial battery packet, not as an earlier cached sample.
        power = session
        val initialState = listening?.state ?: "unknown"
        Live.outputs = if (initialState == "playing") setOf(address) else emptySet()
        tracker.start(initialState)
    }

    private fun recordPower(
        elapsed: Long = SystemClock.elapsedRealtime(), reading: JSONObject? = null,
        audio: String = listening?.state ?: "unknown",
    ) {
        val session = power ?: return
        val time = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - elapsed)
        val sample = session.sample(Live.snapshot, audio, elapsed, time, reading) ?: return
        PowerLog.append(this, session, sample)
    }

    private fun finishPresence(state: String, error: Boolean = false) {
        presenceTarget?.let { Diagnostics.record(this, it, state, error = error) }
        presenceTarget = null
    }
    private var receiverRegistered = false

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!active) return
            when (intent.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT -> {
                    cameraLink?.screenChanged(intent.action != Intent.ACTION_SCREEN_OFF)
                    refreshCapsule()
                }
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> WhiteNoiseManager.stop()
                BluetoothDevice.ACTION_UUID -> {
                    val dev = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    if (dev?.address.equals(endpoint?.address, ignoreCase = true)) {
                        val extraUuids = if (Build.VERSION.SDK_INT >= 33) {
                            intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID, ParcelUuid::class.java)?.asList()
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID)?.filterIsInstance<ParcelUuid>()
                        }
                        syncSdpUuids(extraUuids)
                        syncFastPair()
                        Live.publish()
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val dev = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    if (dev != null && dev.address.equals(endpoint?.address, ignoreCase = true)) {
                        DeviceFollow.disconnected(this@MonitorService, dev.address)
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        end("idle")
                    }
                }
            }
        }
    }

    override fun onBind(i: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        privilege = PrivilegeSession.acquire(this)
        WhitelistStore.ensureLoaded(this)
        Cards.channels(this)
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_UUID)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(btReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    @Suppress("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action != null) {
            if (Live.service === this && active && Live.status == "connected" &&
                intent.getLongExtra("id", -1) == Live.session &&
                SessionPolicy.currentSelection(Live.address, DeviceStore.selectedAddress(this), Live.preview)) {
                val input = if (action.startsWith("widget.")) {
                    QuickActions.widgetCommand(Live.snapshot, action)
                } else {
                    QuickActions.command(Live.snapshot, Cards.config(this).actions, action)
                }
                if (input != null) command(input)
            } else if (!active) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val address = intent?.getStringExtra("address")
        val incomingSilent = intent?.getBooleanExtra("silent", false) == true
        // The user may have switched devices while Android queued the request.
        val fromPresence = incomingSilent && intent.getBooleanExtra("presence", false)
        val stillWanted = if (incomingSilent) {
            address != null && DeviceFollow.consume(this, address, intent.getLongExtra("follow", -1)) && !active
        } else {
            SessionPolicy.currentSelection(address, DeviceStore.selectedAddress(this), Live.preview)
        }
        if (!stillWanted || address == null) {
            if (fromPresence && address != null) Diagnostics.record(this, address, "skipped")
            if (!active) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        connect(address, incomingSilent, fromPresence)
        return START_NOT_STICKY
    }

    // Reuse the existing foreground notification and service when changing outputs.
    internal fun follow(address: String, fromPresence: Boolean) {
        if (DeviceFollow.consume(this, address) && active && Live.service === this)
            connect(address, incomingSilent = true, fromPresence)
    }

    @Suppress("MissingPermission")
    private fun connect(address: String, incomingSilent: Boolean, fromPresence: Boolean) {
        if (active && Live.service === this && endpoint?.address.equals(address, ignoreCase = true)) {
            if (!incomingSilent) silent = false
            render()
            return
        }
        try {
            if (!btGranted()) return end("permission")
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
            val device = adapter?.bondedDevices?.firstOrNull { it.address.equals(address, ignoreCase = true) }
            if (device == null || !adapter.isEnabled) {
                if (fromPresence) Diagnostics.record(this, address, "bluetooth", error = true)
                if (!active || !incomingSilent) end(if (incomingSilent) "idle" else "bluetooth")
                return
            }
            finishPresence("switched")
            if (fromPresence) {
                presenceTarget = address
                Diagnostics.record(this, address, "connecting")
            }
            if (active) {
                haltSignals()
                BluetoothAudio.detach(this)
                Cards.cancelAlert(this)
            }
            releaseLink()
            silent = incomingSilent
            if (incomingSilent) DeviceStore.setSelectedAddress(this, address)
            Live.address = address
            Live.clear("connecting", keepAddress = true, selection = address)
            Live.service = this
            active = true
            failures = 0
            hasConnected = false
            lowAlert = false
            syncedDevice = null
            liveDisplay = null
            capsule = null
            liveHidden = null
            lastPublished = 0L
            startForeground(Cards.SESSION, Cards.monitor(this))
            DeviceFollow.monitorChanged(this)
            endpoint = device
            BluetoothAudio.attach(this, device, privilege)
            pairedName = device.name.orEmpty()
            offeredUuids = emptyList()
            syncSdpUuids(device.uuids?.asList())
            val offered = device.uuids.orEmpty().map { it.uuid }
            val vendor = listOf(UUID.fromString("0000079a-d102-11e1-9b23-00025b00a5a5"),
                UUID.fromString("00001107-d102-11e1-9b23-00025b00a5a5"))
            val spp = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
            services = if (offered.isNotEmpty() && offered.none { it in vendor } && spp in offered)
                vendor + spp else vendor.sortedByDescending { it in offered }
            slot = 0
            dial()
        } catch (_: SecurityException) { end("permission") }
          catch (_: RuntimeException) { end("failed") }
    }

    private fun releaseLink() {
        if (Live.service === this) privilege.updateBattery(detached = true)
        gameLink?.close()
        gameLink = null
        cameraLink?.close()
        cameraLink = null
        lastFocusTriggerSeq = 0
        callStopRequested = false
        WhiteNoiseManager.resetSession()
        listeningHealth?.stop()
        listeningHealth = null
        listening?.stop()
        recordPower(audio = "end")
        listening = null
        power = null
        runCatching { tone?.stop() }
        tone = null
        attempt++
        loop.removeCallbacksAndMessages(null)
        opened = false
        radio?.let { runCatching { it.close() } }
        extra?.let { runCatching { it.close() } }
        radio = null
        extra = null
    }

    @Suppress("MissingPermission")
    private fun syncSdpUuids(raw: Collection<ParcelUuid>? = endpoint?.uuids?.asList()) {
        val next = (raw ?: endpoint?.uuids?.asList()).orEmpty()
            .map { it.uuid.toString().uppercase() }
            .distinct()
        if (next.isNotEmpty()) offeredUuids = next
        if (Live.service === this) {
            Live.sdpUuids = offeredUuids
        }
    }

    @Suppress("MissingPermission")
    fun refreshSdp() {
        if (!active || !btGranted()) return
        syncSdpUuids()
        runCatching { endpoint?.fetchUuidsWithSdp() }
        Live.publish()
    }

    @Suppress("MissingPermission")
    private fun dial() {
        if (!active || !btGranted()) { end("permission"); return }
        val device = endpoint ?: return end("failed")
        releaseLink()
        Live.clear("connecting", keepAddress = true)
        Live.sdpUuids = offeredUuids
        Live.session = SystemClock.elapsedRealtimeNanos()
        Live.snapshot.put("model", pairedName)
        render()
        val ticket = attempt
        try {
            val sock = device.createRfcommSocketToServiceRecord(services[slot])
            radio = sock
            runSocket(sock, ticket, false)
            loop.postDelayed({
                if (ticket == attempt && !opened) failed()
            }, 8500)
        } catch (_: Exception) { failed() }
    }

    @Suppress("MissingPermission")
    private fun runSocket(sock: BluetoothSocket, ticket: Long, fast: Boolean) {
        thread(name = if (fast) "opods-fast" else "opods-rfcomm", isDaemon = true) {
            try {
                sock.connect()
                loop.post {
                    if (ticket == attempt && !fast) {
                        opened = true
                        Live.status = "identifying"
                        command(
                            JSONObject()
                                .put("op", "open")
                                .put("name", pairedName)
                                .put("tzOffset", TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000),
                        )
                        if (ticket == attempt) {
                            loop.postDelayed({
                                if (ticket == attempt && !Live.snapshot.optBoolean("ready")) failed()
                            }, 15000)
                        }
                    }
                }
                val input = sock.inputStream
                val buffer = ByteArray(2048)
                while (true) {
                    val count = input.read(buffer)
                    if (count <= 0) throw IOException()
                    val receivedAt = SystemClock.elapsedRealtime()
                    val received = buffer.copyOf(count)
                    loop.post {
                        if (ticket == attempt && (!fast || sock === extra)) {
                            command(JSONObject().put("op", if (fast) "fast" else "bytes"), received, receivedAt)
                        }
                    }
                }
            } catch (_: Exception) {
                loop.post {
                    if (ticket != attempt) return@post
                    if (fast) closeFastPair(sock) else failed()
                }
            } finally { runCatching { sock.close() } }
        }
    }

    private val wake = Runnable {
        if (active && opened) {
            Live.expireEndurance()
            command(JSONObject().put("op", "tick"))
        }
    }

    @Suppress("MissingPermission")
    private fun failed() {
        if (!active) return
        if (!btGranted()) return end("permission")
        val enabled = runCatching { getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled }.getOrNull()
        if (enabled != true) return end("bluetooth")
        val identifiedSocket = opened
        val wasReady = Live.status == "connected"
        releaseLink()
        if (!wasReady && slot + 1 < services.size) {
            Live.clear("connecting", keepAddress = true)
            Live.session = SystemClock.elapsedRealtimeNanos()
            render()
            slot++
            loop.postDelayed({ dial() }, 350)
            return
        }
        if (!hasConnected) finishPresence(if (identifiedSocket) "handshake" else "socket", true)
        if (!hasConnected || failures >= 3) return end(if (silent || hasConnected) "idle" else "failed")
        Live.clear("reconnecting", keepAddress = true)
        Live.session = SystemClock.elapsedRealtimeNanos()
        render()
        slot = 0
        val delay = longArrayOf(2000, 5000, 12000)[failures++]
        loop.postDelayed({ dial() }, delay)
    }

    // The extra socket can fail or be disabled without ending the control session.
    // A late callback must never clear the replacement socket or its readings.
    private fun closeFastPair(socket: BluetoothSocket) {
        if (socket !== extra) return
        extra = null
        runCatching { socket.close() }
        command(json("op" to "fastClosed"))
    }

    @Suppress("MissingPermission")
    fun syncFastPair() {
        if (!prefs().getBoolean("fast", false)) {
            extra?.let(::closeFastPair)
            return
        }
        if (extra != null || Live.status != "connected") return
        val device = endpoint ?: return
        val uuid = UUID.fromString("df21fe2c-2515-4fdb-8886-f12c4d67927c")
        runCatching {
            if (offeredUuids.none { it.equals(uuid.toString(), true) }) return
            val socket = device.createRfcommSocketToServiceRecord(uuid)
            extra = socket
            runSocket(socket, attempt, true)
            loop.postDelayed({
                if (socket === extra && !socket.isConnected) closeFastPair(socket)
            }, 8000)
        }
    }

    internal fun installTone(target: PodsState, tone: OfficialTones.Tone, bytes: ByteArray, sync: List<Int>): Boolean {
        if (Live.service !== this || Live.session != target.session || Live.status != "connected" ||
            !target.address.equals(Live.address, true) || !target.address.equals(endpoint?.address, true) ||
            !SessionPolicy.currentSelection(Live.address, DeviceStore.selectedAddress(this), Live.preview) ||
            Live.snapshot.str("product") != tone.productId || Live.snapshot.number("color") != tone.color ||
            !active || !opened || radio == null || !btGranted()) return false
        command(json("op" to "installTone", "product" to tone.productId, "color" to tone.color,
            "themeId" to tone.id, "title" to tone.title, "legacySync" to sync), bytes)
        return true
    }

    fun command(input: JSONObject, data: ByteArray = byteArrayOf(), receivedAt: Long = SystemClock.elapsedRealtime()) {
        if (!active || !opened) return
        if (!btGranted()) return end("permission")
        if (input.str("op") == "change" && !SessionPolicy.allowChange(
                Live.address, DeviceStore.selectedAddress(this), input.str("key"), input.number("value"),
            )) return
        if (input.optString("op") == "refresh") syncFastPair()
        val ticket = attempt
        val sock = radio ?: return
        val previous = Live.snapshot
        val previousDrop = previous.dropSeq
        val previousPostureAlert = Live.snapshot.optJSONObject("posture")?.optLong("alertSeq", 0L) ?: 0L
        val batch = Live.send(input, data)
        if (batch.has("error")) return failed()
        loop.removeCallbacks(wake)
        if (!batch.isNull("wake_ms")) loop.postDelayed(wake, batch.getLong("wake_ms"))
        val packets = batch.optJSONArray("frames")
        for (i in 0 until (packets?.length() ?: 0)) {
            val a = packets!!.getJSONArray(i)
            val bytes = ByteArray(a.length()) { a.getInt(it).toByte() }
            writes.execute {
                try { sock.outputStream.write(bytes) }
                catch (_: Exception) { loop.post { if (ticket == attempt) failed() } }
            }
        }
        val discoveryOnly = batch.optBoolean("discovery_only")
        if (batch.has("snapshot")) {
            var savedDevice: JSONObject? = null
            if (BuildConfig.APPLICATION_ID.endsWith(".preview")) logSyncTiming(previous, Live.snapshot)
            if (Live.snapshot.optBoolean("ready") && Live.status != "connected") {
                Live.status = "connected"
                finishPresence("ready")
                hasConnected = true
                silent = false
                Live.address?.let { WhiteNoiseManager.attach(this, it) }
                beginListening()
                Live.address?.let(BluetoothAudio::refresh)
                syncFastPair()
                loop.postDelayed({ if (ticket == attempt) failures = 0 }, 60000)
            }
            if (Live.status == "connected") {
                if (Live.syncDiscovery()) {
                    // Finish dispatching this batch before applying restored controls.
                    loop.post { if (ticket == attempt) Live.applySelection() }
                }
                // A drop belongs to the incoming packet, not to a later notification redraw.
                if (Live.snapshot.dropSeq > previousDrop) Cards.notifyDrop(this)
                Live.snapshot.optJSONObject("posture")?.let { posture ->
                    if (posture.optLong("alertSeq", 0L) > previousPostureAlert) {
                        Cards.notifyPosture(this, posture.optString("alertKind"))
                    }
                    val buckets = posture.optJSONArray("buckets")
                    if (buckets != null && batch.optBoolean("posture_buckets_changed")) {
                        endpoint?.address?.let { addr ->
                            PostureLog.saveBuckets(this, addr, buckets)
                        }
                    }
                }
                if (!discoveryOnly) {
                    val info = SavedDeviceInfo.from(Live.snapshot)
                    val last = syncedDevice
                    if (info != last) {
                        syncedDevice = info
                        savedDevice = Live.address?.let { DeviceStore.syncDevice(this, it, info) }
                        if (info.product.isNotBlank() && (last == null || last.product != info.product ||
                                last.color != info.color || last.verified != info.verified)) {
                            ArtworkStore.ensure(this, info.product, info.color,
                                allowMissingColor = info.verified, onUpdated = Live::publish)
                        }
                    }
                }
            }
            if (Live.status == "connected" && (Live.snapshot.obj("controls").has("offlineZen") ||
                    previous.obj("controls").has("offlineZen"))) {
                syncZenPlayback(zenCallActive())
            }
            Live.snapshot.optJSONObject("focusTrigger")?.let { trig ->
                val seq = trig.optInt("seq", 0)
                if (Live.status == "connected" && seq != 0 && seq != lastFocusTriggerSeq) {
                    lastFocusTriggerSeq = seq
                    val addr = Live.address
                    if (addr != null) {
                        WhiteNoiseManager.onEarbudTrigger(this, addr, trig.optString("kind", "toggle"))
                    }
                }
            }
            // Progress belongs to the diagnostic page. A read-only scan
            // should not redraw the earbud notification for every reply.
            if (discoveryOnly) Live.publish() else render(savedDevice)
        }
        if (batch.optBoolean("clean_contacts") && Live.status == "connected") {
            Live.address?.let { Cards.notifyCleaning(this, it) }
        }
        if (batch.has("snapshot")) {
            if (privilege.state.value.batterySync) privilege.updateBattery()
            syncGameAudio()
        }
        if (batch.has("snapshot") || batch.has("camera_query") || batch.has("camera_shutter")) {
            syncCamera(batch, receivedAt)
        }
        if (power != null) {
            batch.optJSONArray("power")?.let { reports ->
                for (i in 0 until reports.length()) recordPower(receivedAt, reports.getJSONObject(i))
            }
            if (batch.has("snapshot") && !discoveryOnly) recordPower(receivedAt)
        }
    }

    // Preview diagnostics measure response times from the first battery snapshot.
    // Keep device identifiers, values and packet contents out of logcat.
    private fun logSyncTiming(previous: JSONObject, current: JSONObject) {
        if (previous.optBoolean("controlsReady")) {
            if (!current.optBoolean("controlsReady")) syncStartedAt = SystemClock.elapsedRealtime()
            return
        }
        if (!current.optBoolean("ready")) return
        val now = SystemClock.elapsedRealtime()
        if (!previous.optBoolean("ready") || Live.status != "connected") syncStartedAt = now
        val before = previous.optJSONObject("controls")
        val after = current.optJSONObject("controls")
        fun received(key: String) = after?.has(key) == true && before?.has(key) != true
        val elapsed = now - syncStartedAt
        if (received("anc")) android.util.Log.i("OPodsSync", "ANC received +${elapsed}ms")
        if (received("game") || received("gaming") || received("dual") || received("wear")) {
            android.util.Log.i("OPodsSync", "Switches received +${elapsed}ms")
        }
        if (current.optBoolean("controlsReady")) android.util.Log.i("OPodsSync", "Core reads done +${elapsed}ms")
    }

    // Re-evaluate even if the earbuds send no further packets after a gesture.
    fun refreshCapsule() {
        if (!active) return
        val before = capsule
        val hidden = liveHidden
        updateCapsule(SystemClock.elapsedRealtime())
        if (before != capsule) Cards.updateCapsule(this, capsule)
        if (Live.appVisible && (before != capsule || hidden != liveHidden)) Live.publish()
    }

    private fun updateCapsule(now: Long) {
        loop.removeCallbacks(capsuleDeadline)
        if (Build.VERSION.SDK_INT < 36 || !prefs().getBoolean("live", false)) {
            liveDisplay = null
            capsule = null
            liveHidden = null
            return
        }
        val display = liveDisplay ?: SmartLive().also { liveDisplay = it }
        val options = LiveOptions.read(this)
        liveHidden = when {
            options.enabled("hideInApp") && Live.appVisible -> "inApp"
            options.enabled("screenOnly") && getSystemService(PowerManager::class.java)?.isInteractive != true -> "screenOff"
            else -> null
        }
        capsule = display.update(
            now, Live.status, Live.snapshot, options,
            prefs().getInt("lowThreshold", 15).coerceIn(10, 30), liveHidden == null,
        )
        display.nextUpdateAt?.let { loop.postDelayed(capsuleDeadline, (it - now).coerceAtLeast(1L)) }
    }

    fun render(savedDevice: JSONObject? = null) {
        if (!active) return
        syncFinder()
        val now = SystemClock.elapsedRealtime()
        updateCapsule(now)
        Live.publish(savedDevice = savedDevice)
        DeviceFollow.taskFinished()
        Cards.surfaces(this)
        loop.removeCallbacks(redraw)
        if (now - lastPublished < 450) {
            loop.postDelayed(redraw, 500)
        } else redraw.run()
    }
    private val redraw = Runnable {
        if (active) {
            lastPublished = SystemClock.elapsedRealtime()
            lowAlert = Cards.notify(this, lowAlert, capsule)
        }
    }

    private fun haltSignals() {
        // A short test or finder signal can still be active when the user stops.
        if (active && opened && btGranted()) {
            val socket = radio
            val frames = Live.send(JSONObject().put("op","halt")).optJSONArray("frames")
            if (socket != null && frames != null && frames.length() > 0) {
                radio = null
                val stops = List(frames.length()) { index ->
                    val bytes = frames.getJSONArray(index)
                    ByteArray(bytes.length()) { bytes.getInt(it).toByte() }
                }
                writes.execute {
                    for (stop in stops) runCatching { socket.outputStream.write(stop) }
                    runCatching { socket.close() }
                }
            }
        }
    }

    fun end(reason: String) {
        BluetoothAudio.detach(this)
        finishPresence(if (reason == "idle") "interrupted" else reason, reason != "idle")
        haltSignals()
        releaseLink()
        active = false
        if (Live.service === this) {
            Live.service = null
            Live.address = null
            Live.clear(reason)
            DeviceFollow.monitorChanged(this)
            Cards.surfaces(this)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        Cards.cancelAlert(this)
        stopSelf()
    }
    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(btReceiver) }
            receiverRegistered = false
        }
        if (active) end("idle")
        PrivilegeSession.release(privilege)
        writes.shutdown()
        super.onDestroy()
    }
}
