package dev.pedroz.opods

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject

/** Explicit allowlist. Never include the headset address, user alias, peers, profiles or EQ curves. */
internal fun discoveryExport(s: PodsState): String {
    val report = s.device.obj("discovery")
    val fields = arrayOf("key", "cmd", "bit", "status", "elapsedMs", "readOnly", "code", "request", "response")
    val items = report.arr("items").objects().map { JSONObject(it, fields) }
    return json("version" to 1, "demo" to s.preview, "product" to s.product, "firmware" to s.device.str("firmware"),
        "scannedAt" to report.optLong("scannedAt"), "enabled" to report.arr("enabled"),
        "capabilities" to s.device.arr("capabilities"), "supportedEvents" to s.device.arr("supportedEvents"),
        "rawGestures" to s.device.arr("rawGestures"), "items" to items,
        "protocolLog" to s.device.arr("protocolLog"), "sdpUuids" to s.device.arr("sdpUuids")).toString(2)
}

@Composable internal fun Screen.DebugPage(page: Page) {
    if (page == Page.Debug) {
        kit.Panel {
            kit.Link(tr("首次使用引导","Welcome tour")) { go(Page.Welcome) }
            kit.Link(Page.Features.title, enabled = s.ready) { go(Page.Features) }
            kit.Info(tr("连接状态","Connection"), s.phase)
            kit.Info(tr("后台状态","Background"), env.obj("presence").str("state","—"))
            kit.Info(tr("手机系统","System"), env.str("brand") + " · API " + env.optInt("api"))
            kit.Info("SDP", s.device.arr("sdpUuids").strings().joinToString("\n").ifBlank { "—" })
            kit.Link(tr("更新服务列表","Refresh services"), enabled = s.online && !s.preview) { command("refreshSdp") }
        }
        val db = env.obj("whitelist")
        Section(tr("型号库","Device catalog"))
        kit.Panel {
            kit.Info(db.str("source"), db.str("fileName"), db.optInt("modelCount").toString())
            kit.Toggle(tr("自动同步", "Sync automatically"), db.optBoolean("auto",true)) { command("whitelistConfig","auto" to it) }
            kit.Link(tr("立即同步","Sync now")) { command("whitelistSync") }
            kit.Link(tr("恢复内置型号库","Restore built-in catalog")) { command("whitelistReset") }
        }
        Section(tr("耳机图片","Artwork"))
        var source by remember { mutableStateOf(env.str("artworkSource")) }
        var apiKey by remember { mutableStateOf("") }
        var clear by remember { mutableStateOf(false) }
        kit.Panel {
            kit.Info(s.artwork.str("status","—"), s.artwork.str("localError"), "${env.optInt("artworkCount")}")
            kit.Toggle(tr("自动获取图片","Download artwork"),env.optBoolean("artworkAuto")) { command("artworkConfig","auto" to it) }
            kit.Input(tr("自定义图源","Custom source"), source) { source = it }
            kit.Input(tr("更新图源密钥","Replace artwork key"), apiKey) { apiKey = it }
            kit.Link(tr("保存图源","Save source")) {
                command("artworkConfig","source" to source.trim(),"key" to apiKey.ifBlank { null })
                apiKey = ""
            }
            kit.Link(tr("重新下载","Download again"),enabled = s.product.isNotEmpty()) {
                command("artworkFetch","product" to s.product,"color" to s.color,"force" to true)
            }
            kit.Link(tr("清理缓存","Clear cache")) { clear = true }
        }
        if (clear) Confirm(tr("清理缓存？","Clear cache?"),tr("清除已下载的图片和模型。","Downloaded images and models will be removed."),{ clear = false }) {
            command("artworkClear")
        }
        return
    }
    if (!env.optBoolean(FEATURE_UNLOCK_ACCEPTED)) {
        kit.Panel {
            kit.Info(tr("实验性功能","Experimental features"),tr("检测只读取耳机状态。手动启用的选项可能不适用于当前固件，可随时移除。","Scanning only reads status. Manually enabled options may be incompatible with this firmware and can be removed."))
        }
        kit.Action(tr("了解并继续","Continue"),Modifier.fillMaxWidth(),primary = true) { command("featureUnlockDisclaimer","accepted" to true) }
        return
    }
    val report = s.device.obj("discovery")
    val running = report.optBoolean("running")
    val enabled = report.arr("enabled").strings()
    val records = report.arr("items").objects()
    val timeouts = records.filter { it.str("status") == "timeout" }.map { it.str("key") }
    val canScan = s.ready && s.device.optBoolean("firmwareChecked") && s.task == null
    if (page == Page.Unlock) {
        UnlockList(enabled, records, canScan && !running)
        return
    }
    LaunchedEffect(s.session, canScan) {
        if (canScan && !running && report.optLong("scannedAt") == 0L) command("discover","auto" to true)
    }
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    kit.Panel {
        kit.Info(if (running) tr("正在检测","Scanning") else tr("检测结果","Results"),report.str("current"),"${records.size}")
        kit.Link(tr("重新检测","Scan again"),enabled = canScan && !running) { command("discover") }
        if (timeouts.isNotEmpty()) kit.Link(tr("重试无响应项","Retry timeouts"), enabled = canScan && !running) { command("discover","keys" to timeouts) }
        kit.Link(tr("移除全部手动选项","Reset manual selections"), enabled = canScan && !running) {
            command("featureSelection","key" to "*","enabled" to false)
        }
        kit.Link(tr("导出脱敏报告","Export sanitized report")) { command("exportDiscovery","content" to discoveryExport(s)) }
        kit.Link(tr("复制报告","Copy report")) { clipboard?.setPrimaryClip(ClipData.newPlainText("OPods", discoveryExport(s))) }
    }
    val unconfirmed = enabled - records.map { it.str("key") }.toSet()
    if (unconfirmed.isNotEmpty() && !running) kit.Panel {
        unconfirmed.forEach { k ->
            kit.Toggle(controlName(k), true, tr("待验证","Unverified"), canScan) {
                command("featureSelection", "key" to k, "enabled" to false)
            }
        }
    }
    if (records.isNotEmpty()) kit.Panel {
        records.forEach { item ->
            val k = item.str("key")
            val status = item.str("status")
            val label = controlName(k)
            val desc = "0x%04X".format(item.optInt("cmd")) + " · $status"
            if (!item.optBoolean("readOnly") && (k in enabled || status in listOf("experimental","ok"))) {
                kit.Toggle(label,k in enabled,desc,canScan && !running) { command("featureSelection","key" to k,"enabled" to it) }
            } else kit.Info(label, desc + "  " + item.str("response"))
        }
    }
    Section(tr("协议联动观测","Protocol observer"))
    kit.Panel {
        kit.Link(tr("查询厂商 ID","Query vendor"), enabled = canScan) { command("vendorProbe","oppo" to true) }
        kit.Link(tr("查询当前姿态","Query posture"), enabled = canScan) { command("postureProbe","history" to false) }
        kit.Link(tr("清空观测记录","Clear log"), enabled = canScan) { command("clearLog") }
    }
    SelectionContainer { kit.Label(s.device.arr("protocolLog").toString(2), size = 12) }
}

