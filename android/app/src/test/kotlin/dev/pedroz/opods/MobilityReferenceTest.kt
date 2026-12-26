package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MobilityReferenceTest {
    @Test fun doNotGradeTheRecurringFlexionReadingOrRejectOtherDirections() {
        assertNull(MobilityDirection.Forward.band(90))
        assertEquals(MobilityBand.Above, MobilityDirection.TurnLeft.band(90))
    }

    @Test fun bothEndsOfEachHeyMelodyBandAreInclusive() {
        val ranges = mapOf(
            MobilityDirection.Forward to 40..55,
            MobilityDirection.Backward to 70..85,
            MobilityDirection.TiltLeft to 30..45,
            MobilityDirection.TiltRight to 30..45,
            MobilityDirection.TurnLeft to 60..80,
            MobilityDirection.TurnRight to 60..80,
        )
        for ((direction, range) in ranges) {
            assertEquals(range, direction.referenceRange)
            assertEquals(MobilityBand.Below, direction.band(1))
            assertEquals(MobilityBand.Below, direction.band(range.first - 1))
            assertEquals(MobilityBand.Within, direction.band(range.first))
            assertEquals(MobilityBand.Within, direction.band(range.last))
            assertEquals(MobilityBand.Above, direction.band(range.last + 1))
            assertEquals(MobilityBand.Above, direction.band(180))
        }
    }

    @Test fun symmetryUsesTheSmallerSideAndIncludesTheExactPercentage() {
        val rotation = MobilityPair.Rotation
        val tilt = MobilityPair.Tilt
        assertEquals(MobilityDirection.TurnLeft, rotation.left)
        assertEquals(MobilityDirection.TurnRight, rotation.right)
        assertEquals(MobilityDirection.TiltLeft, tilt.left)
        assertEquals(MobilityDirection.TiltRight, tilt.right)
        assertEquals(true, rotation.symmetric(60, 69))
        assertEquals(true, rotation.symmetric(69, 60))
        assertEquals(false, rotation.symmetric(60, 70))
        assertEquals(false, rotation.symmetric(70, 60))
        assertEquals(true, tilt.symmetric(33, 30))
        assertEquals(true, tilt.symmetric(30, 33))
        assertEquals(false, tilt.symmetric(39, 43))
        assertEquals(false, tilt.symmetric(43, 39))
    }

    @Test fun missingZeroSignedAndOutOfRangeAnglesAreNotGraded() {
        for (invalid in listOf(null, 0, -35, 181, Int.MIN_VALUE, Int.MAX_VALUE)) {
            for (direction in MobilityDirection.entries) assertNull(direction.band(invalid))
            for (pair in MobilityPair.entries) {
                assertNull(pair.symmetric(invalid, 45))
                assertNull(pair.symmetric(45, invalid))
            }
        }
    }

    @Test fun studyMeansAreMappedByDirectionAndAgeRegardlessOfStorageOrder() {
        val ages = MobilityAge.entries
        assertEquals(listOf("20–29", "30–39", "40–49", "50–59"), ages.map { it.years })
        assertEquals(listOf(60, 58, 59, 53), ages.map { it.mean(MobilityDirection.Forward) })
        assertEquals(listOf(75, 69, 66, 64), ages.map { it.mean(MobilityDirection.Backward) })
        assertEquals(listOf(46, 43, 41, 38), ages.map { it.mean(MobilityDirection.TiltLeft) })
        assertEquals(listOf(45, 42, 40, 38), ages.map { it.mean(MobilityDirection.TiltRight) })
        assertEquals(listOf(78, 79, 79, 71), ages.map { it.mean(MobilityDirection.TurnLeft) })
        assertEquals(listOf(79, 79, 78, 71), ages.map { it.mean(MobilityDirection.TurnRight) })
    }
}
