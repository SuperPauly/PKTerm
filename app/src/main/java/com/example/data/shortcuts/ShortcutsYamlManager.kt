package com.example.data.shortcuts

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.compose.ui.input.key.Key
import androidx.core.util.writeText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

/**
 * Defines the payload execution type for an entry in `shortcuts.yml`.
 */
enum class ShortcutPayloadType(val yamlValue: String, val displayLabel: String) {
    ACTION("action", "In-App Action"),
    ANSI("ansi", "ANSI / Keyboard Sequence"),
    SNIPPET("snippet", "Text / Prompt / Code Snippet");

    companion object {
        fun fromYaml(value: String): ShortcutPayloadType = entries.firstOrNull { it.yamlValue.equals(value.trim(), ignoreCase = true) }
            ?: SNIPPET
    }
}

/**
 * The two mutually exclusive command scopes in the Command Palette:
 * 1. IN_APP: Runs an in-app action inside VT-Neo.
 * 2. IN_SERVER: Runs an ANSI keycode, tmux sequence, shell command, prompt, or snippet in the server/terminal.
 */
enum class PaletteCategory(val yamlValue: String, val tabTitle: String) {
    IN_APP("in_app", "In App"),
    IN_SERVER("in_server", "In Server");

    companion object {
        fun fromYaml(value: String, fallbackType: ShortcutPayloadType = ShortcutPayloadType.SNIPPET): PaletteCategory {
            val normalized = value.trim().lowercase()
            return when {
                normalized == "in_app" || normalized == "app" || normalized == "action" -> IN_APP
                normalized == "in_server" || normalized == "server" || normalized == "tmux" || normalized == "snippets" -> IN_SERVER
                else -> if (fallbackType == ShortcutPayloadType.ACTION) IN_APP else IN_SERVER
            }
        }
    }
}

/**
 * Touch gesture options for launching the global Command Palette.
 */
enum class TouchGestureTrigger(val id: String, val label: String, val description: String) {
    TWO_FINGER_SWIPE_DOWN(
        id = "two_finger_swipe_down",
        label = "2-Finger Swipe Down",
        description = "Swipe down with two fingers anywhere on screen"
    ),
    THREE_FINGER_TAP(
        id = "three_finger_tap",
        label = "3-Finger Tap",
        description = "Tap with three fingers simultaneously anywhere in the app"
    ),
    LONG_PRESS_TOP_BAR(
        id = "long_press_top_bar",
        label = "Double-Tap Top Header",
        description = "Double-tap the top bar or floating pill area"
    );

    companion object {
        fun fromId(id: String?): TouchGestureTrigger = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
            ?: TWO_FINGER_SWIPE_DOWN
    }
}

/**
 * User-configurable ways to launch the Global Command Palette across the app.
 */
data class CommandPaletteTriggerConfig(
    val keyboardShortcutEnabled: Boolean = true,
    val requiresCtrl: Boolean = true,
    val requiresAlt: Boolean = false,
    val requiresShift: Boolean = false,
    val shortcutKey: String = "P",
    val touchGestureEnabled: Boolean = true,
    val touchGestureType: TouchGestureTrigger = TouchGestureTrigger.TWO_FINGER_SWIPE_DOWN,
    val floatingButtonEnabled: Boolean = false,
    val topBarButtonEnabled: Boolean = false,
    val keybarButtonEnabled: Boolean = true
) {
    fun formatKeyboardShortcutBadge(): String {
        val parts = mutableListOf<String>()
        if (requiresCtrl) parts.add("Ctrl")
        if (requiresAlt) parts.add("Alt")
        if (requiresShift) parts.add("Shift")
        val keyLabel = shortcutKey.trim().uppercase().ifEmpty { "P" }
        parts.add(keyLabel)
        return parts.joinToString("+")
    }
}

/**
 * Reference entry in `shortcuts.yml` describing an ANSI keycode or escape sequence that can be invoked.
 */
data class AnsiKeycodeEntry(
    val codeId: String,
    val label: String,
    val escapedSequence: String,
    val rawBytes: ByteArray,
    val category: String,
    val description: String
)

/**
 * Built-in In-App Action identifiers that can be assigned in `shortcuts.yml` (`type: action`).
 */
enum class InAppActionId(
    val actionId: String,
    val title: String,
    val description: String,
    val terminalOnly: Boolean = false
) {
    NEW_TERMINAL("ACTION_NEW_TERMINAL", "New Local Terminal", "Launch a new local shell session tab", false),
    OPEN_SETTINGS(
        "ACTION_OPEN_SETTINGS",
        "Open Settings",
        "Configure themes, fonts, command palette & security",
        false
    ),
    OPEN_EDITOR(
        "ACTION_OPEN_EDITOR",
        "Open Fed Code Editor",
        "Open built-in syntax-highlighted code & YAML editor",
        false
    ),
    OPEN_SHORTCUTS(
        "ACTION_OPEN_SHORTCUTS",
        "Open Shortcut & YAML Manager",
        "Create shortcuts, inspect ANSI codes & import/export shortcuts.yml",
        false
    ),
    OPEN_SFTP("ACTION_OPEN_SFTP", "Open SFTP File Explorer", "Browse, upload, and download remote files", false),
    OPEN_SAVED_SESSIONS(
        "ACTION_OPEN_SAVED_SESSIONS",
        "Open Saved SSH Sessions",
        "Connect to or manage saved SSH servers",
        false
    ),
    OPEN_KEYS(
        "ACTION_OPEN_KEYS",
        "Open SSH Keystore & Hosts",
        "Manage Android Keystore SSH keys and known hosts",
        false
    ),
    OPEN_ORCHESTRATOR(
        "ACTION_OPEN_ORCHESTRATOR",
        "Open ADE Tree Orchestrator",
        "View multi-session ADE Tree & active agent topology",
        false
    ),
    OPEN_AGENTS("ACTION_OPEN_AGENTS", "Open ADE Agents", "Monitor and respond to autonomous CLI coding agents", false),
    OPEN_APP_MENU("ACTION_OPEN_APP_MENU", "Open VT-Neo Hub Menu", "Navigate to the main VT-Neo overview hub", false),
    SPLIT_TERMINAL(
        "ACTION_SPLIT_TERMINAL",
        "Toggle Native Split Pane",
        "Split terminal viewport horizontally or vertically",
        true
    ),
    SEARCH_SCROLLBACK(
        "ACTION_SEARCH_SCROLLBACK",
        "Search Terminal Scrollback",
        "Open interactive scrollback buffer search bar",
        true
    ),
    VOICE_PROMPT_COMPOSER(
        "ACTION_VOICE_PROMPT_COMPOSER",
        "Voice & Multi-Line Prompt Composer",
        "Dictate or draft multi-line prompts with bracketed paste",
        true
    ),
    CLEAR_TERMINAL(
        "ACTION_CLEAR_TERMINAL",
        "Clear Terminal Viewport",
        "Erase visible screen and reset cursor to home",
        true
    );

    companion object {
        fun fromId(id: String): InAppActionId? = entries.firstOrNull { it.actionId.equals(id.trim(), ignoreCase = true) }
    }
}

