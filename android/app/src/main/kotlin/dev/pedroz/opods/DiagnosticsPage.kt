package dev.pedroz.opods

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** Explicit allowlist. Never include the headset address, user alias, peers, profiles or EQ curves. */
internal fun discoveryExport(s: PodsState): String {
    val report = s.device.obj("discovery")
    val fields = arrayOf("key", "cmd", "bit", "status", "elapsedMs", "readOnly", "code", "request", "response")
    val items = report.arr("items").objects().map { JSONObject(it, fields) }
    return json(
        "version" to 1, "demo" to s.preview, "product" to s.product, "firmware" to s.device.str("firmware"),
        "scannedAt" to report.optLong("scannedAt"), "enabled" to report.arr("enabled"),
        "capabilities" to s.device.arr("capabilities"), "supportedEvents" to s.device.arr("supportedEvents"),
        "rawGestures" to s.device.arr("rawGestures"), "items" to items,
        "protocolLog" to s.device.arr("protocolLog"), "sdpUuids" to s.device.arr("sdpUuids"),
    ).toString(2)
}

private fun probeDisclaimer() = tr(
    "收到协议响应不代表耳机支持该功能，开启后可能无效。",
    "A response does not confirm support. Enabling the feature may have no effect.",
)

@Composable internal fun Screen.DebugPage(page: Page) {
    if (page == Page.Debug) {
        kit.Panel {
            kit.Link(tr("首次使用引导", "Welcome tour"), icon = R.drawable.ic_dash_guide) { go(Page.Welcome) }
            kit.Divider(66)
            kit.Link(Page.Features.title, enabled = s.ready, icon = R.drawable.ic_dash_stars) { go(Page.Features) }
            kit.Divider(66)
            kit.Info(tr("连接状态", "Connection"), s.phase)
            kit.Info(tr("后台状态", "Background"), env.obj("presence").str("state", "—"))
            kit.Info(tr("手机系统", "System"), env.str("brand") + " · API " + env.optInt("api"))
            kit.Info("SDP", s.device.arr("sdpUuids").strings().joinToString("\n").ifBlank { "—" })
            kit.CommandRow(tr("更新服务列表", "Refresh services"), enabled = s.online && !s.preview, icon = R.drawable.ic_dash_refresh) {
                command("refreshSdp")
            }
        }
        val db = env.obj("whitelist")
        Section(tr("型号库", "Device catalog"))
        kit.Panel {
            val source = when (db.str("source")) {
                "heymelody" -> tr("云端型号库", "Cloud catalog")
                "builtin" -> tr("内置型号库", "Built-in catalog")
                else -> tr("当前型号库", "Current catalog")
            }
            val version = db.optLong("version").takeIf { it > 0 }?.let { tr("版本 $it", "Version $it") }
            kit.Info(source, version, db.optInt("modelCount").toString())
            kit.Toggle(tr("自动同步", "Sync automatically"), db.optBoolean("auto", true)) { command("whitelistConfig", "auto" to it) }
            kit.CommandRow(tr("立即同步", "Sync now")) { command("whitelistSync") }
            kit.CommandRow(tr("恢复内置型号库", "Restore built-in catalog"), destructive = true) { command("whitelistReset") }
        }
        Section(tr("耳机图片", "Artwork"))
        var source by remember { mutableStateOf(env.str("artworkSource")) }
        var apiKey by remember { mutableStateOf("") }
        var clear by remember { mutableStateOf(false) }
        kit.Panel {
            kit.Info(s.artwork.str("status", "—"), s.artwork.str("localError"), "${env.optInt("artworkCount")}")
            kit.Toggle(tr("自动获取图片", "Download artwork"), env.optBoolean("artworkAuto")) { command("artworkConfig", "auto" to it) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                kit.Input(tr("自定义图源", "Custom source"), source) { source = it }
                kit.Input(tr("更新图源密钥", "Replace artwork key"), apiKey) { apiKey = it }
            }
            kit.CommandRow(tr("保存图源", "Save source")) {
                command("artworkConfig", "source" to source.trim(), "key" to apiKey.ifBlank { null })
                apiKey = ""
            }
            kit.CommandRow(tr("重新下载", "Download again"), enabled = s.product.isNotEmpty()) {
                command("artworkFetch", "product" to s.product, "color" to s.color, "force" to true)
            }
            kit.CommandRow(tr("清理缓存", "Clear cache"), destructive = true) { clear = true }
        }
        if (clear) Confirm(tr("清理缓存？", "Clear cache?"), tr("清除已下载的图片和模型。", "Downloaded images and models will be removed."),
            { clear = false }, destructiveLabel = tr("清除", "Clear")) {
            command("artworkClear")
        }
        return
    }

    val report = s.device.obj("discovery")
    val running = report.optBoolean("running")
    val enabled = report.arr("enabled").strings()
    val records = report.arr("items").objects()
    val timeouts = records.filter { it.str("status") == "timeout" }.map { it.str("key") }
    val canScan = s.ready && s.device.optBoolean("firmwareChecked") && s.task == null
    if (page == Page.Unlock) {
        UnlockList(enabled, records, running, canScan && !running)
        return
    }

    // Hidden features diagnostics page
    if (!env.optBoolean(FEATURE_UNLOCK_ACCEPTED)) {
        kit.Panel {
            kit.Info(
                tr("实验性协议探测", "Experimental protocol probe"),
                probeDisclaimer(),
            )
        }
        kit.Action(tr("了解并继续", "Continue"), Modifier.fillMaxWidth(), primary = true) {
            command("featureUnlockDisclaimer", "accepted" to true)
        }
        return
    }
    LaunchedEffect(s.session, canScan) {
        if (canScan && !running && report.optLong("scannedAt") == 0L) command("discover", "auto" to true)
    }
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    kit.Panel {
        kit.Info(if (running) tr("正在检测", "Scanning") else tr("检测结果", "Results"), report.str("current"), "${records.size}")
        kit.CommandRow(tr("重新检测", "Scan again"), enabled = canScan && !running, icon = R.drawable.ic_dash_refresh) { command("discover") }
        if (timeouts.isNotEmpty()) kit.CommandRow(tr("重试未响应项", "Retry timeouts"), enabled = canScan && !running) {
            command("discover", "keys" to timeouts)
        }
        kit.CommandRow(tr("移除全部手动选项", "Reset manual selections"), destructive = true, enabled = canScan && !running) {
            command("featureSelection", "key" to "*", "enabled" to false)
        }
        kit.CommandRow(tr("导出脱敏报告", "Export sanitized report")) { command("exportDiscovery", "content" to discoveryExport(s)) }
        kit.CommandRow(tr("复制报告", "Copy report")) { clipboard?.setPrimaryClip(ClipData.newPlainText("OPods", discoveryExport(s))) }
    }
    val unconfirmed = enabled - records.map { it.str("key") }.toSet()
    if (unconfirmed.isNotEmpty() && !running) kit.Panel {
        unconfirmed.forEach { k ->
            kit.Check(controlName(k), true, tr("待验证", "Unverified"), canScan) {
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
            if (!item.optBoolean("readOnly") && (k in enabled || status in listOf("experimental", "ok"))) {
                kit.Check(label, k in enabled, desc, canScan && !running) { command("featureSelection", "key" to k, "enabled" to it) }
            } else kit.Info(label, desc + "  " + item.str("response"))
        }
    }
    Section(tr("协议联动观测", "Protocol observer"))
    kit.Panel {
        kit.CommandRow(tr("查询厂商 ID", "Query vendor"), enabled = canScan) { command("vendorProbe", "oppo" to true) }
        kit.CommandRow(tr("查询当前姿态", "Query posture"), enabled = canScan) { command("postureProbe", "history" to false) }
        kit.CommandRow(tr("清空观测记录", "Clear log"), destructive = true, enabled = canScan) { command("clearLog") }
    }
    val log = s.device.arr("protocolLog")
    if (log.length() == 0) Hint(tr("暂无观测记录", "No recorded events"))
    else kit.Panel {
        SelectionContainer {
            kit.Label(log.toString(2), Modifier.fillMaxWidth().padding(16.dp), size = 12)
        }
    }
}

private data class ManualOption(val group: Int, val keys: List<String>, val bits: Set<Int>, val upgradeBit: Int? = null)

private val manualGroups = listOf(
    "声音与降噪" to "Sound & noise",
    "佩戴与健康" to "Fit & health",
    "手势与操控" to "Gestures & controls",
    "连接与查找" to "Connect & find",
)

private val manualOptions = listOf(
    ManualOption(0, listOf("spatial", "surround"), setOf(47, 7), 47),
    ManualOption(0, listOf("windPlus", "wind"), setOf(7)),
    ManualOption(0, listOf("personalized"), setOf(7, 26)),
    ManualOption(0, listOf("conversation", "freeTalk"), setOf(7)),
    ManualOption(0, listOf("bass"), setOf(7, 38, 54)),
    ManualOption(0, listOf("eq"), setOf(34)),
    ManualOption(0, listOf("golden"), setOf(7, 19)),
    ManualOption(0, listOf("hearingAid"), setOf(7)),
    ManualOption(0, listOf("hires"), setOf(7)),
    ManualOption(0, listOf("voice"), setOf(7)),
    ManualOption(0, listOf("virtualBass"), setOf(7)),
    ManualOption(0, listOf("autoVolume", "smartVolume"), setOf(7)),
    ManualOption(0, listOf("gaming"), setOf(7)),
    ManualOption(0, listOf("game"), setOf(7)),
    ManualOption(0, listOf("gameAudio"), setOf(7)),
    ManualOption(0, listOf("gameEq"), setOf(7)),
    ManualOption(1, listOf("posture"), setOf(40)),
    ManualOption(1, listOf("wear"), setOf(7)),
    ManualOption(1, listOf("adaptiveEar"), setOf(7)),
    ManualOption(1, listOf("sleep"), setOf(7)),
    ManualOption(1, listOf("eco"), setOf(7)),
    ManualOption(2, listOf("cycleRight"), setOf(8)),
    ManualOption(2, listOf("holdVolume"), setOf(7)),
    ManualOption(2, listOf("nod"), setOf(7)),
    ManualOption(2, listOf("voiceCall"), setOf(7)),
    ManualOption(2, listOf("answer"), setOf(7)),
    ManualOption(2, listOf("callMic"), setOf(7)),
    ManualOption(2, listOf("camera"), setOf(7)),
    ManualOption(2, listOf("hiddenGestures"), setOf(3)),
    ManualOption(2, listOf("gestures"), setOf(3)),
    ManualOption(2, listOf("phoneLinkGestures"), setOf(3)),
    ManualOption(3, listOf("dual"), setOf(7)),
    ManualOption(3, listOf("host"), setOf(59)),
    ManualOption(3, listOf("lost"), setOf(7)),
    ManualOption(3, listOf("phone"), setOf(7)),
    ManualOption(3, listOf("swift"), setOf(7)),
)

private enum class BadgeTone { Primary, Adapted, Positive, Warning, Neutral }

// Match discovery.rs: experimental actions are local and only timeout means no reply.
private enum class ScanResult(val code: String, val zh: String, val en: String, val tone: BadgeTone) {
    Valid("ok", "已响应", "Responded", BadgeTone.Positive),
    Conditional("condition", "需条件", "Conditional", BadgeTone.Warning),
    Unsupported("unsupported", "不支持", "Unsupported", BadgeTone.Warning),
    Unknown("unknown", "未知响应", "Unknown reply", BadgeTone.Neutral),
    Timeout("timeout", "未响应", "No reply", BadgeTone.Warning),
    Local("experimental", "本地实验", "Local experiment", BadgeTone.Neutral);

    val label get() = tr(zh, en)
}

@Composable private fun StatusBadge(text: String, tone: BadgeTone) {
    val dark = colors.surface.luminance() < .35f
    val (bg, fg) = when (tone) {
        BadgeTone.Primary -> colors.primarySoft to colors.primary
        BadgeTone.Adapted -> (if (dark) Color(0xFF2B2246) else Color(0xFFEEE8FD)) to
            (if (dark) Color(0xFFBBA3FF) else Color(0xFF5E3EC4))
        BadgeTone.Positive -> (if (dark) Color(0xFF153B2A) else Color(0xFFE3F5EC)) to
            (if (dark) Color(0xFF63D99F) else Color(0xFF147A4B))
        BadgeTone.Warning -> (if (dark) Color(0xFF3E221D) else Color(0xFFFCECE8)) to
            (if (dark) Color(0xFFFF968A) else Color(0xFFC44234))
        BadgeTone.Neutral -> colors.text.copy(if (dark) .10f else .065f) to colors.muted
    }
    Box(
        Modifier.clip(CircleShape).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        kit.Label(text = text, size = 12, color = fg, bold = true)
    }
}

@Composable private fun Screen.UnlockList(enabled: List<String>, records: List<JSONObject>, running: Boolean, editable: Boolean) {
    val accepted = env.optBoolean(FEATURE_UNLOCK_ACCEPTED)
    kit.Panel {
        kit.Check(
            tr("我已知晓风险并自愿承担后果", "I understand the risks and accept responsibility"),
            accepted,
            probeDisclaimer(),
            icon = R.drawable.ic_dash_info,
        ) { command("featureUnlockDisclaimer", "accepted" to it) }
    }
    if (!accepted) return
    if (!s.ready) {
        Hint(tr("请等待设备连接和同步完成。", "Wait for connection and sync."))
        return
    }
    val capabilities = s.device.arr("capabilities").ints()
    val official = s.device.arr("defaultFeatures").strings().toSet()
    val opodsAdapted = s.device.arr("overrideFeatures").strings().toSet()
    val sources = official + opodsAdapted
    val reports = records.associateBy { it.str("key") }
    val native = sources.ifEmpty { s.keys.filterNot(enabled::contains).toSet() }
    val counts = records.groupingBy { it.str("status") }.eachCount()

    // One-tap scan bar with status summary badges
    kit.Panel {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                kit.Label(
                    if (running) tr("正在扫描响应…", "Scanning…")
                    else if (records.isEmpty()) tr("只读状态扫描", "Read-only scan")
                    else tr("共 ${records.size} 项", "${records.size} results"),
                    Modifier.padding(end = 10.dp),
                    size = 15,
                    bold = true,
                )
                kit.Action(
                    if (records.isEmpty()) tr("一键扫描", "Scan") else tr("重新扫描", "Rescan"),
                    enabled = editable,
                    primary = records.isEmpty(),
                ) { command("discover") }
            }
            if (records.isNotEmpty() && !running) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (result in ScanResult.entries) {
                        val count = counts[result.code] ?: continue
                        StatusBadge("${result.label} $count", result.tone)
                    }
                }
            } else {
                kit.Label(tr("仅标注状态，不修改任何开关", "Tags status only; never toggles switches"), size = 13, color = colors.muted)
            }
            if (running) kit.Progress(modifier = Modifier.fillMaxWidth())
        }
    }

    val rowPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    manualGroups.forEachIndexed { groupIdx, (zh, en) ->
        val groupItems = manualOptions.filter { it.group == groupIdx }
        Section(tr(zh, en))
        kit.Panel {
            groupItems.forEachIndexed { idx, item ->
                if (idx > 0) kit.Divider(16)
                val primary = item.keys.first()
                val upgrade = item.upgradeBit in capabilities && primary !in native && item.keys.drop(1).any(native::contains)
                val candidates = when {
                    upgrade || primary == "spatial" && "surround" !in enabled -> listOf(primary)
                    else -> item.keys
                }
                val keys = candidates.filter { reports[it]?.optBoolean("readOnly") != true }
                val result = ScanResult.entries.firstOrNull { row ->
                    candidates.any { reports[it]?.str("status") == row.code }
                }
                val checked = keys.any(enabled::contains)
                // Pair the label and provenance with the same feature. Older snapshots
                // can establish that a control exists without identifying its source.
                val nativeKey = if (upgrade) null else item.keys.firstOrNull(native::contains)
                val name = controlName(nativeKey ?: primary)
                val badge: Pair<String, BadgeTone>? = when {
                    nativeKey in official -> tr("官方适配", "Official") to BadgeTone.Primary
                    nativeKey in opodsAdapted -> tr("OPods 适配", "OPods") to BadgeTone.Adapted
                    nativeKey != null || keys.any { it in s.keys } -> tr("已启用", "Active") to BadgeTone.Primary
                    result != null -> result.label to result.tone
                    capabilities.isNotEmpty() && item.bits.none(capabilities::contains) -> tr("未声明", "Undeclared") to BadgeTone.Neutral
                    else -> null
                }
                val locked = nativeKey != null || keys.isEmpty()
                val feedback = LocalHapticFeedback.current
                val control = if (locked) Modifier else Modifier.toggleable(checked, enabled = editable, role = Role.Checkbox) {
                    feedback.tick()
                    command("featureSelection", "keys" to keys, "enabled" to it)
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).then(control).padding(rowPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FlowRow(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        kit.Label(name, Modifier.padding(end = 8.dp), size = 15, color = if (locked || editable) colors.text else colors.muted)
                        if (badge != null) StatusBadge(badge.first, badge.second)
                    }
                    if (locked) Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_detail_lock, colors.muted, 16.dp)
                    } else kit.CheckMark(checked = checked, enabled = editable)
                }
            }
        }
    }
    var reset by remember(s.session) { mutableStateOf(false) }
    kit.Action(tr("重置手动选项", "Reset manual options"), Modifier.fillMaxWidth(), enabled = editable && enabled.isNotEmpty()) {
        reset = true
    }
    if (reset) Confirm(tr("重置手动选项？", "Reset manual options?"), s.name, { reset = false },
        destructiveLabel = tr("重置", "Reset")) {
        command("featureSelection", "key" to "*", "enabled" to false)
    }
}
