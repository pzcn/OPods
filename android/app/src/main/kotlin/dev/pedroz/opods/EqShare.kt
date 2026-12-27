package dev.pedroz.opods

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** The code stores only gains. Never remap an unknown frequency grid based on its size. */
internal object EqShare {
    const val MAX_INPUT_LENGTH = 64
    private const val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val sixBands = listOf(62, 250, 1000, 4000, 8000, 16000)
    private val tenBands = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    // -6..+6 dB gives 13 values per band. The largest value needs 5 or 8 base-32 digits.
    private fun digits(bands: List<Int>) = when (bands) {
        sixBands -> 5
        tenBands -> 8
        else -> 0
    }

    fun supports(bands: List<Int>) = digits(bands) > 0
    fun codeLength(bands: List<Int>) = digits(bands) + 1

    private fun checkDigit(body: String): Char {
        val sum = body.indices.sumOf { (it + 1) * alphabet.indexOf(body[it]) }
        return alphabet[sum % 32]
    }

    fun encode(bands: List<Int>, gains: List<Int>): String? {
        val length = digits(bands)
        if (length == 0 || gains.size != bands.size || gains.any { it !in -6..6 }) return null
        var packed = gains.fold(0L) { value, gain -> value * 13 + (gain + 6) }
        val body = CharArray(length)
        for (i in body.indices.reversed()) {
            body[i] = alphabet[(packed % 32).toInt()]
            packed /= 32
        }
        val text = body.concatToString()
        return text + checkDigit(text)
    }

    fun decode(bands: List<Int>, input: String): List<Int>? {
        val length = digits(bands)
        if (length == 0 || input.length > MAX_INPUT_LENGTH) return null
        val code = buildString {
            for (char in input) {
                if (char.isWhitespace()) continue
                append(when (val upper = char.uppercaseChar()) {
                    'O' -> '0'
                    'I', 'L' -> '1'
                    else -> upper
                })
            }
        }
        if (code.length != length + 1 || code.any { it !in alphabet }) return null
        val body = code.dropLast(1)
        if (code.last() != checkDigit(body)) return null
        var packed = body.fold(0L) { value, digit -> value * 32 + alphabet.indexOf(digit) }
        val gains = IntArray(bands.size)
        for (i in gains.indices.reversed()) {
            gains[i] = (packed % 13).toInt() - 6
            packed /= 13
        }
        return if (packed == 0L) gains.toList() else null
    }
}

@Composable internal fun EqCodeInput(
    bands: List<Int>, enabled: Boolean, dismiss: () -> Unit, preview: (List<Int>) -> Unit,
) {
    var code by remember(bands) { mutableStateOf("") }
    val gains = EqShare.decode(bands, code)
    kit.Sheet(tr("从分享码导入", "Import from share code"), dismiss) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            kit.Input(tr("分享码", "Share code"), code) {
                // Keep the extra character to reject overlong pastes instead of accepting a valid prefix.
                code = it.take(EqShare.MAX_INPUT_LENGTH + 1)
            }
            val length = EqShare.codeLength(bands)
            val error = gains == null && (code.count { !it.isWhitespace() } >= length || code.length > EqShare.MAX_INPUT_LENGTH)
            kit.Label(
                if (error) tr("请检查分享码是否正确，且频段数量与耳机一致。", "Check the code and the number of EQ bands.")
                else tr("请输入 ${bands.size} 段均衡器的 ${length} 位分享码。保存后将添加新预设。",
                    "Enter a $length-character code for ${bands.size}-band EQ. Saving adds a new preset."),
                size = 13, color = if (error) colors.error else colors.muted,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                kit.Action(tr("取消", "Cancel"), Modifier.weight(1f), click = dismiss)
                kit.Action(tr("预览", "Preview"), Modifier.weight(1f), primary = true, enabled = enabled && gains != null) {
                    if (gains != null) preview(gains)
                }
            }
        }
    }
}

@Composable internal fun EqCodeRow(code: String) {
    val context = LocalContext.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    Row(
        Modifier.fillMaxWidth().background(colors.primarySoft, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            kit.Label(tr("分享码", "Share code"), color = colors.muted, size = 12)
            kit.Label(code, color = colors.primary, size = 17, bold = true)
        }
        kit.Action(tr("复制", "Copy"), enabled = clipboard != null) {
            clipboard?.setPrimaryClip(ClipData.newPlainText("OPods EQ", code))
            if (Build.VERSION.SDK_INT < 33) {
                Toast.makeText(context, tr("已复制分享码", "Share code copied"), Toast.LENGTH_SHORT).show()
            }
        }
    }
}