/**
 * Represents a single searchable command, ANSI shortcut, or text/prompt/code snippet in `shortcuts.yml`.
 * Strictly either an In-App Command (`PaletteCategory.IN_APP`) or an In-Server Command (`PaletteCategory.IN_SERVER`).
 */
data class ShortcutEntry(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val category: PaletteCategory = PaletteCategory.IN_SERVER,
    val shortcut: String = "",
    val type: ShortcutPayloadType = ShortcutPayloadType.SNIPPET,
    val output: String = "",
    val autoExecute: Boolean = true,
    val pinToKeybar: Boolean = false,
    val terminalOnly: Boolean = type != ShortcutPayloadType.ACTION ||
        InAppActionId.fromId(output)?.terminalOnly == true
) {
    /**
     * Normalized scope ensuring a shortcut is strictly either In App or In Server.
     */
    val resolvedScope: PaletteCategory
        get() = if (type == ShortcutPayloadType.ACTION) PaletteCategory.IN_APP else PaletteCategory.IN_SERVER

    /**
     * Checks whether this entry matches a user's search query in the Command Palette.
     * Notice that searching matches plain-text name, description, keyboard shortcut, and output!
     */
    fun matchesSearch(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val tokens = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val searchableBlob = buildString {
            append(name.lowercase()).append(' ')
            append(description.lowercase()).append(' ')
            append(shortcut.lowercase()).append(' ')
            append(resolvedScope.tabTitle.lowercase()).append(' ')
            append(output.lowercase())
        }
        return tokens.all { token -> searchableBlob.contains(token) }
    }

    /**
     * Determines whether this entry should be visible given the current screen context.
     * In-Server commands only run when a server/terminal tab is open; In-App commands run in the app.
     */
    fun isVisibleInContext(isTerminalOpen: Boolean): Boolean {
        if (resolvedScope == PaletteCategory.IN_SERVER) return isTerminalOpen
        if (isTerminalOpen) return true
        return !terminalOnly
    }
}

/**
 * Manages the `shortcuts.yml` file, the reference catalog of ANSI keycodes, keyboard shortcut
 * matching, and Command Palette trigger preferences.
 */
object ShortcutsYamlManager {
    const val SHORTCUTS_YAML_FILENAME = "shortcuts.yml"
    private const val TRIGGER_PREFS_NAME = "vt_neo_command_palette_prefs"

