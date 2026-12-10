package com.example.feature.voice

import com.example.core.contracts.FeatureContribution
import com.example.core.contracts.FeatureId
import com.example.core.contracts.SettingKey
import com.example.core.contracts.SettingSpec
import com.example.speech.AccelerationMode
import com.example.speech.CpuCorePreference

object VoicePlugin : FeatureContribution {
    override val featureId = FeatureId("voice")
    override val displayName = "Voice"
    val accelerationMode = SettingSpec.Choice(
        key = SettingKey("voice.acceleration_mode"),
        title = "Hardware Acceleration Delegate",
        group = "Audio and Speech",
        options = AccelerationMode.entries.map { SettingSpec.ChoiceOption(it, it.name) },
        defaultValue = AccelerationMode.AUTO,
    )

    val cpuCorePreference = SettingSpec.Choice(
        key = SettingKey("voice.cpu_core_preference"),
        title = "CPU Thread Allocation",
        group = "Audio and Speech",
        options = CpuCorePreference.entries.map { SettingSpec.ChoiceOption(it, it.name) },
        defaultValue = CpuCorePreference.AUTO,
    )

    override val settings = listOf<SettingSpec<*>>(accelerationMode, cpuCorePreference)
}
