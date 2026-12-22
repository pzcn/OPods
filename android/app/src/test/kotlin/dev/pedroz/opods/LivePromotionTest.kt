package dev.pedroz.opods

import android.app.NotificationManager
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LivePromotionTest {
    private val allowed = LiveGates(true, true, true, NotificationManager.IMPORTANCE_DEFAULT, true)
    private val history = PromotionHistory()

    private fun read(
        session: Long = 12L,
        gates: LiveGates = allowed,
        phase: String = "connected",
        hidden: String? = null,
        hasChip: Boolean = true,
    ) = JSONObject().also { history.append(it, session, gates, phase, hidden, hasChip) }

    @Test fun settingsDifferentiateNotificationChannelAndPromotionPermissions() {
        fun check(expected: String, gates: LiveGates) =
            assertEquals(expected, read(gates = gates).getString("liveStatus"))
        check("unsupported", allowed.copy(supported = false))
        check("off", allowed.copy(enabled = false))
        check("notices", allowed.copy(notices = false, allowed = false))
        check("channel", allowed.copy(importance = NotificationManager.IMPORTANCE_NONE, allowed = false))
        check("minimum", allowed.copy(importance = NotificationManager.IMPORTANCE_MIN))
        check("permission", allowed.copy(allowed = false))
        check("pending", allowed.copy(importance = NotificationManager.IMPORTANCE_LOW))
        check("pending", allowed)
    }

    @Test fun activeMonitoringDoesNotImplyThatAChipWasRequested() {
        fun inactive(phase: String, hidden: String? = null) =
            read(phase = phase, hidden = hidden, hasChip = false).getString("liveStatus")
        assertEquals("preview", inactive("preview"))
        assertEquals("disconnected", inactive("connecting", "inApp"))
        assertEquals("disconnected", inactive("idle"))
        assertEquals("inApp", inactive("connected", "inApp"))
        assertEquals("screenOff", inactive("connected", "screenOff"))
        assertEquals("waiting", inactive("connected"))
        assertFalse(read(hasChip = false).has("liveLastStatus"))
        assertFalse(read(hasChip = false).has("liveLastAt"))
    }

    @Test fun returningToAppPreservesTheConfirmedResultAndOriginalPostTime() {
        val request = history.begin(12L, 101L, 3000L, true)
        assertEquals("pending", read().getString("liveStatus"))
        history.observe(request, 101L, true)
        assertEquals("promoted", read().getString("liveStatus"))
        history.ordinary()
        val hidden = read(hidden = "inApp", hasChip = false)
        assertEquals("inApp", hidden.getString("liveStatus"))
        assertEquals("promoted", hidden.getString("liveLastStatus"))
        assertEquals(3000L, hidden.getLong("liveLastAt"))
        assertEquals("waiting", read(hasChip = false).getString("liveStatus"))
        assertEquals("pending", read().getString("liveStatus"))
        assertFalse(read(session = 13L).has("liveLastStatus"))
        assertFalse(read(session = 13L).has("liveLastAt"))
    }

    @Test fun onlyTheExactPostedCopyCanConfirmOrDenyPromotion() {
        val request = history.begin(12L, 102L, 4000L, true)
        history.observe(request, 101L, true)
        assertEquals("unknown", read().getString("liveStatus"))
        history.observe(request, null, false)
        assertEquals("unknown", read().getString("liveStatus"))
        history.observe(request, 102L, false)
        assertEquals("standard", read().getString("liveStatus"))
        history.observe(request, 102L, true)
        assertEquals("promoted", read(phase = "reconnecting").getString("liveStatus"))
    }

    @Test fun rapidReplacementDoesNotReportTheOrdinaryNotificationAsAPromotionFailure() {
        val first = history.begin(12L, 101L, 3000L, true)
        val second = history.begin(12L, 102L, 4000L, true)
        history.observe(first, 101L, true)
        assertEquals("pending", read().getString("liveLastStatus"))
        history.ordinary()
        history.observe(second, 102L, false)
        val latest = read(hasChip = false)
        assertEquals("unknown", latest.getString("liveLastStatus"))
        assertEquals(4000L, latest.getLong("liveLastAt"))
    }

    @Test fun invalidStructureIsDistinctFromTheSystemChoosingAStandardNotification() {
        val request = history.begin(12L, 103L, 5000L, false)
        assertEquals("invalid", read().getString("liveStatus"))
        history.observe(request, 103L, false)
        history.ordinary()
        assertEquals("invalid", read(hasChip = false).getString("liveLastStatus"))
    }
}
