package com.prismui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * A page's own focus scope: traversal leaving its edge goes on to the
 * controls around it (a sidebar, a bar) rather than wrapping inside.
 */
@Composable
fun PageFocusScope(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Box(modifier.focusGroup()) { content() }

/** The keys a remote's select sends. */
val remoteSelectKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.ButtonA)

/** Keys that move focus or press a control, but only edit a text field when one is focused. */
internal val controlFocusKeys = setOf(
    Key.DirectionUp,
    Key.DirectionDown,
    Key.DirectionLeft,
    Key.DirectionRight,
    Key.Spacebar,
)

internal fun shouldSetFocusMovedByKey(key: Key, editingText: Boolean): Boolean =
    key == Key.Tab || key in remoteSelectKeys || (!editingText && key in controlFocusKeys)

/** Tracks whether an editable [TextField] currently holds focus. */
@Stable
internal class EditingTextTracker {
    private var activeFields by mutableIntStateOf(0)
    private val listeners = mutableListOf<() -> Unit>()

    val isEditing: Boolean get() = activeFields > 0

    fun enter() {
        val wasEditing = isEditing
        activeFields++
        if (!wasEditing) notifyListeners()
    }

    fun exit() {
        if (activeFields <= 0) return
        activeFields--
        if (!isEditing) notifyListeners()
    }

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }

    private fun notifyListeners() {
        for (l in listeners.toList()) l()
    }
}

internal val LocalEditingTextTracker = compositionLocalOf<EditingTextTracker?> { null }

/** UIKit's presentation spring, mass 3 and stiffness 1000, run critically damped for sheet motion. */
const val sheetSpringStiffness = 1000.0 / 3.0
private val sheetOmega = sqrt(sheetSpringStiffness)

/**
 * Tracks when the keyboard leaves a sheet from the moment focus leaves an editable
 * text field while the keyboard is up — before Android begins lowering the IME inset —
 * until the inset reaches zero or rises again.
 */
@Stable
class KeyboardDeparture internal constructor(private val isTyping: () -> Boolean) {
    private var typing = isTyping()
    private var keyboard = 0.0
    private var from: Double? = null
    private var destinationGetter: (() -> Double?)? = null
    private val listeners = mutableListOf<() -> Unit>()

    val isLeaving: Boolean get() = from != null

    /** The height (dp) the sheet's pages end their transition at, or null while at rest. */
    val destination: Double? get() = destinationGetter?.invoke()

    fun track(destination: () -> Double?) { destinationGetter = destination }

    fun untrack(destination: () -> Double?) {
        if (destinationGetter === destination) destinationGetter = null
    }

    fun keyboardIs(inset: Double) {
        keyboard = inset
        val f = from
        if (f != null && (inset <= 0.0 || inset > f)) {
            from = null
        }
    }

    fun onFocusChanged() {
        val nowTyping = isTyping()
        if (nowTyping == typing) return
        typing = nowTyping
        val nextFrom = if (nowTyping || keyboard <= 0.0) null else keyboard
        if (nextFrom != from) {
            from = nextFrom
            for (l in listeners.toList()) l()
        }
    }

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
}

internal val LocalKeyboardDeparture = compositionLocalOf<KeyboardDeparture?> { null }

/**
 * Carries one edge of a sheet from where it stood to a target along the
 * critically-damped sheet spring so it never turns back.
 */
class DepartureGlide {
    private var from: Double? = null
    private var target: Double? = null
    var value: Double = 0.0
        private set
    private var startNanos: Long? = null

    val isActive: Boolean get() = from != null

    fun begin(from: Double) {
        this.from = from
        this.value = from
        this.target = null
        this.startNanos = null
    }

    fun end() {
        this.from = null
        this.target = null
        this.startNanos = null
    }

    fun at(target: Double, nowNanos: Long): Double {
        val prevTarget = this.target
        if (prevTarget != null && abs(target - prevTarget) > 1e-10) {
            from = value
            startNanos = null
        }
        this.target = target
        val start = startNanos ?: nowNanos.also { startNanos = it }
        val time = ((nowNanos - start).coerceAtLeast(0L)) / 1_000_000_000.0
        val decay = (1.0 + sheetOmega * time) * exp(-sheetOmega * time)
        value = target + ((from ?: target) - target) * decay
        return value
    }

    fun isAt(target: Double): Boolean = abs(value - target) < 0.5
}

/** Whether the app is driven by a remote: focus lands in each route, and fields open their keyboard on select. */
internal val LocalRemoteFocus = compositionLocalOf { false }

/** Whether a keyboard is up that covers the screen without insetting it. */
internal val LocalFloatingKeyboard = compositionLocalOf<State<Boolean>?> { null }

/**
 * Drives the app by remote when [enabled]: a route that opens moves focus to
 * its first control, a text field opens the keyboard only on select, and
 * arrows at a field's edges leave it instead of stalling the caret.
 */
@Composable
fun RemoteFocusAdapter(enabled: Boolean, floatingKeyboard: State<Boolean>? = null, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalRemoteFocus provides enabled, LocalFloatingKeyboard provides floatingKeyboard, content = content)
}

/** Whether a remote drives the app here. */
val isRemoteFocus: Boolean @Composable get() = LocalRemoteFocus.current

/**
 * For a text field under a remote: left at its start or right at its end,
 * and up or down, move focus out; select opens the keyboard.
 */
internal fun Modifier.remoteFieldKeys(
    enabled: Boolean,
    atStart: () -> Boolean,
    atEnd: () -> Boolean,
    moveFocus: (FocusDirection) -> Boolean,
    openKeyboard: () -> Unit,
): Modifier = if (!enabled) this else this.then(
    Modifier.onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionLeft -> atStart() && moveFocus(FocusDirection.Left)
            Key.DirectionRight -> atEnd() && moveFocus(FocusDirection.Right)
            Key.DirectionUp -> moveFocus(FocusDirection.Up)
            Key.DirectionDown -> moveFocus(FocusDirection.Down)
            in remoteSelectKeys -> { openKeyboard(); true }
            else -> false
        }
    },
)
