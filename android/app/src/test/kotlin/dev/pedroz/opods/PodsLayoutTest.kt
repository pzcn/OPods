package dev.pedroz.opods

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class PodsLayoutTest {
    @Test fun phoneAndCoverArePortraitOnlyWithoutLockingMultiWindowOrTablet() {
        assertTrue(phonePortrait(390, false))
        assertTrue(phonePortrait(599, false))
        assertFalse(phonePortrait(390, true))
        assertFalse(phonePortrait(600, false))
        assertFalse(phonePortrait(720, false))
        assertEquals(PodsLayout(), podsLayout(390.dp, 844.dp))
        assertEquals(PodsLayout(), podsLayout(844.dp, 390.dp))
    }

    @Test fun squareHasRoomForTwoPanesAndLandscapeAddsRail() {
        val square = podsLayout(738.dp, 754.dp)
        assertTrue(square.split)
        assertFalse(square.rail)
        assertTrue(square.leadingWidth >= 300.dp)
        val wide = podsLayout(1220.dp, 820.dp)
        assertTrue(wide.split && wide.rail)
        assertTrue(1220.dp - wide.leadingWidth - wide.railWidth - wide.gutter >= 684.dp)
        assertFalse(podsLayout(1220.dp, 820.dp, allowRail = false).rail)
        val portrait = podsLayout(834.dp, 1130.dp)
        assertTrue(portrait.tablet && !portrait.split && !portrait.rail)
        assertTrue(podsLayout(834.dp, 1130.dp, listDetail = true).split)
    }

    @Test fun squareUsesTheSameCenterLineBeforeAndAfterTheFoldReport() {
        val middle = PodsHinge(true, 369.dp, 369.dp)
        for (listDetail in listOf(false, true)) {
            val first = podsLayout(738.dp, 754.dp, listDetail = listDetail)
            val reported = podsLayout(738.dp, 754.dp, middle, listDetail)
            assertEquals(363.dp, first.leadingWidth)
            assertEquals(375.dp, first.leadingWidth + first.gutter)
            assertEquals(first.copy(separating = true), reported)
        }
    }

    @Test fun physicalHingeOverridesAspectRatioAndLeavesRoomOnBothSides() {
        val book = podsLayout(1024.dp, 720.dp, PodsHinge(true, 480.dp, 498.dp))
        assertTrue(book.separating && book.split && !book.rail)
        assertTrue(book.leadingWidth < 480.dp)
        assertTrue(book.leadingWidth + book.gutter > 498.dp)
        val table = podsLayout(742.dp, 754.dp, PodsHinge(false, 363.dp, 363.dp))
        assertTrue(table.tabletop && !table.split)
        assertTrue(table.topHeight < 363.dp)
        assertTrue(table.topHeight + table.gutter > 363.dp)
    }
}
