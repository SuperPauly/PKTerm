package com.example.data.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.contracts.SettingKey
import com.example.core.contracts.SettingSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreferencesStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `defaults persist across reopen and reset`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = folder.root.resolve("settings.preferences_pb")
        val toggle = SettingSpec.Toggle(SettingKey("vibrate_enabled"), "Vibrate", defaultValue = true)
        val job = SupervisorJob()
        val store = PreferencesStore.create(context, CoroutineScope(Dispatchers.IO + job)) { file }
        try {
            assertEquals(true, store.observe(toggle).first())
            store.write(toggle, false)
        } finally {
            job.cancelAndJoin()
        }
        val reopenedJob = SupervisorJob()
        val reopened = PreferencesStore.create(context, CoroutineScope(Dispatchers.IO + reopenedJob)) { file }
        try {
            assertEquals(false, reopened.read(toggle))
            reopened.reset(toggle)
            assertEquals(true, reopened.read(toggle))
        } finally {
            reopenedJob.cancelAndJoin()
        }
    }

    @Test
    fun `imports four legacy stores and falls back for an unknown enum`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("terminal_font_preferences", 0).edit().putString("selected_font_id", "mono").commit()
        context.getSharedPreferences("terminal_speech_preferences", 0).edit()
            .putString("acceleration_mode", "REMOVED")
            .putString("cpu_core_preference", "BIG_CORES")
            .apply()
        context.getSharedPreferences("kitty_terminal_notifications_prefs", 0).edit().putBoolean("vibrate_enabled", false).commit()
        context.getSharedPreferences("vtneo_keybar_prefs", 0).edit().putString("key_items_json_v2", "[]").commit()
        val job = SupervisorJob()
        val file = folder.root.resolve("settings.preferences_pb")
        val store = PreferencesStore.create(context, CoroutineScope(Dispatchers.IO + job)) { file }
        val mode = SettingSpec.Choice(
            SettingKey("acceleration_mode"),
            "Acceleration",
            options = Mode.entries.map { SettingSpec.ChoiceOption(it, it.name) },
            defaultValue = Mode.AUTO,
        )
        try {
            assertEquals("mono", store.read(textChoice("selected_font_id", "mono")))
            assertEquals("[]", store.read(textChoice("key_items_json_v2", "[]")))
            assertEquals("BIG_CORES", store.read(textChoice("cpu_core_preference", "BIG_CORES")))
            assertEquals(false, store.read(SettingSpec.Toggle(SettingKey("vibrate_enabled"), "Vibrate", defaultValue = true)))
            assertEquals(Mode.AUTO, store.read(mode))
            store.write(mode, Mode.CPU)
            assertEquals(Mode.CPU, store.read(mode))
            assertEquals(Mode.CPU, store.observe(mode).first())
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun textChoice(key: String, option: String) = SettingSpec.Choice(
        SettingKey(key),
        key,
        options = listOf(SettingSpec.ChoiceOption("default", "Default"), SettingSpec.ChoiceOption(option, option)),
        defaultValue = "default",
    )

    private enum class Mode { AUTO, CPU }
}
