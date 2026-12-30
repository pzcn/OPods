package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject

// An unread ANC mode must never count as ANC off.
private fun playbackProfile(snapshot: JSONObject, anc: Int?): String = when (anc) {
    1 -> "normal"
    in 2..8, 10, in adaptiveLevels -> "anc"
    null -> {
        val bits = snapshot.optJSONArray("capabilities")
        when {
            snapshot.optJSONObject("controls")?.has("anc") == true -> "unknown"
            // Match the engine's core reads. Without catalog modes an ANC query
            // is never sent, even on firmware advertising the generic bit.
            snapshot.opt("hasAncModes") == false -> "normal"
            bits != null && bits.length() > 0 ->
                if ((0 until bits.length()).any { bits.optInt(it) == 8 }) "unknown" else "normal"
            snapshot.optBoolean("controlsReady") && snapshot.has("controls") -> "normal"
            else -> "unknown"
        }
    }
    else -> "unknown"
}

internal data class FullPlayback(val left: Int?, val right: Int?) {
    val minutes = if (left != null && right != null) minOf(left, right) else requireNotNull(left ?: right)
    val subject get() = when {
        left == null -> tr("右耳", "Right")
        right == null -> tr("左耳", "Left")
        else -> tr("双耳", "Both earbuds")
    }
    val summary get() = tr("${subject}满电约 ", "$subject · Full charge ≈ ") + healthDuration(minutes * 60)
}

internal val PodsState.playbackProfile get() = playbackProfile(device, value("anc"))

internal fun PodsState.fullPlayback(profile: String = playbackProfile): FullPlayback? {
    if (!ready || preview) return null
    val estimate = frame.optJSONObject("endurance") ?: return null
    if (profile != "normal" && (profile != "anc" || "anc" !in keys)) return null
    val full = estimate.optJSONObject("fullMinutes")?.optJSONArray(profile) ?: return null
    val left = full.optInt(0).takeIf { it in 75..6000 }
    val right = full.optInt(1).takeIf { it in 75..6000 }
    if (left == null && right == null) return null
    return FullPlayback(left, right)
}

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

internal const val POWER_FRESH_MS = 15 * 60_000L

internal class PowerSession(val address: String, val id: Long) {
    private var previous: PowerState? = null
    private val supplemental = BooleanArray(2)
    private val lastRead = LongArray(2) { -1 }
    private val lastLevel = arrayOfNulls<Int>(2)
    private var sampledAt = 0L
    private val playedMs = LongArray(2)
    private val intervals = arrayOfNulls<Long>(2)
    private val queries = IntArray(2)
    private val pushes = IntArray(2)

    fun sample(
        snapshot: JSONObject, audio: String, elapsed: Long, time: Long,
        reading: JSONObject? = null,
    ): JSONObject? {
        val raw = reading?.optJSONArray("parts") ?: snapshot.optJSONArray("parts") ?: return null
        val controls = snapshot.optJSONObject("controls")
        fun value(key: String) = controls?.optJSONObject(key)?.optInt("value", -1)?.takeIf { it >= 0 }
        val anc = value("anc")
        val parts = List(3) { LivePart.read(raw.optJSONObject(it)) }
        val source = reading?.optString("source")
        val fresh = List(3) { parts[it].percent != null && reading?.optJSONArray("fresh")?.optBoolean(it) == true }
        val target = playbackProfile(snapshot, anc)
        val peers = snapshot.optJSONArray("peers")
        val remote = peers != null && (0 until peers.length()).any {
            val p = peers.optJSONObject(it)
            p != null && p.optBoolean("connected") && !p.optBoolean("local") && p.optBoolean("playing")
        }
        // Onboard playback has no Android audio stream. Only count the state
        // reported by the buds, never a pending switch or the stored filename.
        val onboard = value("offlineZen") == 1
        val playing = audio == "playing" || remote || onboard
        val caps = snapshot.optJSONArray("capabilities")
        val hasWear = caps == null || caps.length() == 0 || (0 until caps.length()).any { caps.optInt(it) == 4 }
        val old = previous
        val active = List(2) {
            val ear = parts[it]
            val paused = audio == "idle" && old?.active?.get(it) == true
            ear.worn || (!hasWear && (playing || paused) && !ear.docked && ear.percent != null)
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
            active, target, mode, anc, value("codec"), value("spatial"), value("game") ?: value("gaming"))
        if (reading == null && old == state) return null
        // Integrate playback between readings, not time since the last poll. Equal
        // readings keep progress within a step. Each ear resyncs independently.
        for (i in 0..1) {
            if (old == null || !active[i] || !old.active[i] || old.levels[i] != state.levels[i] ||
                elapsed < sampledAt || lastRead[i] < 0 || elapsed - lastRead[i] > POWER_FRESH_MS ||
                (fresh[i] && supplemental[i] != (source == "fast"))) {
                playedMs[i] = 0L
            } else if (old.mode == "normal" || old.mode == "anc") {
                playedMs[i] += elapsed - sampledAt
            }
        }
        sampledAt = elapsed
        previous = state
        for (i in 0..1) if (fresh[i]) {
            supplemental[i] = source == "fast"
            if (source == "push") pushes[i]++
            if (source == "query") queries[i]++
            if (lastRead[i] >= 0 && elapsed > lastRead[i]) intervals[i] = elapsed - lastRead[i]
            lastRead[i] = elapsed
            lastLevel[i] = parts[i].percent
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
        .put("sampledAt", sampledAt)
        .put("playedMs", JSONArray(playedMs.toList()))
        .put("levels", JSONArray(lastLevel.toList()))
        .put("mode", previous?.mode)
        .put("target", previous?.target)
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
        if (!minutes.isNull(i) && now - seen.optLong(i) > POWER_FRESH_MS) {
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
