package com.example.feature.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.kitty.Osc9ProgressMode
import com.example.kitty.Osc9ProgressState
import com.example.kitty.Osc9SleepState

private const val PROGRESS_ERROR = 0xFFEF4444L
private const val PROGRESS_PAUSED = 0xFFF59E0BL
private const val PROGRESS_ACTIVE = 0xFF38BDF8L
private const val PROGRESS_PERCENT = 100f
private const val DENY_RED = 0xFFF87171L
private const val ALERT_BADGE = 0xFF0284C7L

private class BannerPalette(val background: Long, val border: Long, val body: Long)

private class BannerAction(val label: String, val tag: String, val onClick: () -> Unit)

private val RESUME = BannerPalette(background = 0xFF064E3BL, border = 0xFF10B981L, body = 0xFFA7F3D0L)
private val SLEEP = BannerPalette(background = 0xFF1E293BL, border = 0xFF38BDF8L, body = 0xFFBAE6FDL)
private val WAIT_PALETTE = BannerPalette(background = 0xFF451A03L, border = 0xFFF59E0BL, body = 0xFFFDE68AL)
private val MACRO = BannerPalette(background = 0xFF1E1B4BL, border = 0xFF38BDF8L, body = 0xFFBAE6FDL)
private val ALERT = BannerPalette(background = 0xFF0F172AL, border = 0xFF38BDF8L, body = 0xFFBAE6FDL)

/** OSC 9;4 progress strip. Renders nothing while the mode is HIDDEN. */
@Composable
internal fun TerminalOsc9ProgressBar(state: Osc9ProgressState) {
    if (state.mode == Osc9ProgressMode.HIDDEN) return
    val color = Color(
        when (state.mode) {
            Osc9ProgressMode.ERROR -> PROGRESS_ERROR
            Osc9ProgressMode.PAUSED -> PROGRESS_PAUSED
            else -> PROGRESS_ACTIVE
        }
    )
    val modifier = Modifier.fillMaxWidth().height(3.dp).testTag("osc9_progress_bar")
    if (state.mode == Osc9ProgressMode.INDETERMINATE) {
        LinearProgressIndicator(color = color, modifier = modifier)
    } else {
        LinearProgressIndicator(
            progress = { (state.progress / PROGRESS_PERCENT).coerceIn(0f, 1f) },
            color = color,
            modifier = modifier
        )
    }
}

/** OSC 88 session-resume confirmation. */
@Composable
internal fun TerminalOsc88ResumeBanner(label: String, command: String, onLater: () -> Unit, onResume: () -> Unit) {
    OscTextBanner(RESUME, "osc88_resume_prompt_banner", "Session Resume Armed (OSC 88): $label", command) {
        BannerButtons(
            secondary = BannerAction("Later", "osc88_dismiss_button", onLater),
            primary = BannerAction("Resume", "osc88_run_button", onResume),
            secondaryColor = RESUME.body
        )
    }
}

/** ConEmu OSC 9;1 sleep indicator. */
@Composable
internal fun TerminalOsc9SleepBanner(state: Osc9SleepState, onSkip: () -> Unit) {
    OscBanner(SLEEP, "osc9_sleep_banner") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Paused (${state.durationMs} ms) — OSC 9;1",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(SLEEP.body)
            )
            TextButton(onClick = onSkip, modifier = Modifier.testTag("osc9_sleep_skip_button")) {
                Text("Skip", fontSize = 11.sp, color = Color(SLEEP.border))
            }
        }
    }
}

/** ConEmu OSC 9;5 non-blocking wait-for-key prompt. */
@Composable
internal fun TerminalOsc9WaitKeyBanner(message: String, onDismiss: () -> Unit, onContinue: () -> Unit) {
    OscTextBanner(WAIT_PALETTE, "osc9_wait_key_banner", "Waiting for Key (OSC 9;5)", message) {
        BannerButtons(
            secondary = BannerAction("Dismiss", "osc9_wait_key_dismiss_button", onDismiss),
            primary = BannerAction("Continue", "osc9_wait_key_continue_button", onContinue),
            secondaryColor = WAIT_PALETTE.body
        )
    }
}

/** ConEmu OSC 9;6 remote macro confirmation. */
@Composable
internal fun TerminalOsc9MacroBanner(macroName: String, onIgnore: () -> Unit, onRun: () -> Unit) {
    OscTextBanner(
        MACRO,
        "osc9_macro_prompt_banner",
        "Remote Macro Request (OSC 9;6)",
        """Run saved macro "$macroName"?"""
    ) {
        BannerButtons(
            secondary = BannerAction("Ignore", "osc9_macro_deny_button", onIgnore),
            primary = BannerAction("Run Macro", "osc9_macro_run_button", onRun),
            secondaryColor = DENY_RED
        )
    }
}

/** In-app popup for OSC 9 / 99 / 777 / 52 / 7501 / 133 notifications. */
@Composable
internal fun TerminalInAppAlertBanner(oscCode: String, title: String, message: String, onDismiss: () -> Unit) {
    OscBanner(ALERT, "in_app_osc_notification_banner") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Color(ALERT_BADGE), shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = "OSC $oscCode",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                }
                if (message.isNotEmpty()) {
                    Text(text = message, fontSize = 11.sp, color = Color(ALERT.body))
                }
            }
            TextButton(onClick = onDismiss) {
                Text("Dismiss", fontSize = 11.sp, color = Color(ALERT.border))
            }
        }
    }
}

@Composable
private fun OscBanner(palette: BannerPalette, tag: String, content: @Composable () -> Unit) {
    Surface(
        color = Color(palette.background),
        border = BorderStroke(1.dp, Color(palette.border)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag(tag)
    ) { content() }
}

@Composable
private fun OscTextBanner(
    palette: BannerPalette,
    tag: String,
    title: String,
    body: String,
    actions: @Composable () -> Unit
) {
    OscBanner(palette, tag) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                Text(text = body, fontSize = 11.sp, color = Color(palette.body))
            }
            actions()
        }
    }
}

@Composable
private fun BannerButtons(secondary: BannerAction, primary: BannerAction, secondaryColor: Long) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = secondary.onClick, modifier = Modifier.testTag(secondary.tag)) {
            Text(secondary.label, fontSize = 11.sp, color = Color(secondaryColor))
        }
        Button(onClick = primary.onClick, modifier = Modifier.testTag(primary.tag)) {
            Text(primary.label, fontSize = 11.sp)
        }
    }
}
