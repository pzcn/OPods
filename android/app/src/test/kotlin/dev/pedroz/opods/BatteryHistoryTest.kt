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

    @Test fun wallClockWindowsExcludeFutureAndStaleReports() {
        val six = 360 * minute
        val rows = listOf(sample(six + 1), sample(six), sample(20 * minute), sample(10 * minute, 2), sample(8 * minute, 2, mode = "end"),
            sample(minute, 3, fresh = false), sample(-minute, 4))
        val chart = batteryHistory(rows, 6, now)
        assertEquals(now - six, chart.start)
        assertEquals(now, chart.end)
        assertEquals(listOf(now - six, now - 20 * minute, now - 10 * minute), chart.times)
        assertTrue(chart.readings.none { it[0]!!.linked })
        assertTrue(batteryHistory(rows, 6, now + 2 * six).readings.isEmpty())
    }

    @Test fun offlineLevelsRetainTheActualTimeOfEachPartsLastReading() {
        fun part(ago: Long, side: Int, level: Int) = sample(ago)
            .put("fresh", org.json.JSONArray(List(3) { it == side }))
            .put("levels", org.json.JSONArray(List(3) { if (it == side) level else 100 }))
        val rows = listOf(
            part(2 * DAY_MILLIS, 2, 40),
            part(5 * minute, 0, 65),
            part(4 * minute, 1, 69),
            part(4 * minute, 0, 64),
            sample(3 * minute, fresh = false),
            part(2 * minute, 1, 127),
            sample(minute, mode = "end"),
            part(-minute, 2, 80),
        )
        val latest = batteryHistory(rows, 7 * 24, now).latestBySide
        assertEquals(listOf(64, 69, 40), latest.mapIndexed { side, row -> row?.get(side)?.level })
        assertEquals(listOf(now - 4 * minute, now - 4 * minute, now - 2 * DAY_MILLIS), latest.map { it?.time })
        assertNull(batteryHistory(rows, 24, now).latestBySide[2])
        val day = batteryHours(rows, now)
        assertEquals(listOf(64), day[0].filterNotNull())
        assertEquals(listOf(69), day[1].filterNotNull())
        assertTrue(day[2].all { it == null })
    }

    @Test fun offlineLevelsOmitUnavailablePartsAndRejectExpiredSamples() {
        val rows = listOf(sample(PowerLog.WEEK_MS + 1), sample(minute, fresh = false), sample(0, mode = "end"))
        assertTrue(batteryHistory(rows, 7 * 24, now).latestBySide.all { it == null })
        val latest = batteryHistory(rows + sample(0), 7 * 24, now).latestBySide
        assertEquals(listOf(70, null, null), latest.mapIndexed { side, row -> row?.get(side)?.level })
    }

    @Test fun periodsHaveFixedTimeBoundsAndRespectCaseOnlySamples() {
        val day = 24 * 60 * minute
        val case = sample(0).put("fresh", org.json.JSONArray(listOf(false, false, true)))
        val rows = listOf(sample(8 * day), sample(7 * day), sample(day), case, sample(-1))
        val daily = batteryHistory(rows, 24, now)
        assertEquals(now - day, daily.start)
        assertEquals(listOf(now - day, now), daily.times)
        assertNull(daily.readings.last()[0])
        assertEquals(50, daily.readings.last()[2]?.level)
        assertEquals(listOf(now - 7 * day, now - day, now), batteryHistory(rows, 168, now).times)
    }

    @Test fun rollingDayKeepsOfflineHoursAndOnlySelectsVisibleTraces() {
        val rows = listOf(
            sample(18 * HOUR_MILLIS), sample(18 * HOUR_MILLIS - minute, mode = "end"),
            sample(6 * HOUR_MILLIS, session = 2), sample(6 * HOUR_MILLIS - minute, session = 2, mode = "end"),
        )
        val chart = batteryHistory(rows, 24, now)
        assertEquals(listOf(.25f, .75f), chart.times.map(chart::fraction))
        assertTrue(chart.breaks.isEmpty())
        assertFalse(chart.readings.last()[0]!!.linked)
        val radius = 2f / 320
        assertEquals(0, chart.nearest(.251f, radius))
        assertEquals(1, chart.nearest(.75f, radius))
        for (x in listOf(0f, .5f, 1f)) assertEquals(-1, chart.nearest(x, radius))
        val slots = batteryHours(rows, now).first()
        assertEquals(listOf(6, 18), slots.indices.filter { slots[it] != null })
    }

    @Test fun dayCursorRespectsShortDisconnectsAndLinksSpanningCaseOnlyReadings() {
        val case = sample(24 * minute).put("fresh", org.json.JSONArray(listOf(false, false, true)))
        val rows = listOf(sample(30 * minute), case, sample(18 * minute),
            sample(17 * minute, mode = "end"), sample(8 * minute, session = 2))
        val chart = batteryHistory(rows, 24, now)
        fun select(ago: Int) = chart.nearest(chart.fraction(now - ago * minute), 0f)
        assertEquals(0, select(28))
        assertEquals(2, select(20))
        assertEquals(-1, select(13))
        assertEquals(3, select(8))
    }

    @Test fun hiddenCaseLineCannotFillAGapBetweenEarbudReports() {
        val left = sample(10 * minute).put("fresh", org.json.JSONArray(listOf(true, false, true)))
        val right = sample(0).put("fresh", org.json.JSONArray(listOf(false, true, true)))
        val chart = batteryHistory(listOf(left, right), 24, now)
        val middle = chart.fraction(now - 5 * minute)
        assertEquals(-1, chart.nearest(middle, hitRadius = 0f, lastSide = 1))
        assertTrue(chart.nearest(middle, hitRadius = 0f, lastSide = 2) >= 0)
    }

    @Test fun staleLevelsNeverProduceDotsOrHideTheLastValidPoint() {
        val rows = listOf(sample(4 * minute), sample(3 * minute, fresh = false), sample(minute))
        val chart = batteryHistory(rows, 6, now)
        assertEquals(2, chart.readings.size)
        assertTrue(chart.readings.last()[0]!!.linked)
        assertNull(chart.readings.last()[1])
        rows[1].put("levels", org.json.JSONArray(listOf(-1, 50, 50)))
        assertFalse(batteryHistory(rows, 6, now).readings.last()[0]!!.linked)
    }

    @Test fun breaksAreNotBridgedAcrossChargingDisconnectsOrClockChanges() {
        fun linked(vararg rows: org.json.JSONObject) =
            batteryHistory(rows.toList(), 24, now).readings.last()[0]!!.linked
        assertTrue(linked(sample(15 * minute), sample(0)))
        assertFalse(linked(sample(15 * minute + 1), sample(0)))
        assertFalse(linked(sample(minute), sample(0, session = 2)))
        assertFalse(linked(sample(2 * minute), sample(minute, mode = "end"), sample(0)))
        assertFalse(linked(sample(minute), sample(0, charging = true)))
        assertFalse(linked(sample(minute), sample(0, elapsed = 1)))
        assertFalse(linked(sample(minute), sample(0, elapsed = 120 * minute)))
    }

    @Test fun cursorUsesNearestTimestampAndClampsOutOfBoundsDrags() {
        val chart = batteryHistory(listOf(sample(360 * minute), sample(324 * minute), sample(0)), 6, now)
        assertEquals(.1f, chart.fraction(now - 324 * minute), .00001f)
        assertEquals(0, chart.nearest(-1f))
        assertEquals(1, chart.nearest(.12f))
        assertEquals(2, chart.nearest(.6f))
        assertEquals(2, chart.nearest(2f))
    }

    @Test fun cursorUsesLastMeasurementAtATimestampWithoutAdoptingBoundaryModes() {
        val rows = listOf(sample(10 * minute), sample(5 * minute, mode = "idle"),
            sample(5 * minute, mode = "call"), sample(5 * minute, fresh = false, mode = "anc"),
            sample(5 * minute, mode = "end"), sample(0, session = 2))
        val chart = batteryHistory(rows, 24, now)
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
        val start = now - 360 * minute
        assertArrayEquals(longArrayOf(5 * minute, 2 * minute, 4 * minute), batteryUsage(BatteryWindow(rows, start, now)))
        assertArrayEquals(LongArray(3), batteryUsage(BatteryWindow(emptyList(), start, now)))
        assertArrayEquals(LongArray(3), batteryUsage(BatteryWindow(rows.take(1), start, now)))
    }

    @Test fun usageClipsWearToSixHoursAndExcludesFutureAndClockGaps() {
        val start = now - 360 * minute
        fun worn(ago: Int, elapsed: Int) = sample(ago * minute, elapsed = elapsed * minute)
            .put("active", org.json.JSONArray(listOf(true, false)))
        val rows = listOf(worn(370, 0), worn(365, 5), worn(355, 15), worn(5, 16), worn(-2, 23))
        assertArrayEquals(longArrayOf(5 * minute, 0, 0), batteryUsage(BatteryWindow(rows, start, now)))
        assertEquals(listOf(now - 355 * minute, now - 5 * minute), batteryHistory(rows, 6, now).times)
    }

    @Test fun connectedTimeSkipsNightsButKeepsActualReadingDatesAndIdleTime() {
        val hour = 60 * minute
        val rows = listOf(sample(8 * DAY_MILLIS), sample(36 * hour), sample(33 * hour),
            sample(33 * hour, mode = "end"), sample(4 * hour, 2), sample(3 * hour, 2, charging = true),
            sample(hour, 2, mode = "end"), sample(-minute, 3))
        val chart = batteryHistory(connectedBatteryWindow(rows, now))
        assertEquals(6 * hour, chart.end - chart.start)
        assertEquals(listOf(0L, 3 * hour, 3 * hour, 4 * hour), chart.times)
        assertEquals(listOf(3 * hour), chart.breaks)
        assertEquals(now - 4 * hour, chart.readings[chart.nearest(.5f)].time)
        assertFalse(chart.readings[2][0]!!.linked)
        assertTrue(chart.readings[3][0]!!.charging)
    }

    @Test fun connectedWindowTrimsOnlyTheOverlappingPartOfTheOldestInterval() {
        fun worn(minutesAgo: Int) = sample(minutesAgo * minute, elapsed = (500 - minutesAgo) * minute)
            .put("active", org.json.JSONArray(listOf(true, true)))
        val rows = listOf(worn(420), worn(365), worn(355), worn(0))
        val window = connectedBatteryWindow(rows, now)
        val chart = batteryHistory(window)
        assertEquals(360 * minute, chart.end - chart.start)
        assertEquals(listOf(now - 355 * minute, now), chart.readings.map { it.time })
        assertFalse(chart.readings.first()[0]!!.linked)
        assertArrayEquals(longArrayOf(5 * minute, 0, 0), batteryUsage(window))
    }

    @Test fun isolatedConnectionsAndClockResetsDoNotInventDuration() {
        val rows = listOf(sample(100 * minute), sample(70 * minute, 2, elapsed = 5 * minute),
            sample(5 * minute, 2, elapsed = 6 * minute), sample(minute, 2, elapsed = 0L))
        val chart = batteryHistory(connectedBatteryWindow(rows, now))
        assertEquals(0L, chart.end - chart.start)
        assertEquals(1f, chart.fraction(chart.readings.last().position), 0f)
        assertEquals(now - minute, chart.readings[chart.nearest(.5f)].time)
        assertTrue(chart.readings.none { it[0]!!.linked })
    }
}
