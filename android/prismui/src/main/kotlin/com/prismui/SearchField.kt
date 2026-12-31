package com.prismui

import com.prismui.foundation.BorderSide
import com.prismui.foundation.BoxConstraints
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs

/** Below this many items a sheet is short enough to scan without a search. */
const val sheetSearchMinItemCount = 10

private const val SEARCH_MAX_LENGTH = 256

// As iOS 27 sets its field: the glyph's center 22 dp in, the clear button's 24.5.
private const val GLYPH_INSET = 12f
private const val TEXT_INSET = 41f
private const val CLEAR_REACH = 49f
private const val CLEAR_SIZE = 24f

internal fun maxLengthInputTransformation(maxLength: Int): InputTransformation = InputTransformation {
    if (length > maxLength) delete(maxLength, length)
}

/** Whether keyboard or remote focus shows its ring (focus.dart's FocusMovedByKey). */
val LocalFocusMovedByKey = androidx.compose.runtime.compositionLocalOf { false }

/** A search field as iOS 27 draws one, on [fill] or on what stands behind it. */
@Composable
fun SearchField(
    modifier: Modifier = Modifier,
    state: TextFieldState? = null,
    onChanged: ((String) -> Unit)? = null,
    autofocus: Boolean = false,
    height: Float? = null,
    fill: Color? = null,
    glyph: Glyph = Glyphs.search,
    hintText: String? = null,
    onSubmitted: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    autocorrect: Boolean = true,
) {
    val owned = remember { TextFieldState() }
    val controller = state ?: owned
    val strings = UiStrings.current
    val cs = Theme.colorScheme
    val ringed = LocalFocusMovedByKey.current
    val pill = InputBorder.Outline(AppRadius.full, BorderSide.None)
    val empty = controller.text.isEmpty()
    val changed = onChanged
    if (changed != null) {
        LaunchedEffect(controller) {
            var first = true
            snapshotFlow { controller.text.toString() }.collect { if (!first) changed(it); first = false }
        }
    }
    val transformation = remember { maxLengthInputTransformation(SEARCH_MAX_LENGTH) }
    TextField(
        state = controller,
        modifier = modifier,
        maxLines = 1,
        textAlignVertical = 0f,
        imeAction = ImeAction.Search,
        style = AppTextStyle.Body.of(),
        inputTransformation = transformation,
        autofocus = autofocus,
        autocorrect = autocorrect,
        onSubmitted = { onSubmitted?.invoke() },
        // Not dense: a dense decorator fits its fill to the text and ignores
        // the minimum height.
        decoration = InputDecoration(
            constraints = (height ?: TonalButtonSize.Bar.button).let { BoxConstraints(0f, Float.POSITIVE_INFINITY, it, it) },
            filled = fill != null,
            fillColor = fill,
            hintText = hintText ?: strings.search,
            border = pill,
            enabledBorder = pill,
            focusedBorder = pill.copyWith(if (ringed) focusRingSide(cs) else BorderSide.None),
            contentPadding = EdgeInsets(0f, 0f, if (empty && trailing == null) 12f else 0f, 0f),
            prefixIcon = {
                Padded(EdgeInsets(GLYPH_INSET, 0f, 0f, 0f)) { GlyphIcon(glyph, size = 20f) }
            },
            prefixIconConstraints = BoxConstraints(TEXT_INSET, TEXT_INSET, 0f, Float.POSITIVE_INFINITY),
            suffixIcon = if (empty && trailing == null) null else ({
                FlutterRow {
                    trailing?.invoke()
                    if (!empty) {
                        SizedBoxExact(widthDp = CLEAR_REACH) {
                            IconButton(
                                onPressed = { controller.clearText(); onChanged?.invoke("") },
                                icon = { GlyphIcon(Glyphs.clearField, size = CLEAR_SIZE, fill = 1f) },
                                tooltip = strings.clearSearch,
                                style = ButtonStyle.from(foregroundColor = cs.onSurface),
                            )
                        }
                    } else {
                        SizedBoxExact(widthDp = 8f) {}
                    }
                }
            }),
            suffixIconConstraints = BoxConstraints(),
        ),
    )
}
