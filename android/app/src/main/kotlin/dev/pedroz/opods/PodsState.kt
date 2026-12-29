package dev.pedroz.opods

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import org.json.JSONArray
import org.json.JSONObject

internal typealias Dispatch = (String, JSONObject, (Any?) -> Unit) -> Unit
internal class ActionResult(private val complete: (Any?, String?) -> Unit) {
    fun success(value: Any?) = complete(value, null)
    fun error(code: String, message: String? = null) = complete(null, message ?: when (code) {
        "backupInvalid", "backupVersion", "backupTooLarge" -> tr("备份格式或版本不受支持", "Invalid or unsupported backup")
        "backupIO" -> tr("无法读写文件", "Unable to access file")
        else -> tr("操作失败，请重试", "Operation failed. Try again.")
    })
}

internal fun json(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
    for ((k, v) in pairs) put(k, if (v is Collection<*>) JSONArray(v) else v)
}
internal fun JSONObject.obj(k: String) = optJSONObject(k) ?: JSONObject()
internal fun JSONObject.arr(k: String) = optJSONArray(k) ?: JSONArray()
internal fun JSONObject.str(k: String, fallback: String = "") = if (isNull(k)) fallback else optString(k, fallback)
internal fun JSONObject.number(k: String) = (opt(k) as? Number)?.toInt()
internal fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONArray.strings() = List(length()) { optString(it) }
internal fun JSONArray.ints() = List(length()) { optInt(it) }
// Live frames replace child objects, so copying the top level keeps large arrays
// shared without allocating a temporary list and a second array of field names.
internal fun JSONObject.shallowCopy() = JSONObject().also { copy ->
    for (key in keys()) copy.put(key, opt(key))
}
internal fun JSONObject.merged(other: JSONObject) = shallowCopy().apply {
    for (key in other.keys()) put(key, other.opt(key))
}

internal val tasks = setOf("ring", "personal", "fit", "postureCalibrate", "postureDetect")
private val conflicts = mapOf(
    "hires" to listOf("spatial", "surround"),
    "spatial" to listOf("hires", "gameAudio"),
    "surround" to listOf("hires", "gameAudio"),
    "gameAudio" to listOf("spatial", "surround", "hearingAid"),
    "hearingAid" to listOf("gameAudio"),
)

internal fun controlConflicts(device: JSONObject, key: String): List<String> = when {
    key == "voiceCommand" && device.optBoolean("voiceConversationMutex") -> listOf("conversation")
    key == "conversation" && device.optBoolean("voiceConversationMutex") -> listOf("voiceCommand")
    else -> conflicts[key].orEmpty()
}

internal fun PodsState.activeConflicts(key: String): List<String> =
    controlConflicts(device, key).filter { (effective(it) ?: 0) > 0 }

