package com.example.feature.terminal

import com.example.data.model.MacroEntity
import com.example.ui.components.KeyType
import com.example.ui.components.KeybarItem

/** Id of the remote-triggerable macro called [name] (case-insensitive), or null. */
internal fun List<MacroEntity>.remoteMacroId(name: String): String? =
    find { it.allowRemoteTrigger && it.name.equals(name, ignoreCase = true) }?.id

/** The OSC 9;6 request's own macro id, else the remote-triggerable macro matching [pendingName]. */
internal fun List<MacroEntity>.resolveOscMacroId(requestedId: String?, pendingName: String?): String? =
    requestedId ?: pendingName?.let { remoteMacroId(it) }

/** [current] plus a key for every keybar-pinned macro it lacks; null when nothing needs adding. */
internal fun keybarWithPinnedMacros(current: List<KeybarItem>, macros: List<MacroEntity>): List<KeybarItem>? {
    val present = current.filter { it.type == KeyType.MACRO }.mapNotNull { it.macroId }.toSet()
    val missing = macros.filter { it.addedToKeybar && it.id !in present }
    if (missing.isEmpty()) return null
    return current + missing.map {
        KeybarItem(
            id = "macro_${it.id}",
            label = it.shortcutLabel,
            type = KeyType.MACRO,
            macroId = it.id,
            colorHex = it.colorHex,
        )
    }
}