    /**
     * Complete reference catalog of ANSI keycodes, control characters, CSI sequences, and Tmux chords
     * embedded in `shortcuts.yml` and selectable in the Visual Shortcut Creator.
     */
    val ansiKeycodeCatalog: List<AnsiKeycodeEntry> = listOf(
        // Tmux Multiplexer Sequences
        AnsiKeycodeEntry(
            "TMUX_SPLIT_RIGHT",
            "Tmux Split Right (Ctrl+B %)",
            "\\x02%",
            byteArrayOf(0x02, '%'.code.toByte()),
            "Tmux",
            "Create side-by-side vertical tmux pane"
        ),
        AnsiKeycodeEntry(
            "TMUX_SPLIT_DOWN",
            "Tmux Split Down (Ctrl+B \")",
            "\\x02\"",
            byteArrayOf(0x02, '"'.code.toByte()),
            "Tmux",
            "Create horizontal stacked tmux pane"
        ),
        AnsiKeycodeEntry(
            "TMUX_ZOOM_PANE",
            "Tmux Zoom Pane (Ctrl+B z)",
            "\\x02z",
            byteArrayOf(0x02, 'z'.code.toByte()),
            "Tmux",
            "Toggle fullscreen zoom on active tmux pane"
        ),
        AnsiKeycodeEntry(
            "TMUX_SWAP_PANES",
            "Tmux Rotate/Swap Pane (Ctrl+B o)",
            "\\x02o",
            byteArrayOf(0x02, 'o'.code.toByte()),
            "Tmux",
            "Move focus / swap to next tmux pane"
        ),
        AnsiKeycodeEntry(
            "TMUX_NEW_WINDOW",
            "Tmux New Window (Ctrl+B c)",
            "\\x02c",
            byteArrayOf(0x02, 'c'.code.toByte()),
            "Tmux",
            "Create a new tmux window"
        ),
        AnsiKeycodeEntry(
            "TMUX_NEXT_WINDOW",
            "Tmux Next Window (Ctrl+B n)",
            "\\x02n",
            byteArrayOf(0x02, 'n'.code.toByte()),
            "Tmux",
            "Switch to next tmux window"
        ),
        AnsiKeycodeEntry(
            "TMUX_PREV_WINDOW",
            "Tmux Previous Window (Ctrl+B p)",
            "\\x02p",
            byteArrayOf(0x02, 'p'.code.toByte()),
            "Tmux",
            "Switch to previous tmux window"
        ),
        AnsiKeycodeEntry(
            "TMUX_DETACH",
            "Tmux Detach Client (Ctrl+B d)",
            "\\x02d",
            byteArrayOf(0x02, 'd'.code.toByte()),
            "Tmux",
            "Detach from current tmux session cleanly"
        ),
        AnsiKeycodeEntry(
            "TMUX_COPY_MODE",
            "Tmux Scroll/Copy Mode (Ctrl+B [)",
            "\\x02[",
            byteArrayOf(0x02, '['.code.toByte()),
            "Tmux",
            "Enter tmux scrollback & copy mode"
        ),

        // Standard C0 Control Characters
        AnsiKeycodeEntry(
            "CTRL_A",
            "Ctrl+A (SOH / Start of Line)",
            "\\x01",
            byteArrayOf(0x01),
            "Control",
            "Move cursor to beginning of line / screen prefix"
        ),
        AnsiKeycodeEntry(
            "CTRL_B",
            "Ctrl+B (STX / Tmux Prefix)",
            "\\x02",
            byteArrayOf(0x02),
            "Control",
            "Tmux default prefix / back one character"
        ),
        AnsiKeycodeEntry(
            "CTRL_C",
            "Ctrl+C (ETX / SIGINT)",
            "\\x03",
            byteArrayOf(0x03),
            "Control",
            "Send interrupt signal to foreground process"
        ),
        AnsiKeycodeEntry(
            "CTRL_D",
            "Ctrl+D (EOT / EOF)",
            "\\x04",
            byteArrayOf(0x04),
            "Control",
            "Send End-Of-Transmission / logout shell"
        ),
        AnsiKeycodeEntry(
            "CTRL_E",
            "Ctrl+E (ENQ / End of Line)",
            "\\x05",
            byteArrayOf(0x05),
            "Control",
            "Move cursor to end of line"
        ),
        AnsiKeycodeEntry(
            "CTRL_K",
            "Ctrl+K (VT / Kill to End)",
            "\\x0b",
            byteArrayOf(0x0B),
            "Control",
            "Cut text from cursor to end of line"
        ),
        AnsiKeycodeEntry(
            "CTRL_L",
            "Ctrl+L (FF / Clear Screen)",
            "\\x0c",
            byteArrayOf(0x0C),
            "Control",
            "Clear terminal screen and redraw prompt"
        ),
        AnsiKeycodeEntry(
            "CTRL_N",
            "Ctrl+N (SO / Next History)",
            "\\x0e",
            byteArrayOf(0x0E),
            "Control",
            "Next command in shell history"
        ),
        AnsiKeycodeEntry(
            "CTRL_P",
            "Ctrl+P (DLE / Prev History)",
            "\\x10",
            byteArrayOf(0x10),
            "Control",
            "Previous command in shell history"
        ),
        AnsiKeycodeEntry(
            "CTRL_R",
            "Ctrl+R (DC2 / Reverse Search)",
            "\\x12",
            byteArrayOf(0x12),
            "Control",
            "Search command history interactively"
        ),
        AnsiKeycodeEntry(
            "CTRL_U",
            "Ctrl+U (NAK / Kill Line)",
            "\\x15",
            byteArrayOf(0x15),
            "Control",
            "Clear current input line before cursor"
        ),
        AnsiKeycodeEntry(
            "CTRL_W",
            "Ctrl+W (ETB / Delete Word)",
            "\\x17",
            byteArrayOf(0x17),
            "Control",
            "Delete word before cursor"
        ),
        AnsiKeycodeEntry(
            "CTRL_Z",
            "Ctrl+Z (SUB / SIGTSTP)",
            "\\x1a",
            byteArrayOf(0x1A),
            "Control",
            "Suspend foreground job to background"
        ),
        AnsiKeycodeEntry(
            "ANSI_ESC",
            "ESC (Escape \\x1b)",
            "\\x1b",
            byteArrayOf(0x1B),
            "Control",
            "Send raw Escape byte (0x1B)"
        ),
        AnsiKeycodeEntry("ANSI_TAB", "TAB (\\t)", "\\t", byteArrayOf(0x09), "Control", "Horizontal Tab completion key"),
        AnsiKeycodeEntry(
            "ANSI_SHIFT_TAB",
            "Shift+Tab (CSI Z / Backtab)",
            "\\x1b[Z",
            "\u001b[Z".toByteArray(Charsets.UTF_8),
            "Control",
            "Reverse tab navigation in TUIs"
        ),
        AnsiKeycodeEntry(
            "ANSI_ENTER",
            "Enter / Carriage Return (\\r)",
            "\\r",
            byteArrayOf(0x0D),
            "Control",
            "Execute line / carriage return"
        ),

        // Cursor & Navigation CSI Sequences
        AnsiKeycodeEntry(
            "ANSI_UP",
            "Arrow Up (CSI A)",
            "\\x1b[A",
            "\u001b[A".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Move cursor up"
        ),
        AnsiKeycodeEntry(
            "ANSI_DOWN",
            "Arrow Down (CSI B)",
            "\\x1b[B",
            "\u001b[B".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Move cursor down"
        ),
        AnsiKeycodeEntry(
            "ANSI_RIGHT",
            "Arrow Right (CSI C)",
            "\\x1b[C",
            "\u001b[C".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Move cursor right"
        ),
        AnsiKeycodeEntry(
            "ANSI_LEFT",
            "Arrow Left (CSI D)",
            "\\x1b[D",
            "\u001b[D".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Move cursor left"
        ),
        AnsiKeycodeEntry(
            "ANSI_HOME",
            "Home (CSI H)",
            "\\x1b[H",
            "\u001b[H".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Jump to start of line"
        ),
        AnsiKeycodeEntry(
            "ANSI_END",
            "End (CSI F)",
            "\\x1b[F",
            "\u001b[F".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Jump to end of line"
        ),
        AnsiKeycodeEntry(
            "ANSI_PGUP",
            "Page Up (CSI 5~)",
            "\\x1b[5~",
            "\u001b[5~".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Scroll page up"
        ),
        AnsiKeycodeEntry(
            "ANSI_PGDN",
            "Page Down (CSI 6~)",
            "\\x1b[6~",
            "\u001b[6~".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Scroll page down"
        ),
        AnsiKeycodeEntry(
            "ANSI_INSERT",
            "Insert (CSI 2~)",
            "\\x1b[2~",
            "\u001b[2~".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Toggle insert mode"
        ),
        AnsiKeycodeEntry(
            "ANSI_DELETE",
            "Delete (CSI 3~)",
            "\\x1b[3~",
            "\u001b[3~".toByteArray(Charsets.UTF_8),
            "Navigation",
            "Delete character under cursor"
        ),

        // Function Keys F1–F12
        AnsiKeycodeEntry(
            "ANSI_F1",
            "F1 (SS3 P)",
            "\\x1bOP",
            "\u001bOP".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F1 (Help)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F2",
            "F2 (SS3 Q)",
            "\\x1bOQ",
            "\u001bOQ".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F2 (Rename / Menu)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F3",
            "F3 (SS3 R)",
            "\\x1bOR",
            "\u001bOR".toByteArray(Charsets.UTF_8),
            "Function key F3 (View / Search)",
            "Function key F3"
        ),
        AnsiKeycodeEntry(
            "ANSI_F4",
            "F4 (SS3 S)",
            "\\x1bOS",
            "\u001bOS".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F4 (Edit)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F5",
            "F5 (CSI 15~)",
            "\\x1b[15~",
            "\u001b[15~".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F5 (Copy / Refresh)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F6",
            "F6 (CSI 17~)",
            "\\x1b[17~",
            "\u001b[17~".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F6 (Move)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F7",
            "F7 (CSI 18~)",
            "\\x1b[18~",
            "\u001b[18~".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F7 (Mkdir / Search)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F8",
            "F8 (CSI 19~)",
            "\\x1b[19~",
            "\u001b[19~".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F8 (Delete)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F9",
            "F9 (CSI 20~)",
            "\\x1b[20~",
            "\u001b[20~".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F9 (Menu Bar)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F10",
            "F10 (CSI 21~)",
            "\\x1b[21~",
            "\u001b[21~".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F10 (Quit / Exit TUI)"
        ),
        AnsiKeycodeEntry(
            "ANSI_F11",
            "F11 (CSI 23~)",
            "\\x1b[23~",
            "\u001b[23~".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F11"
        ),
        AnsiKeycodeEntry(
            "ANSI_F12",
            "F12 (CSI 24~)",
            "\\x1b[24~",
            "\u001b[24~".toByteArray(Charsets.UTF_8),
            "Function Keys",
            "Function key F12"
        )
    )

