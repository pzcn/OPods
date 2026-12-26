package dev.pedroz.opods

import org.json.JSONObject

// SQLite order starts with flexion. Protocol steps and assessment order differ.
internal enum class MobilityDirection(val key: String, val step: Int, private val zh: String, private val en: String) {
    Forward("forward", 2, "低头前屈", "Look down"),
    Backward("backward", 1, "仰头后伸", "Look up"),
    TiltLeft("leftTilt", 3, "向左歪头", "Tilt left"),
    TiltRight("rightTilt", 4, "向右歪头", "Tilt right"),
    TurnLeft("rotateLeft", 5, "向左转头", "Turn left"),
    TurnRight("rotateRight", 6, "向右转头", "Turn right");

    val label get() = tr(zh, en)

    fun liveReport(posture: JSONObject): JSONObject? = posture.optJSONObject("liveRange")
        ?.takeIf { posture.optInt("activeStep") == step && it.optInt("step") == step }

    fun completedReport(posture: JSONObject): JSONObject? = posture.optJSONObject("completedRange")
        ?.takeIf { posture.optInt("activeStep") == 0 && it.optInt("step") == step }
}

internal fun JSONObject.reportedAngle(): Int? {
    // HeyMelody stores DetectType(step, angle.toInt()) only on raw status 0.
    // Keep the sign. The value is a result, not a sample for a local maximum.
    if (number("code") != 0) return null
    return optDouble("angle").takeIf { it in -180.0..180.0 }?.toInt()
}

internal val assessmentOrder = listOf(
    MobilityDirection.TurnLeft, MobilityDirection.TurnRight,
    MobilityDirection.Forward, MobilityDirection.Backward,
    MobilityDirection.TiltLeft, MobilityDirection.TiltRight,
)
internal val mobilityKeys = MobilityDirection.entries.map { it.key }

/** Assembled on the database worker. Consumers only read the returned records. */
internal data class HealthHistory(
    val buckets: List<JSONObject> = emptyList(),
    val mobility: List<JSONObject> = emptyList(),
    val power: List<JSONObject> = emptyList(),
)
