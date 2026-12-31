package com.prismui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.text.input.KeyboardType
import com.prismui.navigation.LocalNavigator

/**
 * An alert holding one field: Cancel or Reset, and Submit, which pops the
 * route with the text once [validator] passes.
 */
@Composable
fun InputDialog(
    title: String,
    value: String,
    suffixText: String? = null,
    labelText: String? = null,
    resetValue: String? = null,
    hintText: String? = null,
    validator: ((String) -> String?)? = null,
    autovalidateMode: AutovalidateMode = AutovalidateMode.OnUserInteraction,
    obscureText: Boolean = false,
    maxLength: Int? = null,
    /** Passing [KeyboardType.Uri] also turns off autocorrect; null shows the same keyboard with it left on. */
    keyboardType: KeyboardType? = null,
    selectAll: Boolean = false,
) {
    val nav = LocalNavigator.current
    val strings = UiStrings.current
    val state: TextFieldState = rememberTextFieldState(value)
    val form = remember { FormState() }
    LaunchedEffect(Unit) { if (selectAll) state.edit { selectAll() } }
    fun update() {
        if (!form.validate()) return
        nav?.pop(state.text.toString())
    }
    // Not the type in effect: a name gets the URL keyboard too, by default.
    val holdsUrl = keyboardType == KeyboardType.Uri
    val decoration = InputDecoration(suffixText = suffixText, hintText = hintText ?: labelText)
    AlertDialog(
        title = title,
        hasFields = true,
        actions = listOf(
            {
                if (resetValue != null && state.text.toString() != resetValue) {
                    TextButton(onPressed = { nav?.pop(resetValue) }) { Text(strings.reset) }
                } else {
                    TextButton(onPressed = { nav?.pop() }) { Text(strings.cancel) }
                }
            },
            { TextButton(onPressed = { update() }) { Text(strings.submit) } },
        ),
    ) {
        Form(form, autovalidateMode) {
            if (obscureText) {
                SecretTextFormField(state, autofocus = selectAll, maxLength = maxLength, maxLines = null,
                    onFieldSubmitted = { update() }, decoration = decoration, validator = validator)
            } else {
                TextFormField(state, autofocus = selectAll, maxLength = maxLength, keyboardType = keyboardType ?: KeyboardType.Uri,
                    autocorrect = !holdsUrl, maxLines = null, minLines = 1, onFieldSubmitted = { update() }, decoration = decoration, validator = validator)
            }
        }
    }
}
