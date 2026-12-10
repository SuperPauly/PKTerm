package com.example.data.storage

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.example.core.contracts.SettingSpec
import com.example.core.contracts.SettingsStore
import com.example.core.contracts.settingStorageValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.File

class PreferencesStore(private val dataStore: DataStore<Preferences>) : SettingsStore {
    override fun <T> observe(spec: SettingSpec<T>): Flow<T> = dataStore.data
        .map { prefs -> spec.decode(prefs.asMap().entries.firstOrNull { it.key.name == spec.key.value }?.value) }
        .distinctUntilChanged()

    override suspend fun <T> write(spec: SettingSpec<T>, value: T) {
        val key = spec.key.value
        val stored = settingStorageValue(spec.coerceOrDefault(value))
        dataStore.edit { prefs ->
            when (stored) {
                is Boolean -> prefs[booleanPreferencesKey(key)] = stored
                is Int -> prefs[intPreferencesKey(key)] = stored
                is Long -> prefs[longPreferencesKey(key)] = stored
                is Float -> prefs[floatPreferencesKey(key)] = stored
                is String -> prefs[stringPreferencesKey(key)] = stored
                else -> error("Unsupported preference type for $key")
            }
        }
    }

    override suspend fun reset(spec: SettingSpec<*>) {
        dataStore.edit { prefs ->
            prefs.asMap().keys.filter { it.name == spec.key.value }.forEach { prefs.remove(it) }
        }
    }

    enum class LegacyStore(internal val fileName: String) {
        FONT("terminal_font_preferences"),
        SPEECH("terminal_speech_preferences"),
        NOTIFICATIONS("kitty_terminal_notifications_prefs"),
        KEYBAR("vtneo_keybar_prefs"),
    }

    companion object {
        fun create(
            context: Context,
            scope: CoroutineScope,
            legacyStores: Set<LegacyStore> = LegacyStore.entries.toSet(),
            produceFile: () -> File = { context.applicationContext.preferencesDataStoreFile("settings") },
        ): PreferencesStore = PreferencesStore(
            PreferenceDataStoreFactory.create(
                migrations = legacyStores.map { LegacyPreferencesMigration(context.applicationContext, it.fileName) },
                scope = scope,
                produceFile = produceFile,
            ),
        )
    }
}

// Each sealed subtype fixes its value type; Choice returns a value from its own options.
@Suppress("UNCHECKED_CAST")
internal fun <T> SettingSpec<T>.decode(value: Any?): T = (when (this) {
    is SettingSpec.Toggle -> value as? Boolean ?: defaultValue
    is SettingSpec.IntSlider -> (value as? Int)?.let(::coerceOrDefault) ?: defaultValue
    is SettingSpec.Choice -> options.firstOrNull { settingStorageValue(it.value) == value }?.value ?: defaultValue
}) as T

private class LegacyPreferencesMigration(context: Context, name: String) : DataMigration<Preferences> {
    private val imported = booleanPreferencesKey("migration.imported.$name")
    private val migration = SharedPreferencesMigration(context, name)

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[imported] != true

    override suspend fun migrate(currentData: Preferences): Preferences {
        val migrated = if (migration.shouldMigrate(currentData)) migration.migrate(currentData) else currentData
        return migrated.toMutablePreferences().apply { this[imported] = true }
    }

    // Legacy consumers still read these files until their cutover PRs land.
    override suspend fun cleanUp() = Unit
}
