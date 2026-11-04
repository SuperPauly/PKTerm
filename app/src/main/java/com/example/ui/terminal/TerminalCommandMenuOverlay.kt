package com.example.ui.terminal

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.core.content.ContextCompat
import com.example.data.db.AppDatabase
import com.example.kitty.Osc7501State
import com.example.kitty.Osc9ProgressMode
import com.example.kitty.OscSessionSnapshot
import com.example.kitty.TerminalOscState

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
    initialTab: Int = 0,
    oscSnapshot: OscSessionSnapshot = OscSessionSnapshot(),
    onJumpToMark: (Int) -> Unit = {},
    onExecuteOsc88Resume: () -> Unit = {},
    onClearOsc88Resume: () -> Unit = {},
    onSimulateOscSequence: (String) -> Unit = {},
    onSendText: (String) -> Unit,
    onSendRawBytes: (ByteArray) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val db = remember { AppDatabase.getDatabase(context) }
    val savedMacros by db.macroDao().getAllMacros().collectAsState(initial = emptyList())

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var searchQuery by remember { mutableStateOf("") }
    var multiLineDraft by remember { mutableStateOf("") }
    var useBracketedPaste by remember(bracketedPasteActive) { mutableStateOf(bracketedPasteActive) }
    var appendCompletionAlert by remember { mutableStateOf(false) }
    var executeImmediatelyOnSend by remember { mutableStateOf(true) }
    var voiceStatusMessage by remember { mutableStateOf<String?>(null) }

    val coroutineScope = rememberCoroutineScope()
    val isListening by TerminalSpeechManager.isListening.collectAsState()
    val isSpeaking by TerminalSpeechManager.isSpeaking.collectAsState()

    LaunchedEffect(Unit) {
        TerminalSpeechManager.init(context)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            voiceStatusMessage = "Listening & streaming on-device speech..."
            TerminalSpeechManager.startStreamingDictation(
                scope = coroutineScope,
                onPartialDelta = { delta ->
                    multiLineDraft += delta
                    voiceStatusMessage = "Streaming speech (Asr4All Int8)..."
                },
                onError = { err ->
                    voiceStatusMessage = "STT Error: ${err.message}"
                }
            )
        } else {
            voiceStatusMessage = "Microphone permission required for voice dictation."
        }
    }

    Dialog(
        onDismissRequest = {
            TerminalSpeechManager.stopDictation()
            TerminalSpeechManager.stopSpeaking()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp)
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
                        text = { Text("Paste & Voice", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("cmd_menu_tab_paste")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Text(
                                "Snippets (${DEFAULT_COMMAND_PALETTE_SNIPPETS.size + savedMacros.size})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.testTag("cmd_menu_tab_snippets")
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Tmux", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("cmd_menu_tab_tmux")
                    )
                    Tab(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        text = { Text("Status & OSC", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("cmd_menu_tab_osc")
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
                            placeholder = {
                                Text(
                                    "Type, paste, or tap Voice Dictation below...\nNewlines stay in this composer until you tap Send."
                                )
                            },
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

                        // Voice Dictation + TTS Audio + Clipboard Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (isListening) {
                                        TerminalSpeechManager.stopDictation()
                                        voiceStatusMessage = "Dictation stopped."
                                    } else {
                                        val hasPerm = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasPerm) {
                                            voiceStatusMessage = "Listening & streaming on-device speech..."
                                            TerminalSpeechManager.startStreamingDictation(
                                                scope = coroutineScope,
                                                onPartialDelta = { delta ->
                                                    multiLineDraft += delta
                                                    voiceStatusMessage = "Streaming speech (Asr4All Int8)..."
                                                },
                                                onError = { err ->
                                                    voiceStatusMessage = "STT Error: ${err.message}"
                                                }
                                            )
                                        } else {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("voice_dictation_button"),
                                border = if (isListening) {
                                    androidx.compose.foundation.BorderStroke(
                                        1.5.dp,
                                        Color(0xFFEF4444)
                                    )
                                } else {
                                    null
                                }
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                                    contentDescription = null,
                                    tint = if (isListening) Color(0xFFEF4444) else Color(0xFF38BDF8),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isListening) "Stop Mic" else "Dictate",
                                    fontSize = 11.sp,
                                    color = if (isListening) Color(0xFFEF4444) else Color.Unspecified
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    if (isSpeaking) {
                                        TerminalSpeechManager.stopSpeaking()
                                        voiceStatusMessage = "Audio stopped."
                                    } else {
                                        if (multiLineDraft.isBlank()) {
                                            voiceStatusMessage = "Draft is empty to speak."
                                        } else {
                                            voiceStatusMessage = "Streaming TTS audio (Phonon Int8)..."
                                            TerminalSpeechManager.speakStreamingText(
                                                text = multiLineDraft,
                                                scope = coroutineScope,
                                                onFinish = { voiceStatusMessage = "Finished TTS playback." },
                                                onError = { err -> voiceStatusMessage = "TTS Error: ${err.message}" }
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("tts_stream_button"),
                                border = if (isSpeaking) {
                                    androidx.compose.foundation.BorderStroke(
                                        1.5.dp,
                                        Color(0xFF38BDF8)
                                    )
                                } else {
                                    null
                                }
                            ) {
                                Icon(
                                    imageVector = if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = null,
                                    tint = if (isSpeaking) Color(0xFF38BDF8) else Color(0xFFA78BFA),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isSpeaking) "Stop TTS" else "Speak",
                                    fontSize = 11.sp,
                                    color = if (isSpeaking) Color(0xFF38BDF8) else Color.Unspecified
                                )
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
                                Icon(
                                    Icons.Default.ContentPaste,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Clipboard", fontSize = 11.sp)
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
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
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
                            val macroCmd = macro.parseSteps().joinToString(
                                " && "
                            ) { it.payload }.ifBlank { macro.shortcutLabel }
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
                                    val macroCmd = macro.parseSteps().joinToString(
                                        " && "
                                    ) { it.payload }.ifBlank { macro.shortcutLabel }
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
                            lineHeight = 14.sp,
                            color = Color(0xFF94A3B8)
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        Button(
                            onClick = {
                                onSendText("tmux new-session -A -s main\r")
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 12.dp,
                                vertical = 10.dp
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("tmux_attach_main_button")
                        ) {
                            Icon(Icons.Default.GridView, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Attach or Create 'main' Session (tmux new -A -s main)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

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
                            Triple(
                                "Reload Terminfo",
                                com.example.data.ssh.SshService.buildXtermKittyTerminfoBootstrapCommand() + "\r",
                                "Install xterm-kitty terminfo"
                            )
                        )

                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    onSendRawBytes(item.second.toByteArray(Charsets.UTF_8))
                                                    onDismiss()
                                                }
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = item.first,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    lineHeight = 15.sp,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                    color = Color.White
                                                )
                                                Text(
                                                    text = item.third,
                                                    fontSize = 10.sp,
                                                    lineHeight = 13.sp,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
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

                    3 -> {
                        OscStatusInspectorSection(
                            oscSnapshot = oscSnapshot,
                            onJumpToMark = { row ->
                                onJumpToMark(row)
                                onDismiss()
                            },
                            onExecuteOsc88Resume = {
                                onExecuteOsc88Resume()
                                onDismiss()
                            },
                            onClearOsc88Resume = onClearOsc88Resume,
                            onSimulateOscSequence = onSimulateOscSequence
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OscStatusInspectorSection(
    oscSnapshot: OscSessionSnapshot,
    onJumpToMark: (Int) -> Unit,
    onExecuteOsc88Resume: () -> Unit,
    onClearOsc88Resume: () -> Unit,
    onSimulateOscSequence: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .testTag("osc_status_inspector_list"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Program Status (OSC 7501)
        item {
            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Program Status (OSC 7501)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            color = Color(0xFF38BDF8)
                        )
                        if (oscSnapshot.tasks7501.isNotEmpty()) {
                            Text(
                                text = "Clear",
                                fontSize = 11.sp,
                                color = Color(0xFFF87171),
                                modifier = Modifier
                                    .clickable { onSimulateOscSequence("\u001b]7501;state=clear\u0007") }
                                    .testTag("osc7501_clear_button")
                            )
                        }
                    }
                    if (oscSnapshot.tasks7501.isEmpty()) {
                        Text(
                            text = "No active OSC 7501 tasks reported by CLI agents or build tools.",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        oscSnapshot.tasks7501.values.forEach { task ->
                            val stateColor = when (task.state) {
                                Osc7501State.BLOCKED -> Color(0xFFF59E0B)
                                Osc7501State.ERROR -> Color(0xFFEF4444)
                                Osc7501State.WORKING -> Color(0xFF38BDF8)
                                Osc7501State.DONE -> Color(0xFF10B981)
                                Osc7501State.IDLE -> Color(0xFF94A3B8)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${task.app ?: task.id} • ${task.state.wireName.uppercase()}${task.kind?.let { " ($it)" } ?: ""}",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    color = stateColor
                                )
                                if (task.progress != null) {
                                    Text(
                                        text = "${task.progress}%",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = Color.White
                                    )
                                }
                            }
                            if (!task.title.isNullOrBlank() || !task.message.isNullOrBlank()) {
                                Text(
                                    text = listOfNotNull(task.title, task.message).joinToString(" — "),
                                    fontSize = 11.sp,
                                    color = Color(0xFFCBD5E1)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. iTerm2 Status Bar (OSC 21337) & Progress (OSC 9;4)
        item {
            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "iTerm2 Status (OSC 21337) & Progress (OSC 9;4)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = Color(0xFFA855F7)
                    )
                    val st = oscSnapshot.status21337
                    val prog = oscSnapshot.progress9
                    if (!st.isActive && prog.mode == Osc9ProgressMode.HIDDEN) {
                        Text(
                            text = "No active OSC 21337 status bar or OSC 9;4 progress bar.",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        if (st.isActive) {
                            Text(
                                text = "Status: ${st.status ?: "—"} ${st.detail?.let { "• $it" } ?: ""}",
                                fontSize = 11.5.sp,
                                color = Color.White
                            )
                        }
                        if (prog.mode != Osc9ProgressMode.HIDDEN) {
                            Text(
                                text = "Progress Mode: ${prog.mode.name} (${prog.progress}%)",
                                fontSize = 11.sp,
                                color = Color(0xFF38BDF8)
                            )
                        }
                    }
                }
            }
        }

        // 3. UAPI Hierarchical Context Stack (OSC 3008 / systemd)
        item {
            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "Hierarchical Context Stack (OSC 3008 / systemd)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = Color(0xFF10B981)
                    )
                    if (oscSnapshot.contextStack3008.isEmpty()) {
                        Text(
                            text = "No active OSC 3008 contexts on stack.",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        oscSnapshot.contextStack3008.forEachIndexed { idx, ctx ->
                            val who = listOfNotNull(ctx.user, ctx.hostname).joinToString("@")
                            Text(
                                text = "${"  ".repeat(
                                    idx
                                )}↳ [${ctx.type}] ${who.ifEmpty { ctx.id }} ${ctx.cwd ?: ""} ${ctx.comm?.let { "($it)" } ?: ""}".trim(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = Color.White
                            )
                        }
                    }
                    oscSnapshot.lastClosedContext3008?.let { closed ->
                        Text(
                            text = "Last closed: [${closed.type}] ${closed.id}${closed.exitCode?.let { " (exit $it)" } ?: ""}",
                            fontSize = 10.5.sp,
                            color = Color(0xFF94A3B8)
                        )
                    }
                }
            }
        }

        // 4. Terminal Resume Protocol (OSC 88)
        item {
            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "Terminal Resume Protocol (OSC 88)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = Color(0xFFF59E0B)
                    )
                    val spec = oscSnapshot.resumeSpec88
                    if (spec == null || spec.isExpired()) {
                        Text(
                            text = "No OSC 88 resume command currently armed.",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        Text(
                            text = "${spec.label ?: "Armed Resume"}: ${spec.command}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = Color.White
                        )
                        if (!spec.cwd.isNullOrBlank()) {
                            Text(
                                text = "cwd: ${spec.cwd}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                color = Color(0xFF94A3B8)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onExecuteOsc88Resume,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                modifier = Modifier.testTag("osc88_inspector_run_button")
                            ) {
                                Text("Run Armed Command", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = onClearOsc88Resume,
                                modifier = Modifier.testTag("osc88_inspector_clear_button")
                            ) {
                                Text("Disarm", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // 5. Semantic Prompts (OSC 133) & iTerm2 UserVars / Marks (OSC 1337)
        item {
            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "Semantic Prompts (OSC 133) & iTerm2 (OSC 1337)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = Color(0xFF38BDF8)
                    )
                    val p133 = oscSnapshot.prompt133
                    Text(
                        text = "Prompt Phase: ${p133.phase.name} • Last Exit: ${p133.lastExitCode?.toString() ?: "—"}${p133.lastDurationMs?.let { " (${it}ms)" } ?: ""}",
                        fontSize = 11.sp,
                        color = Color.White
                    )
                    if (!oscSnapshot.resolvedBadge1337.isNullOrBlank()) {
                        Text(
                            text = "Badge (OSC 1337): ${oscSnapshot.resolvedBadge1337}",
                            fontSize = 11.sp,
                            color = Color(0xFFA855F7)
                        )
                    }
                    if (oscSnapshot.userVars1337.isNotEmpty()) {
                        Text(
                            text = "UserVars: " + oscSnapshot.userVars1337.entries.joinToString(", ") { "${it.key}=${it.value}" },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                    if (oscSnapshot.marks.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Scrollback Marks (Tap to Jump):",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            oscSnapshot.marks.takeLast(8).forEach { mark ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onJumpToMark(mark.absRow) },
                                    label = {
                                        Text(
                                            text = "${mark.label} (row ${mark.absRow}${mark.exitCode?.let { ", exit $it" } ?: ""})",
                                            fontSize = 10.sp
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5b. Blocked Remote Commands (ConEmu OSC 9;7 Security Audit)
        item {
            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "Blocked Commands (OSC 9;7 — Always Blocked)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = Color(0xFFEF4444)
                    )
                    if (oscSnapshot.blockedCommands9_7.isEmpty()) {
                        Text(
                            text = "No remote OSC 9;7 process execution attempts recorded.",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        oscSnapshot.blockedCommands9_7.takeLast(5).forEach { blocked ->
                            Text(
                                text = "Blocked: ${blocked.command}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = Color(0xFFFCA5A5)
                            )
                        }
                    }
                }
            }
        }

        // 6. 1-Tap Live OSC Protocol Simulators for testing
        item {
            Surface(
                color = Color(0xFF1E293B),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "Test / Emit OSC Sequences Locally",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = Color(0xFF94A3B8)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                val msgB64 = TerminalOscState.encodeBase64("Allow file edit in src/main.rs?")
                                onSimulateOscSequence(
                                    "\u001b]7501;state=blocked:id=agent:kind=permission:app=Claude:msg=$msgB64\u0007"
                                )
                            },
                            label = { Text("OSC 7501 Blocked", fontSize = 10.sp) },
                            modifier = Modifier.testTag("sim_osc7501_blocked_chip")
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                onSimulateOscSequence(
                                    "\u001b]21337;status=Building release APK;indicator=#22C55E;detail=step 4/5\u0007"
                                )
                            },
                            label = { Text("OSC 21337 Status", fontSize = 10.sp) },
                            modifier = Modifier.testTag("sim_osc21337_chip")
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                onSimulateOscSequence(
                                    "\u001b]3008;start=ctx1;type=container;user=root;hostname=prod-db;cwd=/var/lib/pgsql\u0007"
                                )
                            },
                            label = { Text("OSC 3008 Context", fontSize = 10.sp) },
                            modifier = Modifier.testTag("sim_osc3008_chip")
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                val cmdB64 = TerminalOscState.encodeBase64("tmux attach -t main")
                                val lblB64 = TerminalOscState.encodeBase64("Reattach Tmux")
                                onSimulateOscSequence("\u001b]88;arm;id=tmux;cmd=$cmdB64;label=$lblB64;ttl=3600\u0007")
                            },
                            label = { Text("OSC 88 Arm", fontSize = 10.sp) },
                            modifier = Modifier.testTag("sim_osc88_arm_chip")
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                onSimulateOscSequence("\u001b]9;4;1;68\u0007")
                            },
                            label = { Text("OSC 9;4 Progress 68%", fontSize = 10.sp) },
                            modifier = Modifier.testTag("sim_osc9_progress_chip")
                        )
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
                    Icon(
                        Icons.Default.Code,
                        contentDescription = "Edit in Composer",
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onRun) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Run Snippet",
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
