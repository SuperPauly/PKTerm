package com.example.kitty

import java.util.Stack

/**
 * Kitty Terminal Protocol v0.49.2 implementation
 * Specifications: https://sw.kovidgoyal.net/kitty/keyboard-protocol/
 * and https://sw.kovidgoyal.net/kitty/graphics-protocol/
 */
object KittyProtocol {
    const val PROTOCOL_VERSION = "0.49.2"

    // Kitty Keyboard Protocol Flags
    const val FLAG_DISAMBIGUATE_ESCAPE_CODES = 1
    const val FLAG_REPORT_EVENT_TYPES = 2
    const val FLAG_REPORT_ALTERNATE_KEYS = 4
    const val FLAG_REPORT_ALL_KEYS_AS_ESC = 8
    const val FLAG_REPORT_ASSOCIATED_TEXT = 16

    // Key event types
    const val EVENT_KEY_PRESS = 1
    const val EVENT_KEY_REPEAT = 2
    const val EVENT_KEY_RELEASE = 3

    // Kitty Functional Key Unicode codepoints (private use / standard mappings)
    // Reference: https://sw.kovidgoyal.net/kitty/keyboard-protocol/
    const val KEY_ESCAPE = 27
    const val KEY_ENTER = 13
    const val KEY_TAB = 9
    const val KEY_BACKSPACE = 127
    const val KEY_SPACE = 32
    const val KEY_INSERT = 57358
    const val KEY_DELETE = 57359
    const val KEY_LEFT = 57360
    const val KEY_RIGHT = 57361
    const val KEY_UP = 57362
    const val KEY_DOWN = 57363
    const val KEY_PAGE_UP = 57364
    const val KEY_PAGE_DOWN = 57365
    const val KEY_HOME = 57366
    const val KEY_END = 57367
    const val KEY_CAPS_LOCK = 57368
    const val KEY_SCROLL_LOCK = 57369
    const val KEY_NUM_LOCK = 57370
    const val KEY_PRINT_SCREEN = 57371
    const val KEY_PAUSE = 57372
    const val KEY_MENU = 57373

    // Function keys (F1 - F35)
    const val KEY_F1 = 57376
    const val KEY_F2 = 57377
    const val KEY_F3 = 57378
    const val KEY_F4 = 57379
    const val KEY_F5 = 57380
    const val KEY_F6 = 57381
    const val KEY_F7 = 57382
    const val KEY_F8 = 57383
    const val KEY_F9 = 57384
    const val KEY_F10 = 57385
    const val KEY_F11 = 57386
    const val KEY_F12 = 57387
    const val KEY_F13 = 57388
    const val KEY_F14 = 57389
    const val KEY_F15 = 57390
    const val KEY_F16 = 57391
    const val KEY_F17 = 57392
    const val KEY_F18 = 57393
    const val KEY_F19 = 57394
    const val KEY_F20 = 57395
    const val KEY_F21 = 57396
    const val KEY_F22 = 57397
    const val KEY_F23 = 57398
    const val KEY_F24 = 57399
    const val KEY_F25 = 57400
    const val KEY_F26 = 57401
    const val KEY_F27 = 57402
    const val KEY_F28 = 57403
    const val KEY_F29 = 57404
    const val KEY_F30 = 57405
    const val KEY_F31 = 57406
    const val KEY_F32 = 57407
    const val KEY_F33 = 57408
    const val KEY_F34 = 57409
    const val KEY_F35 = 57410

    // Keypad keys
    const val KEY_KP_BEGIN = 57411
    const val KEY_KP_DIVIDE = 57412
    const val KEY_KP_MULTIPLY = 57413
    const val KEY_KP_SUBTRACT = 57414
    const val KEY_KP_ADD = 57415
    const val KEY_KP_SEPARATOR = 57416
    const val KEY_KP_ENTER = 57417
    const val KEY_KP_EQUAL = 57418
    const val KEY_KP_DECIMAL = 57426
    const val KEY_KP_DELETE = 57427
    const val KEY_KP_INSERT = 57428
    const val KEY_KP_PAGE_UP = 57429
    const val KEY_KP_PAGE_DOWN = 57430
    const val KEY_KP_HOME = 57431
    const val KEY_KP_END = 57432
    const val KEY_KP_LEFT = 57433
    const val KEY_KP_UP = 57434
    const val KEY_KP_RIGHT = 57435
    const val KEY_KP_DOWN = 57436

