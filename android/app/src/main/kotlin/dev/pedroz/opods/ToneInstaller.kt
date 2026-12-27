package dev.pedroz.opods

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ToneInstall(val session: Long, val id: Int, val percent: Int?)

/** Only the catalog client can supply an image. An activity or a dialog may disappear during transfer. */
internal class ToneInstaller(
    private val current: () -> PodsState,
    private val notify: (String) -> Unit,
    private val download: (File, OfficialTones.Tone) -> ByteArray = { dir, tone -> OfficialTones.download(dir, tone) },
    private val submit: (PodsState, OfficialTones.Tone, ByteArray, List<Int>) -> Boolean =
        { state, tone, data, sync -> Live.service?.installTone(state, tone, data, sync) == true },
) {
    private val active = MutableStateFlow<ToneInstall?>(null)
    val progress = active.asStateFlow()

    private fun PodsState.matches(origin: PodsState, tone: OfficialTones.Tone) =
        ready && !preview && session == origin.session && address.equals(origin.address, true) &&
            device.str("product") == tone.productId && device.number("color") == tone.color &&
            value("toneTheme") == origin.value("toneTheme") && value("toneTheme") != null &&
            tone.id > 1 && tone.id != value("toneTheme") && canEdit("toneTheme")

    fun start(scope: CoroutineScope, cache: File, origin: PodsState, tone: OfficialTones.Tone) {
        if (active.value != null) return
        if (!origin.matches(origin, tone) || !current().matches(origin, tone)) {
            notify(failureLabel("busy"))
            return
        }
        val token = ToneInstall(origin.session, tone.id, null)
        active.value = token
        scope.launch {
            val (data, sync) = try {
                withContext(Dispatchers.IO) {
                    val bytes = download(cache, tone)
                    // Only the legacy SYNC request uses this four-byte token. Integrity
                    // is checked independently via the official SHA-256 before this point.
                    val sync = if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "OPKG") List(4) { 0 }
                        else MessageDigest.getInstance("MD5").digest(bytes).takeLast(4).map { it.toInt() and 255 }
                    bytes to sync
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (active.value === token) finish("download")
                return@launch
            }
            if (active.value !== token) return@launch
            val target = current()
            if (!target.matches(origin, tone)) {
                finish("interrupted")
                return@launch
            }
            active.value = token.copy(percent = 0)
            if (!submit(target, tone, data, sync)) finish("interrupted")
        }
    }

    fun observe(state: PodsState) {
        val job = active.value
        if (job != null && (job.session != state.session || !state.online || state.preview)) {
            finish("interrupted")
            return
        }
        val report = state.device.optJSONObject("toneInstall") ?: return
        if (job != null && job.percent == null) return
        val id = report.number("id") ?: return
        val status = report.str("status")
        if (status == "writing") {
            active.value = ToneInstall(state.session, id, report.optInt("percent").coerceIn(0, 100))
        } else if (job?.id == id) {
            finish(status)
        }
    }

    private fun finish(status: String) {
        active.value = null
        notify(when (status) {
            "confirmed" -> tr("提示音已应用", "Prompt tones applied")
            "download" -> tr("提示音下载或校验失败，请重试", "Could not download or verify the theme. Try again.")
            "mismatch", "package" -> tr("提示音包与当前耳机不匹配", "Theme package does not match these earbuds")
            "busy" -> tr("耳机正忙，请稍后重试", "Earbuds are busy. Try again later.")
            "both" -> tr("请同时连接左右耳机", "Connect both earbuds")
            "battery" -> tr("请将两只耳机充电至 30% 以上", "Charge both earbuds above 30%")
            "timeout", "unconfirmed" -> tr("未能确认提示音是否生效，请刷新查看", "Could not confirm the theme. Refresh to check.")
            "interrupted" -> tr("耳机连接或状态已变化，应用已中断", "The earbuds changed or disconnected. Installation stopped.")
            else -> tr("耳机未接受提示音，请稍后重试", "The earbuds did not accept this theme. Try again later.")
        })
    }
}
