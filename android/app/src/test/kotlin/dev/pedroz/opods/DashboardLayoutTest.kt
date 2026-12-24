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

    @Test fun partialDeviceReportDoesNotDiscardHiddenCards() {
        val layout = dashboardLayout(listOf("device", "wear", "posture", "peers", "battery", "dual", "game"))
        assertEquals(listOf("wear", "posture", "dual", "game"), layout)
        assertEquals(listOf("game", "posture", "wear", "dual"),
            reorderDashboard(layout, listOf("wear", "game", "dual"), 2, 0))
    }
}
