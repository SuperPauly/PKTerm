package com.example.ui.components

import androidx.compose.ui.input.key.Key
import com.example.kitty.KittyProtocol

/**
 * 3-state modifier key latch/lock state for `Ctrl`, `Alt`, and `Shift` (Phase 16):
 * - [OFF]: Inactive.
 * - [LATCHED]: Single tap — active for the next key press, then auto-clears to [OFF].
 * - [LOCKED]: Double tap — stays active across multiple key presses until tapped again.
 */
enum class ModifierLatchState {
    OFF,
    LATCHED,
    LOCKED;

    val isActive: Boolean
        get() = this != OFF
}

/**
 * Pure state machine managing tap-to-latch / double-tap-to-lock modifier transitions
 * and post-keypress auto-clearing for `Ctrl`, `Alt`, and `Shift`.
 */
class ModifierStateMachine(
    private val doubleTapTimeoutMs: Long = 400L
) {
    var ctrlState: ModifierLatchState = ModifierLatchState.OFF
        private set
    var altState: ModifierLatchState = ModifierLatchState.OFF
        private set
    var shiftState: ModifierLatchState = ModifierLatchState.OFF
        private set

    private var lastCtrlTapMs: Long = -1_000L
    private var lastAltTapMs: Long = -1_000L
    private var lastShiftTapMs: Long = -1_000L

    val isCtrlActive: Boolean get() = ctrlState.isActive
    val isAltActive: Boolean get() = altState.isActive
    val isShiftActive: Boolean get() = shiftState.isActive

    fun tapCtrl(nowMs: Long = System.currentTimeMillis()): ModifierLatchState {
        ctrlState = computeNextTapState(ctrlState, nowMs, lastCtrlTapMs)
        lastCtrlTapMs = nowMs
        return ctrlState
    }

    fun tapAlt(nowMs: Long = System.currentTimeMillis()): ModifierLatchState {
        altState = computeNextTapState(altState, nowMs, lastAltTapMs)
        lastAltTapMs = nowMs
        return altState
    }

    fun tapShift(nowMs: Long = System.currentTimeMillis()): ModifierLatchState {
        shiftState = computeNextTapState(shiftState, nowMs, lastShiftTapMs)
        lastShiftTapMs = nowMs
        return shiftState
    }

    /**
     * Called after a non-modifier key is sent:
     * - [ModifierLatchState.LATCHED] auto-clears to [ModifierLatchState.OFF].
     * - [ModifierLatchState.LOCKED] remains [ModifierLatchState.LOCKED] across multiple keys.
     */
    fun consumeAfterKeyPress() {
        if (ctrlState == ModifierLatchState.LATCHED) ctrlState = ModifierLatchState.OFF
        if (altState == ModifierLatchState.LATCHED) altState = ModifierLatchState.OFF
        if (shiftState == ModifierLatchState.LATCHED) shiftState = ModifierLatchState.OFF
    }

    fun consumeAfterKeySent() = consumeAfterKeyPress()

    fun resetAll() {
        ctrlState = ModifierLatchState.OFF
        altState = ModifierLatchState.OFF
        shiftState = ModifierLatchState.OFF
    }

    fun clearAll() = resetAll()

    private fun computeNextTapState(
        current: ModifierLatchState,
        nowMs: Long,
        lastTapMs: Long
    ): ModifierLatchState {
        return when (current) {
            ModifierLatchState.OFF -> ModifierLatchState.LATCHED
            ModifierLatchState.LATCHED -> {
                if ((nowMs - lastTapMs) in 0..doubleTapTimeoutMs) {
                    ModifierLatchState.LOCKED
                } else {
                    ModifierLatchState.OFF
                }
            }
            ModifierLatchState.LOCKED -> ModifierLatchState.OFF
        }
    }
}

/**
 * Pure hardware key and swipe-alternate encoder for Phase 16.
 * Encodes `Shift+Tab` (`ESC[Z`), `F1`–`F12`, `Ctrl+letter` (`Ctrl+C` -> `0x03`), `Alt+letter`,
 * numpad keys, and vertical keybar swipe alternates.
 */
object HardwareKeyMapper {