/** Only a matching active session supplies control values. Offline entries contain names only. */
internal data class PodsState(val env: JSONObject = JSONObject(), val frame: JSONObject = JSONObject()) {
    val session = frame.optLong("id")
    val phase = frame.str("phase", "idle")
    val preview = phase == "preview"
    val address = frame.str("address")
    val selected = env.str("selectedDevice").ifBlank { address }
    val saved = if (preview) null else env.arr("savedDevices").objects().firstOrNull { it.str("address").equals(selected, true) }
    val online = session != 0L && (preview || (phase == "connected" && address.isNotBlank() && address.equals(selected, true)))
    val device = if (online) frame.obj("device") else JSONObject()
    val product = device.str("product").ifBlank { saved?.str("product").orEmpty() }
    val color = device.number("color") ?: saved?.takeIf { !preview && it.str("product") == product }?.number("color")
    val deviceId = if (preview) (if (product == "06E010") "preview:clip2" else "preview:x3") else selected
    val name = device.str("model").ifBlank { saved?.str("name").orEmpty() }.ifBlank { tr("我的耳机", "My earbuds") }
    val controls = device.obj("controls")
    // An unrecognized model can finish syncing battery data without becoming writable.
    val syncingControls = online && !device.optBoolean("controlsReady")
    private val identified = online && device.optBoolean("verified") && device.optBoolean("ready")
    val ready = identified && !syncingControls
    // Older saved entries can have control names but no product ID. They may reserve
    // layout slots until the optional reads finish, never authorize a device command.
    val savedControls = saved?.takeIf { it.str("product").ifBlank { product } == product }
        ?.optJSONArray("controlKeys")
    val keys = buildSet {
        if (!ready) addAll(savedControls?.strings().orEmpty())
        addAll(controls.keys().asSequence())
    }
    val pending = device.arr("pendingOps").objects()
    val busy = QuickActions.pendingKeys(device)
    val task = QuickActions.activeTask(device)
    val parts = device.arr("parts")
    private fun partWorn(index: Int): Boolean {
        val part = parts.optJSONObject(index) ?: return false
        return !part.optBoolean("charging") && (part.optInt("wear") and 2) != 0
    }
    val leftWorn = partWorn(0)
    val rightWorn = partWorn(1)
    val worn = leftWorn && rightWorn
    val anyWorn = leftWorn || rightWorn
    val hasFocusTrigger get() = online && device.optJSONObject("focusTrigger") != null
    fun focusGestureBindingLabel(): String? {
        for (k in keys.sorted()) {
            if (!k.isGestureKey()) continue
            if (effective(k) != 18) continue
            val parts = k.split(".")
            if (parts[2] != "1") continue
            val side = when (parts[1]) {
                "1" -> tr("左耳", "Left")
                "2" -> tr("右耳", "Right")
                "4" -> tr("双耳", "Both earbuds")
                else -> continue
            }
            val gesture = gestureName(parts[3]) ?: continue
            return "$side · $gesture"
        }
        return null
    }
    val supportsFocusGesture: Boolean
        get() = hasFocusTrigger || focusGestureBindingLabel() != null || keys.any { k ->
            k.startsWith("gesture.") &&
                k.split(".").getOrNull(2) == "1" &&
                18 in options(k)
        }
    // Match the engine's ring check. Unknown, charging and in-case are not confirmed removed.
    private fun removed(index: Int): Boolean {
        val part = parts.optJSONObject(index) ?: return false
        val wear = part.number("wear")
        return !part.optBoolean("charging") && (wear == 1 || wear == 5)
    }
    val ringReady = removed(0) && removed(1)
    val artwork get() = env.obj("artwork").obj(ArtworkResolver.cacheKey(product, color))
    fun value(key: String) = controls.optJSONObject(key)?.number("value")
    fun effective(key: String) = pending.lastOrNull { it.str("key") == key }?.number("value") ?: value(key)
    fun options(key: String) = controls.obj(key).arr("options").ints()
    // Only independent controls may be used before bootstrap completes. Cached keys,
    // pending values and incomplete snapshots never authorize a write.
    fun controlReady(key: String): Boolean {
        if (ready) return true
        if (!identified || value(key) == null) return false
        return when (key) {
            "anc", "wear", "game", "gaming", "wind", "lost", "dual", "codec" -> true
            else -> false
        }
    }
    fun canEdit(key: String) = controlReady(key) && task == null && key !in busy &&
        (key != "curve" && key != "deleteCurve" ||
            (device.arr("bands").length() > 0 && "curve" !in busy && "deleteCurve" !in busy))
    fun canStop(key: String) = key in tasks && device.optBoolean("verified") &&
        ((value(key) ?: 0) > 0 || pending.any { it.str("key") == key && it.optInt("value") > 0 })
    fun accepts(key: String, target: Int): Boolean {
        if (target == 0 && canStop(key)) return true
        if (!canEdit(key)) return false
        if (key == "curve" || key == "deleteCurve") {
            val curves = device.arr("curves")
            if (target == -1) return key == "curve" && curves.length() < device.optInt("customEqMax", 3)
            return curves.objects().any { it.number("id") == target }
        }
        if (key == "eq" && device.arr("curves").objects().any { it.number("id") == target }) return true
        return target in options(key)
    }
    fun shortcut(target: String): String? {
        if (target == "find" && canStop("ring")) return "ring"
        if (!ready) return null
        val candidates = when (target) {
            "find" -> listOf("ring")
            "game" -> listOf("game", "gaming")
            "spatial" -> listOf("spatial", "surround")
            "anc", "wind" -> listOf(target)
            else -> emptyList()
        }
        return candidates.firstOrNull { key -> value(key) != null && options(key).any { it != value(key) } }
    }
    fun update(event: JSONObject): PodsState {
        if (event.has("connectedAddresses") && !event.has("phase")) return copy(env = env.merged(event))
        val full = event.has("phase")
        if (!full && event.optLong("id", -1) != session) return this
        var settings = env
        // Commit a handoff and its empty, new-device frame in one state update.
        val next = event.str("selectedDevice")
        if (event.str("phase") == "connecting" && next.isNotBlank() && next.equals(event.str("address"), true) &&
            next != selected && env.arr("savedDevices").objects().any { it.str("address").equals(next, true) }) {
            settings = env.shallowCopy().put("selectedDevice", next)
        }
        // A service sync can be followed immediately by a disconnect. Carry the persisted
        // record into the current screen without re-querying Bluetooth or the artwork cache.
        val record = event.optJSONObject("savedDevice")
        if (record != null && event.str("phase") == "connected" && event.optLong("id") != 0L &&
            record.str("address").isNotBlank() && record.str("address").equals(event.str("address"), true)) {
            val devices = env.arr("savedDevices").objects().map { old ->
                if (!old.str("address").equals(record.str("address"), true)) old
                else record.merged(json(
                    "address" to old.str("address"),
                    "name" to NativeLanguage.model(record.str("name")).ifBlank { old.str("name") },
                    "companion" to old.optBoolean("companion"),
                ))
            }
            settings = settings.merged(json("savedDevices" to devices))
        }
        event.optJSONObject("artwork")?.let { settings = settings.merged(json("artwork" to env.obj("artwork").merged(it))) }
        event.optJSONObject("whitelist")?.let {
            if (it !== settings.optJSONObject("whitelist")) settings = settings.shallowCopy().put("whitelist", it)
        }
        return PodsState(settings, if (full) event else frame.merged(event))
    }
}

