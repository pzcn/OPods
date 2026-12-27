package dev.pedroz.opods

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

object DeviceStore {
    internal const val KEY_DEVICES = "savedDevices"
    internal const val KEY_SELECTED = "selectedDevice"
    internal const val KEY_DASHBOARDS = "dashboards"

    private fun decodeDevices(raw: String) = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }

    fun savedDevices(c: Context): JSONArray =
        c.prefs().getString(KEY_DEVICES, null)?.let(::decodeDevices) ?: JSONArray()

    // Selection guards run on every command and on Bluetooth callbacks. Retain
    // only immutable lookup values, never the JSONArray edited by the writers.
    private data class Entry(val address: String, val casePercent: Int?)
    private data class DeviceIndex(val raw: String, val entries: List<Entry>)
    @Volatile private var index: DeviceIndex? = null

    private fun entries(c: Context): List<Entry> {
        val raw = c.prefs().getString(KEY_DEVICES, null) ?: return emptyList()
        index?.let { if (it.raw == raw) return it.entries }
        val list = decodeDevices(raw)
        val entries = buildList {
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val address = item.str("address").takeIf { it.isNotBlank() } ?: continue
                add(Entry(address, item.optInt("lastCasePercent", -1).takeIf { it in 1..100 }))
            }
        }
        index = DeviceIndex(raw, entries)
        return entries
    }

    fun hasDevice(c: Context, address: String) = entries(c).any { it.address.equals(address, true) }

    fun selectedAddress(c: Context): String? {
        val list = entries(c)
        val selected = c.prefs().getString(KEY_SELECTED, null)
        return (list.firstOrNull { it.address.equals(selected, true) } ?: list.firstOrNull())?.address
    }

    // Callers preparing a backup or a new environment may supply an uncommitted list.
    fun selectedAddress(c: Context, list: JSONArray): String? {
        val selected = c.prefs().getString(KEY_SELECTED, null)
        var fallback: String? = null
        for (i in 0 until list.length()) {
            val address = list.optJSONObject(i)?.str("address")?.takeIf { it.isNotBlank() } ?: continue
            if (address.equals(selected, true)) return address
            if (fallback == null) fallback = address
        }
        return fallback
    }

    fun setSelectedAddress(c: Context, address: String?) {
        val editor = c.prefs().edit()
        if (address.isNullOrBlank()) editor.remove(KEY_SELECTED) else editor.putString(KEY_SELECTED, address)
        editor.apply()
    }

    fun upsertDevice(c: Context, address: String, name: String) {
        val list = savedDevices(c)
        val existing = list.objects().firstOrNull { it.str("address").equals(address, true) }
        if (existing == null) {
            list.put(json("address" to address, "name" to name))
        } else if (name.isNotBlank() && existing.str("product").isBlank()) {
            existing.put("name", name)
        }
        val editor = c.prefs().edit().putString(KEY_DEVICES, list.toString())
        if (c.prefs().getString(KEY_SELECTED, null).isNullOrBlank()) {
            editor.putString(KEY_SELECTED, address)
        }
        editor.apply()
    }

    internal fun syncDevice(c: Context, address: String, info: SavedDeviceInfo): JSONObject? {
        val devices = savedDevices(c)
        val updated = info.update(devices, address) ?: return null
        c.prefs().edit().putString(KEY_DEVICES, devices.toString()).apply()
        return updated
    }

    fun lastCaseBattery(c: Context, address: String): Int? =
        entries(c).firstOrNull { it.address.equals(address, true) }?.casePercent

    fun removeDevice(c: Context, address: String) {
        index = null
        val list = savedDevices(c)
        val next = JSONArray()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            if (!item.optString("address").equals(address, ignoreCase = true)) {
                next.put(item)
            }
        }
        val dashboards = dashboards(c)
        dashboards.remove(address)
        Diagnostics.clear(c, address)
        AudioPreferenceStore.clear(c, address)
        PowerLog.remove(c, address)
        PostureLog.remove(c, address)
        val editor = c.prefs().edit()
            .remove(FeatureDiscovery.storageKey(address))
            .putString(KEY_DEVICES, next.toString())
            .putString(KEY_DASHBOARDS, dashboards.toString())
        val current = c.prefs().getString(KEY_SELECTED, null)
        if (current.equals(address, ignoreCase = true)) {
            val fallback = if (next.length() > 0) next.optJSONObject(0)?.optString("address") else null
            if (fallback.isNullOrBlank()) editor.remove(KEY_SELECTED) else editor.putString(KEY_SELECTED, fallback)
        }
        editor.apply()
    }

    fun dashboards(c: Context): JSONObject {
        val raw = c.prefs().getString(KEY_DASHBOARDS, null)
        val out = if (raw != null) runCatching { JSONObject(raw) }.getOrElse { JSONObject() } else JSONObject()
        // Migrate legacy global dashboard layout once if present and no default exists.
        if (!out.has("default")) {
            c.prefs().getString("dashboard", null)?.let { legacy ->
                runCatching { out.put("default", JSONArray(legacy)) }
            }
        }
        return out
    }

    // Null follows device capabilities on future connections. An empty array hides all cards.
    fun saveDashboard(c: Context, deviceId: String, cards: JSONArray?) {
        val key = deviceId.ifBlank { "default" }
        val all = dashboards(c)
        if (cards == null) all.remove(key) else all.put(key, cards)
        c.prefs().edit().putString(KEY_DASHBOARDS, all.toString()).apply()
    }
}

