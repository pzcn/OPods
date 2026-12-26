package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable internal fun Screen.AdvancedSettings() {
    val controller = vm.privileges(LocalContext.current)
    val state by controller.state.collectAsStateWithLifecycle()
    fun perform(action: PrivilegeAction) {
        if (!readOnly) controller.perform(action)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { perform(PrivilegeAction.REFRESH) }
    AdvancedSettingsContent(state, ::perform)
}

@Composable internal fun AdvancedSettingsContent(state: PrivilegeState, perform: (PrivilegeAction) -> Unit) {
    val shizuku = state.method == PrivilegeMethod.SHIZUKU
    val ready = state.status == AccessStatus.READY
    val button = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)

    Section(tr("授权方式", "Access method"))
    kit.Panel {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
            SegmentedTabs(listOf("Shizuku", "Root"), if (shizuku) 0 else 1) {
                perform(if (it == 0) PrivilegeAction.SELECT_SHIZUKU else PrivilegeAction.SELECT_ROOT)
            }
        }
        val title = when {
            ready -> tr("已就绪", "Ready")
            state.busy -> tr("正在请求授权…", "Requesting access…")
            state.status == AccessStatus.DENIED -> tr("授权被拒绝", "Access denied")
            state.status == AccessStatus.UNAVAILABLE -> if (shizuku) tr("Shizuku 不可用", "Shizuku unavailable")
                else tr("Root 不可用或未授权", "Root unavailable or denied")
            state.status == AccessStatus.FAILED -> tr("连接失败", "Connection failed")
            else -> tr("未授权", "Not authorized")
        }
        val help = when {
            ready || state.busy -> null
            state.status == AccessStatus.DENIED -> if (shizuku)
                tr("请在 Shizuku 中允许 OPods 访问。", "Allow OPods in Shizuku.")
                else tr("请在 Root 管理器中允许 OPods 访问。", "Allow OPods in your root manager.")
            state.status == AccessStatus.UNAVAILABLE -> if (shizuku)
                tr("请确认 Shizuku 已启动且版本不低于 12。", "Start Shizuku version 12 or later.")
                else tr("请检查 Root 状态和 OPods 的授权。", "Check root access for OPods in your root manager.")
            shizuku -> tr("请先启动 Shizuku，再授权 OPods。", "Start Shizuku before authorizing OPods.")
            else -> tr("仅适用于已获取 Root 权限的手机。", "Requires a rooted phone.")
        }
        kit.Info(title, help)
        kit.Action(if (ready) tr("断开连接", "Disconnect") else tr("授权", "Authorize"),
            button, enabled = !state.busy, primary = !ready) {
            perform(if (ready) PrivilegeAction.DISCONNECT else PrivilegeAction.AUTHORIZE)
        }
    }

    Section(tr("特权功能", "Privileged features"))
    kit.Panel {
        kit.Info(
            tr("相机快门", "Camera shutter"),
            value = if (ready) tr("已激活", "Active") else tr("未激活", "Inactive"),
            enabled = ready,
        )
    }
}
