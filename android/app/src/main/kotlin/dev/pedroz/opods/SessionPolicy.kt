package dev.pedroz.opods

internal object SessionPolicy {
    fun currentSelection(target: String?, selected: String?, preview: Boolean) =
        !preview && !target.isNullOrBlank() && target.equals(selected, true)

    // During a queued handoff the old session may still need to stop a running task.
    fun allowChange(target: String?, selected: String?, key: String, value: Int?) =
        (value == 0 && key in tasks) || currentSelection(target, selected, preview = false)

    fun allowAuto(target: String, selected: String?, enabled: Boolean, busy: Boolean,
                  onLaunch: Boolean = false) =
        (onLaunch || enabled) && !busy && currentSelection(target, selected, preview = false)

    fun playing(address: String?, status: String, outputs: Set<String>) =
        status == "connected" && address != null && outputs.any { it.equals(address, true) }
}

/** Only real wear reports can renew the evidence for starting a local finder tone. */
internal class WearReports {
    private val seen = LongArray(2) { -1L }

    fun record(mask: Int, receivedAt: Long) {
        for (i in seen.indices) {
            if (mask and (1 shl i) != 0) seen[i] = receivedAt
        }
    }

    fun fresh(side: String, now: Long): Boolean {
        val timestamp = when (side) {
            "left" -> seen[0]
            "right" -> seen[1]
            else -> return false
        }
        return timestamp >= 0L && now - timestamp in 0L until 30_000L
    }

    fun reset() = seen.fill(-1L)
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