internal class PodsViewModel(private val send: (JSONObject) -> Unit = Live::action) : ViewModel() {
    private var privilegeController: PrivilegeController? = null
    fun privileges(context: Context) = privilegeController
        ?: PrivilegeSession.acquire(context).also { privilegeController = it }

    override fun onCleared() {
        privilegeController?.let(PrivilegeSession::release)
        privilegeController = null
    }

    private val current = MutableStateFlow(PodsState())
    val state = current.asStateFlow()
    private val tones = ToneInstaller({ current.value }, ::notify)
    val toneInstall = tones.progress
    fun applyTone(context: Context, s: PodsState, tone: OfficialTones.Tone) {
        tones.start(viewModelScope, context.cacheDir, s, tone)
    }
    private val messages = Channel<String>(Channel.UNLIMITED)
    val notices = messages.receiveAsFlow()
    private val intents = Channel<String>(Channel.UNLIMITED)
    val shortcuts = intents.receiveAsFlow()
    private val seen = mutableSetOf<Long>()
    private var ownedTask: String? = null
    private var initial = true
    fun notify(text: String) { messages.trySend(text) }
    fun environment(env: JSONObject) {
        val previous = current.value
        val next = previous.copy(env = env)
        if (next.deviceId != previous.deviceId) ownedTask = null
        current.value = next
        tones.observe(next)
        if (env.has("shortcut")) intents.trySend(env.str("shortcut"))
    }
    fun accept(event: JSONObject) {
        if (event.has("shortcut")) {
            intents.trySend(event.str("shortcut"))
            return
        }
        val old = current.value
        val next = old.update(event)
        if (next === old) return
        if (next.session != old.session || next.deviceId != old.deviceId) {
            seen.clear()
            ownedTask = null
        }
        val calibrating = ownedTask == "postureCalibrate"
        ownedTask?.let { if (old.canStop(it) && !next.canStop(it)) ownedTask = null }
        current.value = next
        tones.observe(next)
        if (!event.has("phase")) return
        val outcomes = next.device.arr("opOutcomes").objects()
        seen.retainAll(outcomes.map { it.optLong("id") }.toSet())
        var failed = false
        for (op in outcomes) {
            if (!seen.add(op.optLong("id")) || initial) continue
            val key = op.str("key")
            // A terminal push and the start can be delivered in a single frame.
            // No intermediate canStop flag is observable in that case.
            if (key == ownedTask && op.optInt("value") > 0 && !next.canStop(key)) ownedTask = null
            when (op.str("status")) {
                "failed" -> {
                    failed = true
                    if (calibrating && key == "postureCalibrate") continue
                    notify(controlName(key) + " · " + failureLabel(op.str("reason")))
                }
                "confirmed" -> if (op.str("key").startsWith("gesture.")) notify(tr("手势已保存", "Gesture saved"))
            }
        }
        val result = next.device.str("result")
        val shownInDialog = calibrating && (result.startsWith("posture") && !result.endsWith("Alert") ||
            result == "timeout" || result == "wear")
        if (!initial && !failed && !shownInDialog && old.session == next.session && result != old.device.str("result") &&
            result.isNotBlank() && result != "accepted") {
            resultLabel(result)?.let { notify(it) }
        }
        initial = false
    }
    fun change(origin: PodsState, key: String, value: Int, args: JSONObject = JSONObject()) {
        val active = current.value
        if (origin.session != active.session || origin.deviceId != active.deviceId || !active.online) return
        if (key == "ring" && value > 0 && !active.ringReady) return
        // A user may leave before the first start acknowledgement reaches the UI.
        val closing = key == ownedTask && value == 0
        if (!closing && !active.accepts(key, value)) return
        if (key in tasks) {
            if (value > 0 && ownedTask != null) return
            ownedTask = key.takeIf { value > 0 }
        }
        send(args.put("id", active.session).put("op", "change").put("key", key).put("value", value))
    }
    fun closeTask(origin: PodsState, key: String) {
        if (key == ownedTask) change(origin, key, 0)
    }
}
