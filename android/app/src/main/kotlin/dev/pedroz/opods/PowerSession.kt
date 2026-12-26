package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject

// State boundaries preserve elapsed playing time without treating a switch,
// audio callback or notification redraw as another battery measurement.
private data class PowerState(
    val levels: List<Int?>,
    val charging: List<Boolean>,
    val wear: List<Int?>,
    val active: List<Boolean>,
    val target: String,
    val mode: String,
    val anc: Int?,
    val codec: Int?,
    val spatial: Int?,
    val game: Int?,
)

internal class PowerSession(val address: String, val id: Long) {
    private var previous: PowerState? = null
    private val supplemental = BooleanArray(2)
    private val lastRead = LongArray(2) { -1 }
    private val intervals = arrayOfNulls<Long>(2)
    private val queries = IntArray(2)
    private val pushes = IntArray(2)

    fun sample(
        snapshot: JSONObject, audio: String, elapsed: Long, time: Long,
        reading: JSONObject? = null,
    ): JSONObject? {
        val context = LiveReadings.read(snapshot)
        val raw = reading?.optJSONArray("parts") ?: snapshot.optJSONArray("parts") ?: return null
        val parts = List(3) { LivePart.read(raw.optJSONObject(it)) }
        val source = reading?.optString("source")
        val fresh = List(3) { parts[it].percent != null && reading?.optJSONArray("fresh")?.optBoolean(it) == true }
        val caps = snapshot.optJSONArray("capabilities")
        fun supported(bit: Int) = caps == null || caps.length() == 0 ||
            (0 until caps.length()).any { caps.optInt(it) == bit }
        val target = when (context.anc) {
            1 -> "normal"
            in 2..8, 10 -> "anc"
            null -> if (supported(8)) "unknown" else "normal"
            else -> "unknown"
        }
        val peers = snapshot.optJSONArray("peers")
        val remote = peers != null && (0 until peers.length()).any {
            val p = peers.optJSONObject(it)
            p != null && p.optBoolean("connected") && !p.optBoolean("local") && p.optBoolean("playing")
        }
        // Onboard playback has no Android audio stream. Only count the state
        // reported by the buds, never a pending switch or the stored filename.
        val onboard = snapshot.optJSONObject("controls")?.optJSONObject("offlineZen")?.number("value") == 1
        val playing = audio == "playing" || remote || onboard
        val active = List(2) {
            val ear = parts[it]
            ear.worn || (!supported(4) && playing && !ear.docked && ear.percent != null)
        }
        val mode = when {
            audio == "end" -> "end"
            !active.contains(true) -> "unknown"
            audio == "call" -> "call"
            playing -> target
            audio == "idle" -> "idle"
            else -> "unknown"
        }
        val state = PowerState(parts.map { it.percent }, parts.map { it.charging }, parts.map { it.wear },
            active, target, mode, context.anc, context.codec, context.spatial, context.game)
        if (reading == null && previous == state) return null
        previous = state
        for (i in 0..1) if (fresh[i]) {
            supplemental[i] = source == "fast"
            if (source == "push") pushes[i]++
            if (source == "query") queries[i]++
            if (lastRead[i] >= 0 && elapsed > lastRead[i]) intervals[i] = elapsed - lastRead[i]
            lastRead[i] = elapsed
        }
        return JSONObject()
            .put("time", time).put("elapsed", elapsed).put("session", id)
            .put("mode", mode).put("target", target).put("source", source)
            .put("levels", JSONArray(state.levels)).put("charging", JSONArray(state.charging))
            .put("active", JSONArray(active)).put("wear", JSONArray(state.wear))
            .put("fresh", JSONArray(fresh)).put("supplemental", JSONArray(supplemental.toList()))
            .put("anc", state.anc).put("codec", state.codec).put("spatial", state.spatial).put("game", state.game)
    }

    // Freeze diagnostics before handing a sample to the database thread.
    fun diagnostics() = JSONObject()
        .put("lastRead", JSONArray(lastRead.toList()))
        .put("intervals", JSONArray(intervals.toList()))
        .put("queries", JSONArray(queries.toList()))
        .put("pushes", JSONArray(pushes.toList()))
}

// A service can remain connected after reports stop. Invalidate each ear
// independently, without requesting data or recording an artificial sample.
internal fun expireMinutes(estimate: JSONObject?, now: Long): Boolean {
    val minutes = estimate?.optJSONArray("minutes") ?: return false
    val seen = estimate.optJSONObject("diagnostics")?.optJSONArray("lastRead") ?: return false
    var changed = false
    for (i in 0..1) {
        if (!minutes.isNull(i) && now - seen.optLong(i) > 15 * 60_000L) {
            minutes.put(i, JSONObject.NULL)
            changed = true
        }
    }
    return changed
}

internal fun modelInput(sample: JSONObject): JSONObject {
    fun ears(key: String): JSONArray {
        val all = sample.getJSONArray(key)
        return JSONArray().put(all.opt(0) ?: JSONObject.NULL).put(all.opt(1) ?: JSONObject.NULL)
    }
    return JSONObject().put("t", sample.getLong("elapsed")).put("session", sample.getLong("session"))
        .put("mode", sample.getString("mode")).put("target", sample.getString("target"))
        .put("levels", ears("levels")).put("fresh", ears("fresh"))
        .put("active", sample.getJSONArray("active")).put("supplemental", sample.getJSONArray("supplemental"))
}
