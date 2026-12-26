package dev.pedroz.opods

import android.app.Application
import android.content.Context
import android.content.res.Configuration

// A companion event, tile or widget can start the process without the activity.
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Complete an interrupted restore before any service starts recording new history.
        runCatching { BackupArchive.recoverInterrupted(this) }
            .onFailure { android.util.Log.e("OPods", "Could not recover the local backup") }
        // Snapshot upgrades before setup can change language, theme or restore a backup.
        // An interrupted first run must stay incomplete, even with preferences saved.
        val prefs = prefs()
        if (!prefs.contains(ONBOARDING_COMPLETE)) {
            prefs.edit().putBoolean(ONBOARDING_COMPLETE, prefs.all.isNotEmpty()).apply()
        }
        NativeLanguage.load(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        NativeLanguage.refresh(this)
    }
}

internal object NativeLanguage {
    @Volatile var english = false
        private set

    fun resolve(preference: String, system: String): Boolean {
        val next = if (preference == "system") system != "zh" else preference == "en"
        val changed = next != english
        english = next
        return changed
    }

    fun load(context: Context) = resolve(
        context.prefs().getString("language", "system") ?: "system",
        context.resources.configuration.locales[0].language,
    )

    // Localize catalog names only. Never rewrite a user's Bluetooth alias or protocol data.
    fun model(name: String): String = if (!english) name else when (name) {
        "OnePlus Buds Pro 2（轻享版）" -> "OnePlus Buds Pro 2 (Lite Edition)"
        "OPPO Enco Air2（新声版）" -> "OPPO Enco Air2 (New Sound Edition)"
        "OPPO Enco Air4（新声版）" -> "OPPO Enco Air4 (New Sound Edition)"
        "OPPO Enco Free4（丹拿版）" -> "OPPO Enco Free4 (Dynaudio Edition)"
        "OPPO Enco Air5s（星光版）" -> "OPPO Enco Air5s (Starlight Edition)"
        else -> name
    }

    fun refresh(context: Context, force: Boolean = false) {
        if (!load(context) && !force) return
        SystemShortcuts.sync(context, LauncherIcons.current(context))
        Cards.channels(context)
        Live.service?.render() ?: Cards.surfaces(context)
        if (Live.sink != null) Live.publish(ArtworkStore.snapshot(context))
    }
}

internal fun tr(zh: String, en: String) = if (NativeLanguage.english) en else zh
