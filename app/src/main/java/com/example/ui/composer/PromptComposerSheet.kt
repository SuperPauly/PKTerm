package com.example.ui.composer

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class PromptTemplate(
    val id: String,
    val label: String,
    val promptText: String
)

/**
 * Pure formatting and sanitization helper for Phase 21 Multi-Line Prompt Composer.
 * Ensures multi-line prompts are wrapped in DEC 2004 Bracketed Paste (`\u001b[200~...\u001b[201~`)
 * and strips any embedded `\u001b[201~` (or C1 `\u009b201~`) sequences so pasted payloads cannot
 * prematurely break out of bracketed paste mode.
 */
object PromptComposerFormatter {
    const val BRACKETED_PASTE_START = "\u001b[200~"
    const val BRACKETED_PASTE_END = "\u001b[201~"

    val DEFAULT_TEMPLATES: List<PromptTemplate> = listOf(
        PromptTemplate(
            id = "review_diff",
            label = "Review git diff",
            promptText = "Please review the current git diff, identify any potential regressions or edge cases, and suggest concise fixes."
        ),
        PromptTemplate(
            id = "fix_failing_tests",
            label = "Fix failing tests",
            promptText = "Run the test suite, inspect any failing tests, and fix the root cause without breaking existing tests."
        ),
        PromptTemplate(
            id = "summarize_repo",
            label = "Architecture summary",
            promptText = "Provide a concise architectural overview of the current directory and list key entry points."
        ),
        PromptTemplate(
            id = "refactor_clean",
            label = "Refactor module",
            promptText = "Refactor the target module for clarity and modularity while keeping all public signatures compatible."
        )
    )

    private val promptHistory = mutableStateListOf<String>()

    fun recordPromptInHistory(prompt: String) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        promptHistory.remove(trimmed)
        promptHistory.add(0, trimmed)
        while (promptHistory.size > 20) {
            promptHistory.removeAt(promptHistory.lastIndex)
        }
    }

    fun getHistorySnapshot(): List<String> = promptHistory.toList()

    /**
     * Strips embedded bracketed-paste closing sequences (`\u001b[201~`, `\u001b[200~`, and C1 `\u009b201~`)
     * and normalizes CRLF to LF so multi-line prompts remain inside the bracketed paste envelope.
     */
    fun sanitizeBracketedPasteContent(rawPrompt: String): String = rawPrompt
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace(BRACKETED_PASTE_END, "")
        .replace(BRACKETED_PASTE_START, "")
        .replace("\u009b201~", "")
        .replace("\u009b200~", "")

    /**
     * Wraps [rawPrompt] in DEC 2004 bracketed paste sequences `\u001b[200~...\u001b[201~`.
     * When [appendSubmitCr] is true, appends `\r` after `\u001b[201~` to submit immediately.
     */
    fun formatBracketedPastePayload(
        rawPrompt: String,
        appendSubmitCr: Boolean = false
    ): String {
        val sanitized = sanitizeBracketedPasteContent(rawPrompt)
        val wrapped = "$BRACKETED_PASTE_START$sanitized$BRACKETED_PASTE_END"
        return if (appendSubmitCr) "$wrapped\r" else wrapped
    }

    /**
     * Inserts a remote file path reference into [existingPrompt] (used after SFTP upload or file attachment).
     */
    fun insertRemoteFilePath(existingPrompt: String, remotePath: String): String {
        val cleanPath = remotePath.trim()
        if (cleanPath.isEmpty()) return existingPrompt
        return if (existingPrompt.isBlank()) {
            "@$cleanPath "
        } else if (existingPrompt.endsWith(" ") || existingPrompt.endsWith("\n")) {
            "$existingPrompt@$cleanPath "
        } else {
            "$existingPrompt @$cleanPath "
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptComposerSheet(
    targetHostLabel: String,
    targetTabTitle: String,
    targetAgentLabel: String? = null,
    initialText: String = "",
    remoteCwd: String? = null,
    onSendBracketedPayload: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var promptText by remember(initialText) { mutableStateOf(initialText) }
    var appendEnterOnSend by remember { mutableStateOf(true) }
    var remoteAttachmentPath by remember { mutableStateOf("") }
    var showAttachmentInput by remember { mutableStateOf(false) }
    val history = remember { PromptComposerFormatter.getHistorySnapshot() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0F172A),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Multi-Line Prompt Composer",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = buildString {
                        append("Target: $targetHostLabel • $targetTabTitle")
                        if (!targetAgentLabel.isNullOrBlank()) {
                            append(" • Agent: $targetAgentLabel")
                        }
                    },
                    color = Color(0xFF38BDF8),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(10.dp)
                )
            }

            // Templates Strip
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lightbulb,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Templates",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PromptComposerFormatter.DEFAULT_TEMPLATES.forEach { tpl ->
                        AssistChip(
                            onClick = {
                                promptText = if (promptText.isBlank()) {
                                    tpl.promptText
                                } else {
                                    "$promptText\n${tpl.promptText}"
                                }
                            },
                            label = { Text(tpl.label, fontSize = 12.sp) },
                            modifier = Modifier.testTag("prompt_template_${tpl.id}")
                        )
                    }
                }
            }

            // Recent Prompt History Strip (if non-empty)
            if (history.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Recent Prompts",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        history.take(5).forEachIndexed { idx, pastPrompt ->
                            AssistChip(
                                onClick = { promptText = pastPrompt },
                                label = {
                                    Text(
                                        text = pastPrompt.lineSequence().firstOrNull()?.take(28) ?: "Prompt",
                                        fontSize = 12.sp
                                    )
                                },
                                modifier = Modifier.testTag("prompt_history_$idx")
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = promptText,
                onValueChange = { promptText = it },
                label = { Text("Multi-line prompt (sent via DEC 2004 bracketed paste)") },
                minLines = 4,
                maxLines = 10,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("prompt_composer_input")
            )

            // Remote File / SFTP Path Reference Insertion
            if (showAttachmentInput) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = remoteAttachmentPath,
                        onValueChange = { remoteAttachmentPath = it },
                        label = {
                            Text(
                                text = if (!remoteCwd.isNullOrBlank()) {
                                    "Remote path (e.g. $remoteCwd/file.txt)"
                                } else {
                                    "Remote file path (e.g. /tmp/upload.txt)"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("prompt_remote_path_input")
                    )
                    Button(
                        onClick = {
                            promptText = PromptComposerFormatter.insertRemoteFilePath(
                                existingPrompt = promptText,
                                remotePath = remoteAttachmentPath
                            )
                            remoteAttachmentPath = ""
                            showAttachmentInput = false
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("prompt_insert_path_button")
                    ) {
                        Text("Insert")
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { showAttachmentInput = !showAttachmentInput },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("prompt_attach_path_toggle")
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Insert Remote Path", fontSize = 12.sp)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = appendEnterOnSend,
                        onCheckedChange = { appendEnterOnSend = it }
                    )
                    Text(
                        text = "Submit (Enter)",
                        fontSize = 12.sp,
                        color = Color(0xFFCBD5E1)
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (promptText.isNotBlank()) {
                            PromptComposerFormatter.recordPromptInHistory(promptText)
                            val payload = PromptComposerFormatter.formatBracketedPastePayload(
                                rawPrompt = promptText,
                                appendSubmitCr = appendEnterOnSend
                            )
                            onSendBracketedPayload(payload)
                            onDismiss()
                        }
                    },
                    enabled = promptText.isNotBlank(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("prompt_composer_send_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send Prompt",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send Bracketed Paste")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
