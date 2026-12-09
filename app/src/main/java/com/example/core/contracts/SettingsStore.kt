package com.example.core.contracts

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

interface SettingsStore {
    fun <T> observe(spec: SettingSpec<T>): Flow<T>

    suspend fun <T> read(spec: SettingSpec<T>): T = observe(spec).first()

    suspend fun <T> write(spec: SettingSpec<T>, value: T)

    suspend fun reset(spec: SettingSpec<*>)
}