object CompanionBridge {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 31

    private fun manager(c: Context): CompanionDeviceManager? =
        c.getSystemService(CompanionDeviceManager::class.java)

    @Suppress("DEPRECATION")
    fun associatedAddresses(c: Context): Set<String> {
        if (Build.VERSION.SDK_INT < 31) return emptySet()
        val cdm = manager(c) ?: return emptySet()
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                cdm.myAssociations.mapNotNull { it.deviceMacAddress?.toString()?.uppercase() }.toSet()
            } else {
                cdm.associations.map { it.uppercase() }.toSet()
            }
        }.getOrElse { emptySet() }
    }

    // Only the result of our latest registration attempt is observable.
    private val registration = mutableMapOf<String, Boolean>()
    fun registered(mac: String) = registration[mac.uppercase()]

    private fun observe(mac: String, start: () -> Unit) {
        registration[mac] = runCatching(start).isSuccess
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun syncPresence(c: Context) {
        if (Build.VERSION.SDK_INT < 31) return
        val cdm = manager(c) ?: return
        registration.clear()
        val enabled = c.prefs().getBoolean("autoConnect", true)
        runCatching {
            if (Build.VERSION.SDK_INT >= 36) {
                for (info in cdm.myAssociations) {
                    val mac = info.deviceMacAddress?.toString()?.uppercase() ?: continue
                    val req = ObservingDevicePresenceRequest.Builder()
                        .setAssociationId(info.id)
                        .build()
                    if (enabled && DeviceStore.hasDevice(c, mac)) {
                        observe(mac) { cdm.startObservingDevicePresence(req) }
                    } else {
                        runCatching { cdm.stopObservingDevicePresence(req) }
                    }
                }
            } else if (Build.VERSION.SDK_INT >= 33) {
                for (info in cdm.myAssociations) {
                    val mac = info.deviceMacAddress?.toString()?.uppercase() ?: continue
                    if (enabled && DeviceStore.hasDevice(c, mac)) {
                        observe(mac) { cdm.startObservingDevicePresence(mac) }
                    } else {
                        runCatching { cdm.stopObservingDevicePresence(mac) }
                    }
                }
            } else {
                for (mac in cdm.associations) {
                    val norm = mac.uppercase()
                    if (enabled && DeviceStore.hasDevice(c, norm)) {
                        observe(norm) { cdm.startObservingDevicePresence(norm) }
                    } else {
                        runCatching { cdm.stopObservingDevicePresence(norm) }
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun associate(
        activity: Activity,
        address: String,
        requestCode: Int,
        onDone: (Boolean) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < 31) {
            onDone(false)
            return
        }
        val cdm = manager(activity)
        if (cdm == null) {
            onDone(false)
            return
        }
        if (associatedAddresses(activity).contains(address.uppercase())) {
            syncPresence(activity)
            onDone(true)
            return
        }
        val filter = BluetoothDeviceFilter.Builder().setAddress(address).build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(true)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                cdm.associate(
                    request,
                    activity.mainExecutor,
                    object : CompanionDeviceManager.Callback() {
                        override fun onAssociationPending(intentSender: IntentSender) {
                            runCatching {
                                activity.startIntentSenderForResult(intentSender, requestCode, null, 0, 0, 0)
                            }.onFailure { onDone(false) }
                        }

                        override fun onAssociationCreated(associationInfo: AssociationInfo) {
                            syncPresence(activity)
                            onDone(true)
                        }

                        override fun onFailure(error: CharSequence?) {
                            onDone(false)
                        }
                    },
                )
            } else {
                cdm.associate(
                    request,
                    object : CompanionDeviceManager.Callback() {
                        override fun onDeviceFound(chooserLauncher: IntentSender) {
                            runCatching {
                                activity.startIntentSenderForResult(chooserLauncher, requestCode, null, 0, 0, 0)
                            }.onFailure { onDone(false) }
                        }

                        override fun onFailure(error: CharSequence?) {
                            onDone(false)
                        }
                    },
                    null,
                )
            }
        }.onFailure { onDone(false) }
    }

    @Suppress("DEPRECATION")
    fun disassociate(c: Context, address: String) {
        if (Build.VERSION.SDK_INT < 31) return
        val cdm = manager(c) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                val match = cdm.myAssociations.firstOrNull {
                    it.deviceMacAddress?.toString()?.equals(address, ignoreCase = true) == true
                } ?: return
                if (Build.VERSION.SDK_INT >= 36) {
                    val req = ObservingDevicePresenceRequest.Builder().setAssociationId(match.id).build()
                    runCatching { cdm.stopObservingDevicePresence(req) }
                } else {
                    match.deviceMacAddress?.toString()?.let { mac ->
                        runCatching { cdm.stopObservingDevicePresence(mac) }
                    }
                }
                cdm.disassociate(match.id)
            } else {
                val match = cdm.associations.firstOrNull { it.equals(address, ignoreCase = true) } ?: return
                runCatching { cdm.stopObservingDevicePresence(match) }
                cdm.disassociate(match)
            }
        }
    }
}

