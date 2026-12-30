package dev.pedroz.opods

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.Executors

/** Used only from the common log queue. Never carry an open database into a different app context. */
internal class HealthDatabase(private val create: (Context) -> SQLiteOpenHelper) {
    private var owner: Context? = null
    private var helper: SQLiteOpenHelper? = null

    operator fun invoke(context: Context): SQLiteDatabase {
        val app = context.applicationContext
        if (owner !== app) {
            helper?.close()
            helper = create(app)
            owner = app
        }
        return checkNotNull(helper).writableDatabase
    }
}

internal object HealthBackup {
    // All three logs enqueue their normal reads/writes here too. The outer restore can keep
    // its pre-restore snapshot, preference changes and possible rollback on this same queue.
    @Volatile private var owner: Thread? = null
    private val queue = Executors.newSingleThreadExecutor { task ->
        Thread(task, "OPods-health").also { owner = it }
    }

    fun enqueue(action: () -> Unit) = queue.execute(action)

    fun <T> exclusive(action: () -> T): T {
        if (Thread.currentThread() === owner) return action()
        try {
            return CompletableFuture.supplyAsync({ action() }, queue).join()
        } catch (e: CompletionException) {
            throw e.cause ?: e
        }
    }

    // Each row is an array in the fixed order below. No table names, SQL or rowids
    // come from the backup. Preserve raw JSON text for exact battery sample identity.
    private class Table(
        val key: String, val table: String, val columns: String, val order: String,
        val maxRows: Int, val uniqueKey: Boolean = true,
    ) {
        val fields = columns.split(",")
        val insert = run {
            val args = fields.joinToString(",") { "?" }
            if (uniqueKey) "INSERT OR IGNORE INTO $table($columns) VALUES($args)"
            else {
                val match = fields.joinToString(" AND ") { "$it IS ?" }
                "INSERT INTO $table($columns) SELECT $args WHERE NOT EXISTS (SELECT 1 FROM $table WHERE $match)"
            }
        }
    }

    private val listening = Table("listening", "buckets",
        "device,utc,safe_secs,moderate_secs,loud_secs,peak_pct,sum_pct_secs", "device,utc", 100_000)
    private val posture = Table("posture", "buckets",
        "device,utc,normal,mild,bad,unknown", "device,utc", 100_000)
    private val mobility = Table("mobility", "mobility",
        "device,time,forward,backward,left_tilt,right_tilt,rotate_left,rotate_right", "device,time,id", 10_000, false)
    private val readings = Table("readings", "readings",
        "device,time,sample", "device,time,rowid", 100_000, false)
    private val models = Table("models", "models", "device,state", "device", 256)
    private val tables = listOf(listening, posture, mobility, readings, models)

    private fun Table.database(context: Context): SQLiteDatabase = when (this) {
        listening -> ListeningHealthLog.database(context)
        posture, mobility -> PostureLog.database(context)
        else -> PowerLog.database(context)
    }

    private fun Table.cutoff(now: Long): Long? = when (this) {
        listening -> now / 1000 - ListeningHealthLog.RETENTION_SECS
        posture -> now / 1000 - PostureLog.RETENTION_SECS
        readings -> now - PowerLog.WEEK_MS
        else -> null
    }

    fun export(context: Context): JSONObject = exclusive {
        val now = System.currentTimeMillis()
        val data = JSONObject()
        for (spec in tables) {
            val after = spec.cutoff(now)
            val filter = when {
                after != null -> " WHERE ${spec.fields[1]} >= ?"
                // Older builds could save a timestamp without any angles. Skip only these
                // empty records, preserving partial measurements and real zeroes.
                spec === mobility -> " WHERE COALESCE(forward,backward,left_tilt,right_tilt,rotate_left,rotate_right) IS NOT NULL"
                else -> ""
            }
            val rows = JSONArray()
            spec.database(context).rawQuery(
                "SELECT ${spec.columns} FROM ${spec.table}$filter ORDER BY ${spec.order}",
                after?.let { arrayOf(it.toString()) },
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    require(rows.length() < spec.maxRows)
                    val row = JSONArray()
                    for (i in spec.fields.indices) {
                        when (cursor.getType(i)) {
                            Cursor.FIELD_TYPE_INTEGER -> row.put(cursor.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> row.put(cursor.getDouble(i))
                            Cursor.FIELD_TYPE_STRING -> row.put(cursor.getString(i))
                            Cursor.FIELD_TYPE_NULL -> row.put(JSONObject.NULL)
                            else -> error("Unexpected history column")
                        }
                    }
                    rows.put(row)
                }
            }
            data.put(spec.key, rows)
        }
        validate(data)
        data
    }

