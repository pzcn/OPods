package dev.pedroz.opods

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal data class EarForecast(val percent: Int, val minutes: Int, val alternative: Int?)

internal data class PlaybackForecast(val profile: String, val left: EarForecast?, val right: EarForecast?) {
    private val ears = listOfNotNull(left, right)
    val minutes = ears.minOf { it.minutes }

    // Compare exactly the same ears in both modes. The limiting side can change.
    private val otherMinutes = if (ears.any { it.alternative == null }) null
        else ears.minOf { requireNotNull(it.alternative) }
    fun minutesFor(mode: String) = if (mode == profile) minutes else otherMinutes
    val gainWithoutAnc = otherMinutes?.minus(minutes)?.takeIf { profile == "anc" && it > 0 }
}

// Both screens use the same monotonic timeline and the same two playback profiles.
// Nothing here writes observations, advances the learned model or queries the earbuds.
internal fun PodsState.playbackForecast(now: Long): PlaybackForecast? {
    val profile = playbackProfile
    val current = fullPlayback(profile) ?: return null
    val other = fullPlayback(if (profile == "anc") "normal" else "anc")
    val estimate = frame.obj("endurance")
    val diagnostics = estimate.optJSONObject("diagnostics") ?: return null
    val at = diagnostics.optLong("sampledAt", -1)
    if (at < 0 || now < at) return null
    val active = estimate.arr("active")
    val mode = diagnostics.str("mode")
    val running = if (mode == "normal" || mode == "anc") now - at else 0L

    fun ear(i: Int, full: Int?, alternative: Int?): EarForecast? {
        if (full == null) return null
        val part = LivePart.read(parts.optJSONObject(i))
        val percent = part.percent ?: return null
        if (part.docked) return null
        val seen = diagnostics.arr("lastRead").optLong(i, -1)
        if (seen !in 0L..at || now - seen > POWER_FRESH_MS) return null
        if (diagnostics.arr("levels").optInt(i) != percent) return null

        // Short sessions can establish full-charge runtimes before the Rust
        // regression has enough uninterrupted drops to estimate a live rate.
        val live = estimate.arr("minutes").optInt(i).takeIf {
            diagnostics.str("target") == profile && it in 1..full
        }
        val base = live?.toDouble() ?: (full * percent / 100.0)
        val played = diagnostics.arr("playedMs").optLong(i) + running
        // Interpolate by at most one battery step, and use the same estimated
        // charge for the other mode.
        val step = estimate.arr("steps").optInt(i, 1).coerceIn(1, 10)
        val consumed = (played / 60_000.0 / base).coerceIn(0.0, minOf(step, percent).toDouble() / percent)
        fun remaining(start: Double) = (start * (1 - consumed)).roundToInt().coerceAtLeast(1)
        return EarForecast(percent, remaining(base), alternative?.let { remaining(it * percent / 100.0) })
    }

    // Missing history or a stale reading for one worn ear is not single-ear use.
    val left = if (active.optBoolean(0)) ear(0, current.left, other?.left) ?: return null else null
    val right = if (active.optBoolean(1)) ear(1, current.right, other?.right) ?: return null else null
    if (left == null && right == null) return null
    return PlaybackForecast(profile, left, right)
}

// Update just the visible text, including when a report ages out during a pause.
@Composable internal fun Screen.currentForecast(): PlaybackForecast? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val estimate = s.frame.optJSONObject("endurance") ?: return null
    var now by remember(estimate) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val forecast = s.playbackForecast(now) ?: return null
    if (!readOnly) LaunchedEffect(lifecycle, estimate) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(60_000L - now % 60_000L)
            }
        }
    }
    return forecast
}
