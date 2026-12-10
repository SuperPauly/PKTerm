package com.example.feature.settings

import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.SettingKey
import com.example.core.contracts.SettingSpec
import com.example.kitty.OscCommandPolicy

enum class UiScalePreset(val legacyId: String) {
    SYSTEM("xsmall"),
    SMALL("small"),
    LARGE("large"),
}

object SettingsPlugin : FeatureContribution {
    const val SECURITY_GROUP = "Terminal security"
    private const val DISPLAY_GROUP = "Display"

    override val featureId = FeatureId("settings")
    override val displayName = "Settings"

    val osc8HyperlinksEnabled = SettingSpec.Toggle(
        key = SettingKey("terminal.osc8_hyperlinks_enabled"),
        title = "OSC 8 hyperlinks",
        description = "Allow remote sessions to create clickable hyperlinks.",
        group = SECURITY_GROUP,
        defaultValue = true,
    )

    val decMode2034Policy = SettingSpec.Choice(
        key = SettingKey("terminal.dec2034_policy"),
        title = "DEC mode 2034 policy",
        group = SECURITY_GROUP,
        options = OscCommandPolicy.entries.map { SettingSpec.ChoiceOption(it, it.name) },
        defaultValue = OscCommandPolicy.ASK,
    )

    val decMode2034MaxLines = SettingSpec.IntSlider(
        key = SettingKey("terminal.dec2034_max_lines"),
        title = "DEC mode 2034 line limit",
        group = SECURITY_GROUP,
        min = 50,
        max = 5000,
        step = 50,
        defaultValue = 500,
    )

    private val osc9Options = OscCommandPolicy.entries.map {
        SettingSpec.ChoiceOption(it, it.name)
    }

    val osc9Policy = listOf(
        osc9Spec("desktop", "Desktop notifications", OscCommandPolicy.ALLOW),
        osc9Spec("9_1", "Sleep", OscCommandPolicy.IGNORE),
        osc9Spec("9_2", "Message box", OscCommandPolicy.ASK),
        osc9Spec("9_3", "Tab title", OscCommandPolicy.ALLOW),
        osc9Spec("9_4", "Progress", OscCommandPolicy.ALLOW),
        osc9Spec("9_5", "Wait for key", OscCommandPolicy.ASK),
        osc9Spec("9_6", "Run macro", OscCommandPolicy.IGNORE),
        osc9Spec("9_7", "Run process", OscCommandPolicy.BLOCKED),
        osc9Spec("9_8", "Environment variable", OscCommandPolicy.IGNORE),
        osc9Spec("9_9", "Working directory", OscCommandPolicy.ALLOW),
        osc9Spec("9_10", "Xterm emulation", OscCommandPolicy.ALLOW),
        osc9Spec("9_11", "Comment", OscCommandPolicy.ALLOW),
        osc9Spec("9_12", "Prompt start", OscCommandPolicy.ALLOW),
    )

    private fun osc9Spec(id: String, title: String, default: OscCommandPolicy) =
        SettingSpec.Choice(
            key = SettingKey("terminal.osc9_policy_$id"),
            title = "OSC 9 $title policy",
            group = SECURITY_GROUP,
            options = osc9Options,
            defaultValue = default,
        )

    val fontSizeSp = SettingSpec.IntSlider(
        key = SettingKey("font.size_sp"),
        title = "Font size",
        group = DISPLAY_GROUP,
        min = 85,
        max = 260,
        step = 5,
        defaultValue = 115,
        unit = "sp",
    )

    val uiScalePreset = SettingSpec.Choice(
        key = SettingKey("ui.scale_preset"),
        title = "UI scale",
        group = DISPLAY_GROUP,
        options = UiScalePreset.entries.map { SettingSpec.ChoiceOption(it, it.name) },
        defaultValue = UiScalePreset.SYSTEM,
    )

    override val settings: List<SettingSpec<*>> = listOf(
        osc8HyperlinksEnabled,
        decMode2034Policy,
        decMode2034MaxLines,
    ) + osc9Policy + listOf(fontSizeSp, uiScalePreset)
}