    /**
     * Maps a Compose [Key] with active modifiers (`ctrl`, `alt`, `shift`) directly to terminal bytes
     * when it matches `Shift+Tab`, `F1`–`F12`, `Ctrl+A..Z`, `Alt+A..Z`, or numpad keys.
     * Returns `null` if standard fallback handling should process the key.
     */
    fun mapHardwareKeyToBytes(
        key: Key,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false
    ): ByteArray? {
        val kittyKey = mapComposeKeyToKittyKey(key)
        if (kittyKey == KittyProtocol.KEY_TAB && shift && !ctrl && !alt) {
            return encodeHardwareKey(kittyKeyCode = kittyKey, shift = true)
        }
        if (kittyKey != null && kittyKey in KittyProtocol.KEY_F1..KittyProtocol.KEY_F12) {
            return encodeHardwareKey(kittyKeyCode = kittyKey, shift = shift, alt = alt, ctrl = ctrl)
        }
        val asciiChar = mapComposeKeyToAsciiChar(key)
        if (asciiChar != null) {
            if (ctrl || alt) {
                return encodeHardwareKey(asciiChar = asciiChar, shift = shift, alt = alt, ctrl = ctrl)
            }
            // Numpad characters (0..9, +, -, *, /, .)
            if (key in listOf(
                    Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4,
                    Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9,
                    Key.NumPadAdd, Key.NumPadSubtract, Key.NumPadMultiply, Key.NumPadDivide, Key.NumPadDot
                )
            ) {
                return asciiChar.toString().toByteArray(Charsets.UTF_8)
            }
        }
        return null
    }

    /**
     * Encodes a functional or control key event into raw terminal bytes.
     * Supports:
     * - `Shift+Tab` -> `\u001b[Z` (reverse tab / backtab)
     * - `F1`–`F4` -> `\u001bOP`..`\u001bOS` (or `\u001b[1;modP`..`S` when modified)
     * - `F5`–`F12` -> `\u001b[15~`..`\u001b[24~` (with standard tilde codes 15,17,18,19,20,21,23,24)
     * - `Ctrl+A`..`Ctrl+Z` -> `0x01`..`0x1A` (e.g. `Ctrl+C` -> `0x03`)
     * - `Alt+char` -> `\u001b` + char
     */
    fun encodeHardwareKey(
        kittyKeyCode: Int? = null,
        asciiChar: Char? = null,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false,
        kittyFlags: Int = 0
    ): ByteArray? {
        // 1. Shift+Tab -> ESC [ Z (when progressive enhancement flags == 0)
        if (kittyKeyCode == KittyProtocol.KEY_TAB && shift && !ctrl && !alt && kittyFlags == 0) {
            return "\u001b[Z".toByteArray(Charsets.UTF_8)
        }

        // 2. Function keys F1..F12
        if (kittyKeyCode != null && kittyKeyCode in KittyProtocol.KEY_F1..KittyProtocol.KEY_F12 && kittyFlags == 0) {
            val modMask = (if (shift) 1 else 0) + (if (alt) 2 else 0) + (if (ctrl) 4 else 0)
            val modParam = if (modMask > 0) 1 + modMask else 1
            val seq = when (kittyKeyCode) {
                KittyProtocol.KEY_F1 -> if (modParam > 1) "\u001b[1;${modParam}P" else "\u001bOP"
                KittyProtocol.KEY_F2 -> if (modParam > 1) "\u001b[1;${modParam}Q" else "\u001bOQ"
                KittyProtocol.KEY_F3 -> if (modParam > 1) "\u001b[1;${modParam}R" else "\u001bOR"
                KittyProtocol.KEY_F4 -> if (modParam > 1) "\u001b[1;${modParam}S" else "\u001bOS"
                KittyProtocol.KEY_F5 -> if (modParam > 1) "\u001b[15;${modParam}~" else "\u001b[15~"
                KittyProtocol.KEY_F6 -> if (modParam > 1) "\u001b[17;${modParam}~" else "\u001b[17~"
                KittyProtocol.KEY_F7 -> if (modParam > 1) "\u001b[18;${modParam}~" else "\u001b[18~"
                KittyProtocol.KEY_F8 -> if (modParam > 1) "\u001b[19;${modParam}~" else "\u001b[19~"
                KittyProtocol.KEY_F9 -> if (modParam > 1) "\u001b[20;${modParam}~" else "\u001b[20~"
                KittyProtocol.KEY_F10 -> if (modParam > 1) "\u001b[21;${modParam}~" else "\u001b[21~"
                KittyProtocol.KEY_F11 -> if (modParam > 1) "\u001b[23;${modParam}~" else "\u001b[23~"
                KittyProtocol.KEY_F12 -> if (modParam > 1) "\u001b[24;${modParam}~" else "\u001b[24~"
                else -> null
            }
            if (seq != null) return seq.toByteArray(Charsets.UTF_8)
        }

        // 3. Ctrl + ASCII letter / symbol (e.g., Ctrl+C -> 0x03)
        if (asciiChar != null && ctrl && kittyFlags == 0) {
            val upper = asciiChar.uppercaseChar()
            val ctrlByte: Int? = when {
                upper in 'A'..'Z' -> upper.code - 64 // 'A'->1, 'C'->3, 'Z'->26
                asciiChar == ' ' || asciiChar == '@' || asciiChar == '2' -> 0x00
                asciiChar == '[' || asciiChar == '3' -> 0x1B
                asciiChar == '\\' || asciiChar == '4' -> 0x1C
                asciiChar == ']' || asciiChar == '5' -> 0x1D
                asciiChar == '^' || asciiChar == '6' -> 0x1E
                asciiChar == '_' || asciiChar == '/' || asciiChar == '7' -> 0x1F
                asciiChar == '?' || asciiChar == '8' -> 0x7F
                else -> null
            }
            if (ctrlByte != null) {
                return if (alt) {
                    byteArrayOf(0x1B.toByte(), ctrlByte.toByte())
                } else {
                    byteArrayOf(ctrlByte.toByte())
                }
            }
        }

        // 4. Alt + ASCII letter / symbol
        if (asciiChar != null && alt && !ctrl && kittyFlags == 0) {
            val effectiveChar = if (shift) asciiChar.uppercaseChar() else asciiChar
            return "\u001b$effectiveChar".toByteArray(Charsets.UTF_8)
        }

        // 5. Fallback to KittyProtocol encoder for functional keys
        if (kittyKeyCode != null) {
            val state = KittyProtocol.KeyboardState().apply {
                if (kittyFlags != 0) pushFlags(kittyFlags)
            }
            return KittyProtocol.encodeKeyEvent(
                unicodeKey = kittyKeyCode,
                shift = shift,
                alt = alt,
                ctrl = ctrl,
                keyboardState = state
            )
        }

        return null
    }

