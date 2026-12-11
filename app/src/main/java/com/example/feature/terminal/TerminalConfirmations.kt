package com.example.feature.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val PASTE_PREVIEW_LIMIT = 360
private const val OSC52_BACKGROUND = 0xFF1E1B4BL
private const val OSC52_BORDER = 0xFFA855F7L
private const val OSC52_BODY = 0xFFDDD6FEL
private const val OSC52_DENY = 0xFFF87171L

internal fun multilinePastePreview(text: String): String =
    text.take(PASTE_PREVIEW_LIMIT) + if (text.length > PASTE_PREVIEW_LIMIT) "\n…" else ""

/** Security prompt shown when a remote program asks to read the Android clipboard (OSC 52). */
@Composable
internal fun TerminalOsc52ReadBanner(selectionTarget: String, onDeny: () -> Unit, onAllow: () -> Unit) {
    Surface(
        color = Color(OSC52_BACKGROUND),
        border = BorderStroke(1.dp, Color(OSC52_BORDER)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("osc52_read_prompt_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Clipboard Read Request (OSC 52)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = Color.White
                )
                Text(
                    text = "Remote program requested to read your Android clipboard ($selectionTarget).",
                    fontSize = 11.sp,
                    color = Color(OSC52_BODY)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDeny, modifier = Modifier.testTag("osc52_deny_button")) {
                    Text("Deny", fontSize = 11.sp, color = Color(OSC52_DENY))
                }
                Button(onClick = onAllow, modifier = Modifier.testTag("osc52_allow_button")) {
                    Text("Allow", fontSize = 11.sp)
                }
            }
        }
    }
}

/** Warning shown before pasting multiple lines while bracketed paste mode (?2004) is off. */
@Composable
internal fun TerminalMultilinePasteDialog(
    preview: String,
    lineCount: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Multi-Line Paste Warning") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Bracketed Paste Mode (?2004) is currently OFF. Pasting $lineCount lines directly will execute each line immediately in the remote shell.",
                    fontSize = 13.sp
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = preview,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, modifier = Modifier.testTag("multiline_paste_confirm_button")) {
                Text("Paste $lineCount Lines")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("multiline_paste_cancel_button")) {
                Text("Cancel")
            }
        },
        modifier = Modifier.testTag("multiline_paste_warning_dialog")
    )
}

/** Target verification shown before opening an OSC 8 hyperlink. */
@Composable
internal fun TerminalHyperlinkDialog(displayText: String, uri: String, onOpen: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Open Terminal Link (OSC 8)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (displayText.isNotBlank() && displayText != uri) {
                    Text(
                        text = "Visible Text: $displayText",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(text = "Target URL:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uri,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onOpen, modifier = Modifier.testTag("osc8_hyperlink_open_button")) {
                Text("Open Link")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("osc8_hyperlink_cancel_button")) {
                Text("Cancel")
            }
        },
        modifier = Modifier.testTag("osc8_hyperlink_confirm_dialog")
    )
}
