package com.example.ui.components

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.kitty.KittyProtocol
import org.json.JSONArray
import org.json.JSONObject

enum class KeyType {
    MODIFIER_CTRL,
    MODIFIER_ALT,
    KITTY_KEY,
    TEXT_SYMBOL,
    MACRO
}

data class KeybarItem(
    val id: String,
    val label: String,
    val type: KeyType,
    val kittyKeyCode: Int? = null,
    val textPayload: String? = null,
    val macroId: String? = null,
    val colorHex: String? = null,
    val icon: ImageVector? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("type", type.name)
        if (kittyKeyCode != null) put("keyCode", kittyKeyCode)
        if (textPayload != null) put("textPayload", textPayload)
        if (macroId != null) put("macroId", macroId)
        if (colorHex != null) put("colorHex", colorHex)
    }

    companion object {
        fun fromJson(json: JSONObject): KeybarItem? = try {
            val id = json.getString("id")
            val label = json.getString("label")
            val type = KeyType.valueOf(json.getString("type"))
            val keyCode = if (json.has("keyCode")) json.getInt("keyCode") else null
            val textPayload = if (json.has("textPayload")) json.getString("textPayload") else null
            val macroId = if (json.has("macroId")) json.getString("macroId") else null
            val colorHex = if (json.has("colorHex")) json.getString("colorHex") else null

            val icon = when (id) {
                "left" -> Icons.AutoMirrored.Filled.KeyboardArrowLeft
                "right" -> Icons.AutoMirrored.Filled.KeyboardArrowRight
                "up" -> Icons.Default.KeyboardArrowUp
                "down" -> Icons.Default.KeyboardArrowDown
                "enter" -> Icons.AutoMirrored.Filled.KeyboardReturn
                else -> null
            }

            KeybarItem(
                id = id,
                label = label,
                type = type,
                kittyKeyCode = keyCode,
                textPayload = textPayload,
                macroId = macroId,
                colorHex = colorHex,
                icon = icon
            )
        } catch (e: Exception) {
            null
        }
    }
}

object KeybarDefaults {

