package dev.pedroz.opods

import android.os.SystemClock
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

// Keep the platform implementation so Android's system touch-feedback setting still applies.
@Composable internal fun rememberAppHaptics(enabled: Boolean): HapticFeedback {
    val platform = LocalHapticFeedback.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = rememberUpdatedState(enabled)
    return remember(platform, lifecycle) {
        AppHaptics(platform) { current.value && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
    }
}

internal class AppHaptics(
    private val platform: HapticFeedback,
    private val now: () -> Long = SystemClock::uptimeMillis,
    private val enabled: () -> Boolean,
) : HapticFeedback {
    private var lastTick = -100L

    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (!enabled()) return
        when (hapticFeedbackType) {
            HapticFeedbackType.SegmentTick, HapticFeedbackType.SegmentFrequentTick, HapticFeedbackType.TextHandleMove -> {
                val time = now()
                if (time - lastTick < 65L) return
                lastTick = time
            }
        }
        platform.performHapticFeedback(hapticFeedbackType)
    }
}

internal fun HapticFeedback.result(success: Boolean) =
    performHapticFeedback(if (success) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)

internal fun HapticFeedback.toggle(checked: Boolean) =
    performHapticFeedback(if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

internal fun HapticFeedback.tick() = performHapticFeedback(HapticFeedbackType.SegmentTick)

@Composable internal fun Modifier.radioChoice(selected: Boolean, select: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    return selectable(selected, role = Role.RadioButton) {
        if (!selected) {
            haptics.tick()
            select()
        }
    }
}

internal fun HapticFeedback.slider(previous: Int, next: Int, last: Int) {
    if (previous == next) return
    // At most ten intervals on dense sliders, with explicit stops at both ends and the centre.
    if (next == last || next * 2 == last || next % ((last + 9) / 10).coerceAtLeast(1) == 0) tick()
}

private object QuietHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

// Own feedback at the value-change boundary. Miuix can vibrate inside both rows and
// their nested widgets, while a tap on the label may bypass the switch entirely.
@Composable internal fun ControlFeedback(content: @Composable (HapticFeedback) -> Unit) {
    val haptics = LocalHapticFeedback.current
    CompositionLocalProvider(LocalHapticFeedback provides QuietHaptics) { content(haptics) }
}

@Composable internal fun PodsKit.Toggle(
    title: String, checked: Boolean, summary: String? = null, enabled: Boolean = true, icon: Int? = null,
    change: (Boolean) -> Unit,
) = ControlFeedback { haptics ->
    ToggleRow(title, checked, summary, enabled, icon) {
        if (enabled && it != checked) {
            haptics.toggle(it)
            change(it)
        }
    }
}

@Composable internal fun PodsKit.Check(
    title: String, checked: Boolean, summary: String? = null, enabled: Boolean = true, icon: Int? = null,
    change: (Boolean) -> Unit,
) = ControlFeedback { haptics ->
    CheckRow(title, checked, summary, enabled, icon) {
        if (enabled && it != checked) {
            haptics.tick()
            change(it)
        }
    }
}

@Composable internal fun PodsKit.Radio(
    title: String, selected: Boolean, summary: String? = null, enabled: Boolean = true, icon: Int? = null,
    click: () -> Unit,
) = ControlFeedback { haptics ->
    RadioRow(title, selected, summary, enabled, icon) {
        if (enabled) {
            if (!selected) haptics.tick()
            click()
        }
    }
}

@Composable internal fun PodsKit.Choice(
    title: String, items: List<String>, index: Int, enabled: Boolean = true, icon: Int? = null,
    style: ChoiceStyle = ChoiceStyle.Menu, descriptions: List<String> = emptyList(),
    allowReselect: Boolean = false, select: (Int) -> Unit,
) = ControlFeedback { haptics ->
    ChoiceRow(title, items, index, enabled, icon, style, descriptions) {
        if (enabled && it in items.indices && (it != index || allowReselect)) {
            haptics.tick()
            select(it)
        }
    }
}

@Composable internal fun PodsKit.Segmented(
    labels: List<String>, selected: Int, modifier: Modifier = Modifier, select: (Int) -> Unit,
) = ControlFeedback { haptics ->
    Segments(labels, selected, modifier) {
        if (it in labels.indices && it != selected) {
            haptics.tick()
            select(it)
        }
    }
}
