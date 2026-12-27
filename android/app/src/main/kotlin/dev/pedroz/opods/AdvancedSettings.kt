package dev.pedroz.opods

import android.os.Build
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
    AdvancedSettingsContent(state, perform = ::perform)
}

@Composable internal fun AdvancedSettingsContent(
    state: PrivilegeState, nativeSupported: Boolean = NativePanelConfig.supported(),
    perform: (PrivilegeAction) -> Unit,
) {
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
    if (Build.VERSION.SDK_INT >= 33) {
        Section(tr("系统蓝牙集成", "Bluetooth integration"))
        kit.Panel {
            kit.Toggle(
                tr("同步耳机信息到系统", "Sync earbuds with Android"),
                checked = state.batterySync,
                summary = if (state.batterySync) state.batterySyncSummary() else null,
            ) { perform(PrivilegeAction.TOGGLE_BATTERY) }
            if (nativeSupported) {
                kit.Divider()
                kit.Toggle(
                    tr("系统耳机控制", "Earbud controls in Settings"),
                    checked = state.nativeControls,
                    enabled = state.batterySync || state.nativeControls,
                    summary = state.nativeSummary(),
                ) { perform(PrivilegeAction.TOGGLE_NATIVE_CONTROLS) }
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 33) Hint(tr(
        "通过 Shizuku 13+ 同步左右耳和充电盒的电量、充电状态、设备图及型号。关闭后停止同步，系统可能保留上次的信息。",
        "Shizuku 13+ shares battery levels, charging status, artwork and model details. Turning this off stops updates. Android may keep the last values.",
    ))
}

private fun PrivilegeState.nativeSummary(): String = when (nativeControlStatus) {
    NativeControlStatus.PENDING_REMOVAL -> tr("恢复 Shizuku 授权后将移除系统控件", "Restore Shizuku access to remove the controls")
    NativeControlStatus.REMOVING -> tr("正在恢复系统布局…", "Restoring the system layout…")
    NativeControlStatus.NEEDS_SHIZUKU -> tr("需要 Shizuku 授权", "Shizuku access required")
    NativeControlStatus.WAITING -> tr("等待耳机连接并完成同步", "Waiting for the earbuds to connect and sync")
    NativeControlStatus.SYNCING -> tr("正在配置蓝牙详情页…", "Setting up Bluetooth controls…")
    NativeControlStatus.REGISTERED -> tr("已注册，重新打开系统蓝牙详情页查看", "Registered. Reopen Bluetooth device details to check support")
    NativeControlStatus.CONFLICT -> tr("其他服务已配置蓝牙详情页，保留原设置", "Another service already manages this page")
    NativeControlStatus.FAILED -> tr("注册失败，保留原有入口", "Registration failed. Existing shortcuts remain available")
    NativeControlStatus.OFF -> if (batterySync) tr(
        "在系统蓝牙详情页直接控制耳机，适用于支持此功能的类原生系统",
        "Control your earbuds in Bluetooth device details on supported AOSP-based systems",
    ) else tr("请先开启耳机信息同步", "Turn on earbud sync first")
}

private fun PrivilegeState.batterySyncSummary() = when (batteryStatus) {
    BatterySyncStatus.OFF -> null
    BatterySyncStatus.NEEDS_SHIZUKU -> when {
        method == PrivilegeMethod.ROOT -> tr("请切换到 Shizuku 并授权", "Switch to Shizuku and authorize OPods")
        status == AccessStatus.READY -> tr("请检查 Shizuku 版本和蓝牙特权", "Check the Shizuku version and Bluetooth privileges")
        else -> tr("请先在 Shizuku 中授权", "Authorize OPods in Shizuku")
    }
    BatterySyncStatus.WAITING -> tr("等待耳机上报电量", "Waiting for battery readings")
    BatterySyncStatus.SYNCING -> tr("正在同步电量…", "Syncing battery levels…")
    BatterySyncStatus.SYNCED, BatterySyncStatus.PARTIAL -> {
        val title = if (batteryStatus == BatterySyncStatus.SYNCED) tr("系统已确认", "Confirmed by Android")
            else tr("系统仅确认了部分电量", "Partially confirmed by Android")
        val labels = listOf(tr("左", "L"), tr("右", "R"), tr("盒", "Case"))
        val levels = labels.mapIndexedNotNull { i, label ->
            val level = batteryReadback.getOrNull(i) ?: return@mapIndexedNotNull null
            val charge = if (bluetoothReadback[BluetoothField.charging[i]] == "true") "⚡︎" else ""
            "$label $level%$charge"
        }
        val extra = buildList {
            if (BluetoothField.MODEL in bluetoothReadback) add(tr("型号", "Model"))
            if (BluetoothField.FIRMWARE in bluetoothReadback) add(tr("固件", "Firmware"))
            if (BluetoothField.icons.any { it in bluetoothReadback }) add(tr("设备图", "Artwork"))
        }
        listOf(title, levels.joinToString(" · "), extra.joinToString(" · ")).filter { it.isNotEmpty() }.joinToString("\n")
    }
    BatterySyncStatus.DENIED -> tr("系统拒绝写入电量", "Android rejected the battery update")
    BatterySyncStatus.UNSUPPORTED -> tr("当前系统或 Shizuku 版本不支持", "Unsupported Android or Shizuku version")
    BatterySyncStatus.FAILED -> tr("未能确认同步结果", "Could not verify the readings")
}
