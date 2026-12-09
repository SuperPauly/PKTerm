package com.example.data.storage

import com.example.core.contracts.SettingKey
import com.example.core.contracts.SettingSpec
import com.example.core.contracts.SettingsStore
import com.example.core.contracts.settingStorageValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class InMemorySettingsStore : SettingsStore {
    private val values = MutableStateFlow<Map<SettingKey, Any?>>(emptyMap())

    override fun <T> observe(spec: SettingSpec<T>): Flow<T> = values
        .map { spec.decode(it[spec.key]) }
        .distinctUntilChanged()

    override suspend fun <T> write(spec: SettingSpec<T>, value: T) {
        values.update { it + (spec.key to settingStorageValue(spec.coerceOrDefault(value))) }
    }

    override suspend fun reset(spec: SettingSpec<*>) {
        values.update { it - spec.key }
    }
}
