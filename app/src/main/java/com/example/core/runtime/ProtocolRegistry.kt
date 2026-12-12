package com.example.core.runtime

import com.example.core.contracts.AcpClientPort
import com.example.core.contracts.ProtocolAdapter
import com.example.core.contracts.ProtocolCapability
import com.example.core.contracts.ProtocolId

/** Read-only protocol lookup over the adapters that features contribute to [AppRegistry]. */
class ProtocolRegistry(private val registry: AppRegistry) {
    val adapters: List<ProtocolAdapter>
        get() = registry.protocolAdapters

    fun adapter(id: ProtocolId): ProtocolAdapter? = registry.protocolAdapter(id)

    /** Null when [id] is unknown or its adapter is not an ACP client. */
    fun acp(id: ProtocolId): AcpClientPort? = adapter(id) as? AcpClientPort

    fun supporting(capability: ProtocolCapability): List<ProtocolAdapter> =
        adapters.filter { it.supports(capability) }
}
