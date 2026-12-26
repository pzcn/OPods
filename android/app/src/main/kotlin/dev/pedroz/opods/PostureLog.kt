package dev.pedroz.opods

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** Local on-device posture history and mobility snapshots. Never leaves the phone. */
internal object PostureLog {
    private const val RETENTION_SECS = 30L * 24 * 60 * 60
    private const val MIN_VALID_UTC = 1_577_836_800L // 2020-01-01T00:00:00Z
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var store: Store? = null

    private class Store(context: Context) : SQLiteOpenHelper(context, "posture.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE buckets(" +
                    "device TEXT NOT NULL, utc INTEGER NOT NULL, " +
                    "normal INTEGER NOT NULL, mild INTEGER NOT NULL, " +
                    "bad INTEGER NOT NULL, unknown INTEGER NOT NULL, " +
                    "PRIMARY KEY(device, utc))",
            )
            db.execSQL(
                "CREATE TABLE mobility(" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, device TEXT NOT NULL, time INTEGER NOT NULL, " +
                    "forward REAL, backward REAL, left_tilt REAL, right_tilt REAL, " +
                    "rotate_left REAL, rotate_right REAL)",
            )
            db.execSQL("CREATE INDEX mobility_device_time ON mobility(device, time)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private fun submit(context: Context, onError: (() -> Unit)? = null, action: (SQLiteDatabase) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            try {
                val db = store ?: Store(app).also { store = it }
                action(db.writableDatabase)
            } catch (e: Exception) {
                Log.w("OPods", "Posture history unavailable", e)
                if (onError != null) main.post { onError() }
            }
        }
    }

    fun saveBuckets(context: Context, address: String, buckets: JSONArray) {
        // Live replaces snapshots, it never mutates the individual bucket records.
        val records = buckets.objects()
        val device = address.uppercase()
        submit(context) { db ->
            val cutoff = (System.currentTimeMillis() / 1000L) - RETENTION_SECS
            var wrote = 0
            db.beginTransaction()
            try {
                for (item in records) {
                    val utc = item.optLong("utc", 0L)
                    if (utc < MIN_VALID_UTC) continue
                    val normal = item.optInt("normal", 0).coerceIn(0, 65535)
                    val mild = item.optInt("mild", 0).coerceIn(0, 65535)
                    val bad = item.optInt("bad", 0).coerceIn(0, 65535)
                    val unknown = item.optInt("unknown", 0).coerceIn(0, 65535)
                    db.execSQL(
                        "INSERT OR REPLACE INTO buckets(device, utc, normal, mild, bad, unknown) VALUES(?,?,?,?,?,?)",
                        arrayOf<Any>(device, utc, normal, mild, bad, unknown),
                    )
                    wrote++
                }
                db.execSQL("DELETE FROM buckets WHERE utc < ?", arrayOf<Any>(cutoff))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            if (wrote > 0) {
                main.post { Live.bumpPostureRevision() }
            }
        }
    }

    fun saveMobility(context: Context, address: String, payload: JSONObject, done: (Boolean) -> Unit) {
        val device = address.uppercase()
        val time = payload.optLong("time", System.currentTimeMillis()).takeIf { it > 0L }
            ?: System.currentTimeMillis()
        val angles = mobilityKeys.map { key -> payload.optDouble(key).takeIf { it in -180.0..180.0 } }
        if (angles.all { it == null }) return done(false)
        submit(context, { done(false) }) { db ->
            db.beginTransaction()
            try {
                db.execSQL(
                    "INSERT INTO mobility(device, time, forward, backward, left_tilt, right_tilt, rotate_left, rotate_right) " +
                        "VALUES(?,?,?,?,?,?,?,?)",
                    arrayOf<Any?>(device, time, *angles.toTypedArray()),
                )
                db.execSQL(
                    "DELETE FROM mobility WHERE device=? AND id NOT IN " +
                        "(SELECT id FROM mobility WHERE device=? ORDER BY time DESC, id DESC LIMIT 60)",
                    arrayOf(device, device),
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            main.post {
                Live.bumpPostureRevision()
                done(true)
            }
        }
    }

    fun history(context: Context, address: String, done: (HealthHistory?) -> Unit) {
        val device = address.uppercase()
        submit(context, { done(null) }) { db ->
            val cutoff = (System.currentTimeMillis() / 1000L) - RETENTION_SECS
            val buckets = mutableListOf<JSONObject>()
            db.rawQuery(
                "SELECT utc, normal, mild, bad, unknown FROM buckets WHERE device=? AND utc>=? ORDER BY utc ASC",
                arrayOf(device, cutoff.toString()),
            ).use { c ->
                while (c.moveToNext()) {
                    buckets.add(
                        JSONObject()
                            .put("utc", c.getLong(0))
                            .put("normal", c.getInt(1))
                            .put("mild", c.getInt(2))
                            .put("bad", c.getInt(3))
                            .put("unknown", c.getInt(4)),
                    )
                }
            }
            val mobility = mutableListOf<JSONObject>()
            db.rawQuery(
                "SELECT time, forward, backward, left_tilt, right_tilt, rotate_left, rotate_right " +
                    "FROM mobility WHERE device=? ORDER BY time DESC, id DESC LIMIT 30",
                arrayOf(device),
            ).use { c ->
                while (c.moveToNext()) {
                    val obj = JSONObject().put("time", c.getLong(0))
                    mobilityKeys.forEachIndexed { i, key ->
                        if (!c.isNull(i + 1)) obj.put(key, c.getDouble(i + 1))
                    }
                    mobility.add(obj)
                }
            }
            val out = HealthHistory(buckets = buckets, mobility = mobility)
            main.post { done(out) }
        }
    }

    fun remove(context: Context, address: String) = submit(context) { db ->
        val where = arrayOf(address.uppercase())
        db.delete("buckets", "device=?", where)
        db.delete("mobility", "device=?", where)
    }
}
