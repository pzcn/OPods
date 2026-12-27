package dev.pedroz.opods

import android.app.Application
import android.os.Looper
import java.time.LocalDate
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetHistoryTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private var changes = 0

    @Before @After fun reset() {
        WidgetHistory.clear()
        Live.address = null
        Live.status = "idle"
        drain()
    }

    private fun drain() {
        // Flush writes, revision notifications, and any coalesced read, in order.
        repeat(3) {
            HealthBackup.exclusive { Unit }
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun read(address: String = "aa", refresh: Boolean = false) =
        WidgetHistory.read(app, address, refresh) { changes++ }

    private fun power(time: Long, session: Int, fresh: List<Boolean>, mode: String = "normal") {
        val sample = json("session" to session, "mode" to mode, "fresh" to fresh, "levels" to listOf(60, 80, 90))
        HealthBackup.exclusive {
            PowerLog.database(app).execSQL("INSERT INTO readings VALUES(?,?,?)", arrayOf<Any>("AA", time, sample.toString()))
        }
    }

    @Test fun offlinePowerUsesOnlyFreshPartsAndTheLastSession() {
        val now = System.currentTimeMillis()
        val all = listOf(true, true, true)
        power(now - PowerLog.WEEK_MS - 1000, 1, all)
        power(now + 60_000, 1, all)
        assertNull(read())
        drain()
        assertNull(read()?.lastAt)
        power(now - 5000, 1, all)
        power(now - 4000, 2, listOf(false, true, false))
        power(now - 3000, 2, listOf(true, false, false))
        power(now - 2000, 2, listOf(false, false, false))
        power(now - 1000, 2, all, "end")
        read(refresh = true)
        drain()
        assertEquals(WidgetHistoryData(60, 80, null, now - 3000, 0), read("AA"))
        Live.address = "AA"
        Live.status = "connected"
        assertNull(read()?.left)
        drain()
        assertNull(read()?.lastAt)
    }

    @Test fun dailyTotalsFollowCommittedSegmentsAndClearsWithoutPolling() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        Live.address = "AA"
        Live.status = "connected"
        read()
        drain()
        assertEquals(0, read()?.todaySeconds)
        ListeningHealthLog.recordSegment(app, "AA", today - 40_000, today + 30_000, 50)
        ListeningHealthLog.recordSegment(app, "AA", today + 30_000, today + 60_000, 85)
        ListeningHealthLog.recordSegment(app, "BB", today, today + 80_000, 70)
        drain()
        assertEquals(60, read()?.todaySeconds)
        val before = changes
        repeat(10) { read(refresh = true) }
        drain()
        assertEquals(before, changes)
        ListeningHealthLog.clear(app, "AA") {}
        drain()
        assertEquals(0, read()?.todaySeconds)
        assertEquals(before + 1, changes)
    }

    @Test fun staleReadsCannotCrossDeviceChangesOrRepopulateAfterRemoval() {
        power(System.currentTimeMillis(), 3, listOf(true, true, true))
        WidgetHistory.read(app, "AA", true) { fail("Old device received a late update") }
        assertNull(read("BB"))
        drain()
        assertEquals(1, changes)
        assertNull(read("BB")?.right)
        assertNull(read("AA"))
        WidgetHistory.clear()
        drain()
        assertEquals(1, changes)
    }
}