    /**
     * Default curated shortcuts covering the two mutually exclusive scopes:
     * 1. In Server Commands (`PaletteCategory.IN_SERVER`)
     * 2. In App Commands (`PaletteCategory.IN_APP`)
     */
    val defaultShortcuts: List<ShortcutEntry> = listOf(
        // In-Server Commands (ANSI sequences, shell commands, prompts & snippets)
        ShortcutEntry(
            id = "tmux_split_down",
            name = "Split Down",
            description = "Create horizontal tmux pane",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+D",
            type = ShortcutPayloadType.ANSI,
            output = "TMUX_SPLIT_DOWN",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "tmux_zoom_pane",
            name = "Zoom Pane",
            description = "Toggle fullscreen current pane",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+Z",
            type = ShortcutPayloadType.ANSI,
            output = "TMUX_ZOOM_PANE",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "tmux_attach_session",
            name = "Attach Session",
            description = "Attach or create main tmux session",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+A",
            type = ShortcutPayloadType.SNIPPET,
            output = "tmux new-session -A -s main",
            autoExecute = true,
            pinToKeybar = true,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "tmux_swap_panes",
            name = "Swap Panes",
            description = "Move focused pane left / right",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Alt+0",
            type = ShortcutPayloadType.ANSI,
            output = "TMUX_SWAP_PANES",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "tmux_new_window",
            name = "New Window",
            description = "Open another tmux window",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+N",
            type = ShortcutPayloadType.ANSI,
            output = "TMUX_NEW_WINDOW",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "tmux_copy_mode",
            name = "Tmux Scroll / Copy Mode",
            description = "Enter scrollback & selection mode inside tmux",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Alt+[",
            type = ShortcutPayloadType.ANSI,
            output = "TMUX_COPY_MODE",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "tmux_detach_client",
            name = "Detach Tmux Session",
            description = "Keep background jobs running and detach cleanly",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Alt+D",
            type = ShortcutPayloadType.ANSI,
            output = "TMUX_DETACH",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),

        // In-App Commands (Strictly execute inside the VT-Neo app UI)
        ShortcutEntry(
            id = "app_new_terminal",
            name = "New Local Terminal",
            description = "Launch a new interactive terminal session tab",
            category = PaletteCategory.IN_APP,
            shortcut = "Ctrl+T",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.NEW_TERMINAL.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_open_settings",
            name = "Open Settings",
            description = "Configure themes, fonts, command palette & security",
            category = PaletteCategory.IN_APP,
            shortcut = "Ctrl+,",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.OPEN_SETTINGS.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_open_editor",
            name = "Open Fed Code Editor",
            description = "Edit remote or local files with syntax highlighting",
            category = PaletteCategory.IN_APP,
            shortcut = "Ctrl+E",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.OPEN_EDITOR.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_open_shortcuts_yaml",
            name = "Shortcut & YAML Manager (shortcuts.yml)",
            description = "Create shortcuts, inspect ANSI codes & import/export YAML",
            category = PaletteCategory.IN_APP,
            shortcut = "Ctrl+M",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.OPEN_SHORTCUTS.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_open_sftp",
            name = "Open SFTP File Explorer",
            description = "Browse, upload, and download server files",
            category = PaletteCategory.IN_APP,
            shortcut = "Alt+F",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.OPEN_SFTP.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_open_saved_sessions",
            name = "Open Saved SSH Sessions",
            description = "Connect to or manage saved SSH servers",
            category = PaletteCategory.IN_APP,
            shortcut = "Alt+S",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.OPEN_SAVED_SESSIONS.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_open_keys",
            name = "Open SSH Keystore & Known Hosts",
            description = "Manage hardware-encrypted SSH keys and server fingerprints",
            category = PaletteCategory.IN_APP,
            shortcut = "Alt+K",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.OPEN_KEYS.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_open_orchestrator",
            name = "Open ADE Tree Menu",
            description = "Inspect multi-session ADE Tree & active agent topology",
            category = PaletteCategory.IN_APP,
            shortcut = "Alt+T",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.OPEN_ORCHESTRATOR.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_open_agents",
            name = "Open ADE Agents",
            description = "Monitor and control autonomous CLI coding agents",
            category = PaletteCategory.IN_APP,
            shortcut = "Alt+A",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.OPEN_AGENTS.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = false
        ),
        ShortcutEntry(
            id = "app_split_terminal",
            name = "Split Terminal Viewport",
            description = "Toggle native side-by-side or stacked dual terminal pane",
            category = PaletteCategory.IN_APP,
            shortcut = "Alt+V",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.SPLIT_TERMINAL.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "app_voice_prompt_composer",
            name = "Voice & Multi-Line Prompt Composer",
            description = "Dictate via on-device ASR or paste multi-line blocks safely",
            category = PaletteCategory.IN_APP,
            shortcut = "Alt+P",
            type = ShortcutPayloadType.ACTION,
            output = InAppActionId.VOICE_PROMPT_COMPOSER.actionId,
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),

        // In-Server Snippets, Prompts & CLI Commands
        ShortcutEntry(
            id = "snippet_git_status_diff",
            name = "Git Status & Compact Diff Stat",
            description = "Inspect modified files created by AI agents",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+G",
            type = ShortcutPayloadType.SNIPPET,
            output = "git status -sb && git diff --stat",
            autoExecute = true,
            pinToKeybar = true,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "snippet_journalctl_follow",
            name = "Systemd Journal Live Pager",
            description = "Colorized systemd journal with touch scroll & paging",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Alt+J",
            type = ShortcutPayloadType.SNIPPET,
            output = "SYSTEMD_COLORS=1 journalctl -xe",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "snippet_osc9_alert_suffix",
            name = "Append Mobile Alert on Completion (OSC 9)",
            description = "Paste OSC 9 completion suffix without pressing Enter",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Alt+N",
            type = ShortcutPayloadType.SNIPPET,
            output = "; printf '\\033]9;Command finished (exit %d)\\007' \$?",
            autoExecute = false,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "snippet_docker_ps_format",
            name = "Docker Containers Compact Table",
            description = "List running containers with ports and status",
            category = PaletteCategory.IN_SERVER,
            shortcut = "",
            type = ShortcutPayloadType.SNIPPET,
            output = "docker ps --format 'table {{.Names}}\\t{{.Status}}\\t{{.Ports}}'",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "agent_claude_code",
            name = "Claude Code CLI",
            description = "Launch Claude Code CLI agent in active workspace",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Alt+C",
            type = ShortcutPayloadType.SNIPPET,
            output = "claude",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "agent_opencode_tui",
            name = "OpenCode / Codex CLI Agent",
            description = "Start OpenCode interactive TUI session",
            category = PaletteCategory.IN_SERVER,
            shortcut = "Alt+O",
            type = ShortcutPayloadType.SNIPPET,
            output = "opencode",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "agent_aider_pair",
            name = "Aider AI Pair Programmer",
            description = "Start Aider terminal AI coding session",
            category = PaletteCategory.IN_SERVER,
            shortcut = "",
            type = ShortcutPayloadType.SNIPPET,
            output = "aider",
            autoExecute = true,
            pinToKeybar = false,
            terminalOnly = true
        ),
        ShortcutEntry(
            id = "agent_prompt_review_diff",
            name = "Prompt: Review Staged Git Changes",
            description = "Paste review prompt into agent input without pressing Enter",
            category = PaletteCategory.IN_SERVER,
            shortcut = "",
            type = ShortcutPayloadType.SNIPPET,
            output = "Review the current git diff for bugs, security issues, and missing edge cases: ",
            autoExecute = false,
            pinToKeybar = false,
            terminalOnly = true
        )
    )

    private val _shortcutsFlow = MutableStateFlow<List<ShortcutEntry>>(defaultShortcuts)
    val shortcutsFlow: StateFlow<List<ShortcutEntry>> = _shortcutsFlow.asStateFlow()

    private val _triggerConfigFlow = MutableStateFlow(CommandPaletteTriggerConfig())
    val triggerConfigFlow: StateFlow<CommandPaletteTriggerConfig> = _triggerConfigFlow.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context?) {
        if (context == null) return
        _triggerConfigFlow.value = loadTriggerConfig(context)
        val file = getShortcutsYamlFile(context)
        if (!file.exists()) {
            persistShortcuts(context, defaultShortcuts)
            _shortcutsFlow.value = defaultShortcuts
        } else {
            val parsed = runCatching {
                parseFromYaml(file.readText(Charsets.UTF_8))
            }.getOrNull()?.takeIf { it.isNotEmpty() } ?: defaultShortcuts
            val migrated = parsed.filterNot(::isLegacyTmuxSplitRight)
            if (migrated.size != parsed.size) {
                persistShortcuts(context, migrated)
            }
            _shortcutsFlow.value = migrated
        }
        initialized = true
    }

