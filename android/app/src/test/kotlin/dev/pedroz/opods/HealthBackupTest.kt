package dev.pedroz.opods

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val address = "AA:BB:CC:DD:EE:FF"

private fun emptyHistory() =
    JSONObject("""{"listening":[],"posture":[],"mobility":[],"readings":[],"models":[]}""")

private fun JSONObject.addRow(key: String, vararg columns: Any?) {
    val row = JSONArray().put(address)
    for (item in columns) row.put(item ?: JSONObject.NULL)
    getJSONArray(key).put(row)
}

private fun model(samples: Int): String {
    val entry = """{"rate":8.5,"samples":$samples,"error":null}"""
    val ear = """{"history":[$entry,$entry,$entry],"latest":{"session":22,"t":30000,"level":89,"supplemental":false},
        "segment":{"mode":"Normal","level":89,"drops":[[30000,89]]},"steps":[1],"displayed":["Normal",630]}"""
    return """{"ears":[$ear,$ear]}"""
}

private fun sample(time: Long, mode: String = "idle") =
    requireNotNull(PowerSession(address, 22).sample(
        JSONObject("""{"parts":[{"wear":2,"percent":89},{},{}]}"""), mode, 30_000, time,
    )).toString()

class HealthBackupValidationTest {
    @Test fun playbackSpansAreBoundedAndOlderModelsRemainRestorable() {
        fun history(loss: Int = 10, intervals: Int = 1, duration: Long = 1_800_000, count: Int = 3): JSONObject {
            val state = JSONObject(model(2))
            val entry = state.getJSONArray("ears").getJSONObject(0).getJSONArray("history").getJSONObject(1)
            entry.put("playback", JSONArray().apply {
                repeat(count) { put(json("loss" to loss, "ms" to duration, "intervals" to intervals)) }
            })
            return emptyHistory().apply { addRow("models", state.toString()) }
        }
        HealthBackup.validate(emptyHistory().apply { addRow("models", model(2)) })
        HealthBackup.validate(history())
        for (bad in listOf(history(0), history(intervals = 11), history(duration = 10), history(count = 13))) {
            assertThrows(Exception::class.java) { HealthBackup.validate(bad) }
        }
    }