    /**
     * Maps Compose hardware [Key] into a Kitty functional key code, if applicable.
     */
    fun mapComposeKeyToKittyKey(key: Key): Int? {
        return when (key) {
            Key.Enter, Key.NumPadEnter -> KittyProtocol.KEY_ENTER
            Key.Backspace -> KittyProtocol.KEY_BACKSPACE
            Key.Delete -> KittyProtocol.KEY_DELETE
            Key.Tab -> KittyProtocol.KEY_TAB
            Key.Escape -> KittyProtocol.KEY_ESCAPE
            Key.DirectionUp -> KittyProtocol.KEY_UP
            Key.DirectionDown -> KittyProtocol.KEY_DOWN
            Key.DirectionLeft -> KittyProtocol.KEY_LEFT
            Key.DirectionRight -> KittyProtocol.KEY_RIGHT
            Key.MoveHome -> KittyProtocol.KEY_HOME
            Key.MoveEnd -> KittyProtocol.KEY_END
            Key.PageUp -> KittyProtocol.KEY_PAGE_UP
            Key.PageDown -> KittyProtocol.KEY_PAGE_DOWN
            Key.Insert -> KittyProtocol.KEY_INSERT
            Key.F1 -> KittyProtocol.KEY_F1
            Key.F2 -> KittyProtocol.KEY_F2
            Key.F3 -> KittyProtocol.KEY_F3
            Key.F4 -> KittyProtocol.KEY_F4
            Key.F5 -> KittyProtocol.KEY_F5
            Key.F6 -> KittyProtocol.KEY_F6
            Key.F7 -> KittyProtocol.KEY_F7
            Key.F8 -> KittyProtocol.KEY_F8
            Key.F9 -> KittyProtocol.KEY_F9
            Key.F10 -> KittyProtocol.KEY_F10
            Key.F11 -> KittyProtocol.KEY_F11
            Key.F12 -> KittyProtocol.KEY_F12
            else -> null
        }
    }

    /**
     * Maps Compose hardware [Key] (A..Z or Numpad) to an ASCII character for `Ctrl+letter` / `Alt+letter`
     * or numpad input.
     */
    fun mapComposeKeyToAsciiChar(key: Key): Char? {
        return when (key) {
            Key.A -> 'a'
            Key.B -> 'b'
            Key.C -> 'c'
            Key.D -> 'd'
            Key.E -> 'e'
            Key.F -> 'f'
            Key.G -> 'g'
            Key.H -> 'h'
            Key.I -> 'i'
            Key.J -> 'j'
            Key.K -> 'k'
            Key.L -> 'l'
            Key.M -> 'm'
            Key.N -> 'n'
            Key.O -> 'o'
            Key.P -> 'p'
            Key.Q -> 'q'
            Key.R -> 'r'
            Key.S -> 's'
            Key.T -> 't'
            Key.U -> 'u'
            Key.V -> 'v'
            Key.W -> 'w'
            Key.X -> 'x'
            Key.Y -> 'y'
            Key.Z -> 'z'
            Key.NumPad0 -> '0'
            Key.NumPad1 -> '1'
            Key.NumPad2 -> '2'
            Key.NumPad3 -> '3'
            Key.NumPad4 -> '4'
            Key.NumPad5 -> '5'
            Key.NumPad6 -> '6'
            Key.NumPad7 -> '7'
            Key.NumPad8 -> '8'
            Key.NumPad9 -> '9'
            Key.NumPadAdd -> '+'
            Key.NumPadSubtract -> '-'
            Key.NumPadMultiply -> '*'
            Key.NumPadDivide -> '/'
            Key.NumPadDot -> '.'
            else -> null
        }
    }

