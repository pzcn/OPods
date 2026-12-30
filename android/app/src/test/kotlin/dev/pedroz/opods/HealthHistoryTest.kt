package dev.pedroz.opods

import android.app.Application
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HealthHistoryTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before fun startWithNoTestRecords() {
        PostureLog.remove(app, "AA")
    }

    private fun <T> await(start: ((T) -> Unit) -> Unit): T {
        val result = CompletableFuture<T>()
        start { result.complete(it) }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!result.isDone && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (!result.isDone) Thread.sleep(5)
        }
        return result.get(1, TimeUnit.SECONDS)
    }

    private fun save(record: JSONObject): Boolean = await { PostureLog.saveMobility(app, "AA", record, it) }
    private fun history(address: String = "aa"): List<JSONObject> {
        val data = await<HealthHistory?> { PostureLog.history(app, address, it) }
        return requireNotNull(data).mobility
    }

    @Test fun allSixDirectionsRoundTripInScreenOrderThroughSqlite() {
        val angles = listOf(15.5, 22.0, 30.25, 35.0, 46.0, 50.0)
        val record = json("time" to 1000L)
        mobilityKeys.forEachIndexed { i, key -> record.put(key, angles[i]) }
        assertTrue(save(record))
        val restored = history().single()
        assertEquals(angles, mobilityKeys.map { restored.optDouble(it) })
        assertTrue(mobilityCount(restored).startsWith("6/6"))
        assertTrue(history("BB").isEmpty())
    }

    @Test fun legacySqliteColumnsKeepTheirOriginalDirectionOrder() {
        assertTrue(save(json("forward" to 1, "backward" to 2, "leftTilt" to 3,
            "rightTilt" to 4, "rotateLeft" to 5, "rotateRight" to 6)))
        val restored = history().single()
        assertEquals((1..6).toList(), mobilityKeys.map { restored.getInt(it) })
    }

    @Test fun postureAndListeningResultsArriveAsReadyToUseRecords() {
        val now = System.currentTimeMillis() / 1_000L
        val bucket = json("utc" to now, "normal" to 120, "mild" to 34, "bad" to 5, "unknown" to 2)
        PostureLog.saveBuckets(app, "Aa", JSONArray().put(bucket))
        val posture = requireNotNull(await<HealthHistory?> { PostureLog.history(app, "aA", it) })
        assertEquals(34, posture.buckets.single().getInt("mild"))
        assertTrue(posture.mobility.isEmpty())

        ListeningHealthLog.remove(app, "AA")
        ListeningHealthLog.recordSegment(app, "AA", (now - 100) * 1_000L, (now - 90) * 1_000L, 20)
        ListeningHealthLog.recordSegment(app, "AA", (now - 90) * 1_000L, (now - 60) * 1_000L, 50)
        ListeningHealthLog.recordSegment(app, "AA", (now - 60) * 1_000L, now * 1_000L, 51)
        val listening = requireNotNull(await<HealthHistory?> { ListeningHealthLog.history(app, "aa", it) })
        assertEquals(10, listening.buckets.sumOf { it.getInt("safe") })
        assertEquals(30, listening.buckets.sumOf { it.getInt("moderate") })
        assertEquals(60, listening.buckets.sumOf { it.getInt("loud") })
        assertEquals(4760, listening.buckets.sumOf { it.getInt("sumPctSecs") })
        assertTrue(await<Boolean> { ListeningHealthLog.clear(app, "aa", it) })
        val cleared = requireNotNull(await<HealthHistory?> { ListeningHealthLog.history(app, "AA", it) })
        assertTrue(cleared.buckets.isEmpty())
    }

    @Test fun batteryHistoryKeepsOrderAndSkipsOnlyTheBrokenRow() {
        fun load() = requireNotNull(await<HealthHistory?> { PowerLog.history(app, "aa", it) }).power
        PowerLog.remove(app, "AA")
        assertTrue(load().isEmpty())
        val now = System.currentTimeMillis()
        app.openOrCreateDatabase("power.db", 0, null).use { db ->
            db.execSQL("INSERT INTO readings VALUES(?,?,NULL)", arrayOf<Any>("AA", now - 1))
            for ((time, value) in listOf(now to "{\"session\":2}", now - 1 to "{", now - 2 to "{\"session\":1}")) {
                db.execSQL("INSERT INTO readings VALUES(?,?,?)", arrayOf<Any>("AA", time, value))
            }
        }
        assertEquals(listOf(1, 2), load().map { it.getInt("session") })
        val recent = requireNotNull(await<HealthHistory?> { PowerLog.history(app, "aa", now - 1, it) })
        assertEquals(listOf(2), recent.power.map { it.getInt("session") })
        PowerLog.remove(app, "AA")
        assertTrue(load().isEmpty())
    }

    @Test fun skippedDirectionsRemainAbsentAndAnEmptyRecordIsNeverASuccess() {
        assertFalse(save(json("time" to 1L)))
        assertFalse(save(json(mobilityKeys[0] to 181.0)))
        assertTrue(save(json(mobilityKeys[0] to 0.0, mobilityKeys[4] to 67.5)))
        val restored = history().single()
        assertEquals(0.0, restored.getDouble(mobilityKeys[0]), 0.0)
        assertEquals(67.5, restored.getDouble(mobilityKeys[4]), 0.0)
        assertTrue(mobilityCount(restored).startsWith("2/6"))
        assertFalse(restored.has(mobilityKeys[1]))
        PostureLog.remove(app, "AA")
        assertTrue(history().isEmpty())
    }
}
