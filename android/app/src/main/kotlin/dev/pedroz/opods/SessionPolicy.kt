package dev.pedroz.opods

internal object SessionPolicy {
    fun currentSelection(target: String?, selected: String?, preview: Boolean) =
        !preview && !target.isNullOrBlank() && target.equals(selected, true)

    // During a queued handoff the old session may still need to stop a running task.
    fun allowChange(target: String?, selected: String?, key: String, value: Int?) =
        (value == 0 && key in tasks) || currentSelection(target, selected, preview = false)

    fun playing(address: String?, status: String, outputs: Set<String>) =
        status == "connected" && address != null && outputs.any { it.equals(address, true) }
}

/** One foreground visit. Manual selection lasts until the user leaves the lobby. */
internal class LobbySelection(val automatic: Boolean) {
    private var manual: String? = null
    private var attempted: String? = null
    private var initialProbe = automatic

    fun select(address: String) {
        manual = address
        initialProbe = false
        // The explicit tap itself dispatches a connection, even for an offline pair.
        attempted = address
    }

    fun remove(address: String) {
        if (manual.equals(address, true)) manual = null
        if (attempted.equals(address, true)) attempted = null
    }

    fun target(
        saved: Set<String>, connected: Set<String>, outputs: Set<String>,
        profilesReady: Boolean, busy: Boolean,
    ): String? {
        if (profilesReady && connected.none { it.equals(attempted, true) }) attempted = null
        if (saved.isEmpty()) return null
        val probe = initialProbe && saved.size == 1
        initialProbe = false
        if (busy) return null
        val candidates = connected.intersect(saved)
        val target = when {
            manual != null -> candidates.firstOrNull { it.equals(manual, true) }
            !automatic -> null
            // Some phones return an empty A2DP list on launch. A single saved
            // headset can still be probed without guessing between devices.
            probe -> saved.single()
            else -> outputs.intersect(candidates).singleOrNull()
                ?: candidates.singleOrNull()?.takeIf { profilesReady || saved.size == 1 }
        } ?: return null
        if (target.equals(attempted, true)) return null
        attempted = target
        return target
    }
}

internal data class HeadsetRoutes(
    val saved: Set<String>,
    val connected: Set<String>,
    val outputs: Set<String>,
    val complete: Boolean,
    val allowed: Boolean = true,
    val enabled: Boolean = true,
) {
    // Broadcasts can arrive in either order, before profile proxies agree.
    // Only a trusted companion callback can authorize a bounded fallback probe.
    fun afterEvents(arrivals: Set<String>, departures: Set<String>, settled: Boolean, canProbe: Boolean): HeadsetRoutes {
        val visible = connected.filterNotTo(mutableSetOf()) { it.uppercase() in departures }
        val candidates = saved.filter { it.uppercase() in arrivals && it.uppercase() !in departures }
        if (settled && canProbe && enabled && allowed && visible.isEmpty()) {
            candidates.singleOrNull()?.let { visible.add(it) }
        }
        // Some phones never return all profile proxies. Once the old device
        // has left, a single remaining connected pair is enough evidence.
        val soleSurvivor = canProbe && departures.isNotEmpty() && visible.size == 1
        return copy(connected = visible, outputs = outputs.intersect(visible),
            complete = complete || settled && (soleSurvivor || visible.any { it in candidates }))
    }
}

/** Select only among saved headsets. A manual choice survives arrival notifications,
 * profile enumeration and pauses in playback until the route actually changes. */
internal class FollowSelection {
    private var manual: String? = null
    private var pinnedOutput: String? = null
    private var attempted: String? = null

    fun select(address: String, output: String?) {
        manual = address
        pinnedOutput = output
        attempted = address
    }

    fun lost(address: String) {
        if (address.equals(manual, true)) manual = null
        if (address.equals(attempted, true)) attempted = null
    }

    fun retry() { attempted = null }

    fun target(
        routes: HeadsetRoutes, current: String?, selected: String?, viewingOffline: Boolean = false,
    ): String? {
        val connected = routes.saved.intersect(routes.connected)
        val output = routes.outputs.intersect(connected).singleOrNull()
        val active = connected.firstOrNull { it.equals(current, true) }
        if (routes.complete && connected.none { it.equals(attempted, true) }) attempted = null
        manual?.let { pin ->
            val routeChanged = output != null && !output.equals(pinnedOutput, true)
            if (routeChanged || routes.saved.none { it.equals(pin, true) }) {
                manual = null
            } else {
                if (current.equals(pin, true)) return null
                val online = connected.firstOrNull { it.equals(pin, true) }
                if (online != null) return online.takeUnless { it.equals(attempted, true) }
                // Opening an offline device to view history should not immediately
                // send the user back to the pair that was already playing.
                if (viewingOffline && current == null) return null
                manual = null
            }
        }
        val candidate = output ?: active ?: connected.singleOrNull()?.takeIf { routes.complete }
            ?: connected.firstOrNull { routes.complete && it.equals(selected, true) }
        if (candidate == null || candidate.equals(current, true)) return null
        if (candidate.equals(attempted, true)) return null
        return candidate
    }

    fun attempting(address: String) { attempted = address }
}

internal data class FollowRequest(
    val id: Long, val address: String, val previous: String?, val onLaunch: Boolean,
) {
    fun valid(selected: String?, enabled: Boolean, preview: Boolean) =
        !preview && (onLaunch || enabled) && previous.equals(selected, true)
}
