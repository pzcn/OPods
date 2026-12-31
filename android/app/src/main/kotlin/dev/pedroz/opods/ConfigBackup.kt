package dev.pedroz.opods

import android.app.Activity
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

internal class BackupFailure(val code: String) : Exception(code)

/** Portable app preferences. Merge keeps local entries and replace resets absent keys. */
internal object BackupCodec {
    private val switches = setOf(
        "autoConnect", "fast", "dynamic", "pureBlack", "textScaleEnabled", "floatingBar", "filledIcons",
        "low", "fallAlert", "postureAlert", "live", "notifTitleAnc", "notifBuds", "notifCase", "notifWear", "notifAnc",
        "notifCodec", "notifProgress", "playbackEffects", "musicReactive",
        "whitelistAuto", "artworkAuto",
    )
    private val choices = mapOf(
        "language" to setOf("system", "zh", "en"),
        "theme" to setOf("system", "light", "dark"),
        "uiStyle" to setOf("miuix", "md3e", "prism"),
        "colorStyle" to setOf("vivid", "tinted", "soft", "monochrome"),
        "liquidGlass" to setOf("off", "standard", "ultra"),
    )
    val keys = switches + choices.keys + MistStyle.tuningKeys + setOf(
        "seedColor", "customColors", "textScale", "fontFamily", "mistStyle", "lowThreshold", "notifActions", "liveOptions",
    )

    fun encode(prefs: Map<String, *>): JSONObject {
        val settings = JSONObject()
        for (key in keys) {
            val value = prefs[key] ?: continue
            val item = when (key) {
                // Match the renderer fallback for installations with a retired UI style.
                "uiStyle" -> if (value == "md3e" || value == "prism") value else "miuix"
                "seedColor" -> (value as Int).toLong() and 0xffffffffL
                "notifActions" -> JSONArray(QuickActions.clean(JSONArray(value as String)))
                "customColors" -> JSONArray(value as String)
                "liveOptions" -> LiveOptions.fromJson(JSONObject(value as String)).toJson()
                else -> value
            }
            validate(key, item)
            settings.put(key, item)
        }
        return settings
    }

    fun decode(settings: JSONObject): Map<String, Any> = buildMap {
        for (key in settings.keys()) {
            val value = settings.get(key)
            // Older backups included an app override for Android's touch feedback.
            if (key == "haptics" && value is Boolean) continue
            put(key, validate(key, value))
        }
    }

    private fun color(value: Any): Long {
        require(value is Int || value is Long)
        return (value as Number).toLong().also { require(it in 0xff000000L..0xffffffffL) }
    }

    private fun validate(key: String, value: Any): Any = when (key) {
        in switches -> value as Boolean
        in choices -> (value as String).also { require(it in choices.getValue(key)) }
        "seedColor" -> color(value).toInt()
        "lowThreshold" -> (value as Int).also { require(it in 10..30) }
        "mistStyle" -> (value as Int).also { id -> require(MistStyle.entries.any { it.id == id }) }
        in MistStyle.tuningKeys -> (value as Int).also { require(it in MistTuning.steps) }
        "textScale" -> (value as Number).toFloat().also { require(it in 0.85f..1.35f) }
        "fontFamily" -> (value as String).also { name ->
            require(name.length <= 128 && name.none { it.isISOControl() || it in ":/\\[{" })
        }
        "customColors" -> {
            val array = value as JSONArray
            val colors = List(array.length()) { color(array.get(it)) }
            require(colors.distinct().size == colors.size)
            array.toString()
        }
        "notifActions" -> {
            val array = value as JSONArray
            require(QuickActions.clean(array).size == array.length())
            array.toString()
        }
        "liveOptions" -> {
            val options = value as JSONObject
            val clean = LiveOptions.fromJson(options).toJson()
            require(options.keys().asSequence().all { clean.opt(it) == options.get(it) })
            clean.toString()
        }
        else -> throw BackupFailure("backupInvalid")
    }
}

/** File picker shared by backups and discovery reports. All file work stays off the UI thread. */
internal class ConfigBackup(private val activity: Activity) {
    private companion object {
        const val EXPORT = 0x4f01
        const val INSPECT = 0x4f02
    }

    private val worker = Executors.newSingleThreadExecutor()
    private var pending: ActionResult? = null
    private var request = 0
    private var discoveryReport: String? = null

    fun handle(method: String, result: ActionResult, report: String? = null) {
        if (pending != null) return result.error("busy", null)
        when (method) {
            "backupExport", "backupInspect", "exportDiscovery" -> {
                val export = method != "backupInspect"
                discoveryReport = if (method == "exportDiscovery") requireNotNull(report) else null
                val picker = Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(when {
                        discoveryReport != null -> "application/json"
                        export -> "application/octet-stream"
                        else -> "*/*"
                    })
                if (export) picker.putExtra(Intent.EXTRA_TITLE,
                    if (discoveryReport != null) "OPods-discovery.json" else BackupArchive.fileName())
                pending = result
                request = if (export) EXPORT else INSPECT
                try {
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(picker, request)
                } catch (_: Exception) {
                    pending = null
                    discoveryReport = null
                    request = 0
                    result.error("backupIO", null)
                }
            }
            else -> result.error("unsupported")
        }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (request == 0 || requestCode != request) return false
        request = 0
        val result = pending ?: return false
        val report = discoveryReport
        discoveryReport = null
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null || uri.scheme != "content") {
            pending = null
            if (resultCode == Activity.RESULT_CANCELED) result.success(false)
            else result.error("backupIO", null)
            return true
        }
        val resolver = activity.contentResolver
        if (requestCode == EXPORT) {
            run(result, {
                val bytes = report?.encodeToByteArray() ?: BackupArchive.capture(activity.applicationContext)
                val output = resolver.openOutputStream(uri, "wt") ?: throw IOException()
                output.use { it.write(bytes) }
                true
            })
        } else {
            run(result, {
                val input = resolver.openInputStream(uri) ?: throw IOException()
                input.use(BackupArchive::read)
            })
        }
        return true
    }

    private fun <T> run(result: ActionResult, task: () -> T) {
        worker.execute {
            val outcome = runCatching(task)
            activity.runOnUiThread {
                if (pending !== result) return@runOnUiThread
                pending = null
                outcome.fold({ result.success(it) }, {
                    result.error((it as? BackupFailure)?.code ?: "backupIO", null)
                })
            }
        }
    }

    fun dispose() {
        request = 0
        discoveryReport = null
        pending = null
        worker.shutdownNow()
    }
}