    fun getShortcutsYamlFile(context: Context): File = File(context.filesDir, SHORTCUTS_YAML_FILENAME)

    private fun isLegacyTmuxSplitRight(entry: ShortcutEntry): Boolean =
        entry.id == "tmux_split_right" &&
            entry.name == "Split Right" &&
            entry.description == "Create side-by-side tmux pane" &&
            entry.shortcut == "Ctrl+R" &&
            entry.type == ShortcutPayloadType.ANSI &&
            entry.output == "TMUX_SPLIT_RIGHT" &&
            entry.autoExecute &&
            !entry.pinToKeybar &&
            entry.terminalOnly

    fun updateTriggerConfig(
        context: Context?,
        keyboardShortcutEnabled: Boolean? = null,
        requiresCtrl: Boolean? = null,
        requiresAlt: Boolean? = null,
        requiresShift: Boolean? = null,
        shortcutKey: String? = null,
        touchGestureEnabled: Boolean? = null,
        touchGestureType: TouchGestureTrigger? = null,
        floatingButtonEnabled: Boolean? = null,
        topBarButtonEnabled: Boolean? = null,
        keybarButtonEnabled: Boolean? = null
    ) {
        val current = _triggerConfigFlow.value
        val updated = current.copy(
            keyboardShortcutEnabled = keyboardShortcutEnabled ?: current.keyboardShortcutEnabled,
            requiresCtrl = requiresCtrl ?: current.requiresCtrl,
            requiresAlt = requiresAlt ?: current.requiresAlt,
            requiresShift = requiresShift ?: current.requiresShift,
            shortcutKey = shortcutKey?.trim()?.uppercase()?.ifEmpty { "P" } ?: current.shortcutKey,
            touchGestureEnabled = touchGestureEnabled ?: current.touchGestureEnabled,
            touchGestureType = touchGestureType ?: current.touchGestureType,
            floatingButtonEnabled = floatingButtonEnabled ?: current.floatingButtonEnabled,
            topBarButtonEnabled = topBarButtonEnabled ?: current.topBarButtonEnabled,
            keybarButtonEnabled = keybarButtonEnabled ?: current.keybarButtonEnabled
        )
        _triggerConfigFlow.value = updated
        if (context != null) {
            saveTriggerConfig(context, updated)
        }
    }

