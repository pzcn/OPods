package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardLayoutTest {
    @Test fun wideControlKeepsItsPlaceInTheGrid() {
        val cards = listOf("wear", "anc", "dual", "game", "codec")
        assertEquals(listOf(listOf("wear"), listOf("anc"), listOf("dual", "game"), listOf("codec")),
            dashboardRows(cards, 2))
        assertEquals(cards.map { listOf(it) }, dashboardRows(cards, 1))
        assertEquals(emptyList<List<String>>(), dashboardRows(emptyList(), 2))
    }

    @Test fun partialDeviceReportDoesNotDiscardHiddenCards() {
        val layout = dashboardLayout(listOf("device", "wear", "posture", "peers", "battery", "dual", "game"))
        assertEquals(listOf("wear", "posture", "dual", "game"), layout)
        assertEquals(listOf("game", "posture", "wear", "dual"),
            reorderDashboard(layout, listOf("wear", "game", "dual"), 2, 0))
    }
}
