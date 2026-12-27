@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package dev.pedroz.opods

import android.app.PendingIntent
import android.app.slice.Slice
import android.app.slice.SliceProvider
import android.app.slice.SliceSpec
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import androidx.annotation.RequiresApi
import androidx.core.graphics.drawable.toBitmap
import java.util.UUID
import org.json.JSONObject

/** AOSP reads METADATA_ENHANCED_SETTINGS_UI_URI as a list of navigation preferences. */
internal object BluetoothPanel {
    private const val BASE = "content://${BuildConfig.APPLICATION_ID}.earbudsettings/"
    const val OPEN = "${BuildConfig.APPLICATION_ID}.action.EARBUD_SETTINGS"
    private val token = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val shortcuts = listOf(
        "anc" to R.drawable.ic_tile_noise,
        "game" to R.drawable.ic_tile_latency,
        "spatial" to R.drawable.ic_tile_spatial,
    )

    fun owns(uri: String) = uri.startsWith(BASE) && token.matches(uri.substring(BASE.length))

    // The URI is stable across reconnects, private to this installation, and contains no MAC.
    fun uri(context: Context, address: String): String {
        val prefs = context.getSharedPreferences("privileges", Context.MODE_PRIVATE)
        val seed = prefs.getString("panelSeed", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("panelSeed", it).apply()
        }
        return BASE + UUID.nameUUIDFromBytes("$seed/${address.uppercase()}".toByteArray())
    }

    data class Row(val id: String, val title: String, val summary: String, val icon: Int)
    data class Panel(val uri: String, val address: String, val session: Long, val rows: List<Row>) {
        // Settings may hold a PendingIntent long after a different pair has connected.
        fun route(id: String) = "$uri/$session/$id"
        fun resolve(value: String) = rows.firstOrNull { route(it.id) == value }?.id

        fun open(context: Context, id: String): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).setAction(OPEN)
                .setData(Uri.parse(route(id)))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }
    }

    fun rows(snapshot: JSONObject): List<Row> {
        if (!snapshot.optBoolean("ready") || !snapshot.optBoolean("verified") ||
            !snapshot.optBoolean("controlsReady")) return emptyList()
        val actions = QuickActions.available(snapshot)
        return buildList {
            add(Row("control", tr("耳机控制", "Earbud controls"), "OPods", R.drawable.ic_dash_sliders))
            for ((id, icon) in shortcuts) {
                val action = actions[id] ?: continue
                val tile = TileReading.read(id, 0, true, actions)
                add(Row(id, tile.title, if (action.pending) action.label else tile.detail, icon))
                if (size == 3) break
            }
        }
    }

    // Live is main-thread only. The Binder thread reads a single immutable snapshot.
    @Volatile private var active: Panel? = null
    @Volatile private var inlineSession: Long? = null

    // Only a bound Settings service observes these changes. Some controls (wind
    // reduction, Hi-Res) have no corresponding row in the fallback slice.
    var nativeObserver: (() -> Unit)? = null
    fun notifyNativeChange() { nativeObserver?.invoke() }

    fun showInline(context: Context, session: Long?) {
        if (inlineSession == session) return
        inlineSession = session
        active?.let { notifySlice(context, it.uri) }
    }

    private fun notifySlice(context: Context, uri: String) {
        try {
            context.contentResolver.notifyChange(Uri.parse(uri), null, 0)
        } catch (_: SecurityException) {
            // A restricted Settings host can still rebind when the page opens.
        }
    }

    fun publish(context: Context, confirmed: String?) {
        val old = active
        val address = Live.address
        val next = if (confirmed != null && address != null && Live.status == "connected" &&
            Live.session != 0L && context.btGranted() && address.equals(DeviceStore.selectedAddress(context), true) &&
            confirmed == uri(context, address)) {
            val rows = rows(Live.snapshot)
            if (rows.isEmpty()) null else Panel(confirmed, address, Live.session, rows)
        } else null
        if (old != next) {
            active = next
            for (value in setOfNotNull(old?.uri, next?.uri)) notifySlice(context, value)
        }
        notifyNativeChange()
    }

    fun current(uri: Uri): Panel? = active?.takeIf { it.uri == uri.toString() && it.session != inlineSession }

    fun forDevice(address: String, session: Long): Panel? =
        active?.takeIf { it.session == session && it.address.equals(address, true) }

    fun readRoute(route: String?): String? = route?.takeIf { active?.resolve(it) != null }

    fun destination(route: String, current: PodsState): String? {
        if (!route.startsWith(BASE)) return route
        val panel = active ?: return null
        if (current.preview || !current.ready || !current.online || current.session != panel.session ||
            !current.address.equals(panel.address, true)) return null
        return panel.resolve(route)
    }
}

/** Framework slices are consumed by Settings even on releases where the API is deprecated. */
@RequiresApi(33)
class BluetoothPanelProvider : SliceProvider("android.permission.BLUETOOTH_PRIVILEGED") {
    override fun onCreate() = true

    override fun onBindSlice(sliceUri: Uri, supportedSpecs: Set<SliceSpec>): Slice? {
        if (!BluetoothPanel.owns(sliceUri.toString())) return null
        return build(requireNotNull(context), sliceUri, BluetoothPanel.current(sliceUri))
    }

    internal fun build(context: Context, uri: Uri, panel: BluetoothPanel.Panel?): Slice {
        val list = Slice.Builder(uri, SliceSpec("androidx.slice.LIST", 1))
        list.addLong(-1L, Slice.SUBTYPE_MILLIS, listOf(Slice.HINT_TTL))
        if (panel == null || panel.uri != uri.toString()) return list.build()
        for (item in panel.rows) {
            val open = panel.open(context, item.id)
            val row = Slice.Builder(list).addHints(listOf(Slice.HINT_LIST_ITEM))
                .addText(item.title, null, listOf(Slice.HINT_TITLE))
                .addText(item.summary, null, emptyList())
            // Settings loads this icon as-is, without tinting it to match its day/night palette.
            val icon = requireNotNull(context.getDrawable(item.icon)).mutate()
            icon.setTint(context.getColor(R.color.widget_ink))
            val action = Slice.Builder(row).addHints(listOf(Slice.HINT_SHORTCUT, Slice.HINT_TITLE))
                .addIcon(Icon.createWithBitmap(icon.toBitmap()), null, emptyList())
                .addText(item.title, null, listOf(Slice.HINT_TITLE))
            row.addAction(open, action.build(), null)
            list.addSubSlice(row.build(), null)
        }
        return list.build()
    }
}
