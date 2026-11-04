package com.example.ui.settings

import android.app.Activity
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.security.BiometricKeyGate
import com.example.data.shortcuts.CommandPaletteTriggerConfig
import com.example.data.shortcuts.ShortcutsYamlManager
import com.example.data.shortcuts.TouchGestureTrigger
import com.example.kitty.Osc9PolicyConfig
import com.example.kitty.OscCommandPolicy
import com.example.speech.AccelerationMode
import com.example.speech.CpuCorePreference
import com.example.theme.RainglowTheme
import com.example.ui.terminal.NotificationDisplayMode
import com.example.ui.terminal.TerminalNotificationConfig
import com.example.ui.terminal.TerminalNotificationManager
import com.example.ui.terminal.TerminalOscNotification
import com.example.ui.terminal.TerminalSoundPlayer
import com.example.ui.terminal.TerminalSpeechManager

@Composable
fun SettingsSubmenuNavigationCard(
    title: String,
    subtitle: String,
    badgeText: String,
    icon: ImageVector,
    theme: RainglowTheme,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = theme.ansiCyan.copy(alpha = 0.16f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = theme.ansiCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = theme.ansiGreen.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = badgeText,
                                color = theme.ansiGreen,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Open $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun OscAccordionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    theme: RainglowTheme,
    testTag: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = theme.ansiCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = subtitle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = theme.ansiCyan
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                ) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                    content()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OscSettingsSubWindow(
    context: Context,
    theme: RainglowTheme,
    notifConfig: TerminalNotificationConfig
) {
    var accordionNotificationsExpanded by remember { mutableStateOf(true) }
    var accordionOsc9PoliciesExpanded by remember { mutableStateOf(false) }
    var accordionOsc52Osc88Expanded by remember { mutableStateOf(false) }
    var accordionSbqueryExpanded by remember { mutableStateOf(false) }

    val policyConfig = notifConfig.osc9PolicyConfig

    fun updateOsc9Policies(transform: (Osc9PolicyConfig) -> Osc9PolicyConfig) {
        val next = transform(policyConfig)
        TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = next)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "OSC & Terminal Protocol Accordions",
            style = MaterialTheme.typography.labelLarge,
            color = theme.ansiCyan,
            fontWeight = FontWeight.Bold
        )

        OscAccordionCard(
            title = "OSC Notifications & Delivery Routing",
            subtitle = "OSC 99, 9, 777, 7501, 133 & OSC 8 hyperlinks",
            icon = Icons.Default.NotificationsActive,
            expanded = accordionNotificationsExpanded,
            onToggle = { accordionNotificationsExpanded = !accordionNotificationsExpanded },
            theme = theme,
            testTag = "osc_accordion_notifications"
        ) {
            OscToggleRow(
                title = "Enable OSC Notifications & Popups",
                subtitle = "Process OSC 99 (Kitty), OSC 9 (iTerm2/ConEmu), and OSC 777 escapes",
                checked = notifConfig.popupEnabled,
                enabled = true,
                theme = theme,
                testTag = "osc_notifications_master_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, popupEnabled = enabled)
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Notification Routing Mode",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NotificationDisplayMode.entries.forEach { mode ->
                    FilterChip(
                        selected = notifConfig.displayMode == mode,
                        onClick = {
                            TerminalNotificationManager.updateConfig(context, displayMode = mode)
                        },
                        enabled = notifConfig.popupEnabled,
                        label = { Text(mode.name.replace('_', ' '), fontSize = 10.sp) },
                        modifier = Modifier.testTag("osc_delivery_mode_${mode.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            OscToggleRow(
                title = "Desktop Notifications Policy (OSC 9 / 99 / 777)",
                subtitle = "Allow shell scripts to post notifications",
                checked = policyConfig.desktopNotification == OscCommandPolicy.ALLOW,
                enabled = notifConfig.popupEnabled,
                theme = theme,
                testTag = "osc_desktop_notifications_switch"
            ) { enabled ->
                updateOsc9Policies {
                    it.copy(desktopNotification = if (enabled) OscCommandPolicy.ALLOW else OscCommandPolicy.IGNORE)
                }
            }

            OscToggleRow(
                title = "Kitty Notifications (OSC 99)",
                subtitle = "Structured title, body, urgency & icon payloads",
                checked = notifConfig.osc99Enabled,
                enabled = notifConfig.popupEnabled,
                theme = theme,
                testTag = "osc99_protocol_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc99Enabled = enabled)
            }

            OscToggleRow(
                title = "iTerm2 / ConEmu Notifications (OSC 9)",
                subtitle = "Standard single-line OSC 9 desktop alerts",
                checked = notifConfig.osc9Enabled,
                enabled = notifConfig.popupEnabled,
                theme = theme,
                testTag = "osc9_protocol_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc9Enabled = enabled)
            }

            OscToggleRow(
                title = "rxvt / urxvt Notifications (OSC 777;notify)",
                subtitle = "Legacy OSC 777;notify;title;body sequences",
                checked = notifConfig.osc777Enabled,
                enabled = notifConfig.popupEnabled,
                theme = theme,
                testTag = "osc777_protocol_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc777Enabled = enabled)
            }

            OscToggleRow(
                title = "Clickable Hyperlinks (OSC 8)",
                subtitle = "Render file/URL hyperlinks on canvas",
                checked = notifConfig.osc8HyperlinksEnabled,
                enabled = true,
                theme = theme,
                testTag = "osc8_hyperlinks_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc8HyperlinksEnabled = enabled)
            }

            OscToggleRow(
                title = "AI Agent Attention Alerts (OSC 7501)",
                subtitle = "Notify when Claude Code / Aider awaits input",
                checked = notifConfig.osc7501Notifications,
                enabled = notifConfig.popupEnabled,
                theme = theme,
                testTag = "osc7501_alerts_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc7501Notifications = enabled)
            }

            OscToggleRow(
                title = "Long-Running Command Alerts (OSC 133;D)",
                subtitle = "Alert when backgrounded command finishes (>10s)",
                checked = notifConfig.osc133Notifications,
                enabled = notifConfig.popupEnabled,
                theme = theme,
                testTag = "osc133_alerts_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc133Notifications = enabled)
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    TerminalNotificationManager.dispatchNotification(
                        context = context,
                        event = TerminalOscNotification(
                            oscCode = 99,
                            title = "OSC 99 Test Alert",
                            message = "Test notification dispatched from OSC Settings window."
                        )
                    )
                },
                enabled = notifConfig.popupEnabled,
                modifier = Modifier.fillMaxWidth().testTag("send_test_osc_notification_button")
            ) {
                Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Send Test OSC Notification", fontSize = 12.sp)
            }
        }

        OscAccordionCard(
            title = "ConEmu OSC 9 Security Policies (9;1 – 9;12)",
            subtitle = "Per-subcode Allow, Ask, Ignore, or Block firewall",
            icon = Icons.Default.Shield,
            expanded = accordionOsc9PoliciesExpanded,
            onToggle = { accordionOsc9PoliciesExpanded = !accordionOsc9PoliciesExpanded },
            theme = theme,
            testTag = "osc_accordion_conemu_policies"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Sub-code Policy Controls", color = theme.ansiCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = {
                        TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = Osc9PolicyConfig())
                    },
                    modifier = Modifier.testTag("reset_osc9_policies_button")
                ) {
                    Text("Reset Defaults", color = theme.ansiCyan, fontSize = 11.sp)
                }
            }
            OscPolicyControlRow(
                "OSC 9;1 (Sleep / Delay)",
                "Pause output stream processing",
                policyConfig.sleep9_1,
                theme,
                "osc9_1"
            ) { p -> updateOsc9Policies { it.copy(sleep9_1 = p) } }
            OscPolicyControlRow(
                "OSC 9;2 (MessageBox Modal)",
                "Show interactive modal dialog",
                policyConfig.messageBox9_2,
                theme,
                "osc9_2"
            ) { p -> updateOsc9Policies { it.copy(messageBox9_2 = p) } }
            OscPolicyControlRow(
                "OSC 9;3 (Tab Title Change)",
                "Set session tab title",
                policyConfig.tabTitle9_3,
                theme,
                "osc9_3"
            ) { p -> updateOsc9Policies { it.copy(tabTitle9_3 = p) } }
            OscPolicyControlRow(
                "OSC 9;4 (Progress Bar State)",
                "Normal, Error, Indeterminate, Paused",
                policyConfig.progress9_4,
                theme,
                "osc9_4"
            ) { p -> updateOsc9Policies { it.copy(progress9_4 = p) } }
            OscPolicyControlRow(
                "OSC 9;5 (Wait Input / Key Trigger)",
                "Wait input event notification",
                policyConfig.waitKey9_5,
                theme,
                "osc9_5"
            ) { p -> updateOsc9Policies { it.copy(waitKey9_5 = p) } }
            OscPolicyControlRow(
                "OSC 9;6 (GuiMacro Execution)",
                "Execute ConEmu macro commands (High Risk)",
                policyConfig.runMacro9_6,
                theme,
                "osc9_6"
            ) { p -> updateOsc9Policies { it.copy(runMacro9_6 = p) } }
            OscPolicyControlRow(
                "OSC 9;9 / 9;12 (CWD & Prompt Sync)",
                "Update terminal working directory & prompt start",
                policyConfig.cwd9_9,
                theme,
                "osc9_9"
            ) { p -> updateOsc9Policies { it.copy(cwd9_9 = p, promptStart9_12 = p) } }
            OscPolicyControlRow(
                "OSC 9;10 (Request X11/Term Focus)",
                "Bring terminal session tab to foreground",
                policyConfig.xtermEmulation9_10,
                theme,
                "osc9_10"
            ) { p -> updateOsc9Policies { it.copy(xtermEmulation9_10 = p) } }
        }

        OscAccordionCard(
            title = "OSC 52 Clipboard & OSC 88 Session Resume",
            subtitle = "Clipboard read/write policies & shell session tokens",
            icon = Icons.Default.ContentPaste,
            expanded = accordionOsc52Osc88Expanded,
            onToggle = { accordionOsc52Osc88Expanded = !accordionOsc52Osc88Expanded },
            theme = theme,
            testTag = "osc_accordion_52_88"
        ) {
            OscToggleRow(
                title = "Allow Remote Clipboard Write (OSC 52;c;<base64>)",
                subtitle = "Let remote tmux / Neovim copy text directly to Android clipboard",
                checked = notifConfig.osc52ClipboardWriteEnabled,
                enabled = true,
                theme = theme,
                testTag = "osc52_write_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc52ClipboardWriteEnabled = enabled)
            }
            OscToggleRow(
                title = "Require Confirmation on Clipboard Read (OSC 52;c;?)",
                subtitle = "Prompt before remote host reads Android clipboard",
                checked = notifConfig.osc52ReadPromptEnabled,
                enabled = true,
                theme = theme,
                testTag = "osc52_read_prompt_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc52ReadPromptEnabled = enabled)
            }
            OscToggleRow(
                title = "Prompt Before OSC 88 Session Resume",
                subtitle = "Confirm before executing remote shell resume commands",
                checked = notifConfig.osc88ResumePromptEnabled,
                enabled = true,
                theme = theme,
                testTag = "osc88_resume_prompt_switch"
            ) { enabled ->
                TerminalNotificationManager.updateConfig(context, osc88ResumePromptEnabled = enabled)
            }
        }

        OscAccordionCard(
            title = "DEC Mode 2034 — Scrollback Buffer Query (SBQUERY)",
            subtitle = "DCS > Ps q readback policy & line limit",
            icon = Icons.Default.History,
            expanded = accordionSbqueryExpanded,
            onToggle = { accordionSbqueryExpanded = !accordionSbqueryExpanded },
            theme = theme,
            testTag = "osc_accordion_sbquery"
        ) {
            OscPolicyControlRow(
                title = "SBQUERY Policy (DCS > Ps q)",
                subtitle = "Controls whether programs can read scrollback lines",
                currentPolicy = notifConfig.decMode2034Policy,
                theme = theme,
                tagPrefix = "sbquery"
            ) { policy ->
                TerminalNotificationManager.updateConfig(context, decMode2034Policy = policy)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Max Scrollback Query Lines: ${notifConfig.decMode2034MaxLines} lines",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Slider(
                value = notifConfig.decMode2034MaxLines.toFloat(),
                onValueChange = {
                    TerminalNotificationManager.updateConfig(context, decMode2034MaxLines = it.toInt())
                },
                valueRange = 50f..2000f,
                modifier = Modifier.testTag("sbquery_max_lines_slider")
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
fun OscToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    theme: RainglowTheme,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OscPolicyControlRow(
    title: String,
    subtitle: String,
    currentPolicy: OscCommandPolicy,
    theme: RainglowTheme,
    tagPrefix: String,
    onPolicyChange: (OscCommandPolicy) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
        Spacer(modifier = Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OscCommandPolicy.entries.forEach { policy ->
                FilterChip(
                    selected = currentPolicy == policy,
                    onClick = { onPolicyChange(policy) },
                    label = { Text(policy.wireName.uppercase(), fontSize = 10.sp) },
                    modifier = Modifier.testTag("${tagPrefix}_policy_${policy.name.lowercase()}")
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaletteAndShortcutsSubWindow(
    context: Context,
    theme: RainglowTheme,
    triggerConfig: CommandPaletteTriggerConfig,
    onOpenShortcutManager: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("command_palette_settings_card")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    "VS Code Top-Centered Command Palette (70% × 40%)",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    "Configure triggers for the non-blocking top-centered Command Palette overlay.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                OscToggleRow(
                    title = "Hardware Keyboard Shortcut (${triggerConfig.formatKeyboardShortcutBadge()})",
                    subtitle = "Trigger Command Palette from hardware or Bluetooth keyboards",
                    checked = triggerConfig.keyboardShortcutEnabled,
                    enabled = true,
                    theme = theme,
                    testTag = "palette_keyboard_shortcut_switch"
                ) { enabled ->
                    ShortcutsYamlManager.updateTriggerConfig(context, keyboardShortcutEnabled = enabled)
                }

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = triggerConfig.requiresCtrl,
                        onClick = {
                            ShortcutsYamlManager.updateTriggerConfig(
                                context,
                                requiresCtrl = !triggerConfig.requiresCtrl
                            )
                        },
                        label = { Text("Ctrl", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = triggerConfig.requiresAlt,
                        onClick = {
                            ShortcutsYamlManager.updateTriggerConfig(
                                context,
                                requiresAlt = !triggerConfig.requiresAlt
                            )
                        },
                        label = { Text("Alt", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = triggerConfig.requiresShift,
                        onClick = {
                            ShortcutsYamlManager.updateTriggerConfig(
                                context,
                                requiresShift = !triggerConfig.requiresShift
                            )
                        },
                        label = { Text("Shift", fontSize = 11.sp) }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Custom Shortcut Key Letter",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Single letter combined with modifiers",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp
                        )
                    }
                    OutlinedTextField(
                        value = triggerConfig.shortcutKey,
                        onValueChange = { input ->
                            val clean = input.trim().uppercase().takeLast(1)
                            if (clean.isNotEmpty() && clean[0] in 'A'..'Z') {
                                ShortcutsYamlManager.updateTriggerConfig(context, shortcutKey = clean)
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.width(68.dp).testTag("command_menu_shortcut_key_input")
                    )
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                OscToggleRow(
                    "Touch Gesture Trigger",
                    triggerConfig.touchGestureType.description,
                    triggerConfig.touchGestureEnabled,
                    true,
                    theme,
                    "palette_touch_gesture_switch"
                ) {
                    ShortcutsYamlManager.updateTriggerConfig(context, touchGestureEnabled = it)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TouchGestureTrigger.entries.forEach { gesture ->
                        FilterChip(
                            selected = triggerConfig.touchGestureType == gesture,
                            onClick = { ShortcutsYamlManager.updateTriggerConfig(context, touchGestureType = gesture) },
                            label = { Text(gesture.label, fontSize = 10.sp) }
                        )
                    }
                }
                OscToggleRow(
                    "Draggable Floating Action Button",
                    "Show floating Command Palette trigger button",
                    triggerConfig.floatingButtonEnabled,
                    true,
                    theme,
                    "palette_floating_button_switch"
                ) {
                    ShortcutsYamlManager.updateTriggerConfig(context, floatingButtonEnabled = it)
                }
                OscToggleRow(
                    "Top App Bar Command Icon",
                    "Show Command Palette icon in screen headers",
                    triggerConfig.topBarButtonEnabled,
                    true,
                    theme,
                    "palette_topbar_button_switch"
                ) {
                    ShortcutsYamlManager.updateTriggerConfig(context, topBarButtonEnabled = it)
                }
                OscToggleRow(
                    "Terminal Keybar CMD Button",
                    "Show CMD button on the Quick Keys bar",
                    triggerConfig.keybarButtonEnabled,
                    true,
                    theme,
                    "palette_keybar_button_switch"
                ) {
                    ShortcutsYamlManager.updateTriggerConfig(context, keybarButtonEnabled = it)
                }

                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onOpenShortcutManager,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("settings_open_shortcut_manager_button")
                ) {
                    Icon(Icons.Default.KeyboardCommandKey, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Customize Keybindings & Shortcuts (shortcuts.yml)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
fun SecurityAndPrivacySubWindow(
    context: Context,
    theme: RainglowTheme,
    notifConfig: TerminalNotificationConfig
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                OscToggleRow(
                    title = "Screen Capture Protection (FLAG_SECURE)",
                    subtitle = "Block screenshots, screen recordings & hide preview in Android Recents",
                    checked = notifConfig.flagSecureEnabled,
                    enabled = true,
                    theme = theme,
                    testTag = "flag_secure_switch"
                ) { enabled ->
                    TerminalNotificationManager.updateConfig(context, flagSecureEnabled = enabled)
                    BiometricKeyGate.applyWindowFlagSecure((context as? Activity)?.window, enabled)
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                OscToggleRow(
                    title = "Biometric Gate for SSH Private Keys",
                    subtitle = "Require fingerprint/device credential before decrypting private keys",
                    checked = notifConfig.biometricKeyGateEnabled,
                    enabled = true,
                    theme = theme,
                    testTag = "biometric_key_gate_switch"
                ) { enabled ->
                    TerminalNotificationManager.updateConfig(context, biometricKeyGateEnabled = enabled)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioAndSpeechSubWindow(
    context: Context,
    theme: RainglowTheme,
    notifConfig: TerminalNotificationConfig
) {
    val scope = rememberCoroutineScope()
    val speechConfig by TerminalSpeechManager.configFlow.collectAsState()
    val isSpeaking by TerminalSpeechManager.isSpeaking.collectAsState()
    var testSpeechInput by remember { mutableStateOf("SSH connection established. Kitty protocol ready.") }
    var speechStatusMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    "Terminal Audio & Bell Feedback",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                OscToggleRow(
                    "Synthesized Terminal Sound Effects",
                    "Play chime on terminal alerts & notifications",
                    notifConfig.soundEnabled,
                    true,
                    theme,
                    "terminal_audio_enabled_switch"
                ) {
                    TerminalNotificationManager.updateConfig(context, soundEnabled = it)
                }
                OscToggleRow(
                    "Audible Terminal Bell (BEL / \\a)",
                    "Play synthesized chime on ASCII 0x07 bell",
                    notifConfig.speakerBellEnabled,
                    true,
                    theme,
                    "terminal_bell_sound_switch"
                ) {
                    TerminalNotificationManager.updateConfig(context, speakerBellEnabled = it)
                }
                OscToggleRow(
                    "Haptic Vibration on Bell",
                    "Vibrate for 45ms when terminal bell rings",
                    notifConfig.vibrateOnBell,
                    true,
                    theme,
                    "terminal_bell_vibrate_switch"
                ) {
                    TerminalNotificationManager.updateConfig(context, vibrateOnBell = it)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Bell Pitch: ${notifConfig.bellFrequencyHz} Hz",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 12.sp
                )
                Slider(
                    value = notifConfig.bellFrequencyHz.toFloat(),
                    onValueChange = { TerminalNotificationManager.updateConfig(context, bellFrequencyHz = it.toInt()) },
                    valueRange = 400f..1600f
                )
                OutlinedButton(
                    onClick = { TerminalSoundPlayer.playBellToneAsync(notifConfig.bellFrequencyHz, 140) },
                    modifier = Modifier.fillMaxWidth().testTag("play_test_terminal_sound_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Play Test Terminal Chime", fontSize = 12.sp)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("speech_ai_settings_card")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    "On-Device Speech AI (LiteRT STT & TTS)",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Hardware Acceleration Delegate",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AccelerationMode.entries.forEach { mode ->
                        FilterChip(
                            selected = speechConfig.accelerationMode == mode,
                            onClick = {
                                TerminalSpeechManager.updateConfig(
                                    speechConfig.copy(accelerationMode = mode)
                                )
                            },
                            label = { Text(mode.name, fontSize = 10.sp) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text("CPU Thread Allocation", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CpuCorePreference.entries.forEach { corePref ->
                        FilterChip(
                            selected = speechConfig.corePreference == corePref,
                            onClick = {
                                TerminalSpeechManager.updateConfig(
                                    speechConfig.copy(corePreference = corePref)
                                )
                            },
                            label = { Text(corePref.name, fontSize = 10.sp) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = testSpeechInput,
                    onValueChange = { testSpeechInput = it },
                    label = { Text("Test Phrase") },
                    modifier = Modifier.fillMaxWidth().testTag("speech_test_phrase_input"),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            if (isSpeaking) {
                                TerminalSpeechManager.stopSpeaking()
                                speechStatusMessage = "Speech synthesis stopped."
                            } else {
                                speechStatusMessage = "Synthesizing 24 kHz PCM stream..."
                                TerminalSpeechManager.speakStreamingText(
                                    text = testSpeechInput,
                                    scope = scope,
                                    onStart = { speechStatusMessage = "Speaking via LiteRT Phonon TTS..." },
                                    onFinish = { speechStatusMessage = "Playback complete." },
                                    onError = { err -> speechStatusMessage = "TTS info: ${err.message ?: "Model fallback"}" }
                                )
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("speak_test_phrase_button")
                    ) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isSpeaking) "Stop Speaking" else "Speak Test Phrase", fontSize = 12.sp)
                    }
                }
                speechStatusMessage?.let { msg ->
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = msg,
                        color = theme.ansiCyan,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
fun KittyProtocolSubWindow(theme: RainglowTheme) {
    val xtgettcapCapabilities = remember {
        listOf(
            "TN" to "xterm-kitty (544e -> 787465726d2d6b69747479)",
            "RGB / Tc" to "24-bit TrueColor direct RGB (8:8:8)",
            "Smulx" to "Styled underlines: single, double, curly, dotted, dashed (CSI 4:x m)",
            "Setulc" to "Underline color override (CSI 58:2::r:g:b m)",
            "Su" to "Kitty progressive keyboard & graphics extensions",
            "Ms" to "OSC 52 base64 clipboard read/write transport"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("kitty_protocol_overview_card")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    "Kitty Graphics & Keyboard Protocol (v0.49.2)",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "• Progressive Enhancement CSI > flags u (Disambiguate=1, Event Types=2, Alternate Keys=4, All Keys as Escape Codes=8, Associated Text=16)\n" +
                        "• Kitty Graphics APC _G Engine (24-bit RGB, 32-bit RGBA, PNG, Zlib o=z, Sub-cell Placement & Z-index layers)\n" +
                        "• Synchronized Output Mode ?2026 & Bracketed Paste ?2004\n" +
                        "• SGR-Pixel Mouse Reporting ?1016 & Focus Events ?1004",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("kitty_xtgettcap_diagnostics_card")
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "XTGETTCAP Terminfo Capabilities (DCS + q <hex> ST)",
                    color = theme.ansiCyan,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    text = "Automatic hex-encoded capability responses advertised to remote shells, tmux, and Neovim:",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
                xtgettcapCapabilities.forEach { (capName, capDesc) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = theme.ansiCyan.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = capName,
                                color = theme.ansiCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = capDesc,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
