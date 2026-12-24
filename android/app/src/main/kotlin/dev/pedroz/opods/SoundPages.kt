package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.*
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

@Composable internal fun Screen.WhitePage() = key(s.session,s.deviceId) { WhitePageContent() }

@Composable private fun Screen.WhitePageContent() {
    if (!s.online) { Hint(tr("耳机离线","Offline")); return }
    val scope = s.deviceId.uppercase()
    LaunchedEffect(Unit) { command("whiteNoiseState") }
    val data = s.frame.obj("whiteNoise")
    if (data.str("deviceKey") != scope) { Hint(tr("正在读取…","Loading…")); return }
    val tracks = data.arr("tracks").objects()
    val current = data.str("selectedTrackId")
    val active = data.str("pendingPlayId").ifEmpty { data.str("activeTrackId") }.ifEmpty { current }
    val playing = data.optBoolean("playing") || data.str("pendingPlayId").isNotBlank()
    var delete by remember { mutableStateOf<JSONObject?>(null) }
    kit.Panel {
        kit.Info(tracks.firstOrNull { it.str("id") == active }?.str("name") ?: Page.White.title, data.str("error"))
        kit.Action(if (playing) tr("停止","Stop") else tr("播放","Play"),Modifier.fillMaxWidth().padding(horizontal = 16.dp),primary = true,
            enabled = playing || current.isNotBlank()) {
            if (playing) command("whiteNoiseStop") else command("whiteNoisePlay","trackId" to current)
        }
        kit.Range(tr("音量","Volume"),(data.optDouble("volume",.5)*100).roundToInt()-5,(5..100).map { "$it%" },true) {
            command("whiteNoiseVolume","volume" to (it + 5)/100.0)
        }
        val timers = listOf(0,10,15,20,30,45,60,90,120,180)
        kit.Choice(tr("定时关闭","Sleep timer"),timers.map { if (it == 0) tr("关闭","Off") else "$it min" },timers.indexOf(data.optInt("timerMinutes"))) {
            command("whiteNoiseTimer","minutes" to timers[it])
        }
        if (s.device.has("focusTrigger") || s.keys.any { it.startsWith("gesture.") && it.split(".").getOrNull(2) == "1" && (18 in s.options(it) || s.value(it) == 18) }) {
            kit.Toggle(tr("耳机专注手势联动","Zen Mode Air gesture"), data.optBoolean("gestureEnabled")) {
                command("whiteNoiseGesture","enabled" to it)
            }
            kit.Link(Page.Gestures.title) { go(Page.Gestures) }
        }
    }
    Section(tr("声音库","Library"))
    if (current.isNotBlank()) Hint(tr("勾选项为默认声音。切换默认声音不会中断播放。", "The check mark shows the default sound. Changing it does not interrupt playback."))
    kit.Panel {
        kit.Link(tr("导入本地音频","Import local audio")) { command("whiteNoiseImport") }
        kit.Link(tr("更新目录","Refresh catalog"),enabled = !data.optBoolean("syncing")) { command("whiteNoiseSync","productId" to s.product) }
        for (track in tracks) {
            val id = track.str("id")
            val cached = track.optBoolean("downloaded")
            val downloading = data.str("downloadingId") == id
            kit.Link((if (current == id) "✓  " else "") + track.str("name"), when {
                downloading -> tr("下载中…","Downloading…")
                cached -> tr("本地可用","Available offline")
                else -> tr("下载","Download")
            },!downloading) {
                command("whiteNoiseSelect","trackId" to id)
                if (!cached) command("whiteNoiseDownload","trackId" to id)
            }
            if (cached && current == id) kit.Action(tr("删除本地音频","Remove local audio"),Modifier.padding(start = 16.dp)) { delete = track }
        }
    }
    delete?.let { track ->
        Confirm(tr("删除音频？","Delete audio?"),track.str("name"),{ delete = null }) { command("whiteNoiseDelete","trackId" to track.str("id")) }
    }
}

private val toneLevels = listOf(-120,-88,-55,-52,-49,-45,-41,-38,-35,-30,-25,-22,-19,-15,-11,-8,-5,-1,3,5,7,10,13,15,17)
private val thresholds = listOf(-55,-49,-41,-35,-25,-19,-11,-5,3,7,13,17)
internal fun snapGain(value: Int) = thresholds.minBy { abs(it - value) }

