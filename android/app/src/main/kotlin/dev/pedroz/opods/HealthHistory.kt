package dev.pedroz.opods

import org.json.JSONObject
import kotlin.math.abs

// Screen and SQLite order start with flexion. The firmware and illustration
// number extension first, so a list index cannot be used as a step.
internal enum class MobilityDirection(val key: String, val step: Int, private val zh: String, private val en: String) {
    Forward("forward", 2, "低头前屈", "Look down"),
    Backward("backward", 1, "仰头后伸", "Look up"),
    TiltLeft("leftTilt", 3, "向左歪头", "Tilt left"),
    TiltRight("rightTilt", 4, "向右歪头", "Tilt right"),
    TurnLeft("rotateLeft", 5, "向左转头", "Turn left"),
    TurnRight("rotateRight", 6, "向右转头", "Turn right");

    val label get() = tr(zh, en)

    fun angle(posture: JSONObject): Double? {
        if (posture.optInt("activeStep") != step) return null
        val live = posture.optJSONObject("liveRange") ?: return null
        if (live.optInt("step") != step || live.optInt("code", -1) != 0) return null
        return abs(live.optDouble("angle")).takeIf { it <= 180 }
    }

    // A later packet in the same batch can be invalid even when an earlier
    // packet established a valid peak for this direction.
    fun peak(posture: JSONObject): Double? = posture.optDouble("peakAngle")
        .takeIf { posture.optInt("activeStep") == step && it in 0.0..180.0 }
}

internal val mobilityKeys = MobilityDirection.entries.map { it.key }

/** Assembled on the database worker. Consumers only read the returned records. */
internal data class HealthHistory(
    val buckets: List<JSONObject> = emptyList(),
    val mobility: List<JSONObject> = emptyList(),
    val power: List<JSONObject> = emptyList(),
)