    private fun loadTriggerConfig(context: Context): CommandPaletteTriggerConfig {
        val prefs = context.getSharedPreferences(TRIGGER_PREFS_NAME, Context.MODE_PRIVATE)
        return CommandPaletteTriggerConfig(
            keyboardShortcutEnabled = prefs.getBoolean("kb_enabled", true),
            requiresCtrl = prefs.getBoolean("req_ctrl", true),
            requiresAlt = prefs.getBoolean("req_alt", false),
            requiresShift = prefs.getBoolean("req_shift", false),
            shortcutKey = prefs.getString("shortcut_key", "P") ?: "P",
            touchGestureEnabled = prefs.getBoolean("gesture_enabled", true),
            touchGestureType = TouchGestureTrigger.fromId(
                prefs.getString("gesture_type", TouchGestureTrigger.TWO_FINGER_SWIPE_DOWN.id)
            ),
            floatingButtonEnabled = prefs.getBoolean("floating_btn_enabled", false),
            topBarButtonEnabled = prefs.getBoolean("topbar_btn_enabled", false),
            keybarButtonEnabled = prefs.getBoolean("keybar_btn_enabled", true)
        )
    }

    private fun saveTriggerConfig(context: Context, config: CommandPaletteTriggerConfig) {
        context.getSharedPreferences(TRIGGER_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("kb_enabled", config.keyboardShortcutEnabled)
            .putBoolean("req_ctrl", config.requiresCtrl)
            .putBoolean("req_alt", config.requiresAlt)
            .putBoolean("req_shift", config.requiresShift)
            .putString("shortcut_key", config.shortcutKey)
            .putBoolean("gesture_enabled", config.touchGestureEnabled)
            .putString("gesture_type", config.touchGestureType.id)
            .putBoolean("floating_btn_enabled", config.floatingButtonEnabled)
            .putBoolean("topbar_btn_enabled", config.topBarButtonEnabled)
            .putBoolean("keybar_btn_enabled", config.keybarButtonEnabled)
            .apply()
    }

    /**
     * Adds or updates a single shortcut entry and persists `shortcuts.yml`.
     */
    fun upsertShortcut(context: Context?, entry: ShortcutEntry) {
        val current = _shortcutsFlow.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.id == entry.id }
        if (existingIdx >= 0) {
            current[existingIdx] = entry
        } else {
            current.add(0, entry)
        }
        _shortcutsFlow.value = current
        persistShortcuts(context, current)
    }

    /**
     * Deletes a shortcut entry by ID and persists `shortcuts.yml`.
     */
    fun deleteShortcut(context: Context?, id: String) {
        val updated = _shortcutsFlow.value.filterNot { it.id == id }
        _shortcutsFlow.value = updated
        persistShortcuts(context, updated)
    }

    /**
     * Toggles whether a shortcut is pinned to the terminal keybar above the keyboard.
     */
    fun setPinnedToKeybar(context: Context?, id: String, pinned: Boolean) {
        val updated = _shortcutsFlow.value.map {
            if (it.id == id) it.copy(pinToKeybar = pinned) else it
        }
        _shortcutsFlow.value = updated
        persistShortcuts(context, updated)
    }

    /**
     * Resets `shortcuts.yml` back to the built-in default catalog.
     */
    fun resetToDefaults(context: Context?) {
        _shortcutsFlow.value = defaultShortcuts
        persistShortcuts(context, defaultShortcuts)
    }

    /**
     * Imports a YAML string into `shortcuts.yml`, returning the number of imported entries.
     */
    fun importYamlString(context: Context?, yamlContent: String): Result<Int> = runCatching {
        val parsed = parseFromYaml(yamlContent)
        require(parsed.isNotEmpty()) { "No valid shortcut entries found in YAML." }
        _shortcutsFlow.value = parsed
        persistShortcuts(context, parsed)
        parsed.size
    }

    /**
     * Exports the current `shortcuts.yml` content including the full ANSI keycode reference dictionary.
     */
    fun exportYamlString(): String = serializeToYaml(_shortcutsFlow.value)

    private fun persistShortcuts(context: Context?, entries: List<ShortcutEntry>) {
        if (context == null) return
        val file = getShortcutsYamlFile(context)
        val yaml = serializeToYaml(entries)
        try {
            AtomicFile(file).writeText(yaml, Charsets.UTF_8)
        } catch (err: java.io.IOException) {
            Log.e("ShortcutsYamlManager", "Could not save shortcuts; keeping the previous file", err)
        }
    }

    /**
     * Resolves an `ANSI` payload string (either a symbolic `codeId` from `ansiKeycodeCatalog` like
     * `TMUX_SPLIT_RIGHT` or a raw escaped sequence like `\x1b[A` or `\033[Z`) into raw bytes.
     */
    fun resolveAnsiPayloadBytes(output: String): ByteArray {
        val trimmed = output.trim()
        val catalogHit = ansiKeycodeCatalog.firstOrNull { it.codeId.equals(trimmed, ignoreCase = true) }
        if (catalogHit != null) {
            return catalogHit.rawBytes.copyOf()
        }
        return unescapeAnsiString(trimmed).toByteArray(Charsets.UTF_8)
    }

