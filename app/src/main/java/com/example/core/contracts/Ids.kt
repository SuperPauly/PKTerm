package com.example.core.contracts

/**
 * Strongly typed domain identifiers backed by `@JvmInline` value classes.
 *
 * Every identifier requires a non-blank raw string value so empty or whitespace-only
 * keys fail fast at construction boundaries rather than propagating into maps or stores.
 */

@JvmInline
value class MachineId(val value: String) {
    init {
        require(value.isNotBlank()) { "MachineId must not be blank" }
    }

    override fun toString(): String = value

    companion object {
        val LOCAL: MachineId = MachineId("local")
    }
}

@JvmInline
value class TabId(val value: String) {
    init {
        require(value.isNotBlank()) { "TabId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class PaneId(val value: String) {
    init {
        require(value.isNotBlank()) { "PaneId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class SessionId(val value: String) {
    init {
        require(value.isNotBlank()) { "SessionId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class ArtifactId(val value: String) {
    init {
        require(value.isNotBlank()) { "ArtifactId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class FeatureId(val value: String) {
    init {
        require(value.isNotBlank()) { "FeatureId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class CommandId(val value: String) {
    init {
        require(value.isNotBlank()) { "CommandId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class SettingKey(val value: String) {
    init {
        require(value.isNotBlank()) { "SettingKey must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class ProtocolId(val value: String) {
    init {
        require(value.isNotBlank()) { "ProtocolId must not be blank" }
    }

    override fun toString(): String = value
}

@JvmInline
value class AgentId(val value: String) {
    init {
        require(value.isNotBlank()) { "AgentId must not be blank" }
    }

    override fun toString(): String = value
}
