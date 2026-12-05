package com.example.core.contracts

/**
 * Pure declarative contribution contract for isolated feature plugins.
 *
 * Feature slices advertise commands, settings, and workspace surfaces through
 * [FeatureContribution] so `AppRegistry`, command palette, settings UI, and
 * adaptive workspaces can discover capabilities without hardcoding feature switchboards.
 */
interface FeatureContribution {
    val featureId: FeatureId
    val displayName: String
    val commands: List<CommandSpec>
        get() = emptyList()
    val settings: List<SettingSpec<*>>
        get() = emptyList()
    val surfaces: List<SurfaceSpec>
        get() = emptyList()
    val protocolAdapters: List<ProtocolAdapter>
        get() = emptyList()
}

data class CommandSpec(
    val id: CommandId,
    val title: String,
    val category: String = DEFAULT_CATEGORY,
    val subtitle: String = "",
    val keywords: Set<String> = emptySet(),
    val shortcutChord: String? = null,
    val scopes: Set<CommandScope> = setOf(CommandScope.GLOBAL),
    val showInKeybar: Boolean = false,
) {
    init {
        require(title.isNotBlank()) { "CommandSpec title must not be blank" }
        require(category.isNotBlank()) { "CommandSpec category must not be blank" }
        require(scopes.isNotEmpty()) { "CommandSpec scopes must not be empty" }
        require(shortcutChord == null || shortcutChord.isNotBlank()) {
            "CommandSpec shortcutChord must not be blank when provided"
        }
    }

    companion object {
        const val DEFAULT_CATEGORY: String = "General"
    }
}

enum class CommandScope {
    GLOBAL,
    TERMINAL,
    WORKSPACE,
    EDITOR,
    AGENT,
    VAULT,
    SETTINGS,
}

enum class SurfaceKind {
    TERMINAL,
    AGENT_CHAT,
    EDITOR,
    GIT_REVIEW,
    WEB_PREVIEW,
    SWARM_DECK,
    SETTINGS,
    VAULT,
}

data class SurfaceSpec(
    val kind: SurfaceKind,
    val title: String,
    val supportsMultipleInstances: Boolean = true,
    val pinToArtifactBar: Boolean = false,
) {
    init {
        require(title.isNotBlank()) { "SurfaceSpec title must not be blank" }
    }
}