    val defaultKeys: List<KeybarItem> = listOf(
        // Core Modifiers & Controls
        KeybarItem("ctrl", "CTRL", KeyType.MODIFIER_CTRL),
        KeybarItem("alt", "ALT", KeyType.MODIFIER_ALT),
        KeybarItem("esc", "ESC", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_ESCAPE),
        KeybarItem("tab", "TAB", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_TAB),

        // Arrow keys
        KeybarItem(
            "left",
            "←",
            KeyType.KITTY_KEY,
            kittyKeyCode = KittyProtocol.KEY_LEFT,
            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft
        ),
        KeybarItem(
            "up",
            "↑",
            KeyType.KITTY_KEY,
            kittyKeyCode = KittyProtocol.KEY_UP,
            icon = Icons.Default.KeyboardArrowUp
        ),
        KeybarItem(
            "down",
            "↓",
            KeyType.KITTY_KEY,
            kittyKeyCode = KittyProtocol.KEY_DOWN,
            icon = Icons.Default.KeyboardArrowDown
        ),
        KeybarItem(
            "right",
            "→",
            KeyType.KITTY_KEY,
            kittyKeyCode = KittyProtocol.KEY_RIGHT,
            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight
        ),

        // Function Keys (F1-F12)
        KeybarItem("f1", "F1", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F1),
        KeybarItem("f2", "F2", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F2),
        KeybarItem("f3", "F3", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F3),
        KeybarItem("f4", "F4", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F4),
        KeybarItem("f5", "F5", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F5),
        KeybarItem("f6", "F6", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F6),
        KeybarItem("f7", "F7", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F7),
        KeybarItem("f8", "F8", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F8),
        KeybarItem("f9", "F9", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F9),
        KeybarItem("f10", "F10", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F10),
        KeybarItem("f11", "F11", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F11),
        KeybarItem("f12", "F12", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F12),

        // Navigation
        KeybarItem("home", "HOME", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_HOME),
        KeybarItem("end", "END", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_END),
        KeybarItem("pgup", "PGUP", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_PAGE_UP),
        KeybarItem("pgdn", "PGDN", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_PAGE_DOWN),
        KeybarItem("ins", "INS", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_INSERT),
        KeybarItem("del", "DEL", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_DELETE),

        // Common symbols
        KeybarItem("pipe", "|", KeyType.TEXT_SYMBOL, textPayload = "|"),
        KeybarItem("slash", "/", KeyType.TEXT_SYMBOL, textPayload = "/"),
        KeybarItem("backslash", "\\", KeyType.TEXT_SYMBOL, textPayload = "\\"),
        KeybarItem("tilde", "~", KeyType.TEXT_SYMBOL, textPayload = "~"),
        KeybarItem("dollar", "$", KeyType.TEXT_SYMBOL, textPayload = "$"),
        KeybarItem("backtick", "`", KeyType.TEXT_SYMBOL, textPayload = "`"),
        KeybarItem("colon", ":", KeyType.TEXT_SYMBOL, textPayload = ":"),
        KeybarItem("semicolon", ";", KeyType.TEXT_SYMBOL, textPayload = ";"),
        KeybarItem("equal", "=", KeyType.TEXT_SYMBOL, textPayload = "="),
        KeybarItem("dash", "-", KeyType.TEXT_SYMBOL, textPayload = "-"),
        KeybarItem("underscore", "_", KeyType.TEXT_SYMBOL, textPayload = "_"),
        KeybarItem("plus", "+", KeyType.TEXT_SYMBOL, textPayload = "+"),
        KeybarItem("asterisk", "*", KeyType.TEXT_SYMBOL, textPayload = "*"),
        KeybarItem("brace_open", "{", KeyType.TEXT_SYMBOL, textPayload = "{"),
        KeybarItem("brace_close", "}", KeyType.TEXT_SYMBOL, textPayload = "}"),
        KeybarItem("bracket_open", "[", KeyType.TEXT_SYMBOL, textPayload = "["),
        KeybarItem("bracket_close", "]", KeyType.TEXT_SYMBOL, textPayload = "]"),
        KeybarItem("paren_open", "(", KeyType.TEXT_SYMBOL, textPayload = "("),
        KeybarItem("paren_close", ")", KeyType.TEXT_SYMBOL, textPayload = ")"),
        KeybarItem("angle_open", "<", KeyType.TEXT_SYMBOL, textPayload = "<"),
        KeybarItem("angle_close", ">", KeyType.TEXT_SYMBOL, textPayload = ">"),
        KeybarItem("quote_double", "\"", KeyType.TEXT_SYMBOL, textPayload = "\""),
        KeybarItem("quote_single", "'", KeyType.TEXT_SYMBOL, textPayload = "'"),
        KeybarItem("at", "@", KeyType.TEXT_SYMBOL, textPayload = "@"),
        KeybarItem("hash", "#", KeyType.TEXT_SYMBOL, textPayload = "#"),
        KeybarItem("exclamation", "!", KeyType.TEXT_SYMBOL, textPayload = "!"),
        KeybarItem("question", "?", KeyType.TEXT_SYMBOL, textPayload = "?"),
        KeybarItem(
            "enter",
            "ENTER",
            KeyType.KITTY_KEY,
            kittyKeyCode = KittyProtocol.KEY_ENTER,
            icon = Icons.AutoMirrored.Filled.KeyboardReturn
        )
    )

    // Complete catalogue of all Kitty Keyboard Protocol keys ready to add to keybar
    val allAvailableKittyProtocolKeys: List<KeybarItem> by lazy {
        KittyProtocol.allKittyKeys.map { desc ->
            KeybarItem(
                id = "kitty_${desc.code}",
                label = desc.label,
                type = KeyType.KITTY_KEY,
                kittyKeyCode = desc.code
            )
        }
    }

    private const val PREFS_NAME = "vtneo_keybar_prefs"
    private const val PREF_KEY_ITEMS_JSON = "key_items_json_v2"

    fun loadSavedKeyOrder(context: Context): List<KeybarItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(PREF_KEY_ITEMS_JSON, null) ?: return defaultKeys
        return try {
            val array = JSONArray(jsonStr)
            val items = mutableListOf<KeybarItem>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                KeybarItem.fromJson(obj)?.let {
                    items.add(it)
                    Unit
                }
            }
            if (items.isEmpty()) defaultKeys else items
        } catch (e: Exception) {
            defaultKeys
        }
    }

    fun saveKeyOrder(context: Context, keys: List<KeybarItem>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val array = JSONArray()
        for (k in keys) {
            array.put(k.toJson())
        }
        prefs.edit().putString(PREF_KEY_ITEMS_JSON, array.toString()).apply()
    }
}
