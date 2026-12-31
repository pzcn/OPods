package dev.pedroz.opods

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONArray
import org.json.JSONObject

/** Pure preference edits keep the latest device, permission and artwork snapshots. */
internal fun Context.updatedSettings(previous: JSONObject, method: String): JSONObject? {
    if (!previous.has("savedDevices")) return null
    val changes = JSONObject()
    when (method) {
        "theme" -> appendAppearance(changes)
        "playbackEffect" -> appendPlayback(changes)
        "notification" -> appendNotifications(changes)
        "dashboard" -> changes.put("dashboards", DeviceStore.dashboards(this))
        "fastPair" -> changes.put("fast", prefs().getBoolean("fast", false))
        "featureUnlockDisclaimer" -> changes.put(FEATURE_UNLOCK_ACCEPTED, prefs().getBoolean(FEATURE_UNLOCK_ACCEPTED, false))
        else -> return null
    }
    val updated = previous.merged(changes)
    // Shortcuts are one-shot events sent by status, never replay them on a preference edit.
    updated.remove("shortcut")
    if (method == "notification") LivePromotion.refresh(updated, updated.number("channelImportance"))
    return updated
}

internal fun Context.appendAppearance(out: JSONObject) {
    val p = prefs()
    out.put("theme", p.getString("theme", "system"))
    out.put("colorStyle", p.getString("colorStyle", "vivid"))
    out.put("seedColor", p.getInt("seedColor", DEFAULT_SEED_COLOR.toInt()).toLong() and 0xFFFFFFFFL)
    out.put("dynamic", p.getBoolean("dynamic", false))
    out.put("pureBlack", p.getBoolean("pureBlack", false))
    out.put("uiStyle", p.getString("uiStyle", "miuix"))
    val scale = if (p.getBoolean("textScaleEnabled", true)) p.getFloat("textScale", 1f) else 1f
    out.put("textScale", scale.toDouble())
    for (key in listOf("floatingBar", "filledIcons", "haptics")) out.put(key, p.getBoolean(key, true))
    out.put("customColors", JSONArray(p.getString("customColors", "[]") ?: "[]"))
    out.put("liquidGlass", p.getString("liquidGlass", "ultra"))
}

internal fun Context.appendPlayback(out: JSONObject) {
    val p = prefs()
    val allowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    out.put("mistStyle", MistStyle.from(p.getInt("mistStyle", 0)).id)
    for (key in MistStyle.tuningKeys) {
        out.put(key, p.getInt(key, MistTuning.DEFAULT).coerceIn(MistTuning.steps))
    }
    out.put("audioAllowed", allowed)
    out.put("playbackEffects", p.getBoolean("playbackEffects", true))
    out.put("musicReactive", p.getBoolean("musicReactive", false) && allowed)
}

internal fun Context.appendNotifications(out: JSONObject) {
    val notif = Cards.config(this)
    out.put("low", notif.lowAlert)
    out.put("live", prefs().getBoolean("live", false))
    out.put("liveOptions", LiveOptions.read(this).toJson())
    out.put("notifTitleAnc", notif.titleAnc)
    out.put("notifBuds", notif.showBuds)
    out.put("notifCase", notif.showCase)
    out.put("notifWear", notif.showWear)
    out.put("notifAnc", notif.showAnc)
    out.put("notifCodec", notif.showCodec)
    out.put("notifProgress", notif.showProgress)
    out.put("notifActions", JSONArray(notif.actions))
    out.put("lowThreshold", notif.lowThreshold)
    out.put("fallAlert", notif.fallAlert)
    out.put("postureAlert", notif.postureAlert)
}