@TargetApi(31)
class OPodsCompanionService : CompanionDeviceService() {
    @TargetApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        if (Build.VERSION.SDK_INT < 36) return
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: return
        val mac = runCatching {
            cdm.myAssociations.firstOrNull { it.id == event.associationId }
                ?.deviceMacAddress?.toString()?.uppercase()
        }.getOrNull() ?: return
        when (event.event) {
            DevicePresenceEvent.EVENT_BT_CONNECTED -> handleAppeared(mac)
            DevicePresenceEvent.EVENT_BT_DISCONNECTED -> handleDisappeared(mac)
        }
    }

    @TargetApi(33)
    @Suppress("DEPRECATION")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT >= 36) return
        val mac = associationInfo.deviceMacAddress?.toString()?.uppercase() ?: return
        handleAppeared(mac)
    }

    @TargetApi(33)
    @Suppress("DEPRECATION")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT >= 36) return
        val mac = associationInfo.deviceMacAddress?.toString()?.uppercase() ?: return
        handleDisappeared(mac)
    }

    @Suppress("DEPRECATION")
    override fun onDeviceAppeared(address: String) {
        if (Build.VERSION.SDK_INT >= 33) return
        handleAppeared(address.uppercase())
    }

    @Suppress("DEPRECATION")
    override fun onDeviceDisappeared(address: String) {
        if (Build.VERSION.SDK_INT >= 33) return
        handleDisappeared(address.uppercase())
    }

    private fun handleAppeared(mac: String) {
        if (!canAutoConnect(mac)) {
            val reason = when {
                !prefs().getBoolean("autoConnect", true) -> "disabled"
                !DeviceStore.selectedAddress(this).equals(mac, true) -> "other"
                Live.preview -> "preview"
                !btGranted() -> "permission"
                else -> "busy"
            }
            Diagnostics.record(this, mac, reason, wake = true, error = reason == "permission")
            return
        }
        Diagnostics.record(this, mac, "requested", wake = true)
        runCatching {
            startForegroundService(
                Intent(this, MonitorService::class.java)
                    .putExtra("address", mac)
                    .putExtra("silent", true)
                    .putExtra("presence", true),
            ) ?: error("Service unavailable")
        }.onFailure {
            Diagnostics.record(this, mac, "startFailed", error = true)
        }
    }

    private fun handleDisappeared(mac: String) {
        if (Live.service != null && Live.address.equals(mac, ignoreCase = true)) {
            Live.service?.end("idle")
        }
    }
}
