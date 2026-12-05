package com.example.core.runtime

import com.example.core.contracts.CommandId
import com.example.core.contracts.CommandScope
import com.example.core.contracts.CommandSpec
import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.ProtocolAdapter
import com.example.core.contracts.ProtocolId
import com.example.core.contracts.SettingKey
import com.example.core.contracts.SettingSpec
import com.example.core.contracts.SurfaceKind
import com.example.core.contracts.SurfaceSpec

/** Read-only index of feature contributions in registration order. */
class AppRegistry internal constructor(contributions: Iterable<FeatureContribution>) {
    private val featuresById = contributions.indexByUnique("feature", FeatureContribution::featureId)
    private val settingsByKey = featuresById.values
        .flatMap { it.settings }
        .indexByUnique("setting", SettingSpec<*>::key)
    private val commandsById = featuresById.values.flatMap { it.commands }.indexByUnique("command", CommandSpec::id)
    private val adaptersById = featuresById.values.flatMap { it.protocolAdapters }
        .indexByUnique("protocol", ProtocolAdapter::protocolId)
    private val panesByKind = featuresById.values.flatMap { it.surfaces }.groupBy(SurfaceSpec::kind)
    private val keybarCommands = commandsById.values.filter(CommandSpec::showInKeybar)

    val features: List<FeatureContribution> = featuresById.values.toList()
    val settings: List<SettingSpec<*>> = settingsByKey.values.toList()
    val commands: List<CommandSpec> = commandsById.values.toList()
    val protocolAdapters: List<ProtocolAdapter> = adaptersById.values.toList()

    fun feature(id: FeatureId): FeatureContribution? = featuresById[id]

    fun setting(key: SettingKey): SettingSpec<*>? = settingsByKey[key]

    fun command(id: CommandId): CommandSpec? = commandsById[id]

    /** More than one feature can contribute panes of the same kind. */
    fun panes(kind: SurfaceKind): List<SurfaceSpec> = panesByKind[kind].orEmpty().toList()

    /** Global keybar commands are also available in each specific scope. */
    fun keybarActions(scope: CommandScope): List<CommandSpec> =
        keybarCommands.filter { scope in it.scopes || CommandScope.GLOBAL in it.scopes }

    fun protocolAdapter(id: ProtocolId): ProtocolAdapter? = adaptersById[id]
}

fun buildAppContributions(contributions: Iterable<FeatureContribution>): AppRegistry = AppRegistry(contributions)

private fun <K, V> Iterable<V>.indexByUnique(kind: String, keyOf: (V) -> K): Map<K, V> = buildMap {
    for (value in this@indexByUnique) {
        val key = keyOf(value)
        require(!containsKey(key)) { "Duplicate $kind ID: $key" }
        this[key] = value
    }
}
