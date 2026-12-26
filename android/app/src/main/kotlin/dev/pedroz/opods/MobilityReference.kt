package dev.pedroz.opods

import kotlin.math.abs

// HeyMelody 17.8.1 activity bands, independent of age and the study means below.
internal val MobilityDirection.referenceRange: IntRange
    get() = when (this) {
        MobilityDirection.TurnLeft, MobilityDirection.TurnRight -> 60..80
        MobilityDirection.Forward -> 40..55
        MobilityDirection.Backward -> 70..85
        MobilityDirection.TiltLeft, MobilityDirection.TiltRight -> 30..45
    }

internal enum class MobilityBand { Below, Within, Above }

// Keep the original reading in history even if it cannot be compared.
internal fun MobilityDirection.band(degrees: Int?): MobilityBand? {
    if (degrees == null || degrees !in 1..180) return null
    if (this == MobilityDirection.Forward && degrees == 90) return null
    val range = referenceRange
    return when {
        degrees < range.first -> MobilityBand.Below
        degrees > range.last -> MobilityBand.Above
        else -> MobilityBand.Within
    }
}

internal enum class MobilityPair(val left: MobilityDirection, val right: MobilityDirection, val tolerance: Int) {
    Rotation(MobilityDirection.TurnLeft, MobilityDirection.TurnRight, 15),
    Tilt(MobilityDirection.TiltLeft, MobilityDirection.TiltRight, 10);

    fun symmetric(leftDegrees: Int?, rightDegrees: Int?): Boolean? {
        if (leftDegrees == null || rightDegrees == null || leftDegrees !in 1..180 || rightDegrees !in 1..180) return null
        // Compare relative to the smaller side without rounding the percentage.
        return abs(leftDegrees - rightDegrees) * 100 <= tolerance * minOf(leftDegrees, rightDegrees)
    }
}

// Swinkels & Swinkels-Meewisse (2014), PMID 24573069. Group means in degrees
// measured with a CROM device, upper half of Table B1 in USAARL 2025-30.
// https://usaarl.health.mil/assets/docs/techReports/2025-30.pdf#page=29
internal enum class MobilityAge(
    val years: String,
    private val turnLeft: Int,
    private val turnRight: Int,
    private val forward: Int,
    private val backward: Int,
    private val tiltLeft: Int,
    private val tiltRight: Int,
) {
    Twenties("20–29", 78, 79, 60, 75, 46, 45),
    Thirties("30–39", 79, 79, 58, 69, 43, 42),
    Forties("40–49", 79, 78, 59, 66, 41, 40),
    Fifties("50–59", 71, 71, 53, 64, 38, 38);

    fun mean(direction: MobilityDirection): Int = when (direction) {
        MobilityDirection.TurnLeft -> turnLeft
        MobilityDirection.TurnRight -> turnRight
        MobilityDirection.Forward -> forward
        MobilityDirection.Backward -> backward
        MobilityDirection.TiltLeft -> tiltLeft
        MobilityDirection.TiltRight -> tiltRight
    }
}
