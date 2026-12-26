package dev.pedroz.opods

import org.junit.Assert.*
import org.junit.Test

class BatteryHistoryTest {
    private val now = 1_750_000_000_000L
    private val minute = 60_000L

    private fun sample(
        ago: Long, session: Long = 1, fresh: Boolean = true, mode: String = "normal",
        elapsed: Long = 100 * minute - ago, charging: Boolean = false,
    ) = json(
        "time" to now - ago, "session" to session, "elapsed" to elapsed, "mode" to mode,
        "levels" to listOf(70, 60, 50), "fresh" to listOf(fresh, false, false),
        "charging" to listOf(charging, false, false),
    )

    @Test fun offlineUsesLatestMeasuredSessionIgnoringFutureDataAndEmptyConnections() {
        val rows = listOf(sample(20 * minute), sample(10 * minute, 2), sample(8 * minute, 2, mode = "end"),
            sample(minute, 3, fresh = false), sample(-minute, 4))
        val latest = batteryHistory(rows, null, 0, now)
        assertEquals(listOf(now - 10 * minute), latest.times)
        assertEquals(now - 8 * minute, latest.end)
        assertTrue(batteryHistory(rows, 3, 0, now).readings.isEmpty())
        assertEquals(listOf(now - 20 * minute), batteryHistory(rows, 1, 0, now).times)
    }

    @Test fun periodsHaveFixedTimeBoundsAndRespectCaseOnlySamples() {
        val day = 24 * 60 * minute
        val case = sample(0).put("fresh", org.json.JSONArray(listOf(false, false, true)))
        val rows = listOf(sample(8 * day), sample(7 * day), sample(day), case, sample(-1))
        val daily = batteryHistory(rows, null, 24, now)
        assertEquals(now - day, daily.start)
        assertEquals(listOf(now - day, now), daily.times)
        assertNull(daily.readings.last()[0])
        assertEquals(50, daily.readings.last()[2]?.level)
        assertEquals(listOf(now - 7 * day, now - day, now), batteryHistory(rows, 1, 168, now).times)
    }

    @Test fun staleLevelsNeverProduceDotsOrHideTheLastValidPoint() {
        val rows = listOf(sample(4 * minute), sample(3 * minute, fresh = false), sample(minute))
        val chart = batteryHistory(rows, 1, 0, now)
        assertEquals(2, chart.readings.size)
        assertTrue(chart.readings.last()[0]!!.linked)
        assertNull(chart.readings.last()[1])
        rows[1].put("levels", org.json.JSONArray(listOf(-1, 50, 50)))
        assertFalse(batteryHistory(rows, 1, 0, now).readings.last()[0]!!.linked)
    }

    @Test fun breaksAreNotBridgedAcrossChargingDisconnectsOrClockChanges() {
        fun linked(vararg rows: org.json.JSONObject) =
            batteryHistory(rows.toList(), null, 24, now).readings.last()[0]!!.linked
        assertTrue(linked(sample(15 * minute), sample(0)))
        assertFalse(linked(sample(15 * minute + 1), sample(0)))
        assertFalse(linked(sample(minute), sample(0, session = 2)))
        assertFalse(linked(sample(2 * minute), sample(minute, mode = "end"), sample(0)))
        assertFalse(linked(sample(minute), sample(0, charging = true)))
        assertFalse(linked(sample(minute), sample(0, elapsed = 1)))
        assertFalse(linked(sample(minute), sample(0, elapsed = 120 * minute)))
    }

    @Test fun cursorUsesNearestTimestampAndClampsOutOfBoundsDrags() {
        val chart = batteryHistory(listOf(sample(10 * minute), sample(9 * minute), sample(0)), 1, 0, now)
        assertEquals(.1f, chart.fraction(now - 9 * minute), .00001f)
        assertEquals(0, chart.nearest(-1f))
        assertEquals(1, chart.nearest(.12f))
        assertEquals(2, chart.nearest(.6f))
        assertEquals(2, chart.nearest(2f))
    }

    @Test fun cursorUsesLastMeasurementAtATimestampWithoutAdoptingBoundaryModes() {
        val rows = listOf(sample(10 * minute), sample(5 * minute, mode = "idle"),
            sample(5 * minute, mode = "call"), sample(5 * minute, fresh = false, mode = "anc"),
            sample(5 * minute, mode = "end"), sample(0, session = 2))
        val chart = batteryHistory(rows, null, 24, now)
        assertEquals(listOf("normal", "idle", "call", "normal"), chart.readings.map { it.mode })
        for (ago in listOf(6, 5, 4)) {
            assertEquals(2, chart.nearest(chart.fraction(now - ago * minute)))
        }
    }

    @Test fun usageRetainsBoundariesAndRejectsGapsInactiveAndDisconnectedIntervals() {
        fun row(ago: Int, mode: String, active: Boolean = true, session: Long = 1) =
            sample(ago * minute, session, fresh = false, mode = mode)
                .put("active", org.json.JSONArray(listOf(false, active)))
        val rows = listOf(row(31, "normal"), row(30, "anc"), row(27, "idle"), row(25, "call"),
            row(21, "idle", active = false), row(20, "normal"), row(4, "call"), row(3, "anc", session = 2),
            row(2, "end", session = 2), row(0, "normal", session = 2))
        assertArrayEquals(longArrayOf(5 * minute, 2 * minute, 4 * minute), batteryUsage(rows))
        assertArrayEquals(LongArray(3), batteryUsage(emptyList()))
        assertArrayEquals(LongArray(3), batteryUsage(rows.take(1)))
    }
}