    // Specific modifier keys
    const val KEY_LEFT_SHIFT = 57441
    const val KEY_RIGHT_SHIFT = 57442
    const val KEY_LEFT_CONTROL = 57443
    const val KEY_RIGHT_CONTROL = 57444
    const val KEY_LEFT_ALT = 57445
    const val KEY_RIGHT_ALT = 57446
    const val KEY_LEFT_SUPER = 57447
    const val KEY_RIGHT_SUPER = 57448
    const val KEY_LEFT_HYPER = 57449
    const val KEY_RIGHT_HYPER = 57450
    const val KEY_LEFT_META = 57451
    const val KEY_RIGHT_META = 57452

    // Media keys
    const val KEY_MEDIA_PLAY = 57455
    const val KEY_MEDIA_PAUSE = 57456
    const val KEY_MEDIA_PLAY_PAUSE = 57457
    const val KEY_MEDIA_STOP = 57459
    const val KEY_MEDIA_TRACK_NEXT = 57462
    const val KEY_MEDIA_TRACK_PREVIOUS = 57463
    const val KEY_LOWER_VOLUME = 57465
    const val KEY_RAISE_VOLUME = 57466
    const val KEY_MUTE_VOLUME = 57467

    data class KeyDescriptor(
        val code: Int,
        val label: String,
        val category: String,
        val description: String = ""
    )

