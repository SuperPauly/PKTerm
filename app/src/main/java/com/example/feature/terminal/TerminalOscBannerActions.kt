package com.example.feature.terminal

import androidx.compose.runtime.Composable
import com.example.kitty.OscSessionSnapshot

/** Session callbacks the OSC banner stack needs; the screen supplies them so the banners stay stateless. */
internal data class TerminalOscBannerActions(
    val onDenyOsc52Read: () -> Unit,
    val onAllowOsc52Read: () -> Unit,
    val onDismissResume: () -> Unit,
    val onResume: () -> Unit,
    val onSkipSleep: () -> Unit,
    val onDismissWaitKey: () -> Unit,
    val onContinueWaitKey: () -> Unit,
    val onIgnoreMacro: () -> Unit,
    val onRunMacro: () -> Unit,
)

/** Progress bar plus the OSC 52 / 88 / 9;1 / 9;5 / 9;6 confirmation banners, rendered from the OSC snapshot. */
@Composable
internal fun TerminalOscBannerStack(
    snapshot: OscSessionSnapshot,
    osc52PromptEnabled: Boolean,
    osc88PromptEnabled: Boolean,
    actions: TerminalOscBannerActions,
) {
    TerminalOsc9ProgressBar(snapshot.progress9)

    snapshot.pendingOsc52Read?.let { request ->
        if (osc52PromptEnabled) {
            TerminalOsc52ReadBanner(request.selectionTarget, actions.onDenyOsc52Read, actions.onAllowOsc52Read)
        }
    }

    snapshot.resumeSpec88
        ?.takeIf { !it.userDismissedPrompt && !it.isExpired() && osc88PromptEnabled }
        ?.let { spec ->
            TerminalOsc88ResumeBanner("${spec.label ?: spec.id}", spec.command, actions.onDismissResume, actions.onResume)
        }

    snapshot.sleep9?.takeIf { it.durationMs > 0 }?.let { TerminalOsc9SleepBanner(it, actions.onSkipSleep) }

    if (snapshot.waitKey9.active) {
        TerminalOsc9WaitKeyBanner(snapshot.waitKey9.message, actions.onDismissWaitKey, actions.onContinueWaitKey)
    }

    snapshot.pendingMacro9_6?.let { TerminalOsc9MacroBanner(it.macroName, actions.onIgnoreMacro, actions.onRunMacro) }
}