internal fun JSONObject.newScan(record: Long, previous: Long): String? =
    str("earScan").takeIf { it.isNotBlank() && optLong("scanSeq") > previous && optLong("scanId") == record }

private val scanErrors = setOf("wear", "checkWear", "goldenMusicErr", "goldenDeviceBusy",
    "taskActive", "rejected", "unsupported", "timeout", "notReady", "busy")

@Composable internal fun Screen.GoldenPage() = key(s.session, s.deviceId) { GoldenPageContent() }

@Composable private fun Screen.GoldenPageContent() {
    if (!s.online) { Hint(tr("耳机离线","Offline")); return }
    val g = s.device.obj("golden")
    val capabilities = s.device.arr("capabilities").ints()
    val wearOptional = capabilities.isNotEmpty() && 4 !in capabilities
    val canTest = s.worn || wearOptional
    var profiles by remember { mutableStateOf(emptyList<JSONObject>()) }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var remove by remember { mutableStateOf<JSONObject?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf("idle") }
    var record by remember { mutableLongStateOf(0) }
    var scanSeqBefore by remember { mutableLongStateOf(0) }
    var scan by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var levels by remember { mutableStateOf(List(12) { 9 }) }
    var step by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    val active = g.optLong("recordId",-1)
    fun profile(method: String, obj: JSONObject = JSONObject()) {
        request(method,obj.put("deviceKey",s.deviceId.uppercase())) {
            if (it is String) profiles = JSONArray(it).objects()
        }
    }
    fun applyProfile(id: Long, name: String, gains: JSONArray, blob: String) =
        command("goldenApply","profileId" to id,"name" to name,"gains" to gains,"earScan" to blob)
    fun stop() {
        val before = stage
        stage = "idle"
        playing = false
        if (before == "tone") {
            command("goldenStopTone")
            command("goldenTest","start" to false)
        }
        if (before == "scan") command("goldenScan","start" to false,"scanId" to record)
    }
    fun beginTest() {
        stage = "tone"
        step = 0
        playing = false
        levels = List(12) { 9 }
        command("goldenTest","start" to true)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE && stage in listOf("tone","scan")) stop() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); stop() }
    }
    LaunchedEffect(Unit) { profile("goldenProfiles") }
    LaunchedEffect(stage) {
        if (stage == "scan") {
            delay(22000)
            if (stage == "scan") { stop(); message(failureLabel("timeout")) }
        }
    }
    val captured = g.newScan(record, scanSeqBefore)
    val status = s.device.str("result")
    LaunchedEffect(stage, captured, g.optBoolean("scanning"), g.optBoolean("testing"), status, canTest) {
        if (stage == "scan" && captured != null) {
            scan = captured
            beginTest()
        } else if (stage == "scan" && !g.optBoolean("scanning") && status in scanErrors) {
            stage = "idle"
        } else if (stage == "tone" && (!canTest || !g.optBoolean("testing"))) {
            delay(450)
            if (!canTest || !g.optBoolean("testing")) stop()
        }
    }
    LaunchedEffect(stage,playing,step,levels,g.optBoolean("testing")) {
        if (stage == "tone" && g.optBoolean("testing") && playing && canTest)
            command("goldenTone","side" to (1 + step / 6),"band" to (1 + step % 6),"gain" to toneLevels[levels[step]])
    }
    if (stage == "scan") {
        kit.Panel { kit.Info(tr("正在扫描耳道…","Scanning ear canals…"),tr("请保持安静","Stay quiet")) }
        kit.Action(tr("取消","Cancel")) { stop() }
    } else if (stage == "tone") {
        val hz = listOf(250,500,1000,2000,4000,8000)[step % 6]
        kit.Panel {
            kit.Info(if (step < 6) tr("左耳","Left") else tr("右耳","Right"),"$hz Hz","${step + 1}/12")
            Hint(tr("调至刚好听见的声音。感到不适请立即停止。","Adjust until just audible. Stop if uncomfortable."))
            if (toneLevels[levels[step]] >= 10) Hint(tr("音量较高，请谨慎调节","High level. Adjust carefully."))
            kit.Range(tr("测试音","Test tone"),levels[step],toneLevels.map { "$it dB" },true) { v ->
                levels = levels.toMutableList().apply { set(step,v) }
            }
            Row(Modifier.padding(12.dp),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                kit.Action(if (playing) tr("静音","Mute") else tr("试听","Listen"), enabled = g.optBoolean("testing")) {
                    playing = !playing
                    if (!playing) command("goldenStopTone")
                }
                kit.Action(tr("上一步","Back"),enabled = step > 0) { step-- }
                kit.Action(if (step == 11) tr("完成","Finish") else tr("下一步","Next"), primary = true, enabled = g.optBoolean("testing")) {
                    if (step == 11) { stop(); stage = "save" } else step++
                }
            }
        }
        kit.Action(tr("退出检测","Quit test")) { stop() }
    } else if (stage == "save") {
        val gains = JSONArray(levels.map { snapGain(toneLevels[it]) }.chunked(6).map { JSONArray(it) })
        kit.Panel {
            Radar(gains)
            kit.Input(tr("档案名称","Profile name"),name) { name = it }
            kit.Action(tr("保存并应用","Save and apply"),enabled = name.trim().toByteArray().size in 1..32 && s.task == null,primary = true) {
                profile("goldenProfileSave",json("profileId" to record,"name" to name.trim(),"gains" to gains,"earScan" to scan))
                applyProfile(record,name.trim(),gains,scan)
                stage = "idle"
            }
        }
    } else {
        kit.Panel {
            kit.Info(g.str("recordName").ifBlank { Page.Golden.title }, if (s.worn) tr("双耳佩戴中","Both worn") else failureLabel("wear"))
            if (s.device.optJSONArray("hearing") != null) Radar(s.device.arr("hearing"))
            if (active >= 0) kit.Link(tr("清除耳机中的档案","Clear active profile")) { clearing = true }
        }
        if (g.optBoolean("canTest")) kit.Action(tr("开始检测","Start test"),Modifier.fillMaxWidth(),s.ready && canTest && s.task == null,true) {
            record = max(record+1,System.currentTimeMillis()/1000)
            scan = ""
            name = tr("听感档案","Profile") + " " + (profiles.size + 1)
            if (g.optBoolean("canScan")) {
                scanSeqBefore = g.optLong("scanSeq")
                stage = "scan"
                command("goldenScan","start" to true,"scanId" to record)
            } else beginTest()
        }
        profiles.forEach { p ->
            val id = p.optLong("id")
            kit.Panel {
                kit.Info(p.str("name"),value = if (id == active) tr("使用中","Active") else null)
                Radar(p.arr("gains"))
                Row(Modifier.padding(12.dp),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    kit.Action(tr("应用","Apply"), enabled = s.ready && s.task == null) { applyProfile(id,p.str("name"),p.arr("gains"),p.str("earScan")) }
                    kit.Action(tr("重命名","Rename")) { name = p.str("name"); editing = p }
                    kit.Action(tr("删除","Delete")) { remove = p }
                }
            }
        }
        if (clearing) Confirm(tr("清除当前档案？","Clear active profile?"),s.name,{ clearing=false }) { command("goldenClear") }
        remove?.let { p -> Confirm(tr("删除本地档案？","Delete local profile?"),p.str("name"),{ remove=null }) {
            profile("goldenProfileDelete",json("profileId" to p.optLong("id")))
        } }
        editing?.let { p ->
            kit.Dialog(tr("重命名","Rename"),null,{ editing = null }) {
                Column {
                    kit.Input(tr("名称","Name"),name) { name = it }
                    kit.Action(tr("保存","Save"),enabled = name.trim().toByteArray().size in 1..32) {
                        profile("goldenProfileRename",json("profileId" to p.optLong("id"),"name" to name.trim()))
                        editing = null
                    }
                }
            }
        }
    }
}

@Composable private fun Radar(gains: JSONArray) {
    val palette = listOf(colors.primary,Color(0xffdf9731))
    Canvas(Modifier.fillMaxWidth().height(164.dp)) {
        val radius = size.minDimension * .42f
        fun point(i: Int, r: Float) = center + Offset(sin(PI*i/3).toFloat(),-cos(PI*i/3).toFloat()) * (radius*r)
        repeat(6) { drawLine(palette[0].copy(.25f),center,point(it,1f),2f) }
        for (side in 0..1) {
            val path = Path()
            for (i in 0..5) {
                val p = point(i,((gains.optJSONArray(side)?.optInt(i) ?: 0) + 65).coerceIn(5,85)/85f)
                if (i == 0) path.moveTo(p.x,p.y) else path.lineTo(p.x,p.y)
            }
            path.close()
            drawPath(path,palette[side].copy(.14f))
            drawPath(path,palette[side],style = Stroke(4f))
        }
    }
}
