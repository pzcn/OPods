package dev.pedroz.opods

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject

// The firmware stores one scene. A track selected on the phone is independent
// of the file reported by the earbuds, even if the two have the same title.
internal fun storedZenScene(file: JSONObject, tracks: List<JSONObject>): String {
    if (!file.optBoolean("valid")) return tr("文件不完整", "Incomplete file")
    val id = file.str("id")
    if (id == "-1") return tr("清晨阳光", "Warm sunrise")
    val scene = tracks.firstOrNull { !it.optBoolean("custom") && it.str("category") != "legacy" && it.str("id") == id }
    return scene?.str("name").orEmpty().ifBlank { file.str("name") }.ifBlank {
        when (id) {
            "22" -> tr("冰岛", "Iceland")
            "23" -> tr("夜间露营", "Nighttime camping")
            "24" -> tr("夏日海边", "Summer seashore")
            "25" -> tr("冥想", "Meditation")
            else -> ""
        }
    }
}

internal fun Screen.canPlayPhoneNoise(context: Context): Boolean {
    val current = vm.state.value
    if (!current.online || current.session != s.session || current.deviceId != s.deviceId) return false
    when {
        current.value("offlineZen") == 1 || current.effective("offlineZen") == 1 ->
            vm.notify(tr("请先关闭耳机专注", "Turn off Zen Mode Air first"))
        context.zenCallActive() ->
            vm.notify(tr("通话中无法播放白噪音", "White noise is unavailable during calls"))
        else -> return true
    }
    return false
}

@Composable internal fun Screen.EarbudZen(tracks: List<JSONObject>) {
    val value = s.effective("offlineZen")
    val file = s.device.optJSONObject("zenFile")
    if (value == null && file == null) return
    val context = LocalContext.current
    val title = controlName("offlineZen")
    val gesture = tr("长捏耳机柄 3 秒播放，捏一下停止", "Squeeze and hold a stem for 3 seconds to play. Squeeze once to stop.")
    kit.Panel {
        if (value == null) {
            kit.Info(title, gesture, icon = R.drawable.ic_control_lotus)
        } else {
            val active = value == 1
            val canStart = file == null || file.optBoolean("valid")
            kit.Toggle(
                title, active, summary = gesture,
                enabled = (active || canStart) && s.accepts("offlineZen", if (active) 0 else 1),
                icon = R.drawable.ic_control_lotus,
            ) { start ->
                when {
                    start && context.zenCallActive() ->
                        vm.notify(tr("通话中无法开启耳机专注", "Zen Mode Air is unavailable during calls"))
                    start && !s.worn -> vm.notify(failureLabel("wear"))
                    else -> write("offlineZen", if (start) 1 else 0)
                }
            }
        }
        if (file != null) {
            kit.Divider(66)
            kit.Info(
                tr("耳机内的声音", "Sound on earbuds"),
                value = storedZenScene(file, tracks), icon = R.drawable.ic_card_sound,
            )
        }
    }
    Section(tr("手机播放", "Play from phone"))
}
