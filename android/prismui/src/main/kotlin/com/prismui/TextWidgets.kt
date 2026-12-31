package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.compositionLocalOf

/** Text with a tooltip of its whole string once it is cut short. */
@Composable
fun TooltipText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    var cut by remember { mutableStateOf(false) }
    val t: @Composable () -> Unit = {
        Text(text, if (cut) Modifier else modifier, style = style, maxLines = maxLines, overflow = overflow, onTextLayout = {
            val c = it.hasVisualOverflow || it.didOverflowHeight || it.isLineEllipsized(it.lineCount - 1)
            if (c != cut) cut = c
        })
    }
    if (!cut) t() else Tooltip(text, modifier, preferBelow = false, triggerMode = TooltipTriggerMode.LongPress) { t() }
}

@Composable
fun TooltipLabel(text: String, modifier: Modifier = Modifier, style: TextStyle? = null, maxLines: Int = 2) =
    TooltipText(text, modifier, LocalTextStyle.current.merge(style), maxLines, TextOverflow.Ellipsis)

/** A tooltip only a hovering pointer raises. */
@Composable
fun HoverTooltip(message: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Tooltip(message, modifier, triggerMode = TooltipTriggerMode.Manual, content = content)

/** What [EmojiText] draws in which font; without one, emoji keep the text's font. Matches only non-ASCII sequences; [EmojiText] skips matching pure ASCII. */
class EmojiFontData(val family: FontFamily, val pattern: Regex)

val LocalEmojiFont = compositionLocalOf<EmojiFontData?> { null }

private fun isAscii(text: String): Boolean {
    for (i in 0 until text.length) {
        if (text[i].code > 0x7F) return false
    }
    return true
}

fun emojiSpanOf(text: String, emojiFont: EmojiFontData?): AnnotatedString {
    if (emojiFont == null || isAscii(text)) return AnnotatedString(text)
    val iterator = emojiFont.pattern.findAll(text).iterator()
    if (!iterator.hasNext()) return AnnotatedString(text)
    return buildAnnotatedString {
        var last = 0
        do {
            val m = iterator.next()
            if (m.range.first > last) append(text.substring(last, m.range.first))
            pushStyle(SpanStyle(fontFamily = emojiFont.family))
            append(m.value)
            pop()
            last = m.range.last + 1
        } while (iterator.hasNext())
        if (last < text.length) append(text.substring(last))
    }
}

@Composable
fun EmojiText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) = Text(emojiSpanOf(text, LocalEmojiFont.current), modifier, style, maxLines, overflow)
