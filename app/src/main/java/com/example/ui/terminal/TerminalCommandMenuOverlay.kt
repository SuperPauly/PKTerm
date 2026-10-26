package com.example.ui.terminal

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.AppDatabase
import com.example.data.model.MacroEntity

data class BuiltInCommandSnippet(
    val id: String,
    val title: String,
    val category: String,
    val command: String,
    val description: String
)

val DEFAULT_COMMAND_PALETTE_SNIPPETS = listOf(
    BuiltInCommandSnippet(
        id = "tmux_attach_or_create",
        title = "Tmux: Attach or Create Persistent Session",
        category = "Tmux & Persistence",
        command = "tmux new-session -A -s main",
        description = "Keeps AI agents & builds running even if network drops"
    ),
    BuiltInCommandSnippet(
        id = "ai_claude_code",
        title = "Claude Code ( inside tmux + completion alert )",
        category = "AI Agents",
        command = "claude",
        description = "Launch Claude Code CLI agent in active workspace"
    ),
    BuiltInCommandSnippet(
        id = "ai_aider",
        title = "Aider AI Pair Programmer",
        category = "AI Agents",
        command = "aider",
        description = "Start Aider terminal AI coding session"
    ),
    BuiltInCommandSnippet(
        id = "notify_when_done",
        title = "Append Mobile Alert on Completion (OSC 9)",
        category = "Notifications",
        command = "; printf '\\033]9;Command finished (exit %d)\\007' \$?",
        description = "Triggers Android Pop-up + Sound + Vibration when a long job finishes"
    ),
    BuiltInCommandSnippet(
        id = "journalctl_follow",
        title = "Systemd Journal Live Pager (journalctl -xe)",
        category = "Observability",
        command = "SYSTEMD_COLORS=1 journalctl -xe",
        description = "Colorized systemd journal with touch scroll & paging"
    ),
    BuiltInCommandSnippet(
        id = "batcat_paging",
        title = "Batcat Syntax-Highlighted Pager",
        category = "Observability",
        command = "batcat --paging=always --color=always ",
        description = "View files with syntax highlighting and line numbers"
    ),
    BuiltInCommandSnippet(
        id = "fix_kitty_terminfo",
        title = "Install xterm-kitty Terminfo into ~/.terminfo",
        category = "Tmux & Persistence",
        command = com.example.data.ssh.SshService.buildXtermKittyTerminfoBootstrapCommand(),
        description = "Fixes 'missing or unsuitable terminal: xterm-kitty' on remote hosts"
    ),
    BuiltInCommandSnippet(
        id = "git_status_diff",
        title = "Git Status & Compact Diff Stat",
        category = "Git",
        command = "git status -sb && git diff --stat",
        description = "Inspect modified files created by AI agents"
    )
)