private data class ManualOption(val keys: List<String>, val bits: Set<Int>, val upgradeBit: Int? = null)

private val manualOptions = listOf(
    ManualOption(listOf("spatial", "surround"), setOf(47, 7), 47),
    ManualOption(listOf("windPlus", "wind"), setOf(7)),
    ManualOption(listOf("personalized"), setOf(7, 26)),
    ManualOption(listOf("conversation", "freeTalk"), setOf(7)),
    ManualOption(listOf("bass"), setOf(7, 38, 54)),
    ManualOption(listOf("eq"), setOf(34)),
    ManualOption(listOf("golden"), setOf(7, 19)),
    ManualOption(listOf("hearingAid"), setOf(7)),
    ManualOption(listOf("hires"), setOf(7)),
    ManualOption(listOf("voice"), setOf(7)),
    ManualOption(listOf("virtualBass"), setOf(7)),
    ManualOption(listOf("autoVolume", "smartVolume"), setOf(7)),
    ManualOption(listOf("gaming"), setOf(7)),
    ManualOption(listOf("game"), setOf(7)),
    ManualOption(listOf("gameAudio"), setOf(7)),
    ManualOption(listOf("gameEq"), setOf(7)),
    ManualOption(listOf("posture"), setOf(40)),
    ManualOption(listOf("wear"), setOf(7)),
    ManualOption(listOf("adaptiveEar"), setOf(7)),
    ManualOption(listOf("sleep"), setOf(7)),
    ManualOption(listOf("eco"), setOf(7)),
    ManualOption(listOf("cycleRight"), setOf(8)),
    ManualOption(listOf("holdVolume"), setOf(7)),
    ManualOption(listOf("nod"), setOf(7)),
    ManualOption(listOf("voiceCall"), setOf(7)),
    ManualOption(listOf("answer"), setOf(7)),
    ManualOption(listOf("callMic"), setOf(7)),
    ManualOption(listOf("camera"), setOf(7)),
    ManualOption(listOf("hiddenGestures"), setOf(3)),
    ManualOption(listOf("gestures"), setOf(3)),
    ManualOption(listOf("phoneLinkGestures"), setOf(3)),
    ManualOption(listOf("dual"), setOf(7)),
    ManualOption(listOf("host"), setOf(59)),
    ManualOption(listOf("lost"), setOf(7)),
    ManualOption(listOf("phone"), setOf(7)),
    ManualOption(listOf("swift"), setOf(7)),
)

