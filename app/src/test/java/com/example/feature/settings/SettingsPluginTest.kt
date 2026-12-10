package com.example.feature.settings

import com.example.core.runtime.buildAppContributions
import com.example.data.storage.InMemorySettingsStore
import com.example.kitty.OscCommandPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPluginTest {
    @Test
    fun `settings are registered with searchable groups`() {
        val registry = buildAppContributions(listOf(SettingsPlugin))

        assertEquals(SettingsPlugin.settings.size, registry.settings.size)
        assertTrue(registry.settings.any { it.title.contains("OSC 9") })
        assertTrue(registry.settings.any { it.group == SettingsPlugin.SECURITY_GROUP })
    }

    @Test
    fun `policy and scale values round trip and reset`() = runBlocking {
        val store = InMemorySettingsStore()

        store.write(SettingsPlugin.decMode2034Policy, OscCommandPolicy.IGNORE)
        store.write(SettingsPlugin.decMode2034MaxLines, 1200)
        store.write(SettingsPlugin.uiScalePreset, UiScalePreset.LARGE)

        assertEquals(OscCommandPolicy.IGNORE, store.observe(SettingsPlugin.decMode2034Policy).first())
        assertEquals(1200, store.observe(SettingsPlugin.decMode2034MaxLines).first())
        assertEquals(UiScalePreset.LARGE, store.observe(SettingsPlugin.uiScalePreset).first())

        store.reset(SettingsPlugin.uiScalePreset)
        assertEquals(UiScalePreset.SYSTEM, store.observe(SettingsPlugin.uiScalePreset).first())
    }

    @Test
    fun `bridge maps every OSC 9 policy and legacy scale id`() {
        assertEquals(OscCommandPolicy.BLOCKED, SettingsPlugin.osc9Policy
            .first { it.key.value.endsWith("9_7") }.defaultValue)
        assertEquals(OscCommandPolicy.IGNORE, SettingsPlugin.osc9Policy
            .first { it.key.value.endsWith("9_8") }.defaultValue)
        assertEquals("xsmall", UiScalePreset.SYSTEM.legacyId)
        assertEquals("small", UiScalePreset.SMALL.legacyId)
        assertEquals("large", UiScalePreset.LARGE.legacyId)
    }
}