    fun restore(context: Context, data: JSONObject, replace: Boolean) = exclusive {
        validate(data)
        val now = System.currentTimeMillis()
        for ((db, specs) in tables.groupBy { it.database(context) }) {
            db.beginTransaction()
            try {
                for (spec in specs) {
                    val cutoff = spec.cutoff(now)
                    if (replace) db.delete(spec.table, null, null)
                    else if (cutoff != null) db.delete(spec.table, "${spec.fields[1]} < ?", arrayOf(cutoff.toString()))

                    val devices = mutableSetOf<String>()
                    val rows = data.getJSONArray(spec.key)
                    for (i in 0 until rows.length()) {
                        val row = rows.getJSONArray(i)
                        if (cutoff != null && row.getLong(1) < cutoff) continue
                        val count = if (spec.uniqueKey) row.length() else row.length() * 2
                        val values = Array<Any?>(count) { index ->
                            val j = index % row.length()
                            if (row.isNull(j)) null else row.get(j)
                        }
                        db.execSQL(spec.insert, values)
                        if (spec === mobility) devices.add(row.getString(0))
                    }
                    for (device in devices) PostureLog.trimMobility(db, device)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        Handler(Looper.getMainLooper()).post {
            Live.bumpListeningRevision()
            Live.bumpPostureRevision()
            if (replace) Live.updateEndurance(null)
        }
        Unit
    }

    private val address = Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")

    private fun Any.integer(range: LongRange = 0L..Long.MAX_VALUE): Long {
        require(this is Int || this is Long)
        return (this as Number).toLong().also { require(it in range) }
    }

    private fun Any.number(range: ClosedFloatingPointRange<Double>) {
        require(this is Number && toDouble() in range)
    }

    fun validate(data: JSONObject) {
        require(data.length() == tables.size)
        val latest = System.currentTimeMillis() + 86_400_000L // allow some clock drift
        for (spec in tables) {
            val rows = data.getJSONArray(spec.key)
            require(rows.length() <= spec.maxRows)
            val keys = HashSet<Pair<String, Long>>()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONArray(i)
                require(row.length() == spec.fields.size)
                val device = row.get(0)
                require(device is String && address.matches(device))
                val timestamp = if (spec === models) 0L else row.get(1).integer(1L..latest)
                if (spec.uniqueKey) require(keys.add(device to timestamp))
                when (spec) {
                    listening -> {
                        require(timestamp in ListeningHealthLog.MIN_VALID_UTC..(latest / 1000))
                        val safe = row.get(2).integer(0L..3600)
                        val moderate = row.get(3).integer(0L..3600)
                        val loud = row.get(4).integer(0L..3600)
                        val duration = safe + moderate + loud
                        require(duration in 1L..3600)
                        val peak = row.get(5).integer(1L..100)
                        // One hour can span an upgrade. The old bands (1–59, 60–79, 80–100)
                        // and the current bands share the same three duration columns.
                        val midMin = ListeningVolumeBand.MODERATE.range.first
                        val highMin = ListeningVolumeBand.HIGH.range.first
                        require(moderate == 0L || peak >= midMin)
                        require(loud == 0L || peak >= highMin)
                        val minSum = safe + midMin * moderate + highMin * loud
                        val maxSum = minOf(59L, peak) * safe + minOf(79L, peak) * moderate + peak * loud
                        row.get(6).integer(minSum..maxSum)
                    }
                    posture -> {
                        require(timestamp in PostureLog.MIN_VALID_UTC..(latest / 1000))
                        for (j in 2..5) row.get(j).integer(0L..65535)
                    }
                    mobility -> {
                        require((2..7).any { !row.isNull(it) })
                        for (j in 2..7) if (!row.isNull(j)) row.get(j).number(-180.0..180.0)
                    }
                    readings -> validateSample(payload(row.get(2), 2048), timestamp)
                    // Four playback histories can add 48 flat span objects alongside 198 drops.
                    models -> validateModel(payload(row.get(1), 16_384, maxContainers = 300))
                }
            }
        }
    }

    private fun payload(raw: Any, max: Int, maxContainers: Int = 240): JSONObject {
        require(raw is String && raw.length <= max)
        // Bound nesting before handing the embedded document to Android's recursive parser.
        require(raw.count { it == '[' || it == '{' } <= maxContainers)
        val parser = JSONTokener(raw)
        val value = parser.nextValue()
        require(value is JSONObject && parser.nextClean() == '\u0000')
        return value
    }

    private fun JSONObject.array(key: String, size: Int) =
        getJSONArray(key).also { require(it.length() == size) }

    private val sampleKeys = setOf("time", "elapsed", "session", "mode", "target", "source", "levels",
        "charging", "wear", "active", "fresh", "supplemental", "anc", "codec", "spatial", "game")
    private val targets = setOf("normal", "anc", "unknown")
    private val modes = targets + setOf("idle", "call", "end")
    private val modelModes = setOf("Normal", "Anc", "Idle")

    private fun validateSample(sample: JSONObject, time: Long) {
        require(sample.keys().asSequence().all { it in sampleKeys })
        require(sample.get("time").integer() == time)
        sample.get("elapsed").integer()
        sample.get("session").integer()
        require(sample.get("mode") as String in modes && sample.get("target") as String in targets)
        if (sample.has("source")) require(sample.get("source") as String in setOf("fast", "push", "query"))
        for (key in listOf("anc", "codec", "spatial", "game")) {
            if (sample.has(key)) sample.get(key).integer(0L..Int.MAX_VALUE.toLong())
        }
        for (key in listOf("charging", "active", "fresh", "supplemental")) {
            val flags = sample.array(key, if (key == "charging" || key == "fresh") 3 else 2)
            for (i in 0 until flags.length()) require(flags.get(i) is Boolean)
        }
        val levels = sample.array("levels", 3)
        val wear = sample.array("wear", 3)
        for (i in 0..2) {
            if (!levels.isNull(i)) levels.get(i).integer(1L..100)
            if (!wear.isNull(i)) wear.get(i).integer(0L..7)
        }
    }

    // Mirror the persisted Rust endurance model. Keep learned rates, step history and
    // any unfinished segment together. Combining two models would learn the same use twice.
    private fun validateModel(state: JSONObject) {
        require(state.length() == 1)
        val ears = state.array("ears", 2)
        for (side in 0..1) {
            val ear = ears.getJSONObject(side)
            require(ear.length() == 5 && ear.has("latest") && ear.has("segment") && ear.has("displayed"))
            val history = ear.array("history", 3)
            for (i in 0..2) {
                val entry = history.getJSONObject(i)
                require(entry.has("rate") && entry.has("error"))
                if (entry.has("playback")) {
                    require(i != 2 && entry.length() == 4)
                    val spans = entry.getJSONArray("playback")
                    require(spans.length() <= 12)
                    for (j in 0 until spans.length()) {
                        val span = spans.getJSONObject(j)
                        require(span.length() == 3)
                        val loss = span.get("loss").integer(3L..99L)
                        span.get("intervals").integer(1L..loss)
                        val ms = span.get("ms").integer(600_000L..loss * 3_600_000L)
                        require(80L * ms >= loss * 3_600_000L)
                    }
                } else require(entry.length() == 3)
                entry.get("samples").integer(0L..0xffff_ffffL)
                if (!entry.isNull("rate")) entry.get("rate").number(1.0..80.0)
                if (!entry.isNull("error")) entry.get("error").number(0.0..Double.MAX_VALUE)
            }
            val steps = ear.getJSONArray("steps")
            require(steps.length() <= 16)
            for (i in 0 until steps.length()) steps.get(i).integer(1L..99)
            if (!ear.isNull("latest")) {
                val last = ear.getJSONObject("latest")
                require(last.length() == 4 && last.get("supplemental") is Boolean)
                last.get("level").integer(1L..100)
                last.get("session").integer()
                last.get("t").integer()
            }
            if (!ear.isNull("displayed")) {
                val display = ear.array("displayed", 2)
                require(display.get(0) as String in modelModes)
                display.get(1).integer(0L..0xffff_ffffL)
            }
            if (!ear.isNull("segment")) {
                val segment = ear.getJSONObject("segment")
                require(segment.length() == 3 && segment.get("mode") as String in modelModes)
                segment.get("level").integer(1L..100)
                val drops = segment.getJSONArray("drops")
                require(drops.length() <= 99)
                for (i in 0 until drops.length()) {
                    val pair = drops.getJSONArray(i)
                    require(pair.length() == 2)
                    pair.get(0).integer()
                    pair.get(1).integer(1L..100)
                }
            }
        }
    }
}
