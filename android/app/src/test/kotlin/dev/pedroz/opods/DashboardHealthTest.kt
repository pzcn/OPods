package dev.pedroz.opods

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class DashboardHealthTest {
    private val start = Instant.parse("2026-12-24T18:15:00Z").toEpochMilli()

    @Test fun lastFreshReadingPerHourIsIndependentForBothEarsAndTheCase() {
        fun row(offset: Long, left: Int?, right: Int?, case: Int?, freshLeft: Boolean = true) = json(
            "time" to start + offset, "levels" to listOf(left, right, case),
            "fresh" to listOf(freshLeft, right != null, case != null))
        val series = batteryHours(listOf(
            row(-1, 96, 98, 99), row(0, 90, 94, null), row(1000, 85, null, null),
            row(3_600_000L, null, null, 66), row(7_200_000L, 65, 71, null, freshLeft = false),
            row(DAY_MILLIS, 51, null, null), row(DAY_MILLIS + 1, 32, 32, 30),
        ), start + DAY_MILLIS)
        assertEquals(24, series.first().size)
        assertEquals(listOf(85, 51), series[0].filterNotNull())
        assertEquals(51, series[0].last())
        assertEquals(listOf(94, null, 71), series[1].take(3))
        assertEquals(66, series[2][1])
        assertEquals(1, series[2].filterNotNull().size)
    }

    @Test fun listeningUsesLocalDayAndLatestBucketWithoutCountingItTwice() {
        fun bucket(minutes: Long, low: Int, mid: Int, high: Int) =
            json("utc" to start / 1000 + minutes * 60, "safe" to low, "moderate" to mid, "loud" to high)
        val rows = listOf(bucket(-60, 100, 200, 300), bucket(0, 10, 20, 30), bucket(0, 60, 10, 10),
            bucket(60, 0, 10, 10), bucket(1440, 999, 888, 777))
        val today = dailyListening(rows, start, ZoneId.of("Asia/Kathmandu"))
        assertEquals(DailyListening(60, 20, 20), today)
        assertEquals(100, today.duration)
        assertEquals(20, today.highPercent)
        assertEquals(0, dailyListening(emptyList(), start, ZoneId.of("UTC")).highPercent)
    }

    @Test fun denseDayMatchesDetailReadingsAcrossStaleSamplesAndReconnections() {
        val now = start + DAY_MILLIS
        val rows = (-1..1441).map { i ->
            val mode = if (i % 17 == 0) "end" else "normal"
            json("mode" to mode, "time" to start + i * 60_000L, "elapsed" to i * 60_000L, "session" to i / 17,
                "fresh" to listOf(true, i % 2 == 0, i % 91 == 0),
                "levels" to listOf(i % 106, 100 - i % 108, i % 95))
        }.toMutableList()
        rows.add(rows.lastIndex, json("time" to now, "levels" to listOf(0, 101, 84), "fresh" to listOf(true, true, false)))
        val detail = batteryHistory(rows, 24, now)
        val expected = List(3) { MutableList<Int?>(24) { null } }
        for (reading in detail.readings) {
            val hour = ((reading.time - start) / HOUR_MILLIS).toInt().coerceAtMost(23)
            for (side in 0..2) reading[side]?.let { expected[side][hour] = it.level }
        }
        assertEquals(expected, batteryHours(rows, now))
    }

    @Test fun dailyListeningUsesBothLocalMidnightsOnClockChangeDays() {
        val zone = ZoneId.of("America/New_York")
        for (date in listOf(LocalDate.of(2026, 3, 8), LocalDate.of(2026, 11, 1))) {
            val from = date.atStartOfDay(zone).toEpochSecond()
            val until = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
            val rows = listOf(from - 1, from, until - 1, until).map { json("utc" to it, "safe" to 60) }
            assertEquals(120, dailyListening(rows, from * 1000, zone).duration)
        }
    }

    @Test fun postureKeepsLastLiveBucketAndExcludesUnknownOrOutOfRangeTime() {
        val rows = listOf(json("utc" to 9, "normal" to 120), json("utc" to 10, "normal" to 10),
            json("utc" to 15, "bad" to 90))
        val live = JSONArray().put(json("utc" to 15, "mild" to 10)).put(json("utc" to 19, "bad" to 4))
            .put(json("utc" to 15, "mild" to 12, "unknown" to 30)).put(json("utc" to 20, "normal" to 100))
        assertEquals(listOf(10, 12, 4), dailyPosture(rows, live, start = 10, now = 19))
        assertEquals(listOf(10, 0, 90), dailyPosture(rows, null, start = 10, now = 19))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DashboardHistoryQueryTest {
    private fun read(load: ((HealthHistory?) -> Unit) -> Unit): HealthHistory {
        var result: HealthHistory? = null
        load { result = it }
        HealthBackup.exclusive { /* Wait for the history queue before running callbacks. */ }
        shadowOf(Looper.getMainLooper()).idle()
        return requireNotNull(result)
    }

    @Test fun lowerBoundIsInclusiveAndPreservesOlderMobilityAndFullDetailHistory() {
        val app = RuntimeEnvironment.getApplication()
        val device = "TEST-DAILY"
        val from = System.currentTimeMillis() / 1000 - 5
        val since = from * 1000
        HealthBackup.exclusive {
            val posture = PostureLog.database(app)
            val listening = ListeningHealthLog.database(app)
            posture.execSQL("INSERT INTO mobility(device,time,forward) VALUES(?,?,41)", arrayOf<Any>(device, since - 2))
            posture.execSQL("INSERT INTO mobility(device,time,forward) VALUES(?,?,42)", arrayOf<Any>(device, since - 1))
            for (sec in listOf(from - 1, from)) {
                posture.execSQL("INSERT INTO buckets VALUES(?,?,10,0,0,0)", arrayOf<Any>(device, sec))
                listening.execSQL("INSERT INTO buckets VALUES(?,?,10,0,0,40,400)", arrayOf<Any>(device, sec))
            }
        }
        val posture = read { PostureLog.history(app, device, since, it) }
        assertEquals(from, posture.buckets.single().getLong("utc"))
        assertEquals(since - 1, posture.mobility.single().getLong("time"))
        assertEquals(from, read { ListeningHealthLog.history(app, device, since, it) }.buckets.single().getLong("utc"))
        val full = read { PostureLog.history(app, device, it) }
        assertEquals(2, full.buckets.size)
        assertEquals(2, full.mobility.size)
        assertEquals(2, read { ListeningHealthLog.history(app, device, it) }.buckets.size)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w340dp-h660dp-xhdpi")
class DashboardHealthCardTest {
    @get:Rule val ui = createComposeRule()

    @Test fun pendingReadsCannotReplaceNewerDetailsOrClearedRecords() {
        val vm = PodsViewModel {}
        vm.environment(json("selectedDevice" to "AA", "savedDevices" to listOf(json("address" to "AA"))))
        val replies = mutableListOf<(Any?) -> Unit>()
        val screen = Screen(vm.state.value, vm, { _, _, done -> replies += done }, {}, {}, {})
        val snapshots = screen.dashboardData
        val day = java.time.LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val today = json("utc" to day / 1000L, "safe" to 240)
        val first = HealthHistory(buckets = listOf(today))
        snapshots.refresh(screen, "listening", day, 0)
        snapshots.refresh(screen, "listening", day, 0)
        assertEquals(1, replies.size)
        replies.single()(first)
        assertEquals(first, screen.backPreview().dashboardData.read("listening", day))
        assertEquals(null, snapshots.read("listening", day + DAY_MILLIS))

        vm.accept(json("id" to 0L, "listeningRevision" to 1))
        snapshots.refresh(screen, "listening", day, 1)
        assertEquals(first, snapshots.read("listening", day))
        val newer = json("utc" to day / 1000L, "safe" to 360)
        snapshots.fromDetail("listening", 1, HealthHistory(buckets = listOf(
            json("utc" to day / 1000L - 1, "safe" to 999), newer)))
        replies.last()(first)
        assertEquals(listOf(newer), snapshots.read("listening", day)?.buckets)
        snapshots.listeningCleared(2)
        assertEquals(HealthHistory(), snapshots.read("listening", day))

        snapshots.refresh(screen, "power", day, 0)
        snapshots.clear()
        replies.last()(HealthHistory(power = listOf(json("time" to day))))
        assertEquals(null, snapshots.read("power", day))
        assertEquals(null, snapshots.read("listening", day))
    }

    @Test fun editingSkipsHistoryAndAnOfflineDeviceSwitchDiscardsThePreviousRead() {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel {}
        val editing = mutableStateOf(true)
        val replies = mutableMapOf<String, (Int) -> Unit>()
        var opened: Page? = null
        val dispatch: Dispatch = { method, args, done ->
            assertEquals("listeningHistory", method)
            val start = args.getLong("sinceMillis") / 1000L
            replies[args.getString("address")] = { duration ->
                done(HealthHistory(buckets = listOf(json("utc" to start, "safe" to duration))))
            }
        }
        fun select(address: String) = vm.environment(json("selectedDevice" to address,
            "savedDevices" to listOf(json("address" to address))))
        select("AA")
        ui.setContent {
            val state = vm.state.collectAsState().value
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                DashboardDay(enabled = !editing.value) {
                    Screen(state, vm, dispatch, { opened = it }, {}, {}).ListeningCard(
                        Modifier, compact = true, editPreview = editing.value)
                }
            }
        }
        ui.runOnIdle {
            assertEquals(0, replies.size)
            editing.value = false
        }
        ui.runOnIdle {
            assertEquals(setOf("AA"), replies.keys)
            select("BB")
        }
        ui.runOnIdle {
            replies.getValue("BB")(27)
            replies.getValue("AA")(48)
        }
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("27 秒", substring = true).assertExists()
        ui.onNodeWithText("48 秒", substring = true).assertDoesNotExist()
        ui.onNodeWithText("今日听音").performClick()
        ui.runOnIdle { assertEquals(Page.Listening, opened) }
    }
}
