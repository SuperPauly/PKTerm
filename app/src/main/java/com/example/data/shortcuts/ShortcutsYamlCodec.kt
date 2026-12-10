package com.example.data.shortcuts

object ShortcutsYamlCodec {
    /**
     * Serializes the ANSI keycode reference catalog and all shortcut entries into a well-formatted
     * `shortcuts.yml` document.
     */
    fun serializeToYaml(entries: List<ShortcutEntry>, ansiKeycodeCatalog: List<AnsiKeycodeEntry>): String {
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
    fun parseFromYaml(yamlContent: String, newId: () -> String): List<ShortcutEntry> {
        val result = mutableListOf<ShortcutEntry>()
        var currentSection = ""
        var currentMap = mutableMapOf<String, String>()

        fun flushCurrentShortcut() {
            if (currentSection == "shortcuts") {
                parseEntry(currentMap, newId)?.let { result += it }
            }
            currentMap.clear()
        }

        for (rawLine in yamlContent.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            if (!rawLine.first().isWhitespace() && trimmed.endsWith(":")) {
                flushCurrentShortcut()
                currentSection = trimmed.removeSuffix(":").trim()
            } else if (currentSection == "shortcuts") {
                if (trimmed.startsWith("- ")) flushCurrentShortcut()
                parseKeyValueLine(trimmed.removePrefix("- ").trim())?.let { (key, value) -> currentMap[key] = value }
            }
        }
        flushCurrentShortcut()
        return result
    }

    private fun parseEntry(fields: Map<String, String>, newId: () -> String): ShortcutEntry? {
        val name = fields["name"]?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val type = ShortcutPayloadType.fromYaml(fields["type"] ?: "snippet")
        val output = fields["output"].orEmpty()
        val scope = if (type == ShortcutPayloadType.ACTION) PaletteCategory.IN_APP else PaletteCategory.IN_SERVER
        val defaultsToTerminal = scope == PaletteCategory.IN_SERVER || InAppActionId.fromId(output)?.terminalOnly == true
        return ShortcutEntry(
            id = fields["id"]?.takeUnless(String::isBlank) ?: newId(),
            name = name,
            description = fields["description"].orEmpty(),
            category = scope,
            shortcut = fields["shortcut"].orEmpty(),
            type = type,
            output = output,
            autoExecute = fields["auto_execute"]?.toBooleanStrictOrNull() ?: true,
            pinToKeybar = fields["pin_to_keybar"]?.toBooleanStrictOrNull() ?: false,
            terminalOnly = fields["terminal_only"]?.toBooleanStrictOrNull() ?: defaultsToTerminal,
        )
    }

    private fun parseKeyValueLine(line: String): Pair<String, String>? {
        val colonIdx = line.indexOf(':')
        if (colonIdx <= 0) return null
        val key = line.substring(0, colonIdx).trim()
        var value = line.substring(colonIdx + 1).trim()
        if (value.length >= 2 && value.first() in "\"'" && value.first() == value.last()) {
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