/**
 * Command Menu Overlay (`Ctrl+P` by default) designed for mobile SSH & AI agent workflows:
 * - Tab 0: **Paste Mode & Voice Input** (Draft multi-line prompts or dictate via Android SpeechRecognizer without premature Enter execution, with optional OSC 9 completion alert).
 * - Tab 1: **Quick Snippets & Macros** (Searchable 1-tap shell snippets, AI agent launchers, `journalctl`/`batcat` helpers, and saved Room macros).
 * - Tab 2: **Tmux Session & Window Controls** (1-tap `tmux new -A -s main`, split panes, switch windows, zoom pane, scroll/copy mode, and detach).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TerminalCommandMenuOverlay(
    shortcutLabel: String = "Ctrl+P",
    bracketedPasteActive: Boolean = false,
    onSendText: (String) -> Unit,
    onSendRawBytes: (ByteArray) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val db = remember { AppDatabase.getDatabase(context) }
    val savedMacros by db.macroDao().getAllMacros().collectAsState(initial = emptyList())

    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var multiLineDraft by remember { mutableStateOf("") }
    var useBracketedPaste by remember(bracketedPasteActive) { mutableStateOf(bracketedPasteActive) }
    var appendCompletionAlert by remember { mutableStateOf(false) }
    var executeImmediatelyOnSend by remember { mutableStateOf(true) }
    var voiceStatusMessage by remember { mutableStateOf<String?>(null) }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spokenText = matches?.firstOrNull()?.trim().orEmpty()
            if (spokenText.isNotEmpty()) {
                multiLineDraft = if (multiLineDraft.isBlank()) {
                    spokenText
                } else {
                    "$multiLineDraft $spokenText"
                }
                voiceStatusMessage = "✓ Dictated: \"$spokenText\""
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 640.dp)
                .border(1.dp, Color(0xFF334155), RoundedCornerShape(16.dp))
                .testTag("terminal_command_menu_overlay"),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0F172A),
            contentColor = Color(0xFFF8FAFC)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Terminal,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Command Palette & AI Agent Hub",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = Color.White
                            )
                            Text(
                                text = "Shortcut: $shortcutLabel • Paste Mode • Snippets • Tmux",
                                fontSize = 11.sp,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_command_menu_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close Command Menu", tint = Color(0xFF94A3B8))
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color(0xFF1E293B),
                    contentColor = Color(0xFF38BDF8),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Paste & Voice", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("cmd_menu_tab_paste")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Snippets (${DEFAULT_COMMAND_PALETTE_SNIPPETS.size + savedMacros.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("cmd_menu_tab_snippets")
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Tmux Controls", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("cmd_menu_tab_tmux")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                when (selectedTab) {
                    0 -> {
                        // TAB 0: PASTE MODE MULTI-LINE COMPOSER & VOICE INPUT
                        Text(
                            text = "Compose multi-line prompts for AI agents (Claude Code, Aider, Codex) or complex shell pipelines without accidental Enter execution.",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedTextField(
                            value = multiLineDraft,
                            onValueChange = { multiLineDraft = it },
                            label = { Text("Multi-Line Prompt / Command Buffer") },
                            placeholder = { Text("Type, paste, or tap Voice Dictation below...\nNewlines stay in this composer until you tap Send.") },
                            minLines = 4,
                            maxLines = 8,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("paste_mode_composer_input")
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Voice Dictation + Clipboard Paste Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak prompt or terminal command...")
                                        }
                                        speechLauncher.launch(intent)
                                    }.onFailure {
                                        voiceStatusMessage = "Voice recognition is not available on this device."
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("voice_dictation_button")
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Voice Dictation", fontSize = 12.sp)
                            }

                            OutlinedButton(
                                onClick = {
                                    val clip = clipboardManager.getText()?.text.orEmpty()
                                    if (clip.isNotEmpty()) {
                                        multiLineDraft = if (multiLineDraft.isEmpty()) clip else "$multiLineDraft\n$clip"
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("paste_from_clipboard_button")
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Insert Clipboard", fontSize = 12.sp)
                            }
                        }

                        voiceStatusMessage?.let { msg ->
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = msg, fontSize = 11.sp, color = Color(0xFF38BDF8))
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Options chips
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = useBracketedPaste,
                                onClick = { useBracketedPaste = !useBracketedPaste },
                                label = { Text("Bracketed Paste (\\e[200~)", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = executeImmediatelyOnSend,
                                onClick = { executeImmediatelyOnSend = !executeImmediatelyOnSend },
                                label = { Text("Send Enter (\\r) at End", fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = appendCompletionAlert,
                                onClick = { appendCompletionAlert = !appendCompletionAlert },
                                label = { Text("Alert When Finished (OSC 9)", fontSize = 11.sp) }
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Button(
                            onClick = {
                                if (multiLineDraft.isNotEmpty()) {
                                    val basePayload = if (appendCompletionAlert) {
                                        "${multiLineDraft.trimEnd()}; printf '\\033]9;Task Complete (exit %d)\\007' \$?"
                                    } else {
                                        multiLineDraft
                                    }
                                    if (useBracketedPaste) {
                                        val wrapped = buildString {
                                            append("\u001b[200~")
                                            append(basePayload)
                                            append("\u001b[201~")
                                            if (executeImmediatelyOnSend) append("\r")
                                        }
                                        onSendRawBytes(wrapped.toByteArray(Charsets.UTF_8))
                                    } else {
                                        val suffix = if (executeImmediatelyOnSend) "\r" else ""
                                        onSendText(basePayload + suffix)
                                    }
                                    onDismiss()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            modifier = Modifier.fillMaxWidth().testTag("send_paste_composer_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Send to Terminal", fontWeight = FontWeight.Bold)
                        }
                    }

                    1 -> {
                        // TAB 1: QUICK SNIPPETS, AI AGENTS & SAVED MACROS
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Filter commands, AI agents, tmux, journalctl...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("command_menu_search_input")
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        val filteredBuiltIns = DEFAULT_COMMAND_PALETTE_SNIPPETS.filter {
                            searchQuery.isBlank() ||
                                it.title.contains(searchQuery, ignoreCase = true) ||
                                it.command.contains(searchQuery, ignoreCase = true) ||
                                it.category.contains(searchQuery, ignoreCase = true)
                        }

                        val filteredMacros = savedMacros.filter { macro ->
                            val macroCmd = macro.parseSteps().joinToString(" && ") { it.payload }.ifBlank { macro.shortcutLabel }
                            searchQuery.isBlank() ||
                                macro.name.contains(searchQuery, ignoreCase = true) ||
                                macroCmd.contains(searchQuery, ignoreCase = true)
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (filteredMacros.isNotEmpty()) {
                                item {
                                    Text(
                                        text = "SAVED USER MACROS",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF38BDF8)
                                    )
                                }
                                items(filteredMacros, key = { "macro_${it.id}" }) { macro ->
                                    val macroCmd = macro.parseSteps().joinToString(" && ") { it.payload }.ifBlank { macro.shortcutLabel }
                                    SnippetRowCard(
                                        title = macro.name,
                                        category = "Saved Macro",
                                        command = macroCmd,
                                        description = "Custom saved macro (${macro.shortcutLabel})",
                                        onRun = {
                                            onSendText(macroCmd.trimEnd('\r', '\n') + "\r")
                                            onDismiss()
                                        },
                                        onEditInComposer = {
                                            multiLineDraft = macroCmd
                                            selectedTab = 0
                                        }
                                    )
                                }
                            }

                            item {
                                Text(
                                    text = "BUILT-IN AI AGENT & OBSERVABILITY SNIPPETS",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF38BDF8)
                                )
                            }

                            items(filteredBuiltIns, key = { it.id }) { snippet ->
                                SnippetRowCard(
                                    title = snippet.title,
                                    category = snippet.category,
                                    command = snippet.command,
                                    description = snippet.description,
                                    onRun = {
                                        onSendText(snippet.command.trimEnd('\r', '\n') + "\r")
                                        onDismiss()
                                    },
                                    onEditInComposer = {
                                        multiLineDraft = snippet.command
                                        selectedTab = 0
                                    }
                                )
                            }
                        }
                    }

                    2 -> {
                        // TAB 2: TMUX SESSION MANAGER & WINDOW CONTROLS
                        Text(
                            text = "Control remote tmux sessions and panes with 1 tap (no awkward Ctrl+B chord typing required).",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Button(
                            onClick = {
                                onSendText("tmux new-session -A -s main\r")
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            modifier = Modifier.fillMaxWidth().testTag("tmux_attach_main_button")
                        ) {
                            Icon(Icons.Default.GridView, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Attach or Create 'main' Session (tmux new -A -s main)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        val tmuxControls = listOf(
                            Triple("Split Right (%)", "\u0002%", "Vertical divider"),
                            Triple("Split Down (\")", "\u0002\"", "Horizontal divider"),
                            Triple("New Window (c)", "\u0002c", "Create tmux tab"),
                            Triple("Next Window (n)", "\u0002n", "Cycle right"),
                            Triple("Prev Window (p)", "\u0002p", "Cycle left"),
                            Triple("Zoom Pane (z)", "\u0002z", "Toggle fullscreen pane"),
                            Triple("Scroll / Copy ([)", "\u0002[", "Enter copy/scroll mode"),
                            Triple("Detach (d)", "\u0002d", "Keep running in background"),
                            Triple("List Sessions (s)", "\u0002s", "Interactive session tree"),
                            Triple("Reload Terminfo", com.example.data.ssh.SshService.buildXtermKittyTerminfoBootstrapCommand() + "\r", "Install xterm-kitty terminfo")
                        )

                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(tmuxControls.chunked(2)) { rowPair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    for (item in rowPair) {
                                        Surface(
                                            color = Color(0xFF1E293B),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    onSendRawBytes(item.second.toByteArray(Charsets.UTF_8))
                                                    onDismiss()
                                                }
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Text(
                                                    text = item.first,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    color = Color.White
                                                )
                                                Text(
                                                    text = item.third,
                                                    fontSize = 10.sp,
                                                    color = Color(0xFF94A3B8)
                                                )
                                            }
                                        }
                                    }
                                    if (rowPair.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SnippetRowCard(
    title: String,
    category: String,
    command: String,
    description: String,
    onRun: () -> Unit,
    onEditInComposer: () -> Unit
) {
    Surface(
        color = Color(0xFF1E293B),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onRun() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = Color(0xFF0284C7).copy(alpha = 0.25f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = category,
                            fontSize = 9.sp,
                            color = Color(0xFF38BDF8),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = description,
                    fontSize = 11.sp,
                    color = Color(0xFF94A3B8)
                )
                Text(
                    text = command.lines().firstOrNull()?.take(60) ?: command,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = Color(0xFF64748B)
                )
            }
            Row {
                IconButton(onClick = onEditInComposer) {
                    Icon(Icons.Default.Code, contentDescription = "Edit in Composer", tint = Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onRun) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Run Snippet", tint = Color(0xFF10B981), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
