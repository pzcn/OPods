package dev.pedroz.opods

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private fun PodsState.canForget(index: Int, peer: JSONObject) =
    !peer.optBoolean("local") && !peer.optBoolean("connected") && 1 in options("forget.$index")

@Composable internal fun Screen.Peers() = key(s.session, s.deviceId) {
    val peers = s.device.arr("peers")
    val indices = (0 until peers.length()).filter { peers.optJSONObject(it) != null }
    if ("dual" in s.keys || "priority" in s.keys) kit.Panel {
        if ("dual" in s.keys) Setting("dual", icon = R.drawable.ic_card_dual)
        if ("priority" in s.keys) {
            if ("dual" in s.keys) DeviceDivider(66)
            // Recreate an open chooser if the device changes the protocol index of a peer.
            key(indices.map { peers.getJSONObject(it).str("name") }) {
                Setting("priority", icon = R.drawable.ic_card_priority)
            }
        }
    }
    if (indices.isEmpty()) Hint(tr("暂无配对设备", "No paired devices"))
    else {
        val canRemove = indices.any { s.canForget(it, peers.getJSONObject(it)) }
        var editing by remember(canRemove) { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Section(tr("已配对设备", "Paired devices")) }
            if (canRemove) {
                val enabled = editing || s.ready && s.task == null
                val tint = if (enabled) colors.primary else colors.muted
                Row(
                    Modifier.clip(CircleShape)
                        .clickable(enabled = enabled, role = Role.Button) { editing = !editing }
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .padding(start = 10.dp, end = 14.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(if (editing) R.drawable.ic_card_check else R.drawable.ic_dash_edit, tint, 15.dp)
                    kit.Label(if (editing) tr("完成", "Done") else tr("编辑", "Edit"),
                        size = 13, color = tint, bold = true)
                }
            }
        }
        kit.Panel(Modifier.animateContentSize()) {
            indices.forEachIndexed { row, index ->
                if (row > 0) DeviceDivider(66)
                val peer = peers.getJSONObject(index)
                key(index, peer.str("name"), peer.optBoolean("local"), peer.optBoolean("connected")) {
                    PeerRow(index, peer, editing)
                }
            }
        }
    }
}

@Composable private fun Screen.PeerRow(index: Int, peer: JSONObject, editing: Boolean) {
    val name = peer.str("name").ifBlank { tr("设备", "Device") + " " + (index + 1) }
    val local = peer.optBoolean("local")
    val connected = peer.optBoolean("connected")
    val playing = connected && peer.optBoolean("playing")
    val priority = s.effective("priority")?.let { it == index } ?: peer.optBoolean("priority")
    val status = (if (local) tr("本机 · ", "This device · ") else "") + when {
        playing -> tr("播放中", "Playing")
        connected -> tr("已连接", "Connected")
        else -> tr("未连接", "Offline")
    }
    val change = "peer.$index"
    val forget = "forget.$index"
    val target = if (connected) 0 else 1
    val pending = change in s.busy || forget in s.busy
    var confirm by remember(editing) { mutableStateOf(false) }
    val tint by animateColorAsState(if (connected) colors.primary else colors.muted, label = "Peer status")
    val haptic = LocalHapticFeedback.current
    fun applyChange(k: String, value: Int) {
        val state = vm.state.value
        val latest = state.device.arr("peers").optJSONObject(index) ?: return
        if (state.session != s.session || state.deviceId != s.deviceId || latest.optBoolean("local") ||
            latest.str("name") != peer.str("name") || latest.optBoolean("connected") != connected ||
            !state.accepts(k, value) || change in state.busy || forget in state.busy) return
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        write(k, value)
    }
    val showConnection = !local && (target in s.options(change) || pending)
    val actions: @Composable () -> Unit = {
        AnimatedContent(targetState = editing, label = "Peer actions") { manage ->
            if (manage && s.canForget(index, peer)) {
                val enabled = !pending && s.canEdit(forget)
                val label = tr("移除 $name", "Forget $name")
                Box(Modifier.size(48.dp).clip(CircleShape)
                    .semantics { contentDescription = label }
                    .clickable(enabled, role = Role.Button) { confirm = true }, contentAlignment = Alignment.Center) {
                    if (pending) kit.Label("…")
                    else Glyph(R.drawable.ic_detail_delete, if (enabled) colors.error else colors.muted)
                }
            } else if (!manage && showConnection) {
                val enabled = !pending && s.accepts(change, target)
                val title = when {
                    pending -> tr("处理中…", "Updating…")
                    connected -> tr("断开", "Disconnect")
                    else -> tr("连接", "Connect")
                }
                // Keep a full touch target around a compact, row-sized action.
                Box(
                    Modifier.clip(CircleShape)
                        .semantics { contentDescription = "$title $name" }
                        .clickable(enabled = enabled, role = Role.Button) { applyChange(change, target) }
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val accent = enabled && !connected
                    val fill = if (accent) colors.primarySoft else colors.muted.copy(.12f)
                    val text = if (!enabled) colors.muted else if (connected) colors.text else colors.primary
                    kit.Label(title, Modifier.background(fill, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                        size = 13, color = text, bold = true)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        // Leave enough room for the peer name even when the translated action grows.
        val labelBudget = if (NativeLanguage.english) 166.dp else 126.dp
        val below = showConnection && !editing && maxWidth < 82.dp + labelBudget * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            DeviceIcon(peer.peerIcon(), tint)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                kit.Label(name, size = 16, bold = true, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (priority) {
                        val label = controlName("priority")
                        Box(Modifier.semantics { contentDescription = label }) {
                            Glyph(R.drawable.ic_card_priority, colors.muted, 14.dp)
                        }
                    }
                    if (playing) Glyph(R.drawable.ic_detail_eq, tint, 14.dp)
                    kit.Label(status, size = 13, color = tint)
                }
                if (below) Box(Modifier.align(Alignment.End)) { actions() }
            }
            if (!below && (showConnection || s.canForget(index, peer))) actions()
        }
    }
    if (confirm && s.canForget(index, peer)) Confirm(
        tr("移除配对？", "Forget device?"), name, { confirm = false }, destructiveLabel = tr("移除", "Forget"),
    ) {
        applyChange(forget, 1)
    }
}