    @Test fun malformedRowsAndConflictingPrimaryKeysAreRejected() {
        val now = System.currentTimeMillis()
        fun reject(block: JSONObject.() -> Unit) {
            assertThrows(Exception::class.java) { HealthBackup.validate(emptyHistory().apply(block)) }
        }
        reject { remove("mobility") }
        reject { put("futureField", true) }
        reject { addRow("listening", now / 1000, 3600, 1, 0, 70, 36070) }
        reject { addRow("listening", now / 1000, 0, 0, 10, 50, 500) }
        reject { addRow("posture", now / 1000, 0, 0, 0, 65536) }
        reject { addRow("posture", now / 1000, "2", 0, 0, 0) }
        reject { repeat(2) { addRow("posture", now / 1000, it, 0, 0, 0) } }
        reject { addRow("mobility", now, null, null, null, null, null, null) }
        reject { addRow("mobility", now, 181, null, null, null, 100, null) }
        reject { addRow("models", """{"ears":[]}""") }
        reject { addRow("models", model(-1)) }
        reject { addRow("models", model(3) + "{}") }
        reject { addRow("readings", now, sample(now - 1)) }
        reject { addRow("readings", now, JSONObject(sample(now)).put("levels", JSONArray("[999,2,3]")).toString()) }
        reject { getJSONArray("models").put(JSONArray().put("badAddress").put(model(1))) }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HealthBackupTest {
    @Test fun powerHistoryUpgradeKeepsRowsAndIndexesExpiryIndependentlyOfDevice() {
        val app = RuntimeEnvironment.getApplication()
        app.openOrCreateDatabase("power.db", Application.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE readings(device TEXT, time INTEGER, sample TEXT)")
            db.execSQL("CREATE INDEX timeline ON readings(device, time)")
            db.execSQL("CREATE TABLE models(device TEXT PRIMARY KEY, state TEXT NOT NULL)")
            db.execSQL("INSERT INTO readings VALUES ('AA', 123, '{}')")
            db.version = 1
        }
        HealthBackup.exclusive {
            val db = PowerLog.database(app)
            db.rawQuery("SELECT time FROM readings WHERE device='AA'", null).use {
                check(it.moveToFirst())
                assertEquals(123L, it.getLong(0))
            }
            db.rawQuery("EXPLAIN QUERY PLAN DELETE FROM readings WHERE time < 100", null).use {
                check(it.moveToFirst())
                check(it.getString(3).contains("expiry"))
            }
        }
    }

    @Test fun exportSkipsLegacyEmptyMeasurementsWithoutChangingLocalHistory() {
        val app = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        HealthBackup.restore(app, emptyHistory(), replace = true)
        HealthBackup.exclusive {
            val db = PostureLog.database(app)
            db.execSQL("INSERT INTO mobility(device,time) VALUES(?,?)", arrayOf<Any>(address, now - 1))
            db.execSQL("INSERT INTO mobility(device,time,rotate_right) VALUES(?,?,0)", arrayOf<Any>(address, now))
            val rows = HealthBackup.export(app).getJSONArray("mobility")
            assertEquals(1, rows.length())
            assertEquals(now, rows.getJSONArray(0).getLong(1))
            assertEquals(0.0, rows.getJSONArray(0).getDouble(7), 0.0)
            db.rawQuery("SELECT COUNT(*) FROM mobility WHERE device=?", arrayOf(address)).use {
                it.moveToFirst()
                assertEquals(2, it.getInt(0))
            }
        }
    }

    @Test fun restoreKeepsQueueOrderingAndCanMergeReplaceAndRollback() {
        val app = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        val sec = now / 1000
        val data = emptyHistory().apply {
            addRow("listening", sec, 12, 0, 0, 10, 120)
            addRow("posture", sec, 15, 4, 0, 0)
            addRow("mobility", now, 1.25, null, null, null, null, null)
            addRow("readings", now, sample(now))
            addRow("readings", now, sample(now, "end"))
            addRow("models", model(7))
        }
        HealthBackup.restore(app, data, replace = true)
        PostureLog.saveBuckets(app, address, JSONArray().put(JSONObject().put("utc", sec).put("normal", 22)))
        val before = HealthBackup.export(app)
        assertEquals(22, before.getJSONArray("posture").getJSONArray(0).getInt(2))
        assertEquals(2, before.getJSONArray("readings").length())

        val incoming = JSONObject(data.toString()).apply {
            getJSONArray("listening").getJSONArray(0).put(2, 24).put(6, 240)
            getJSONArray("models").getJSONArray(0).put(1, model(1))
            addRow("listening", sec - 3600, 15, 0, 0, 10, 150)
            addRow("posture", sec - 31 * 86400, 11, 0, 0, 0)
            val expired = now - 8L * 86_400_000
            addRow("readings", expired, sample(expired))
            addRow("mobility", now, 2.0, null, null, null, null, null)
        }
        HealthBackup.exclusive {
            repeat(2) { HealthBackup.restore(app, incoming, replace = false) }
            val merged = HealthBackup.export(app)
            assertEquals(2, merged.getJSONArray("listening").length())
            assertEquals(12, merged.getJSONArray("listening").getJSONArray(1).getInt(2))
            assertEquals(1, merged.getJSONArray("posture").length())
            assertEquals(22, merged.getJSONArray("posture").getJSONArray(0).getInt(2))
            assertEquals(2, merged.getJSONArray("mobility").length())
            assertEquals(2, merged.getJSONArray("readings").length())
            assertEquals(model(7), merged.getJSONArray("models").getJSONArray(0).getString(1))

            val invalid = emptyHistory().apply { addRow("models", "{}") }
            assertThrows(Exception::class.java) { HealthBackup.restore(app, invalid, replace = true) }
            assertEquals(merged.toString(), HealthBackup.export(app).toString())
            val many = emptyHistory().apply {
                repeat(62) { addRow("mobility", now - it, 1, null, null, null, 20, null) }
            }
            HealthBackup.restore(app, many, replace = true)
            val retained = HealthBackup.export(app)
            assertEquals(0, retained.getJSONArray("models").length())
            assertEquals(60, retained.getJSONArray("mobility").length())
            assertEquals(now - 59, retained.getJSONArray("mobility").getJSONArray(0).getLong(1))

            HealthBackup.restore(app, before, replace = true)
            assertEquals(before.toString(), HealthBackup.export(app).toString())
        }
    }
}
