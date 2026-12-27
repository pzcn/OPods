package dev.pedroz.opods

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Acknowledgement belongs to the reporting earbuds, even after switching devices. */
class CleaningReceipt : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val address = intent.getStringExtra("address")?.takeIf { it.isNotBlank() } ?: return
        context.prefs().edit().putLong("clean.done.$address", System.currentTimeMillis()).apply()
        context.getSystemService(NotificationManager::class.java)?.cancel(address, Cards.CLEANING)
    }

    internal companion object {
        private const val DAY = 86_400_000L
        fun due(context: Context, address: String, now: Long): Boolean {
            val prefs = context.prefs()
            // Duplicate events within the day must not keep waking the phone.
            return now - prefs.getLong("clean.done.$address", 0) !in 0 until 14 * DAY &&
                now - prefs.getLong("clean.shown.$address", 0) !in 0 until DAY
        }
        fun shown(context: Context, address: String, now: Long) {
            context.prefs().edit().putLong("clean.shown.$address", now).apply()
        }
    }
}