@Composable private fun Screen.UnlockList(enabled: List<String>, records: List<JSONObject>, editable: Boolean) {
    val capabilities = s.device.arr("capabilities").ints()
    val sources = s.device.arr("defaultFeatures").strings() + s.device.arr("overrideFeatures").strings()
    val reports = records.associateBy { it.str("key") }
    val native = sources.ifEmpty { s.keys.filterNot(enabled::contains) }
    Hint(tr("手动启用后仍需耳机响应才能控制。标有待验证的项目可能不适用于当前固件。",
        "Controls require a response from the earbuds. Unverified options may be incompatible with this firmware."))
    if (!s.ready) {
        Hint(tr("请等待设备连接和同步完成。", "Wait for connection and sync."))
        return
    }
    kit.Panel {
        manualOptions.forEach { item ->
            val primary = item.keys.first()
            val upgrade = item.upgradeBit in capabilities && primary !in native && item.keys.drop(1).any(native::contains)
            val keys = when {
                upgrade || primary == "spatial" && "surround" !in enabled -> listOf(primary)
                else -> item.keys
            }.filter { reports[it]?.optBoolean("readOnly") != true }
            val checked = keys.any(enabled::contains)
            val builtIn = !upgrade && item.keys.any(native::contains)
            val name = controlName(primary)
            val summary = when {
                builtIn -> tr("已内置", "Built in")
                keys.any { it in s.keys } -> tr("可用", "Available")
                keys.any { reports[it]?.str("status") == "ok" } -> tr("已响应", "Responded")
                capabilities.isNotEmpty() && item.bits.none(capabilities::contains) -> tr("固件未声明", "Undeclared by firmware")
                else -> tr("待验证", "Unverified")
            }
            if (builtIn || keys.isEmpty()) kit.Info(name, summary)
            else kit.Toggle(name, checked, summary, editable) {
                command("featureSelection", "keys" to keys, "enabled" to it)
            }
        }
    }
    var reset by remember(s.session) { mutableStateOf(false) }
    kit.Action(tr("重置手动选项", "Reset manual options"), enabled = editable && enabled.isNotEmpty()) { reset = true }
    if (reset) Confirm(tr("重置手动选项？", "Reset manual options?"), s.name, { reset = false }) {
        command("featureSelection", "key" to "*", "enabled" to false)
    }
}
