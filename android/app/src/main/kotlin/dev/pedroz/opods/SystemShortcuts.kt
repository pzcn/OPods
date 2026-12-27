package dev.pedroz.opods

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.service.quicksettings.TileService
import android.util.Log
import java.util.concurrent.Executors

/** System entry points only navigate. Writes always go through the live controls. */
internal object SystemShortcuts {
    const val OPEN = "dev.pedroz.opods.action.SHORTCUT"
    private data class Entry(val id: String, val zh: String, val en: String, val icon: Int)
    private val entries = listOf(
        Entry("devices", "我的耳机", "My earbuds", R.drawable.ic_shortcut_buds),
        Entry("anc", "降噪控制", "Noise control", R.drawable.ic_shortcut_noise),
        Entry("find", "查找耳机", "Find earbuds", R.drawable.ic_shortcut_find),
    )

    fun destination(action: String?, id: String?, tile: String?): String? = when (action) {
        OPEN -> entries.firstOrNull { it.id == id }?.id
        TileService.ACTION_QS_TILE_PREFERENCES -> when (tile) {
            NoiseTile::class.java.name -> "anc"
            LatencyTile::class.java.name -> "game"
            SpatialTile::class.java.name -> "spatial"
            WindTile::class.java.name -> "wind"
            else -> "devices" // Some launchers omit the tile component.
        }
        else -> null
    }

    @Suppress("DEPRECATION")
    fun read(intent: Intent): String? {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        if (intent.action == BluetoothPanel.OPEN) return BluetoothPanel.readRoute(intent.dataString)
        if (intent.action != OPEN && intent.action != TileService.ACTION_QS_TILE_PREFERENCES) return null
        return runCatching {
            val component = intent.getParcelableExtra<ComponentName>(Intent.EXTRA_COMPONENT_NAME)
            destination(intent.action, intent.getStringExtra("page"), component?.className)
        }.getOrNull()
    }

    // Publish against the active launcher alias. Keep IDs and the destination
    // activity stable so pinned shortcuts survive icon and language changes.
    private val worker = Executors.newSingleThreadExecutor()
    private var published: Pair<String, Boolean>? = null

    fun sync(context: Context, iconId: String) {
        val key = iconId to NativeLanguage.english
        val app = context.applicationContext
        worker.execute {
            if (key == published) return@execute
            try {
                val manager = app.getSystemService(ShortcutManager::class.java) ?: return@execute
                val alias = LauncherIcons.choices.first { it.id == iconId }.alias
                val shortcuts = entries.take(manager.maxShortcutCountPerActivity).mapIndexed { rank, entry ->
                    ShortcutInfo.Builder(app, entry.id)
                        .setActivity(ComponentName(app, alias))
                        .setShortLabel(if (key.second) entry.en else entry.zh)
                        .setIcon(Icon.createWithResource(app, entry.icon))
                        .setRank(rank)
                        .setIntent(Intent(app, MainActivity::class.java)
                            .setAction(OPEN).putExtra("page", entry.id)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                        .build()
                }
                if (manager.setDynamicShortcuts(shortcuts)) published = key
            } catch (e: RuntimeException) {
                Log.w("OPods", "Could not update launcher shortcuts", e)
            }
        }
    }
}
