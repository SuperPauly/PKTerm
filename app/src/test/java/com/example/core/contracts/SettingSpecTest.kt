package com.example.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingSpecTest {

    @Test
    fun `toggle spec preserves defaults and accepts boolean values`() {
        val spec = SettingSpec.Toggle(
            key = SettingKey("osc8.hyperlinks.enabled"),
            title = "OSC 8 Hyperlinks",
            description = "Enable clickable terminal hyperlinks",
            defaultValue = true,
        )

        assertEquals(SettingSpec.DEFAULT_GROUP, spec.group)
        assertTrue(spec.defaultValue)
        assertTrue(spec.isValid(true))
        assertTrue(spec.isValid(false))
        assertEquals(false, spec.coerceOrDefault(false))
    }

    @Test
    fun `choice spec validates options and falls back to default for invalid values`() {
        val spec = SettingSpec.Choice(
            key = SettingKey("dec2034.policy"),
            title = "DEC Mode 2034 Policy",
            group = "Terminal",
            options = listOf(
                SettingSpec.ChoiceOption(value = "allow", label = "Allow"),
                SettingSpec.ChoiceOption(value = "prompt", label = "Prompt"),
                SettingSpec.ChoiceOption(value = "deny", label = "Deny"),
            ),
            defaultValue = "prompt",
        )

        assertTrue(spec.isValid("allow"))
        assertTrue(spec.isValid("prompt"))
        assertFalse(spec.isValid("unknown"))
        assertEquals("allow", spec.coerceOrDefault("allow"))
        assertEquals("prompt", spec.coerceOrDefault("unknown"))
    }

    @Test
    fun `choice spec rejects empty options duplicate values and missing default`() {
        assertThrows(IllegalArgumentException::class.java) {
            SettingSpec.Choice(
                key = SettingKey("k1"),
                title = "Empty",
                options = emptyList<SettingSpec.ChoiceOption<String>>(),
                defaultValue = "a",
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingSpec.Choice(
                key = SettingKey("k2"),
                title = "Duplicate",
                options = listOf(
                    SettingSpec.ChoiceOption("a", "A"),
                    SettingSpec.ChoiceOption("a", "A2"),
                ),
                defaultValue = "a",
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingSpec.Choice(
                key = SettingKey("k3"),
                title = "Missing Default",
                options = listOf(SettingSpec.ChoiceOption("a", "A")),
                defaultValue = "b",
            )
        }
    }

    @Test
    fun `choice rejects values without distinct persistent representations`() {
        listOf(listOf("off", null), listOf("off", 0.5), listOf("ON", TestMode.ON)).forEach { values ->
            assertThrows(IllegalArgumentException::class.java) {
                SettingSpec.Choice(
                    key = SettingKey("mode"),
                    title = "Mode",
                    options = values.map { SettingSpec.ChoiceOption(it, it.toString()) },
                    defaultValue = values.first(),
                )
            }
        }
    }

    private enum class TestMode { ON }

    @Test
    fun `int slider validates bounds step alignment and snaps out-of-range inputs`() {
        val spec = SettingSpec.IntSlider(
            key = SettingKey("dec2034.max_lines"),
            title = "Max Lines",
            group = "Terminal",
            min = 10,
            max = 100,
            step = 10,
            unit = "lines",
            defaultValue = 50,
        )

        assertTrue(spec.isValid(10))
        assertTrue(spec.isValid(50))
        assertTrue(spec.isValid(100))
        assertFalse(spec.isValid(5))
        assertFalse(spec.isValid(15))
        assertFalse(spec.isValid(110))

        assertEquals(50, spec.coerceOrDefault(15))
        assertEquals(80, spec.coerceOrDefault(80))
        assertEquals(10, spec.snap(-20))
        assertEquals(20, spec.snap(29))
        assertEquals(100, spec.snap(250))
    }

    @Test
    fun `int slider rejects invalid range step and unaligned default`() {
        assertThrows(IllegalArgumentException::class.java) {
            SettingSpec.IntSlider(
                key = SettingKey("bad.range"),
                title = "Bad Range",
                min = 20,
                max = 10,
                defaultValue = 15,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingSpec.IntSlider(
                key = SettingKey("bad.step"),
                title = "Bad Step",
                min = 0,
                max = 10,
                step = 0,
                defaultValue = 0,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingSpec.IntSlider(
                key = SettingKey("bad.default"),
                title = "Bad Default",
                min = 10,
                max = 100,
                step = 10,
                defaultValue = 15,
            )
        }
    }
}