    /**
     * Unescapes `\x1b`, `\033`, `\r`, `\n`, `\t`, `\a`, `\b` sequences into actual characters.
     */
    fun unescapeAnsiString(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                when (val next = input[i + 1]) {
                    'n' -> {
                        sb.append('\n')
                        i += 2
                    }
                    'r' -> {
                        sb.append('\r')
                        i += 2
                    }
                    't' -> {
                        sb.append('\t')
                        i += 2
                    }
                    'a' -> {
                        sb.append('\u0007')
                        i += 2
                    }
                    'b' -> {
                        sb.append('\b')
                        i += 2
                    }
                    'e', 'E' -> {
                        sb.append('\u001b')
                        i += 2
                    }
                    '\\' -> {
                        sb.append('\\')
                        i += 2
                    }
                    '"' -> {
                        sb.append('"')
                        i += 2
                    }
                    'x', 'X' -> {
                        if (i + 3 < input.length) {
                            val hex = input.substring(i + 2, i + 4)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 4
                                continue
                            }
                        }
                        sb.append(ch)
                        i++
                    }
                    '0' -> {
                        if (i + 3 < input.length && input.substring(i + 1, i + 4) == "033") {
                            sb.append('\u001b')
                            i += 4
                            continue
                        }
                        if (i + 3 < input.length && input.substring(i + 1, i + 4) == "007") {
                            sb.append('\u0007')
                            i += 4
                            continue
                        }
                        sb.append('\u0000')
                        i += 2
                    }
                    else -> {
                        sb.append(next)
                        i += 2
                    }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    /**
     * Checks if a hardware or soft-keyboard key event matches the Command Palette launch trigger.
     */
    fun matchesPaletteLaunchTrigger(
        config: CommandPaletteTriggerConfig,
        key: Key,
        ctrl: Boolean,
        alt: Boolean,
        shift: Boolean
    ): Boolean {
        if (!config.keyboardShortcutEnabled) return false
        if (config.requiresCtrl != ctrl) return false
        if (config.requiresAlt != alt) return false
        if (config.requiresShift != shift) return false
        val expectedKey = parseComposeKey(config.shortcutKey) ?: return false
        return key == expectedKey
    }

    /**
     * Finds a user or built-in shortcut entry matching the pressed key chord (e.g., `Ctrl+R`, `Alt+0`).
     */
    fun findMatchingShortcutByKeyChord(
        key: Key,
        ctrl: Boolean,
        alt: Boolean,
        shift: Boolean,
        isTerminalOpen: Boolean,
        entries: List<ShortcutEntry> = _shortcutsFlow.value
    ): ShortcutEntry? {
        if (!ctrl && !alt) return null
        for (entry in entries) {
            if (!entry.isVisibleInContext(isTerminalOpen)) continue
            val chord = entry.shortcut.trim()
            if (chord.isEmpty()) continue
            if (matchesShortcutChordString(chord, key, ctrl, alt, shift)) {
                return entry
            }
        }
        return null
    }

    fun matchesShortcutChordString(
        chord: String,
        key: Key,
        ctrl: Boolean,
        alt: Boolean,
        shift: Boolean
    ): Boolean {
        val parts = chord.split("+").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return false
        val needCtrl = parts.any { it.equals("ctrl", ignoreCase = true) || it.equals("control", ignoreCase = true) }
        val needAlt = parts.any { it.equals("alt", ignoreCase = true) || it.equals("opt", ignoreCase = true) }
        val needShift = parts.any { it.equals("shift", ignoreCase = true) }
        val keyToken = parts.last()
        val expectedKey = parseComposeKey(keyToken) ?: return false
        return needCtrl == ctrl && needAlt == alt && needShift == shift && key == expectedKey
    }

    fun parseComposeKey(token: String): Key? = when (token.trim().uppercase()) {
        "A" -> Key.A
        "B" -> Key.B
        "C" -> Key.C
        "D" -> Key.D
        "E" -> Key.E
        "F" -> Key.F
        "G" -> Key.G
        "H" -> Key.H
        "I" -> Key.I
        "J" -> Key.J
        "K" -> Key.K
        "L" -> Key.L
        "M" -> Key.M
        "N" -> Key.N
        "O" -> Key.O
        "P" -> Key.P
        "Q" -> Key.Q
        "R" -> Key.R
        "S" -> Key.S
        "T" -> Key.T
        "U" -> Key.U
        "V" -> Key.V
        "W" -> Key.W
        "X" -> Key.X
        "Y" -> Key.Y
        "Z" -> Key.Z
        "0" -> Key.Zero
        "1" -> Key.One
        "2" -> Key.Two
        "3" -> Key.Three
        "4" -> Key.Four
        "5" -> Key.Five
        "6" -> Key.Six
        "7" -> Key.Seven
        "8" -> Key.Eight
        "9" -> Key.Nine
        "SPACE", "SPACEBAR", " " -> Key.Spacebar
        ",", "COMMA" -> Key.Comma
        ".", "PERIOD" -> Key.Period
        "/", "SLASH" -> Key.Slash
        "[", "LEFTBRACKET" -> Key.LeftBracket
        "]", "RIGHTBRACKET" -> Key.RightBracket
        else -> null
    }

    /**
     * Serializes the ANSI keycode reference catalog and all shortcut entries into a well-formatted
     * `shortcuts.yml` document.
     */
    fun serializeToYaml(entries: List<ShortcutEntry>): String {
        val sb = StringBuilder()
        sb.appendLine("# ==============================================================================")
        sb.appendLine("# VT-Neo Command Palette & Keyboard Shortcuts Configuration (shortcuts.yml)")
        sb.appendLine("# ==============================================================================")
        sb.appendLine("# Each entry in `shortcuts:` defines:")
        sb.appendLine("#   - id: Unique identifier")
        sb.appendLine("#   - name: Plain-text searchable title shown in Command Palette")
        sb.appendLine("#   - description: Subtitle explaining the action, sequence, or snippet")
        sb.appendLine("#   - category: in_app | in_server")
        sb.appendLine("#   - shortcut: Optional keyboard shortcut chord (e.g. \"Ctrl+R\", \"Alt+0\", \"\")")
        sb.appendLine("#   - type: action | ansi | snippet")
        sb.appendLine("#   - output: In-app ACTION_* id, symbolic ANSI code (below), or snippet/prompt")
        sb.appendLine("#   - auto_execute: true to execute immediately with Enter, false to paste only")
        sb.appendLine("#   - pin_to_keybar: true to pin a 1-tap button on the bar above the keyboard")
        sb.appendLine("#   - terminal_only: true to show only when a terminal tab is open")
        sb.appendLine("version: 1")
        sb.appendLine()
        sb.appendLine("# Reference catalog of all ANSI keycodes & escape sequences usable in `output`")
        sb.appendLine("ansi_keycodes:")
        for (ansi in ansiKeycodeCatalog) {
            sb.appendLine("  - code_id: \"${escapeYamlString(ansi.codeId)}\"")
            sb.appendLine("    label: \"${escapeYamlString(ansi.label)}\"")
            sb.appendLine("    sequence: \"${escapeYamlString(ansi.escapedSequence)}\"")
            sb.appendLine("    category: \"${escapeYamlString(ansi.category)}\"")
            sb.appendLine("    description: \"${escapeYamlString(ansi.description)}\"")
        }
        sb.appendLine()
        sb.appendLine("shortcuts:")
        for (entry in entries) {
            sb.appendLine("  - id: \"${escapeYamlString(entry.id)}\"")
            sb.appendLine("    name: \"${escapeYamlString(entry.name)}\"")
            sb.appendLine("    description: \"${escapeYamlString(entry.description)}\"")
            sb.appendLine("    category: \"${entry.resolvedScope.yamlValue}\"")
            sb.appendLine("    shortcut: \"${escapeYamlString(entry.shortcut)}\"")
            sb.appendLine("    type: \"${entry.type.yamlValue}\"")
            sb.appendLine("    output: \"${escapeYamlString(entry.output)}\"")
            sb.appendLine("    auto_execute: ${entry.autoExecute}")
            sb.appendLine("    pin_to_keybar: ${entry.pinToKeybar}")
            sb.appendLine("    terminal_only: ${entry.terminalOnly}")
        }
        return sb.toString()
    }

    /**
     * Parses `shortcuts.yml` into a list of [ShortcutEntry] items, ignoring comments and the
     * reference `ansi_keycodes:` section.
     */
    fun parseFromYaml(yamlContent: String): List<ShortcutEntry> {
        val result = mutableListOf<ShortcutEntry>()
        var currentSection = ""
        var currentMap = mutableMapOf<String, String>()

        fun flushCurrentShortcut() {
            if (currentSection == "shortcuts" && currentMap.isNotEmpty()) {
                val name = currentMap["name"]?.trim().orEmpty()
                if (name.isNotEmpty()) {
                    val type = ShortcutPayloadType.fromYaml(currentMap["type"] ?: "snippet")
                    val output = currentMap["output"] ?: ""
                    val resolvedScope = if (type == ShortcutPayloadType.ACTION) PaletteCategory.IN_APP else PaletteCategory.IN_SERVER
                    val defaultTerminalOnly = resolvedScope == PaletteCategory.IN_SERVER ||
                        InAppActionId.fromId(output)?.terminalOnly == true
                    val entry = ShortcutEntry(
                        id = currentMap["id"]?.ifBlank { UUID.randomUUID().toString() } ?: UUID.randomUUID().toString(),
                        name = name,
                        description = currentMap["description"] ?: "",
                        category = resolvedScope,
                        shortcut = currentMap["shortcut"] ?: "",
                        type = type,
                        output = output,
                        autoExecute = currentMap["auto_execute"]?.toBooleanStrictOrNull() ?: true,
                        pinToKeybar = currentMap["pin_to_keybar"]?.toBooleanStrictOrNull() ?: false,
                        terminalOnly = currentMap["terminal_only"]?.toBooleanStrictOrNull() ?: defaultTerminalOnly
                    )
                    result.add(entry)
                }
            }
            currentMap = mutableMapOf()
        }

        val lines = yamlContent.lines()
        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            if (!rawLine.startsWith(" ") && !rawLine.startsWith("\t") && trimmed.endsWith(":")) {
                flushCurrentShortcut()
                currentSection = trimmed.removeSuffix(":").trim()
                continue
            }

            if (currentSection != "shortcuts") continue

            if (trimmed.startsWith("- ")) {
                flushCurrentShortcut()
                val afterDash = trimmed.substring(2).trim()
                parseKeyValueLine(afterDash)?.let { (k, v) ->
                    currentMap[k] = v
                }
            } else {
                parseKeyValueLine(trimmed)?.let { (k, v) ->
                    currentMap[k] = v
                }
            }
        }
        flushCurrentShortcut()
        return result
    }

    private fun parseKeyValueLine(line: String): Pair<String, String>? {
        val colonIdx = line.indexOf(':')
        if (colonIdx <= 0) return null
        val key = line.substring(0, colonIdx).trim()
        var value = line.substring(colonIdx + 1).trim()
        if ((value.startsWith("\"") && value.endsWith("\"") && value.length >= 2) ||
            (value.startsWith("'") && value.endsWith("'") && value.length >= 2)
        ) {
            value = unescapeYamlString(value.substring(1, value.length - 1))
        }
        return key to value
    }

    private fun escapeYamlString(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")

    private fun unescapeYamlString(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    '\\' -> {
                        sb.append('\\')
                        i += 2
                    }
                    '"' -> {
                        sb.append('"')
                        i += 2
                    }
                    'n' -> {
                        sb.append('\n')
                        i += 2
                    }
                    'r' -> {
                        sb.append('\r')
                        i += 2
                    }
                    't' -> {
                        sb.append('\t')
                        i += 2
                    }
                    else -> {
                        // Preserve \x1b or \033 escapes for ANSI/shell payload resolution
                        sb.append('\\').append(next)
                        i += 2
                    }
                }
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
