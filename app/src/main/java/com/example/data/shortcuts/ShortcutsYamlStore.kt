package com.example.data.shortcuts

import android.content.Context
import androidx.compose.ui.input.key.Key
import com.example.PkTermApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Instance-owned shortcut list and palette-trigger state; pure helpers stay in [ShortcutsYamlManager]. */
class ShortcutsYamlStore {
    private val _shortcutsFlow = MutableStateFlow<List<ShortcutEntry>>(ShortcutsYamlManager.defaultShortcuts)
    val shortcutsFlow: StateFlow<List<ShortcutEntry>> = _shortcutsFlow.asStateFlow()

    private val _triggerConfigFlow = MutableStateFlow(CommandPaletteTriggerConfig())
    val triggerConfigFlow: StateFlow<CommandPaletteTriggerConfig> = _triggerConfigFlow.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context?) {
        if (context == null) return
        _triggerConfigFlow.value = ShortcutsYamlManager.loadTriggerConfig(context)
        val file = ShortcutsYamlManager.getShortcutsYamlFile(context)
        if (!file.exists()) {
            ShortcutsYamlManager.persistShortcuts(context, ShortcutsYamlManager.defaultShortcuts)
            _shortcutsFlow.value = ShortcutsYamlManager.defaultShortcuts
        } else {
            val parsed = runCatching {
                ShortcutsYamlManager.parseFromYaml(file.readText(Charsets.UTF_8))
            }.getOrNull()?.takeIf { it.isNotEmpty() } ?: ShortcutsYamlManager.defaultShortcuts
            val migrated = parsed.filterNot(ShortcutsYamlManager::isLegacyTmuxSplitRight)
            if (migrated.size != parsed.size) {
                ShortcutsYamlManager.persistShortcuts(context, migrated)
            }
            _shortcutsFlow.value = migrated
        }
        initialized = true
    }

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
            ShortcutsYamlManager.saveTriggerConfig(context, updated)
        }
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
        ShortcutsYamlManager.persistShortcuts(context, current)
    }

    /**
     * Deletes a shortcut entry by ID and persists `shortcuts.yml`.
     */
    fun deleteShortcut(context: Context?, id: String) {
        val updated = _shortcutsFlow.value.filterNot { it.id == id }
        _shortcutsFlow.value = updated
        ShortcutsYamlManager.persistShortcuts(context, updated)
    }

    /**
     * Toggles whether a shortcut is pinned to the terminal keybar above the keyboard.
     */
    fun setPinnedToKeybar(context: Context?, id: String, pinned: Boolean) {
        val updated = _shortcutsFlow.value.map {
            if (it.id == id) it.copy(pinToKeybar = pinned) else it
        }
        _shortcutsFlow.value = updated
        ShortcutsYamlManager.persistShortcuts(context, updated)
    }

    /**
     * Resets `shortcuts.yml` back to the built-in default catalog.
     */
    fun resetToDefaults(context: Context?) {
        _shortcutsFlow.value = ShortcutsYamlManager.defaultShortcuts
        ShortcutsYamlManager.persistShortcuts(context, ShortcutsYamlManager.defaultShortcuts)
    }

    /**
     * Imports a YAML string into `shortcuts.yml`, returning the number of imported entries.
     */
    fun importYamlString(context: Context?, yamlContent: String): Result<Int> = runCatching {
        val parsed = ShortcutsYamlManager.parseFromYaml(yamlContent)
        require(parsed.isNotEmpty()) { "No valid shortcut entries found in YAML." }
        _shortcutsFlow.value = parsed
        ShortcutsYamlManager.persistShortcuts(context, parsed)
        parsed.size
    }

    /**
     * Exports the current `shortcuts.yml` content including the full ANSI keycode reference dictionary.
     */
    fun exportYamlString(): String = ShortcutsYamlManager.serializeToYaml(_shortcutsFlow.value)

    fun findMatchingShortcutByKeyChord(
        key: Key,
        ctrl: Boolean,
        alt: Boolean,
        shift: Boolean,
        isTerminalOpen: Boolean,
        entries: List<ShortcutEntry> = _shortcutsFlow.value
    ): ShortcutEntry? =
        ShortcutsYamlManager.findMatchingShortcutByKeyChord(key, ctrl, alt, shift, isTerminalOpen, entries)
}

fun Context.shortcutsStore(): ShortcutsYamlStore = (applicationContext as PkTermApplication).shortcutsStore
