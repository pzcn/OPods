package dev.pedroz.opods

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal fun InputStream.readBounded(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count == -1) return out.toByteArray()
        if (count <= 0) throw IOException()
        if (out.size() + count > limit) throw BackupFailure("backupTooLarge")
        out.write(buffer, 0, count)
    }
}

internal class BackupSnapshot(
    val created: Long,
    val settings: Map<String, Any>,
    val profiles: JSONObject,
    val health: JSONObject,
)

/** One self-contained snapshot for both file providers and WebDAV. No legacy settings import. */
internal object BackupArchive {
    const val LIMIT = 8 * 1024 * 1024
    private const val MAX_NODES = 600_000
    private const val FORMAT = "dev.pedroz.opods.backup"
    private val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT).withZone(ZoneOffset.UTC)

    fun fileName(): String = "OPods-" + timestamp.format(Instant.now()) + "-" +
        UUID.randomUUID().toString().take(8) + ".opods"

    fun capture(context: Context): ByteArray {
        val root = HealthBackup.exclusive {
            json(
                "format" to FORMAT, "version" to 1, "created" to System.currentTimeMillis(),
                "settings" to BackupCodec.encode(context.prefs().all),
                "profiles" to ProfileBackup.export(context), "health" to HealthBackup.export(context),
            )
        }
        return pack(root)
    }

    internal fun pack(root: JSONObject): ByteArray {
        var remaining = MAX_NODES
        fun checkSize(node: Any) {
            if (--remaining < 0) throw BackupFailure("backupTooLarge")
            when (node) {
                is JSONObject -> for (key in node.keys()) checkSize(node.get(key))
                is JSONArray -> for (index in 0 until node.length()) checkSize(node.get(index))
            }
        }
        checkSize(root)
        val raw = root.toString().encodeToByteArray()
        if (raw.size > LIMIT) throw BackupFailure("backupTooLarge")
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(raw) }
        if (bytes.size() > LIMIT) throw BackupFailure("backupTooLarge")
        return bytes.toByteArray()
    }

    fun read(input: InputStream): BackupSnapshot {
        try {
            val bytes = input.readBounded(LIMIT)
            val raw = GZIPInputStream(bytes.inputStream()).use { it.readBounded(LIMIT) }
            val text = raw.decodeToString(throwOnInvalidSequence = true)
            val root = JsonReader(text.reader()).use {
                val value = parse(it, 0, intArrayOf(MAX_NODES)) as JSONObject
                require(it.peek() == JsonToken.END_DOCUMENT)
                value
            }
            require(root.length() == 6 && root.get("format") == FORMAT)
            if (root.get("version") != 1) throw BackupFailure("backupVersion")
            val created = root.get("created") as Long
            require(created > 0)
            val settings = BackupCodec.decode(root.getJSONObject("settings"))
            val profiles = root.getJSONObject("profiles").also(ProfileBackup::validate)
            val health = root.getJSONObject("health").also(HealthBackup::validate)
            return BackupSnapshot(created, settings, profiles, health)
        } catch (e: BackupFailure) {
            throw e
        } catch (_: Exception) {
            throw BackupFailure("backupInvalid")
        }
    }

    // Limit both depth and node count before allocating nested JSON objects.
    private fun parse(reader: JsonReader, depth: Int, budget: IntArray): Any {
        require(depth <= 24 && --budget[0] >= 0)
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> JSONObject().apply {
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    require(!has(name))
                    put(name, parse(reader, depth + 1, budget))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JSONArray().apply {
                reader.beginArray()
                while (reader.hasNext()) put(parse(reader, depth + 1, budget))
                reader.endArray()
            }
            JsonToken.STRING -> reader.nextString()
            JsonToken.NUMBER -> {
                val number = reader.nextString()
                number.toIntOrNull() ?: number.toLongOrNull() ?: number.toDouble().also { require(it.isFinite()) }
            }
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> { reader.nextNull(); JSONObject.NULL }
            else -> throw BackupFailure("backupInvalid")
        }
    }

    private fun apply(context: Context, snapshot: BackupSnapshot, replace: Boolean) {
        HealthBackup.restore(context, snapshot.health, replace)
        val prefs = context.prefs()
        val edit = prefs.edit()
        for (key in BackupCodec.keys) {
            if (!replace && prefs.contains(key)) continue
            when (val value = snapshot.settings[key]) {
                null -> edit.remove(key)
                is Boolean -> edit.putBoolean(key, value)
                is Float -> edit.putFloat(key, value)
                is Int -> edit.putInt(key, value)
                is String -> edit.putString(key, value)
                else -> error("Unsupported preference")
            }
        }
        if (!edit.commit()) throw IOException()
        ProfileBackup.restore(context, snapshot.profiles, replace)
    }

    // Publish the whole undo file before the first write. It is private and never synchronized.
    private fun journal(context: Context) = File(context.noBackupFilesDir, "restore.pending")

    fun restore(context: Context, snapshot: BackupSnapshot, replace: Boolean) = HealthBackup.exclusive {
        val pending = journal(context)
        if (pending.exists()) throw BackupFailure("backupRollback")
        val original = capture(context)
        val before = read(original.inputStream())
        val temp = File(pending.parentFile, "restore.tmp")
        try {
            temp.outputStream().use { it.write(original); it.fd.sync() }
            if (!temp.renameTo(pending)) throw IOException()
        } finally {
            temp.delete()
        }
        try {
            apply(context, snapshot, replace)
            if (!pending.delete()) throw IOException()
        } catch (e: Exception) {
            try {
                apply(context, before, true)
                if (!pending.delete()) throw IOException()
            } catch (_: Exception) {
                throw BackupFailure("backupRollback")
            }
            throw BackupFailure("backupReverted")
        }
    }

    fun recoverInterrupted(context: Context) {
        val pending = journal(context)
        if (!pending.exists()) return
        HealthBackup.exclusive {
            apply(context, pending.inputStream().use(::read), true)
            if (!pending.delete()) throw IOException()
        }
    }
}
