package dev.pedroz.opods

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import io.flutter.plugin.common.MethodChannel
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executors

internal class BackupFailure(val code: String) : Exception(code)

/** A sparse snapshot. An absent key means use the app's default, including on restore. */
internal object BackupCodec {
    private const val FORMAT = "dev.pedroz.opods.settings"
    private const val VERSION = 1
    private const val MAX_BYTES = 64 * 1024
    private val switches = setOf(
        "autoConnect", "fast", "dynamic", "pureBlack", "textScaleEnabled", "floatingBar", "filledIcons",
        "low", "fallAlert", "postureAlert", "live", "notifTitleAnc", "notifBuds", "notifCase", "notifWear", "notifAnc",
        "notifCodec", "notifProgress", "playbackEffects", "musicReactive",
    )
    private val choices = mapOf(
        "language" to setOf("system", "zh", "en"),
        "theme" to setOf("system", "light", "dark"),
        "colorStyle" to setOf("vivid", "tinted", "soft", "monochrome"),
        "liquidGlass" to setOf("off", "standard", "ultra"),
        "uiStyle" to setOf("prism", "miuix"),
    )
    val keys = switches + choices.keys + setOf(
        "seedColor", "customColors", "textScale", "fontFamily", "mistStyle", "lowThreshold", "notifActions", "liveOptions",
    )

    fun encode(prefs: Map<String, *>): ByteArray {
        val settings = JSONObject()
        for (key in keys) {
            val value = prefs[key] ?: continue
            val item = when (key) {
                "seedColor" -> (value as Int).toLong() and 0xffffffffL
                "notifActions" -> JSONArray(QuickActions.clean(JSONArray(value as String)))
                "customColors" -> JSONArray(value as String)
                "liveOptions" -> LiveOptions.fromJson(JSONObject(value as String)).toJson()
                else -> value
            }
            validate(key, item)
            settings.put(key, item)
        }
        val bytes = JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("settings", settings).toString(2).encodeToByteArray()
        if (bytes.size > MAX_BYTES) throw BackupFailure("backupTooLarge")
        return bytes
    }

    fun decode(input: InputStream): Map<String, Any> {
        // Providers need not report a file size, so enforce the limit on the stream.
        val bytes = ByteArray(MAX_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val n = input.read(bytes, size, bytes.size - size)
            if (n < 0) break
            if (n == 0) throw IOException()
            size += n
        }
        if (size > MAX_BYTES) throw BackupFailure("backupTooLarge")
        try {
            val text = bytes.decodeToString(endIndex = size, throwOnInvalidSequence = true)
            // Bound nesting before entering Android's recursive JSON parser.
            require(text.count { it == '{' || it == '[' } <= 16)
            val parser = JSONTokener(text)
            val root = parser.nextValue() as JSONObject
            require(parser.nextClean().code == 0 && root.opt("format") == FORMAT)
            val version = root.get("version") as Int
            if (version != VERSION) throw BackupFailure("backupVersion")
            require(root.length() == 3)
            val settings = root.getJSONObject("settings")
            return settings.keys().asSequence().associateWith { validate(it, settings.get(it)) }
        } catch (e: BackupFailure) {
            throw e
        } catch (_: Exception) {
            throw BackupFailure("backupInvalid")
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
        "mistStyle" -> (value as Int).also { require(it in 0..2) }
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

/** Owns one picker request and, until the user confirms, its validated snapshot. */
internal class ConfigBackup(private val activity: Activity) {
    private companion object {
        const val EXPORT = 0x4f01
        const val INSPECT = 0x4f02
    }

    private val worker = Executors.newSingleThreadExecutor()
    private var pending: MethodChannel.Result? = null
    private var request = 0
    private var staged: Map<String, Any>? = null
    private var discoveryReport: String? = null

    fun handle(method: String, result: MethodChannel.Result, report: String? = null, onRestored: () -> Unit) {
        if (pending != null) return result.error("busy", null, null)
        when (method) {
            "backupCancel" -> {
                staged = null
                result.success(true)
            }
            "backupRestore" -> {
                val settings = staged ?: return result.error("backupInvalid", null, null)
                staged = null
                pending = result
                run(result, { restore(settings) }) { onRestored() }
            }
            "backupExport", "backupInspect", "exportDiscovery" -> {
                if (staged != null) return result.error("busy", null, null)
                val export = method != "backupInspect"
                discoveryReport = if (method == "exportDiscovery") requireNotNull(report) else null
                val picker = Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                if (export) picker.putExtra(Intent.EXTRA_TITLE,
                    if (discoveryReport != null) "OPods-discovery.json" else "OPods-settings.json")
                pending = result
                request = if (export) EXPORT else INSPECT
                try {
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(picker, request)
                } catch (_: Exception) {
                    pending = null
                    discoveryReport = null
                    request = 0
                    result.error("backupIO", null, null)
                }
            }
            else -> result.notImplemented()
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
            else result.error("backupIO", null, null)
            return true
        }
        val resolver = activity.contentResolver
        if (requestCode == EXPORT) {
            run(result, {
                val bytes = report?.encodeToByteArray() ?: BackupCodec.encode(activity.prefs().all)
                val output = resolver.openOutputStream(uri, "wt") ?: throw IOException()
                output.use { it.write(bytes) }
            }) {}
        } else {
            run(result, {
                val input = resolver.openInputStream(uri) ?: throw IOException()
                input.use(BackupCodec::decode)
            }) { staged = it }
        }
        return true
    }

    private fun <T> run(result: MethodChannel.Result, task: () -> T, complete: (T) -> Unit) {
        worker.execute {
            val outcome = runCatching(task)
            activity.runOnUiThread {
                if (pending !== result) return@runOnUiThread
                pending = null
                outcome.fold({
                    try {
                        complete(it)
                    } catch (_: Exception) {
                        // The preferences are already committed at this point.
                        result.error("backupRefresh", null, null)
                        return@runOnUiThread
                    }
                    result.success(true)
                }, {
                    result.error((it as? BackupFailure)?.code ?: "backupIO", null, null)
                })
            }
        }
    }

    private fun restore(settings: Map<String, Any>) {
        val prefs = activity.prefs()
        val before = prefs.all
        fun edit(values: Map<String, *>): SharedPreferences.Editor = prefs.edit().apply {
            for (key in BackupCodec.keys) {
                when (val value = values[key]) {
                    null -> remove(key)
                    is Boolean -> putBoolean(key, value)
                    is Float -> putFloat(key, value)
                    is Int -> putInt(key, value)
                    is String -> putString(key, value)
                }
            }
        }
        // Even a failed commit changes SharedPreferences in memory.
        if (!edit(settings).commit()) {
            edit(before).apply()
            throw IOException()
        }
    }

    fun dispose() {
        request = 0
        staged = null
        discoveryReport = null
        pending = null
        worker.shutdownNow()
    }
}
