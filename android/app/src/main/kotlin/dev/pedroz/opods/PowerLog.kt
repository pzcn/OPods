package dev.pedroz.opods

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONException
import org.json.JSONObject

/** Samples, reads, backups and device removal run in order on the health queue. */
internal object PowerLog {
    const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
    private val main = Handler(Looper.getMainLooper())
    internal val database = HealthDatabase(::Store)

    private class Store(context: Context) : SQLiteOpenHelper(context, "power.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE readings(device TEXT, time INTEGER, sample TEXT)")
            db.execSQL("CREATE INDEX timeline ON readings(device, time)")
            db.execSQL("CREATE TABLE models(device TEXT PRIMARY KEY, state TEXT NOT NULL)")
            indexExpiry(db)
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) indexExpiry(db)
        }

        // Expiry runs across all earbuds on each write. The device-first timeline
        // index cannot look up that range without scanning the entire week.
        private fun indexExpiry(db: SQLiteDatabase) = db.execSQL("CREATE INDEX expiry ON readings(time)")
    }

    private fun submit(context: Context, onError: (() -> Unit)? = null, action: (SQLiteDatabase) -> Unit) {
        val app = context.applicationContext
        HealthBackup.enqueue {
            try {
                action(database(app))
            } catch (e: Exception) {
                // Statistics must not interrupt the headset control session.
                Log.w("OPods", "Power history unavailable", e)
                if (onError != null) main.post { onError() }
            }
        }
    }

    // A bad sample should only drop that row. A corrupt model can be relearned
    // from new samples rather than preventing all subsequent writes.
    private fun decode(raw: String?): JSONObject? = try {
        raw?.let { JSONObject(it) }
    } catch (_: JSONException) {
        null
    }

    fun append(context: Context, session: PowerSession, sample: JSONObject) {
        val device = session.address.uppercase()
        val diagnostics = session.diagnostics()
        submit(context) { db ->
            val state = db.rawQuery("SELECT state FROM models WHERE device=?", arrayOf(device)).use {
                if (it.moveToFirst()) decode(it.getString(0)) else null
            }
            val request = JSONObject().put("v", 1).put("op", "endurance")
                .put("model", state).put("input", modelInput(sample))
            val result = JSONObject(Native.exchange(0, request.toString(), byteArrayOf(), 0))
            val time = sample.getLong("time")
            db.beginTransaction()
            try {
                db.execSQL("INSERT INTO readings VALUES(?,?,?)", arrayOf<Any>(device, time, sample.toString()))
                db.execSQL("DELETE FROM readings WHERE time < ?", arrayOf(time - WEEK_MS))
                result.optJSONObject("model")?.let {
                    db.execSQL("INSERT OR REPLACE INTO models VALUES(?,?)", arrayOf(device, it.toString()))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            val estimate = result.optJSONObject("estimate")?.put("active", sample.getJSONArray("active"))
                ?.put("diagnostics", diagnostics)
            main.post {
                if (Live.session == session.id && Live.status == "connected") {
                    Live.updateEndurance(estimate)
                }
            }
        }
    }

    fun history(context: Context, address: String, done: (HealthHistory?) -> Unit) =
        history(context, address, 0L, done)

    fun history(context: Context, address: String, sinceMillis: Long, done: (HealthHistory?) -> Unit) {
        submit(context, { done(null) }) { db ->
            val after = maxOf(sinceMillis, System.currentTimeMillis() - WEEK_MS)
            val rows = db.rawQuery(
                "SELECT sample FROM readings WHERE device=? AND time>=? ORDER BY time,rowid",
                arrayOf(address.uppercase(), after.toString()),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        decode(cursor.getString(0))?.let { add(it) }
                    }
                }
            }
            main.post { done(HealthHistory(power = rows)) }
        }
    }

    fun remove(context: Context, address: String) = submit(context) { db ->
        val where = arrayOf(address.uppercase())
        db.delete("readings", "device=?", where)
        db.delete("models", "device=?", where)
    }
}
