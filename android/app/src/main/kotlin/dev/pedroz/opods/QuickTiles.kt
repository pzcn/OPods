package dev.pedroz.opods

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.json.JSONObject

// Keep NoiseTile's original component name for users who already pinned it.
internal class NoiseTile : EarbudTile("anc")
internal class LatencyTile : EarbudTile("game")
internal class SpatialTile : EarbudTile("spatial")
internal class WindTile : EarbudTile("wind")

// Bind the click to the control, source and target displayed before the user
// unlocked the phone. The same action may exist on a different pair of buds.
internal data class TileReading(
    val id: String,
    val session: Long,
    val title: String,
    val detail: String,
    val state: Int,
    private val action: QuickAction?,
) {
    // Older Android releases show one line. Keep binary controls identifiable.
    val compactTitle get() = if (state == Tile.STATE_ACTIVE &&
        (action?.key == "anc" || action?.key == "spatial")) detail else title

    fun isPending(snapshot: JSONObject): Boolean =
        action?.key?.let { it in QuickActions.pendingKeys(snapshot) } == true

    fun command(currentSession: Long, connected: Boolean, snapshot: JSONObject): JSONObject? {
        if (action == null || !connected || session != currentSession) return null
        return QuickActions.command(snapshot, listOf(id), action.token)
    }

    companion object {
        fun read(id: String, session: Long, connected: Boolean, actions: Map<String, QuickAction>): TileReading {
            val title = when (id) {
                "anc" -> tr("降噪控制", "Noise control")
                "game" -> tr("低延迟", "Low latency")
                "spatial" -> tr("空间音频", "Spatial audio")
                "wind" -> tr("抗风噪", "Wind reduction")
                else -> error("Unknown tile $id")
            }
            val candidate = if (connected) actions[id] else null
            val noise = if (id == "anc") candidate?.source?.let(CardLogic::noise) else null
            val action = candidate?.takeIf { id != "anc" || noise != null }
            val value = action?.source
            val off = if (id == "anc") 1 else 0
            val state = when (value) {
                null -> Tile.STATE_UNAVAILABLE
                off -> Tile.STATE_INACTIVE
                else -> Tile.STATE_ACTIVE
            }
            val detail = when {
                !connected -> tr("未连接", "Disconnected")
                value == null -> tr("不可用", "Unavailable")
                state == Tile.STATE_INACTIVE -> tr("已关闭", "Off")
                noise != null -> noise
                action.key == "spatial" -> if (value == 2) tr("头部追踪", "Head tracking") else tr("固定声场", "Fixed audio")
                else -> tr("已开启", "On")
            }
            return TileReading(id, session, title, detail, state, action)
        }
    }
}

internal abstract class EarbudTile(private val id: String) : TileService() {
    companion object {
        // TileService callbacks and the live snapshot both run on the main thread.
        private val listening = mutableSetOf<EarbudTile>()

        fun refreshAll(available: Map<String, QuickAction>? = null) {
            if (listening.isEmpty()) return
            val connected = Live.status == "connected"
            val actions = available ?: if (connected) QuickActions.available(Live.snapshot) else emptyMap()
            for (tile in listening) tile.show(TileReading.read(tile.id, Live.session, connected, actions))
        }
    }

    private var shown: TileReading? = null

    override fun onStartListening() {
        listening += this
        refreshAll()
    }

    override fun onStopListening() {
        listening -= this
        shown = null
    }

    override fun onDestroy() {
        listening -= this
        super.onDestroy()
    }

    private fun show(reading: TileReading) {
        if (reading == shown) return
        val tile = qsTile ?: return
        tile.state = reading.state
        if (Build.VERSION.SDK_INT >= 29) {
            tile.label = reading.title
            tile.subtitle = reading.detail
        } else {
            tile.label = reading.compactTitle
        }
        if (Build.VERSION.SDK_INT >= 30) {
            tile.contentDescription = reading.title
            tile.stateDescription = reading.detail
        } else {
            tile.contentDescription = reading.title + " · " + reading.detail
        }
        tile.updateTile()
        shown = reading
    }

    override fun onClick() {
        val reading = shown ?: return
        if (reading.session != Live.session || Live.status != "connected") return refreshAll()
        if (reading.state == Tile.STATE_UNAVAILABLE || reading.isPending(Live.snapshot)) return
        val apply = Runnable {
            val command = reading.command(Live.session, Live.status == "connected", Live.snapshot)
            if (command == null) refreshAll() else Live.service?.command(command)
        }
        if (isLocked) unlockAndRun(apply) else apply.run()
    }
}