    val allKittyKeys: List<KeyDescriptor> = listOf(
        KeyDescriptor(KEY_ESCAPE, "ESC", "Controls", "Escape"),
        KeyDescriptor(KEY_TAB, "TAB", "Controls", "Horizontal Tab"),
        KeyDescriptor(KEY_ENTER, "ENTER", "Controls", "Carriage Return"),
        KeyDescriptor(KEY_BACKSPACE, "BKSP", "Controls", "Backspace"),
        KeyDescriptor(KEY_SPACE, "SPACE", "Controls", "Spacebar"),
        KeyDescriptor(KEY_INSERT, "INS", "Navigation", "Insert key"),
        KeyDescriptor(KEY_DELETE, "DEL", "Navigation", "Delete character"),
        KeyDescriptor(KEY_LEFT, "LEFT", "Navigation", "Cursor Left"),
        KeyDescriptor(KEY_RIGHT, "RIGHT", "Navigation", "Cursor Right"),
        KeyDescriptor(KEY_UP, "UP", "Navigation", "Cursor Up"),
        KeyDescriptor(KEY_DOWN, "DOWN", "Navigation", "Cursor Down"),
        KeyDescriptor(KEY_HOME, "HOME", "Navigation", "Home / Line start"),
        KeyDescriptor(KEY_END, "END", "Navigation", "End / Line end"),
        KeyDescriptor(KEY_PAGE_UP, "PGUP", "Navigation", "Page Up"),
        KeyDescriptor(KEY_PAGE_DOWN, "PGDN", "Navigation", "Page Down"),
        KeyDescriptor(KEY_CAPS_LOCK, "CAPS", "System", "Caps Lock"),
        KeyDescriptor(KEY_SCROLL_LOCK, "SCRL", "System", "Scroll Lock"),
        KeyDescriptor(KEY_NUM_LOCK, "NUM", "System", "Num Lock"),
        KeyDescriptor(KEY_PRINT_SCREEN, "PRTSC", "System", "Print Screen"),
        KeyDescriptor(KEY_PAUSE, "PAUSE", "System", "Pause / Break"),
        KeyDescriptor(KEY_MENU, "MENU", "System", "Context Menu"),

        // Functions F1 - F24
        KeyDescriptor(KEY_F1, "F1", "Functions"),
        KeyDescriptor(KEY_F2, "F2", "Functions"),
        KeyDescriptor(KEY_F3, "F3", "Functions"),
        KeyDescriptor(KEY_F4, "F4", "Functions"),
        KeyDescriptor(KEY_F5, "F5", "Functions"),
        KeyDescriptor(KEY_F6, "F6", "Functions"),
        KeyDescriptor(KEY_F7, "F7", "Functions"),
        KeyDescriptor(KEY_F8, "F8", "Functions"),
        KeyDescriptor(KEY_F9, "F9", "Functions"),
        KeyDescriptor(KEY_F10, "F10", "Functions"),
        KeyDescriptor(KEY_F11, "F11", "Functions"),
        KeyDescriptor(KEY_F12, "F12", "Functions"),
        KeyDescriptor(KEY_F13, "F13", "Functions"),
        KeyDescriptor(KEY_F14, "F14", "Functions"),
        KeyDescriptor(KEY_F15, "F15", "Functions"),
        KeyDescriptor(KEY_F16, "F16", "Functions"),
        KeyDescriptor(KEY_F17, "F17", "Functions"),
        KeyDescriptor(KEY_F18, "F18", "Functions"),
        KeyDescriptor(KEY_F19, "F19", "Functions"),
        KeyDescriptor(KEY_F20, "F20", "Functions"),
        KeyDescriptor(KEY_F21, "F21", "Functions"),
        KeyDescriptor(KEY_F22, "F22", "Functions"),
        KeyDescriptor(KEY_F23, "F23", "Functions"),
        KeyDescriptor(KEY_F24, "F24", "Functions"),
        KeyDescriptor(KEY_F25, "F25", "Functions"),
        KeyDescriptor(KEY_F26, "F26", "Functions"),
        KeyDescriptor(KEY_F27, "F27", "Functions"),
        KeyDescriptor(KEY_F28, "F28", "Functions"),
        KeyDescriptor(KEY_F29, "F29", "Functions"),
        KeyDescriptor(KEY_F30, "F30", "Functions"),
        KeyDescriptor(KEY_F31, "F31", "Functions"),
        KeyDescriptor(KEY_F32, "F32", "Functions"),
        KeyDescriptor(KEY_F33, "F33", "Functions"),
        KeyDescriptor(KEY_F34, "F34", "Functions"),
        KeyDescriptor(KEY_F35, "F35", "Functions"),

        // Keypad Complete
        KeyDescriptor(KEY_KP_BEGIN, "KP_5_BEGIN", "Keypad", "Center / 5"),
        KeyDescriptor(KEY_KP_DIVIDE, "KP_DIV", "Keypad", "/"),
        KeyDescriptor(KEY_KP_MULTIPLY, "KP_MUL", "Keypad", "*"),
        KeyDescriptor(KEY_KP_SUBTRACT, "KP_SUB", "Keypad", "-"),
        KeyDescriptor(KEY_KP_ADD, "KP_ADD", "Keypad", "+"),
        KeyDescriptor(KEY_KP_ENTER, "KP_ENTER", "Keypad", "Keypad Enter"),
        KeyDescriptor(KEY_KP_EQUAL, "KP_EQ", "Keypad", "="),
        KeyDescriptor(KEY_KP_SEPARATOR, "KP_SEP", "Keypad", ","),
        KeyDescriptor(KEY_KP_DECIMAL, "KP_DOT", "Keypad", "."),
        KeyDescriptor(KEY_KP_INSERT, "KP_0_INS", "Keypad", "0 / Ins"),
        KeyDescriptor(KEY_KP_END, "KP_1_END", "Keypad", "1 / End"),
        KeyDescriptor(KEY_KP_DOWN, "KP_2_DOWN", "Keypad", "2 / Down"),
        KeyDescriptor(KEY_KP_PAGE_DOWN, "KP_3_PGDN", "Keypad", "3 / PgDn"),
        KeyDescriptor(KEY_KP_LEFT, "KP_4_LEFT", "Keypad", "4 / Left"),
        KeyDescriptor(KEY_KP_RIGHT, "KP_6_RIGHT", "Keypad", "6 / Right"),
        KeyDescriptor(KEY_KP_HOME, "KP_7_HOME", "Keypad", "7 / Home"),
        KeyDescriptor(KEY_KP_UP, "KP_8_UP", "Keypad", "8 / Up"),
        KeyDescriptor(KEY_KP_PAGE_UP, "KP_9_PGUP", "Keypad", "9 / PgUp"),
        KeyDescriptor(KEY_KP_DELETE, "KP_DEL", "Keypad", "Del"),

        // Modifiers
        KeyDescriptor(KEY_LEFT_CONTROL, "L_CTRL", "Modifiers"),
        KeyDescriptor(KEY_RIGHT_CONTROL, "R_CTRL", "Modifiers"),
        KeyDescriptor(KEY_LEFT_ALT, "L_ALT", "Modifiers"),
        KeyDescriptor(KEY_RIGHT_ALT, "R_ALT", "Modifiers"),
        KeyDescriptor(KEY_LEFT_SHIFT, "L_SHIFT", "Modifiers"),
        KeyDescriptor(KEY_RIGHT_SHIFT, "R_SHIFT", "Modifiers"),
        KeyDescriptor(KEY_LEFT_SUPER, "SUPER", "Modifiers", "Command / Windows key"),
        KeyDescriptor(KEY_LEFT_HYPER, "HYPER", "Modifiers"),
        KeyDescriptor(KEY_LEFT_META, "META", "Modifiers"),

        // Media
        KeyDescriptor(KEY_MEDIA_PLAY, "PLAY", "Media"),
        KeyDescriptor(KEY_MEDIA_PAUSE, "PAUSE", "Media"),
        KeyDescriptor(KEY_MEDIA_PLAY_PAUSE, "PLAY/PAUSE", "Media"),
        KeyDescriptor(KEY_MEDIA_STOP, "STOP", "Media"),
        KeyDescriptor(KEY_MEDIA_TRACK_NEXT, "NEXT", "Media"),
        KeyDescriptor(KEY_MEDIA_TRACK_PREVIOUS, "PREV", "Media"),
        KeyDescriptor(KEY_RAISE_VOLUME, "VOL+", "Media"),
        KeyDescriptor(KEY_LOWER_VOLUME, "VOL-", "Media"),
        KeyDescriptor(KEY_MUTE_VOLUME, "MUTE", "Media")
    )

