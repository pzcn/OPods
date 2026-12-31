package com.prismui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf

enum class WidgetState { Hovered, Focused, Pressed, Dragged, Selected, ScrolledUnder, Disabled, Error }

/** Flutter's WidgetStatesController: observable widget states. */
@Stable
class WidgetStatesController(initial: Set<WidgetState> = emptySet()) {
    private val state = mutableStateOf(initial)
    val value: Set<WidgetState> get() = state.value

    fun update(s: WidgetState, add: Boolean) {
        val cur = state.value
        val next = if (add) cur + s else cur - s
        if (next != cur) state.value = next
    }

    operator fun contains(s: WidgetState) = s in state.value
}
