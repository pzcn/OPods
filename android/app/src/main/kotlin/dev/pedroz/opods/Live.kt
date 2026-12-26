package dev.pedroz.opods

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

internal fun Context.canAutoConnect(target: String, onLaunch: Boolean = false) =
    SessionPolicy.allowAuto(target, DeviceStore.selectedAddress(this),
        prefs().getBoolean("autoConnect", true),
        Live.preview || Live.service != null || (!onLaunch && Live.lobbyVisible), onLaunch) &&
        btGranted()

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

// All session updates run on Android's main looper. No Activity is kept.
object Live {
    var appVisible = false
    internal var music: MusicMeter? = null
    var lobbyVisible = false
    internal var sink: ((JSONObject) -> Unit)? = null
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
    internal var ringSide: String? = null
        private set
    private var powerRevision = 0L
    private var postureRevision = 0L
    private var listeningRevision = 0L
    fun expireEndurance() {
        if (expireMinutes(endurance, SystemClock.elapsedRealtime())) publish()
    }

    fun updateEndurance(value: JSONObject?) {
        endurance = value
        powerRevision++
        sink?.invoke(JSONObject().put("id", session).put("powerRevision", powerRevision)
            .put("endurance", endurance ?: JSONObject.NULL))
    }

    fun updateListening(value: JSONObject?) {
        listeningLive = value
        sink?.invoke(JSONObject().put("id", session).put("listeningRevision", listeningRevision)
            .put("listeningLive", listeningLive ?: JSONObject.NULL))
    }

    fun updateWhiteNoise(value: JSONObject?) {
        whiteNoise = value
        sink?.invoke(JSONObject().put("id", session).put("whiteNoise", whiteNoise ?: JSONObject.NULL))
    }

    fun canRingSide(side: String) = PodsState(frame = json("phase" to status, "id" to session,
        "address" to address, "device" to snapshot)).canRingSide(side)

    fun updateRingSide(side: String?) {
        if (ringSide == side) return
        ringSide = side
        sink?.invoke(JSONObject().put("id", session).put("ringSide", ringSide ?: JSONObject.NULL))
        service?.refreshActions()
    }

    fun bumpPostureRevision() {
        postureRevision++
        sink?.invoke(JSONObject().put("id", session).put("postureRevision", postureRevision))
    }

    fun bumpListeningRevision() {
        listeningRevision++
        sink?.invoke(JSONObject().put("id", session).put("listeningRevision", listeningRevision)
            .put("listeningLive", listeningLive ?: JSONObject.NULL))
    }
    val playing get() = SessionPolicy.playing(address, status, outputs)
    val preview get() = status == "preview"
    fun publish(artwork: JSONObject? = null, savedDevice: JSONObject? = null) {
        music?.sync()
        if (sink == null) return
        val model = snapshot.optString("model")
        val display = NativeLanguage.model(model)
        val device = if (display == model && discovery == null && !snapshot.has("discovery") && sdpUuids.isEmpty()) snapshot
            else JSONObject(snapshot, snapshot.keys().asSequence().toList().toTypedArray())
                .put("model", display).put("discovery", discovery?.view())
                .also { if (sdpUuids.isNotEmpty()) it.put("sdpUuids", JSONArray(sdpUuids)) }
        sink?.invoke(JSONObject().put("phase", status).put("id", session)
            .also { LivePromotion.append(it) }
            .put("address", address ?: JSONObject.NULL)
            .put("playing", playing)
            .put("powerRevision", powerRevision)
            .put("postureRevision", postureRevision)
            .put("listeningRevision", listeningRevision)
            .put("listeningLive", listeningLive)
            .put("whiteNoise", whiteNoise)
            .put("ringSide", ringSide ?: JSONObject.NULL)
            .put("endurance", endurance)
            .put("artwork", artwork)
            .put("savedDevice", savedDevice)
            .put("whitelist", WhitelistStore.lastStatus())
            .put("device", device))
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
        // The final sample can be queued before the first estimate reaches us.
        if (status == "connected" || endurance != null) powerRevision++
        endurance = null
        listeningLive = null
        WhiteNoiseManager.resetSession()
        whiteNoise = null
        EarbudFinderAudio.stop(notify = false)
        ringSide = null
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
        out.optJSONObject("snapshot")?.let { next ->
            // Preserve the array identity for Compose while live angles or controls change.
            if (!out.optBoolean("posture_buckets_changed")) {
                val posture = next.optJSONObject("posture")
                if (posture?.has("buckets") == true) {
                    snapshot.optJSONObject("posture")?.optJSONArray("buckets")?.let { posture.put("buckets", it) }
                }
            }
            snapshot = next
        }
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

    /** Restore feature selections once the firmware and core controls are known. */
    fun syncDiscovery(): Boolean {
        if (!snapshot.optBoolean("verified") || !snapshot.optBoolean("ready") ||
            !snapshot.optBoolean("firmwareChecked") || !snapshot.optBoolean("controlsReady")) return false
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
        if (input.optString("key") == "ring" && input.optInt("value") > 0) {
            EarbudFinderAudio.stop(notify = true)
            if (preview) updateRingSide(null)
        }
        if (preview) {
            send(input)
            if (syncDiscovery()) applySelection() else publish()
        } else service?.command(input)
    }
}