    /**
     * State of active Kitty progressive enhancement flags.
     * Manages push / pop flag stacks as specified in Kitty v0.49.2.
     */
    class KeyboardState {
        private val flagStack = Stack<Int>()
        var currentFlags: Int = 0
            private set
        var applicationCursorKeys: Boolean = false

        init {
            flagStack.push(0)
        }

        fun pushFlags(flags: Int) {
            flagStack.push(flags)
            currentFlags = flags
        }

        fun popFlags(count: Int = 1) {
            var remaining = count
            while (remaining > 0 && flagStack.size > 1) {
                flagStack.pop()
                remaining--
            }
            currentFlags = flagStack.peek()
        }

        fun setFlags(flags: Int, mode: Int) {
            when (mode) {
                1 -> currentFlags = flags // replace
                2 -> currentFlags = currentFlags or flags // set
                3 -> currentFlags = currentFlags and flags.inv() // unset
            }
            if (flagStack.isNotEmpty()) {
                flagStack.pop()
                flagStack.push(currentFlags)
            }
        }

        fun isFlagSet(flag: Int): Boolean = (currentFlags and flag) != 0

        fun reset() {
            flagStack.clear()
            flagStack.push(0)
            currentFlags = 0
            applicationCursorKeys = false
        }
    }

    /**
     * Encodes a key event according to Kitty keyboard protocol
     * @param unicodeKey Unicode codepoint of the key
     * @param shift pressed
     * @param alt pressed
     * @param ctrl pressed
     * @param superKey pressed
     * @param eventType EVENT_KEY_PRESS, EVENT_KEY_REPEAT, or EVENT_KEY_RELEASE
     * @param keyboardState active progressive enhancement flags
     */
    fun encodeKeyEvent(
        unicodeKey: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false,
        superKey: Boolean = false,
        eventType: Int = EVENT_KEY_PRESS,
        keyboardState: KeyboardState
    ): ByteArray {
        var modifiers = 0
        if (shift) modifiers = modifiers or 1
        if (alt) modifiers = modifiers or 2
        if (ctrl) modifiers = modifiers or 4
        if (superKey) modifiers = modifiers or 8

        val arrow = encodeArrowKey(unicodeKey, modifiers, eventType, keyboardState)

        // If no progressive enhancement active and no modifiers, use standard VT / DECCKM encoding
        if (arrow != null || (keyboardState.currentFlags == 0 && modifiers == 0)) {
            val appCursor = keyboardState.applicationCursorKeys
            return arrow ?: when (unicodeKey) {
                KEY_ENTER -> byteArrayOf(13)
                KEY_TAB -> byteArrayOf(9)
                KEY_BACKSPACE -> byteArrayOf(127)
                KEY_ESCAPE -> byteArrayOf(27)
                KEY_HOME -> (if (appCursor) "\u001bOH" else "\u001b[H").toByteArray()
                KEY_END -> (if (appCursor) "\u001bOF" else "\u001b[F").toByteArray()
                KEY_PAGE_UP -> "\u001b[5~".toByteArray()
                KEY_PAGE_DOWN -> "\u001b[6~".toByteArray()
                KEY_INSERT -> "\u001b[2~".toByteArray()
                KEY_DELETE -> "\u001b[3~".toByteArray()
                KEY_F1 -> "\u001bOP".toByteArray()
                KEY_F2 -> "\u001bOQ".toByteArray()
                KEY_F3 -> "\u001bOR".toByteArray()
                KEY_F4 -> "\u001bOS".toByteArray()
                KEY_F5 -> "\u001b[15~".toByteArray()
                KEY_F6 -> "\u001b[17~".toByteArray()
                KEY_F7 -> "\u001b[18~".toByteArray()
                KEY_F8 -> "\u001b[19~".toByteArray()
                KEY_F9 -> "\u001b[20~".toByteArray()
                KEY_F10 -> "\u001b[21~".toByteArray()
                KEY_F11 -> "\u001b[23~".toByteArray()
                KEY_F12 -> "\u001b[24~".toByteArray()
                else -> String(Character.toChars(unicodeKey)).toByteArray(Charsets.UTF_8)
            }
        }

        // Under Kitty protocol or when modifiers are present:
        val modParam = modifiers + 1
        val isReportEvents = keyboardState.isFlagSet(FLAG_REPORT_EVENT_TYPES)

        val seq = if (isReportEvents && eventType != EVENT_KEY_PRESS) {
            if (modifiers > 0) {
                "\u001b[$unicodeKey;$modParam:$eventType" + "u"
            } else {
                "\u001b[$unicodeKey;1:$eventType" + "u"
            }
        } else {
            if (modifiers > 0) {
                "\u001b[$unicodeKey;$modParam" + "u"
            } else if (keyboardState.isFlagSet(FLAG_DISAMBIGUATE_ESCAPE_CODES)) {
                "\u001b[$unicodeKey" + "u"
            } else {
                String(Character.toChars(unicodeKey))
            }
        }

        return seq.toByteArray(Charsets.UTF_8)
    }

    private fun encodeArrowKey(
        key: Int,
        modifiers: Int,
        eventType: Int,
        keyboardState: KeyboardState
    ): ByteArray? {
        val final = when (key) {
            KEY_UP -> 'A'
            KEY_DOWN -> 'B'
            KEY_RIGHT -> 'C'
            KEY_LEFT -> 'D'
            else -> return null
        }
        val seq = when {
            keyboardState.isFlagSet(FLAG_REPORT_EVENT_TYPES) && eventType != EVENT_KEY_PRESS ->
                "\u001b[1;${modifiers + 1}:$eventType$final"
            eventType == EVENT_KEY_RELEASE -> ""
            modifiers > 0 -> "\u001b[1;${modifiers + 1}$final"
            keyboardState.applicationCursorKeys -> "\u001bO$final"
            else -> "\u001b[$final"
        }
        return seq.toByteArray(Charsets.UTF_8)
    }
}
