package com.example.feature.settings

import android.content.Context
import com.example.core.contracts.SettingsStore
import com.example.kitty.OscCommandPolicy
import com.example.ui.terminal.terminalFonts
import com.example.ui.terminal.terminalNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.example.ui.terminal.UiScalePreset as LegacyUiScalePreset

class SettingsShell(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
) {
    private companion object {
        const val FONT_SIZE_SCALE = 10
    }
    private val appContext = context.applicationContext
    private val jobs = mutableListOf<Job>()

    init {
        observeTypedSettings()
        observeRuntimeSettings()
    }

    private fun observeTypedSettings() {
        jobs += scope.launch {
            settings.observe(SettingsPlugin.osc8HyperlinksEnabled).collectLatest { value ->
                appContext.terminalNotifications.updateConfig(appContext, osc8HyperlinksEnabled = value)
            }
        }
        jobs += scope.launch {
            settings.observe(SettingsPlugin.decMode2034Policy).collectLatest { value ->
                appContext.terminalNotifications.updateConfig(appContext, decMode2034Policy = value)
            }
        }
        jobs += scope.launch {
            settings.observe(SettingsPlugin.decMode2034MaxLines).collectLatest { value ->
                appContext.terminalNotifications.updateConfig(appContext, decMode2034MaxLines = value)
            }
        }
        SettingsPlugin.osc9Policy.forEach { spec ->
            jobs += scope.launch {
                settings.observe(spec).collectLatest { value ->
                    val current = appContext.terminalNotifications.getConfig(appContext).osc9PolicyConfig
                    appContext.terminalNotifications.updateConfig(
                        appContext,
                        osc9PolicyConfig = current.withPolicy(spec.key.value.substringAfterLast('_'), value),
                    )
                }
            }
        }
        jobs += scope.launch {
            settings.observe(SettingsPlugin.fontSizeSp).collectLatest { value ->
                appContext.terminalFonts.updateConfig(appContext, fontSizeSp = value / FONT_SIZE_SCALE.toFloat())
            }
        }
        jobs += scope.launch {
            settings.observe(SettingsPlugin.uiScalePreset).collectLatest { value ->
                appContext.terminalFonts.updateConfig(
                    appContext,
                    uiScalePreset = LegacyUiScalePreset.fromId(value.legacyId),
                )
            }
        }
    }

    private fun observeRuntimeSettings() {
        jobs += scope.launch {
            appContext.terminalNotifications.configFlow.collectLatest { config ->
                settings.write(SettingsPlugin.osc8HyperlinksEnabled, config.osc8HyperlinksEnabled)
                settings.write(SettingsPlugin.decMode2034Policy, config.decMode2034Policy)
                settings.write(SettingsPlugin.decMode2034MaxLines, config.decMode2034MaxLines)
                val policies = config.osc9PolicyConfig
                SettingsPlugin.osc9Policy.forEach { spec ->
                    settings.write(
                        spec,
                        policies.policyFor(spec.key.value.substringAfterLast('_')),
                    )
                }
            }
        }
        jobs += scope.launch {
            appContext.terminalFonts.configFlow.collectLatest { config ->
                settings.write(SettingsPlugin.fontSizeSp, (config.fontSizeSp * FONT_SIZE_SCALE).toInt())
                settings.write(
                    SettingsPlugin.uiScalePreset,
                    UiScalePreset.entries.firstOrNull { it.legacyId == config.uiScalePreset.id }
                        ?: UiScalePreset.SYSTEM,
                )
            }
        }
    }

    fun close() {
        jobs.forEach(Job::cancel)
        jobs.clear()
    }
}

private fun com.example.kitty.Osc9PolicyConfig.withPolicy(
    id: String,
    policy: OscCommandPolicy,
): com.example.kitty.Osc9PolicyConfig = when (id) {
    "desktop" -> copy(desktopNotification = policy)
    "9_1" -> copy(sleep9_1 = policy)
    "9_2" -> copy(messageBox9_2 = policy)
    "9_3" -> copy(tabTitle9_3 = policy)
    "9_4" -> copy(progress9_4 = policy)
    "9_5" -> copy(waitKey9_5 = policy)
    "9_6" -> copy(runMacro9_6 = policy)
    "9_7" -> copy(runProcess9_7 = policy)
    "9_8" -> copy(envVar9_8 = policy)
    "9_9" -> copy(cwd9_9 = policy)
    "9_10" -> copy(xtermEmulation9_10 = policy)
    "9_11" -> copy(comment9_11 = policy)
    "9_12" -> copy(promptStart9_12 = policy)
    else -> this
}

private fun com.example.kitty.Osc9PolicyConfig.policyFor(id: String): OscCommandPolicy = when (id) {
    "desktop" -> desktopNotification
    "9_1" -> sleep9_1
    "9_2" -> messageBox9_2
    "9_3" -> tabTitle9_3
    "9_4" -> progress9_4
    "9_5" -> waitKey9_5
    "9_6" -> runMacro9_6
    "9_7" -> runProcess9_7
    "9_8" -> envVar9_8
    "9_9" -> cwd9_9
    "9_10" -> xtermEmulation9_10
    "9_11" -> comment9_11
    "9_12" -> promptStart9_12
    else -> OscCommandPolicy.ALLOW
}
