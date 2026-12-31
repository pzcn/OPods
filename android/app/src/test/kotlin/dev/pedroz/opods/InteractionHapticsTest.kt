package dev.pedroz.opods

import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import org.junit.Assert.assertEquals
import org.junit.Test

internal class RecordedFeedback : HapticFeedback {
    var enabled = true
    val events = mutableListOf<HapticFeedbackType>()
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (enabled) events += hapticFeedbackType
    }
}

class InteractionHapticsTest {
    @Test fun denseSlidersTickOnlyAtStopsAndFastDragsAreThrottled() {
        val recorded = RecordedFeedback()
        var time = 0L
        val feedback = AppHaptics(recorded, now = { time }) { true }
        feedback.slider(0, 1, 100)
        feedback.slider(9, 10, 100)
        time += 20
        feedback.slider(19, 20, 100)
        time += 60
        feedback.slider(49, 50, 100)
        time += 100
        feedback.slider(50, 50, 100)
        feedback.slider(99, 100, 100)
        time += 100
        feedback.slider(1, 0, 3)
        assertEquals(List(4) { HapticFeedbackType.SegmentTick }, recorded.events)
    }

    @Test fun switchAndResultFeedbackFollowTheCurrentLifecycleEvenInRetainedCallbacks() {
        val recorded = RecordedFeedback()
        var enabled = true
        val feedback = AppHaptics(recorded, now = { 0L }) { enabled }
        feedback.toggle(true)
        feedback.toggle(false)
        enabled = false
        feedback.tick()
        feedback.toggle(true)
        feedback.performHapticFeedback(HapticFeedbackType.LongPress)
        feedback.result(true)
        enabled = true
        feedback.result(true)
        feedback.result(false)
        assertEquals(listOf(
            HapticFeedbackType.ToggleOn, HapticFeedbackType.ToggleOff,
            HapticFeedbackType.Confirm, HapticFeedbackType.Reject,
        ), recorded.events)
    }
}
