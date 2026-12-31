package com.prismui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/** Flutter's OverlayEntry: content drawn over the app until removed. */
@Stable
class OverlayEntry(content: @Composable () -> Unit) {
    var content by mutableStateOf(content)
    internal var overlay: OverlayState? = null

    fun remove() { overlay?.remove(this) }
    val mounted: Boolean get() = overlay != null
}

@Stable
class OverlayState {
    internal val entries = mutableStateListOf<OverlayEntry>()

    fun insert(entry: OverlayEntry, above: OverlayEntry? = null) {
        entry.overlay = this
        val i = if (above != null) entries.indexOf(above) + 1 else entries.size
        entries.add(i.coerceIn(0, entries.size), entry)
    }

    fun remove(entry: OverlayEntry) {
        entries.remove(entry)
        entry.overlay = null
    }
}

val LocalOverlay = compositionLocalOf<OverlayState?> { null }

/** Lays [content] out under the overlay's entries, which can be added later. */
@Composable
fun Overlay(modifier: Modifier = Modifier, state: OverlayState = remember { OverlayState() }, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOverlay provides state) {
        Box(modifier.fillMaxSize()) {
            content()
            for (e in state.entries.toList()) key(e) { e.content() }
        }
    }
}
