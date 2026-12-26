package dev.pedroz.opods

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import org.json.JSONObject

// Keep only the most recent event and failure per saved headset, on device.
internal object Diagnostics {
    private fun key(mac: String) = "presence." + mac.uppercase()

    private fun read(c: Context, mac: String): JSONObject =
        JSONObject(c.prefs().getString(key(mac), "{}") ?: "{}")

    fun clear(c: Context, mac: String) = c.prefs().edit().remove(key(mac)).apply()

    fun record(c: Context, mac: String, state: String, wake: Boolean = false, error: Boolean = false) {
        if (!DeviceStore.hasDevice(c, mac)) return
        val entry = read(c, mac)
        val now = System.currentTimeMillis()
        if (wake) entry.put("wake", now)
        if (error) entry.put("failure", state).put("failedAt", now)
        entry.put("state", state).put("updated", now)
        c.prefs().edit().putString(key(mac), entry.toString()).apply()
    }

    fun append(c: Context, out: JSONObject, nm: NotificationManager) {
        val manager = c.getSystemService(ActivityManager::class.java)
        if (Build.VERSION.SDK_INT >= 28 && manager != null)
            out.put("restricted", manager.isBackgroundRestricted)
        c.getSystemService(PowerManager::class.java)?.let {
            out.put("batteryExempt", it.isIgnoringBatteryOptimizations(c.packageName))
        }
        val importance = nm.getNotificationChannel(Cards.MAIN)?.importance
        out.put("channelImportance", importance)
        out.put("channelBlocked", importance == NotificationManager.IMPORTANCE_NONE)
        LivePromotion.refresh(out, importance)
        out.str("selectedDevice").takeIf { it.isNotBlank() }?.let {
            out.put("presence", read(c, it))
            out.put("registered", CompanionBridge.registered(it))
        }
    }
}
