package com.example.feature.terminal

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

private fun sentinelValue() = TextFieldValue(TERMINAL_IME_SENTINEL, TextRange(TERMINAL_IME_SENTINEL.length))

/**
 * Single-line sentinel input bridge for Android soft and hardware keyboards (supports non-Latin IME composition).
 * Every processed change resets the field to the sentinel so the next edit is a clean diff.
 */
@Composable
internal fun TerminalImeBridge(router: TerminalKeyRouter, focusRequester: FocusRequester) {
    var value by remember { mutableStateOf(sentinelValue()) }
    val reset = { value = sentinelValue() }
    val sendEnter = {
        router.sendEnter()
        reset()
    }
    BasicTextField(
        value = value,
        onValueChange = { newValue ->
            val untouched = newValue.text == TERMINAL_IME_SENTINEL &&
                newValue.selection == TextRange(TERMINAL_IME_SENTINEL.length) &&
                newValue.composition == null
            if (!untouched) {
                router.onImeText(newValue.text)
                reset()
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Send,
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false
        ),
        keyboardActions = KeyboardActions(
            onSend = { sendEnter() },
            onDone = { sendEnter() },
            onGo = { sendEnter() },
            onNext = { sendEnter() },
            onPrevious = { sendEnter() },
            onSearch = { sendEnter() }
        ),
        cursorBrush = SolidColor(Color.Transparent),
        modifier = Modifier
            .size(1.dp)
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { router.onHardwareKey(it, reset) }
    )
}
