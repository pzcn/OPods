package dev.pedroz.opods

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import org.json.JSONObject

private fun gameAudioKey(address: String) = "gameAudio.auto.$address"
internal fun gameAudioEnabled(context: Context, address: String) =
    context.prefs().getBoolean(gameAudioKey(address), false)

@Composable
internal fun Screen.GameAudioAutomation() {
    val context = LocalContext.current
    val types = s.visibleOptions("gameSound")
    val games = s.device.obj("gamePackages")
    if (s.preview || s.address.isBlank() || games.keys().asSequence().none { games.number(it) in types }) return
    val access by vm.privileges(context).state.collectAsStateWithLifecycle()
    val authorized = access.status == AccessStatus.READY
    var enabled by remember(s.address) { mutableStateOf(gameAudioEnabled(context, s.address)) }
    val summary = if (authorized)
        tr("根据前台应用切换音效，退出支持的游戏后恢复原设置。",
            "Switch sound effects for supported games and restore the previous setting on exit.")
    else tr("需要在高级设置中授权 Shizuku 或 Root。", "Authorize Shizuku or root in Advanced settings.")
    kit.Toggle(tr("自动切换游戏音效", "Automatic game sound"), enabled, summary = summary,
        enabled = !readOnly && (authorized || enabled), icon = R.drawable.ic_card_game) { value ->
        enabled = value
        context.prefs().edit().putBoolean(gameAudioKey(s.address), value).apply()
        Live.service?.syncGameAudio()
    }
}

/** Tracks only the preset we own. A manual edit takes precedence until the game exits. */
internal class GameAudioSwitch {
    private var before: Int? = null
    private var applied: Int? = null
    private var overridden = false

    fun next(current: Int, target: Int?, allowed: List<Int>): Int? {
        if (applied != null && applied != current) {
            // A failed write or an external change must not be retried every poll.
            overridden = true
            applied = null
            before = null
        }
        if (target == null) {
            val restore = before?.takeIf { applied == current && it in allowed && it != current }
            applied = null
            before = null
            overridden = false
            return restore
        }
        if (overridden || target !in allowed || current !in allowed) return null
        if (before == null) before = current
        applied = target
        return target.takeUnless { it == current }
    }
}

internal class GameAudioLink(
    private val context: Context,
    private val privilege: PrivilegeController,
    private val address: String,
    private val current: () -> Boolean,
    private val apply: (Int) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private val switch = GameAudioSwitch()

    fun start() {
        if (job?.isActive == true || !gameAudioEnabled(context, address)) return
        job = scope.launch {
            while (isActive && current()) {
                val enabled = gameAudioEnabled(context, address)
                val ready = enabled && privilege.state.value.status == AccessStatus.READY
                val foreground = if (ready) privilege.foregroundApp() else null
                if (!isActive || !current()) break
                val stillEnabled = gameAudioEnabled(context, address)
                val authorized = stillEnabled && privilege.state.value.status == AccessStatus.READY
                // A locked screen, overlay or ambiguous focus is not a game exit.
                if ((!authorized || foreground != null) && update(Live.snapshot, if (authorized) foreground else null) &&
                    !stillEnabled) break
                delay(4_000)
            }
        }
    }

    private fun update(snapshot: JSONObject, foreground: String?): Boolean {
        if (!snapshot.optBoolean("initialReadsComplete") || !snapshot.optBoolean("verified") ||
            QuickActions.activeTask(snapshot) != null || QuickActions.pendingKeys(snapshot).isNotEmpty()) return false
        val controls = snapshot.obj("controls")
        val sound = controls.obj("gameSound")
        val actual = sound.number("value") ?: return true
        if (gameSoundLabel(actual) == null) return true
        val options = sound.arr("options").ints().filter { gameSoundLabel(it) != null }
        val target = foreground?.let { snapshot.obj("gamePackages").number(it) }?.takeIf { it in options }
        // Never turn off the user's spatial or assistive settings to enter a game.
        if (target != null && listOf("spatial", "surround", "hearingAid").any {
                controls.obj(it).optInt("value") > 0
            }) return true
        switch.next(actual, target, options)?.let(apply)
        return true
    }

    fun close() = scope.cancel()
}
