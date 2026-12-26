package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardLayoutTest {
    @Test fun defaultGridUsesBothWideCardsAndCompletePairs() {
        val keys = listOf("codec", "game", "wear", "dual", "hires", "spatial", "anc", "sound")
        val order = defaultDashboard(keys)
        assertEquals(listOf("anc", "dual", "spatial", "hires", "game", "codec"), order)
        assertEquals(listOf(listOf("anc"), listOf("dual"), listOf("spatial", "hires"), listOf("game", "codec")),
            dashboardRows(order, 2))
        assertEquals(listOf("dual", "hires", "game", "codec", "wear"), defaultDashboard(keys - "anc" - "spatial"))
        assertEquals(listOf("game", "codec"), defaultDashboard(listOf("game", "codec", "wear")))
    }

    @Test fun spinRampsAndDoesNotJumpAfterAStalledFrame() {
        val speed = 1.0 / 18
        assertEquals(0.0, spinStep(0.0, .05, speed), 1e-8)
        assertEquals(Math.PI / 180.0, spinStep(.65, .05, speed), 1e-8)
        assertEquals(spinStep(1.0, .1, speed), spinStep(1.0, 5.0, speed), 1e-8)
    }

    @Test fun wideControlKeepsItsPlaceInTheGrid() {
        val cards = listOf("wear", "anc", "dual", "game", "codec")
        assertEquals(listOf(listOf("wear"), listOf("anc"), listOf("dual"), listOf("game", "codec")),
            dashboardRows(cards, 2))
        assertEquals(cards.map { listOf(it) }, dashboardRows(cards, 1))
        assertEquals(emptyList<List<String>>(), dashboardRows(emptyList(), 2))
    }

    @Test fun optionalCardsRespectSavedOrderAndLeaveTheDefaultGridUnchanged() {
        val existing = listOf("anc", "dual", "spatial", "hires", "game", "codec")
        val extra = listOf("listening", "batteryTrend", "white")
        assertEquals(existing, defaultDashboard(extra + existing.reversed()))
        assertEquals(listOf("dual"), defaultDashboard(extra + "dual"))
        assertEquals(false, dashboardRowIsWide(listOf("batteryTrend"), 2))
        assertEquals(true, dashboardRowIsWide(listOf("batteryTrend"), 1))
        assertEquals(true, dashboardRowIsWide(listOf("white"), 2))
        val order = listOf("listening", "batteryTrend", "white", "dual", "anc")
        assertEquals(order, dashboardLayout(order))
        assertEquals(listOf(listOf("listening", "batteryTrend"), listOf("white"), listOf("dual"), listOf("anc")),
            dashboardRows(order, 2))
        val offline = PodsState(json("selectedDevice" to "AA", "savedDevices" to listOf(json("address" to "AA"))))
        assertEquals(extra, offline.dashboardCards())
        assertEquals(emptyList<String>(), PodsState().dashboardCards())
    }

    @Test fun partialDeviceReportDoesNotDiscardHiddenCards() {
        val layout = dashboardLayout(listOf("device", "wear", "posture", "peers", "battery", "dual", "game"))
        assertEquals(listOf("wear", "posture", "dual", "game"), layout)
        assertEquals(listOf("game", "posture", "wear", "dual"),
            reorderDashboard(layout, listOf("wear", "game", "dual"), 2, 0))
    }
}