    /**
     * Resolves the vertical swipe-up alternate payload for a keybar item (Phase 16):
     * - Swipe up on `-` -> `_`
     * - Swipe up on `Tab` -> `Shift+Tab` (`\u001b[Z`)
     * - Swipe up on `/` -> `?`, `=` -> `+`, `[` -> `{`, `]` -> `}`, `'` -> `"`, `;` -> `:`, `` ` `` -> `~`
     */
    fun resolveSwipeUpAlternate(item: KeybarItem): String? {
        if (item.id == "tab" || item.kittyKeyCode == KittyProtocol.KEY_TAB) {
            return "\u001b[Z"
        }
        return when (item.textPayload ?: item.label) {
            "-" -> "_"
            "=" -> "+"
            "/" -> "?"
            "\\" -> "|"
            "[" -> "{"
            "]" -> "}"
            "'" -> "\""
            ";" -> ":"
            "`" -> "~"
            else -> null
        }
    }
}

/**
 * Converts horizontal/vertical drag gestures across the spacebar trackpad into rate-controlled
 * arrow key codes (`KEY_LEFT`, `KEY_RIGHT`, `KEY_UP`, `KEY_DOWN`).
 */
class TrackpadCursorAccumulator(
    private val stepPx: Float = 22f
) {
    private var accumX = 0f
    private var accumY = 0f

    fun reset() {
        accumX = 0f
        accumY = 0f
    }

    fun onDragDelta(dx: Float, dy: Float): List<Int> {
        val safeStep = stepPx.coerceAtLeast(6f)
        accumX += dx
        accumY += dy
        val emitted = mutableListOf<Int>()

        while (accumX >= safeStep) {
            emitted.add(KittyProtocol.KEY_RIGHT)
            accumX -= safeStep
        }
        while (accumX <= -safeStep) {
            emitted.add(KittyProtocol.KEY_LEFT)
            accumX += safeStep
        }
        while (accumY >= safeStep) {
            emitted.add(KittyProtocol.KEY_DOWN)
            accumY -= safeStep
        }
        while (accumY <= -safeStep) {
            emitted.add(KittyProtocol.KEY_UP)
            accumY += safeStep
        }
        return emitted
    }
}

/**
 * Multi-line paste safety helper (Phase 14 & Phase 16):
 * - Automatically wraps paste payloads in `\u001b[200~`..`\u001b[201~` when DEC mode 2004 (`bracketedPasteMode`) is on.
 * - Flags multi-line pastes when bracketed paste mode is off so the user can be warned before executing newline-delimited commands.
 */
object TerminalPasteHelper {
    fun shouldWarnMultilinePaste(text: String, bracketedPasteEnabled: Boolean): Boolean {
        if (bracketedPasteEnabled) return false
        val trimmed = text.trimEnd('\r', '\n')
        return trimmed.contains('\n') || trimmed.contains('\r')
    }

    fun requiresMultilineWarning(text: String, bracketedPasteEnabled: Boolean): Boolean =
        shouldWarnMultilinePaste(text, bracketedPasteEnabled)

    fun countPasteLines(text: String): Int =
        text.trimEnd('\r', '\n').lines().size.coerceAtLeast(1)

    fun formatPastePayload(text: String, bracketedPasteEnabled: Boolean): ByteArray {
        if (text.isEmpty()) return ByteArray(0)
        // Sanitize any embedded bracketed-paste end sequences to prevent paste-injection breakouts
        val safeText = text
            .replace("\u001b[201~", "")
            .replace("\u009b201~", "")
        return if (bracketedPasteEnabled) {
            "\u001b[200~$safeText\u001b[201~".toByteArray(Charsets.UTF_8)
        } else {
            val normalized = safeText.replace("\r\n", "\r").replace('\n', '\r')
            normalized.toByteArray(Charsets.UTF_8)
        }
    }
}
