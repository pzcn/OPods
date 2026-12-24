package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun Screen.ConnectionPage(page: Page) {
    val saved = env.arr("savedDevices").objects()
    val connected = env.arr("connectedAddresses").strings()
    val allowed = env.optBoolean("allowed")
    val radio = env.optBoolean("enabled")
    val notifications = env.optBoolean("notices")
    var removing by remember { mutableStateOf<JSONObject?>(null) }
    var pairing by remember { mutableStateOf(false) }
    var welcomeStep by rememberSaveable { mutableIntStateOf(0) }
    if (page == Page.Welcome || page == Page.Guide) {
        Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
            Mist(env, true)
            Image(painterResource(R.drawable.ic_opods), null, Modifier.size(94.dp).clip(RoundedCornerShape(24.dp)))
        }
        kit.Panel {
            kit.Info(tr("欢迎使用 OPods", "Welcome to OPods"), tr("管理 OPPO 和一加耳机，查看电量并调整声音。", "Manage OPPO and OnePlus earbuds, check battery and tune sound."))
            if (page == Page.Guide || welcomeStep == 1) {
                kit.Info(tr("1　连接耳机", "1　Connect"), tr("先在系统蓝牙中配对，再点「添加耳机」。", "Pair in Bluetooth settings, then tap Add earbuds."))
                kit.Info(tr("2　调整声音", "2　Tune"), tr("控制页根据耳机和固件显示可用功能。", "Controls follow the capabilities reported by your earbuds."))
                kit.Info(tr("3　快速切换", "3　Quick actions"), tr("长按应用图标或添加快捷设置磁贴。", "Long press the app icon or add Quick Settings tiles."))
            }
        }
        if (page == Page.Guide) return
        if (welcomeStep == 0) {
            kit.Action(tr("开始使用", "Get started"), Modifier.fillMaxWidth(), primary = true) { welcomeStep++ }
            kit.Panel { kit.Link(Page.Backup.title) { go(Page.Backup) } }
            return
        }
        kit.Panel {
            kit.Link(Page.Theme.title) { go(Page.Theme) }
            kit.Link(Page.Effects.title) { go(Page.Effects) }
        }
    }
    if (page == Page.Lobby) {
        if (saved.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(175.dp), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.ic_pods_buds), null, Modifier.size(92.dp),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(colors.primary))
            }
            kit.Panel { kit.Info(tr("还没有添加耳机", "No earbuds yet"),
                tr("请先在蓝牙设置中配对并连接耳机。", "Pair and connect your earbuds in Bluetooth settings.")) }
        } else {
            saved.forEach { item ->
                val addr = item.str("address")
                val live = s.online && !s.preview && s.address.equals(addr, true)
                val summary = when {
                    live -> tr("正在使用", "Active")
                    addr in connected -> tr("蓝牙已连接", "Bluetooth connected")
                    else -> tr("离线", "Offline")
                }
                kit.Panel {
                    kit.Link(item.str("name"), summary + "  ·  " + addr.takeLast(5)) {
                        if (!live) command("selectDevice", "address" to addr)
                        root(Page.Home)
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (env.optBoolean("companionSupported")) kit.Action(
                            if (item.optBoolean("companion")) tr("已授权后台", "Authorized") else tr("后台授权", "Allow background"),
                            enabled = allowed && !item.optBoolean("companion")
                        ) { command("companionAssociate", "address" to addr) }
                        kit.Action(tr("移除", "Remove")) { removing = item }
                    }
                }
            }
        }
        kit.Action(if (pairing) tr("收起列表", "Close list") else tr("添加耳机", "Add earbuds"),
            Modifier.fillMaxWidth(), primary = true) {
            pairing = !pairing
            if (pairing) command(if (allowed) "status" else "authorize")
        }
        if (pairing && radio) {
            val available = env.arr("devices").objects().filter { item -> saved.none { it.str("address") == item.str("address") } }
            kit.Panel {
                if (available.isEmpty()) kit.Info(tr("没有其他已配对的耳机", "No other paired earbuds"))
                available.sortedByDescending { it.optBoolean("suggested") }.forEach { d ->
                    kit.Link(d.str("name"), d.str("address")) {
                        command("addDevice", "address" to d.str("address"), "name" to d.str("name"))
                        root(Page.Home)
                    }
                }
            }
        }
        removing?.let { item ->
            Confirm(tr("移除耳机？", "Remove earbuds?"), tr("同时删除这副耳机的本地记录和档案。", "Local history and profiles for these earbuds will be deleted."),
                { removing = null }) { command("removeDevice", "address" to item.str("address")) }
        }
    }
    if (page != Page.Lobby || !radio || pairing) kit.Panel {
        if (!allowed) kit.Link(tr("允许访问附近的设备", "Allow nearby devices")) { command("authorize") }
        kit.Link(tr("系统蓝牙设置", "Bluetooth settings"), if (radio) tr("已开启", "On") else null) { system("bluetooth") }
        if (page != Page.Lobby) {
            kit.Link(tr("通知权限", "Notifications"), if (notifications) tr("已允许", "Allowed") else tr("未开启", "Off")) {
                if (!notifications && env.optInt("api") >= 33) command("authorizeNotifications") else system("channel")
            }
            kit.Link(tr("应用权限", "App permissions")) { system("app") }
        }
    }
    if (page == Page.Welcome) {
        kit.Action(tr("进入我的耳机", "Continue"), Modifier.fillMaxWidth(), primary = true) {
            request("completeOnboarding") { if (it != null) root(Page.Lobby) }
        }
    }
    if (page == Page.Connect) kit.Panel {
        kit.Toggle(tr("自动连接", "Auto-connect"), env.optBoolean("autoConnect")) { command("companionSync", "autoConnect" to it) }
        kit.Toggle(tr("补充电量读数", "Supplement battery readings"), env.optBoolean("fast")) { command("fastPair", "value" to it) }
        kit.Link(tr("电池优化设置", "Battery optimization")) { system("battery") }
        kit.Link(Page.Lobby.title) { go(Page.Lobby) }
    }
    if (page == Page.Lobby && !s.online) {
        Section(tr("模拟体验", "Demo"))
        kit.Panel {
            listOf("Enco X3", "Enco Clip2").forEachIndexed { i, name ->
                kit.Link(name, enabled = s.session == 0L) {
                    command("preview", "clip" to (i == 1))
                    root(Page.Home)
                }
            }
        }
    }
}
