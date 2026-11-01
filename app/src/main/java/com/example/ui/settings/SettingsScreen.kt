package com.example.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.kitty.CursorStyle
import com.example.kitty.KittyProtocol
import com.example.speech.AccelerationMode
import com.example.speech.CpuCorePreference
import com.example.theme.RainglowTheme
import com.example.ui.components.ThemeSelectorSheet
import com.example.data.shortcuts.ShortcutsYamlManager
import com.example.data.shortcuts.TouchGestureTrigger
import com.example.ui.terminal.TerminalFontManager
import com.example.ui.terminal.TerminalFontSelectionSheet
import com.example.ui.terminal.TerminalNotificationManager
import com.example.ui.terminal.TerminalOscNotification
import com.example.ui.terminal.TerminalSoundPlayer
import com.example.ui.terminal.TerminalSpeechManager

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    currentTheme: RainglowTheme,
    onThemeChanged: (RainglowTheme) -> Unit,
    onOpenShortcutManager: () -> Unit = {},
    onOpenCommandPalette: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        TerminalFontManager.init(context)
        TerminalNotificationManager.init(context)
        TerminalSpeechManager.init(context)
        ShortcutsYamlManager.init(context)
    }
    val typographyConfig by TerminalFontManager.configFlow.collectAsState()
    val availableFonts by TerminalFontManager.availableFontsFlow.collectAsState()
    val notificationConfig by TerminalNotificationManager.configFlow.collectAsState()
    val paletteTriggerConfig by ShortcutsYamlManager.triggerConfigFlow.collectAsState()
    val speechConfig by TerminalSpeechManager.configFlow.collectAsState()
    val isSpeakingTest by TerminalSpeechManager.isSpeaking.collectAsState()
    var ttsTestStatus by remember { mutableStateOf<String?>(null) }
    val activeFont = availableFonts.find { it.id == typographyConfig.fontId }

    var showThemeSheet by remember { mutableStateOf(false) }
    var showFontSheet by remember { mutableStateOf(false) }
    var selectedCursorStyle by remember { mutableStateOf(CursorStyle.BLOCK) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Permission result handled by OS */ }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Terminal Settings & Options",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // 1. Touch Gestures & Scroll Direction Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Screen Scrolling Gesture Direction",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = if (typographyConfig.invertScrollDirection) {
                                "Active: Inverse (Natural scrolling)"
                            } else {
                                "Active: Non-Inverse (Standard terminal scrolling)"
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Switch(
                        checked = typographyConfig.invertScrollDirection,
                        onCheckedChange = { invert ->
                            TerminalFontManager.updateConfig(context, invertScrollDirection = invert)
                        },
                        modifier = Modifier.testTag("toggle_invert_scroll_switch")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !typographyConfig.invertScrollDirection,
                        onClick = { TerminalFontManager.updateConfig(context, invertScrollDirection = false) },
                        label = { Text("Non-Inverse (Standard)") },
                        modifier = Modifier.testTag("scroll_non_inverse_chip")
                    )
                    FilterChip(
                        selected = typographyConfig.invertScrollDirection,
                        onClick = { TerminalFontManager.updateConfig(context, invertScrollDirection = true) },
                        label = { Text("Inverse (Natural)") },
                        modifier = Modifier.testTag("scroll_inverse_chip")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "• Pinching inwards increases terminal font size; pinching outwards decreases font size.\n• Medium hold + swipe left switches to the left terminal tab (or Main Menu if none).\n• Medium hold + swipe right switches to the right terminal tab (or Settings if none).",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
        }

        // 2. Font Size, Pinch-to-Zoom & Nerd Font Typography Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Nerd Font & Terminal Typography",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Active: ${activeFont?.name ?: "JetBrains Mono Nerd Font"}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    OutlinedButton(onClick = { showFontSheet = true }) {
                        Icon(Icons.Default.FormatSize, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Fonts & Spacing")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Font Size (or Pinch In/Out in Terminal)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${String.format("%.1f", typographyConfig.fontSizeSp)} sp",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Slider(
                    value = typographyConfig.fontSizeSp,
                    onValueChange = { TerminalFontManager.updateConfig(context, fontSizeSp = it) },
                    valueRange = 8.5f..26f,
                    steps = 34,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_font_size_slider")
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Line Spacing / Height",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${String.format("%.2f", typographyConfig.lineSpacingMultiplier)}x",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val presets = listOf(
                        "1.0x" to 1.0f,
                        "1.15x" to 1.15f,
                        "1.30x" to 1.30f,
                        "1.45x" to 1.45f
                    )
                    for ((label, mult) in presets) {
                        val isSelected = kotlin.math.abs(typographyConfig.lineSpacingMultiplier - mult) < 0.04f
                        FilterChip(
                            selected = isSelected,
                            onClick = { TerminalFontManager.updateConfig(context, lineSpacingMultiplier = mult) },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
            }
        }

        // 3. Terminal Notifications Card (OSC 9, 99, 8, 777, 52: Pop-up, Vibrate, Sound)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Terminal Notifications (OSC 9, 99, 8, 777, 52)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Enable Pop-up, Vibrate, Sound, or any mixture of all three",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Pop-up Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pop-up Notification (Heads-Up & In-App Banner)", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text("Displays message banner when remote session emits an alert", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = notificationConfig.popupEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                            }
                            TerminalNotificationManager.updateConfig(context, popupEnabled = enabled)
                        },
                        modifier = Modifier.testTag("notif_popup_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // Vibrate Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Vibrate on Notification", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text("Triggers dual-pulse haptic vibration pattern", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = notificationConfig.vibrateEnabled,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, vibrateEnabled = enabled)
                        },
                        modifier = Modifier.testTag("notif_vibrate_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // Sound Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Play Notification Sound (Noise)", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text("Plays two-tone alert chime through Android device speakers", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = notificationConfig.soundEnabled,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, soundEnabled = enabled)
                        },
                        modifier = Modifier.testTag("notif_sound_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // OSC 7501 Program Status Notifications Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("OSC 7501 Program Status Alerts", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text("Notify when CLI agents report blocked, error, or done states", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = notificationConfig.osc7501Notifications,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, osc7501Notifications = enabled)
                        },
                        modifier = Modifier.testTag("notif_osc7501_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // OSC 133 Command Completion Notifications Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("OSC 133 Command Completion Alerts", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text("Notify when long-running shell commands finish (OSC 133;D)", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = notificationConfig.osc133Notifications,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, osc133Notifications = enabled)
                        },
                        modifier = Modifier.testTag("notif_osc133_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // OSC 52 Clipboard Read Prompt Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Prompt on OSC 52 Clipboard Read (?)", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text("Ask confirmation before a remote session reads device clipboard", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = notificationConfig.osc52ReadPromptEnabled,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, osc52ReadPromptEnabled = enabled)
                        },
                        modifier = Modifier.testTag("notif_osc52_read_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // OSC 88 Session Resume Prompt Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Prompt on OSC 88 Armed Session Resume", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text("Show 1-tap Resume banner when OSC 88 auto-resume is armed", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = notificationConfig.osc88ResumePromptEnabled,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, osc88ResumePromptEnabled = enabled)
                        },
                        modifier = Modifier.testTag("notif_osc88_prompt_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                        }
                        TerminalNotificationManager.dispatchNotification(
                            context = context,
                            event = TerminalOscNotification(
                                oscCode = 9,
                                title = "VT-Neo Test Alert",
                                message = "Pop-up=${notificationConfig.popupEnabled}, Vibrate=${notificationConfig.vibrateEnabled}, Sound=${notificationConfig.soundEnabled}"
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("test_osc_notification_button")
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Trigger Test Notification Now")
                }
            }
        }

        // 3b. OSC 9 ConEmu & iTerm2 Security Policies Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("osc9_security_policies_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "OSC 9 Security Policies (iTerm2 & ConEmu 9;1–9;12)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = "Configure Allow / Ask / Ignore policies for untrusted remote OSC 9 sequences.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))

                val osc9Cfg = notificationConfig.osc9PolicyConfig

                @Composable
                fun Osc9PolicySelectorRow(
                    title: String,
                    subtitle: String,
                    currentPolicy: com.example.kitty.OscCommandPolicy,
                    options: List<com.example.kitty.OscCommandPolicy>,
                    onSelect: (com.example.kitty.OscCommandPolicy) -> Unit
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { policy ->
                                FilterChip(
                                    selected = currentPolicy == policy,
                                    onClick = { onSelect(policy) },
                                    label = { Text(policy.wireName.uppercase(), fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }

                Osc9PolicySelectorRow(
                    title = "OSC 9 ; message (Desktop Notification)",
                    subtitle = "Unfocused system notification & focused in-app banner (rate-limited & deduped)",
                    currentPolicy = osc9Cfg.desktopNotification,
                    options = listOf(com.example.kitty.OscCommandPolicy.ALLOW, com.example.kitty.OscCommandPolicy.IGNORE),
                    onSelect = { TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = osc9Cfg.copy(desktopNotification = it)) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Osc9PolicySelectorRow(
                    title = "OSC 9;1;ms (Non-Blocking Sleep)",
                    subtitle = "Clamped 0..10000 ms indicator without blocking parser",
                    currentPolicy = osc9Cfg.sleep9_1,
                    options = listOf(com.example.kitty.OscCommandPolicy.ALLOW, com.example.kitty.OscCommandPolicy.IGNORE),
                    onSelect = { TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = osc9Cfg.copy(sleep9_1 = it)) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Osc9PolicySelectorRow(
                    title = "OSC 9;2;\"text\" (In-App Message Box)",
                    subtitle = "Queued in-app modal dialog; falls back to notification when backgrounded",
                    currentPolicy = osc9Cfg.messageBox9_2,
                    options = listOf(
                        com.example.kitty.OscCommandPolicy.ALLOW,
                        com.example.kitty.OscCommandPolicy.ASK,
                        com.example.kitty.OscCommandPolicy.IGNORE
                    ),
                    onSelect = { TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = osc9Cfg.copy(messageBox9_2 = it)) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Osc9PolicySelectorRow(
                    title = "OSC 9;3;\"text\" (Tab Title)",
                    subtitle = "Sanitized and length-capped tab title; empty restores default",
                    currentPolicy = osc9Cfg.tabTitle9_3,
                    options = listOf(com.example.kitty.OscCommandPolicy.ALLOW, com.example.kitty.OscCommandPolicy.IGNORE),
                    onSelect = { TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = osc9Cfg.copy(tabTitle9_3 = it)) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Osc9PolicySelectorRow(
                    title = "OSC 9;4;state;pct (Progress Bar)",
                    subtitle = "States 0–4, clamped 0–100%, cleared on disconnect",
                    currentPolicy = osc9Cfg.progress9_4,
                    options = listOf(com.example.kitty.OscCommandPolicy.ALLOW, com.example.kitty.OscCommandPolicy.IGNORE),
                    onSelect = { TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = osc9Cfg.copy(progress9_4 = it)) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Osc9PolicySelectorRow(
                    title = "OSC 9;5 (Wait for Key)",
                    subtitle = "Shows non-blocking 'Press Enter, Space or Esc to continue' banner",
                    currentPolicy = osc9Cfg.waitKey9_5,
                    options = listOf(
                        com.example.kitty.OscCommandPolicy.ALLOW,
                        com.example.kitty.OscCommandPolicy.ASK,
                        com.example.kitty.OscCommandPolicy.IGNORE
                    ),
                    onSelect = { TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = osc9Cfg.copy(waitKey9_5 = it)) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Osc9PolicySelectorRow(
                    title = "OSC 9;6;\"macro\" (Run Saved Macro)",
                    subtitle = "Prompts to run saved macro if marked 'allow remote trigger'",
                    currentPolicy = osc9Cfg.runMacro9_6,
                    options = listOf(
                        com.example.kitty.OscCommandPolicy.ALLOW,
                        com.example.kitty.OscCommandPolicy.ASK,
                        com.example.kitty.OscCommandPolicy.IGNORE
                    ),
                    onSelect = { TerminalNotificationManager.updateConfig(context, osc9PolicyConfig = osc9Cfg.copy(runMacro9_6 = it)) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Osc9PolicySelectorRow(
                    title = "OSC 9;9;\"path\" (Working Directory) & 9;12 (Prompt Start)",
                    subtitle = "Updates CWD without false notification; 9;12 deduplicates with OSC 133;A",
                    currentPolicy = osc9Cfg.cwd9_9,
                    options = listOf(com.example.kitty.OscCommandPolicy.ALLOW, com.example.kitty.OscCommandPolicy.IGNORE),
                    onSelect = {
                        TerminalNotificationManager.updateConfig(
                            context,
                            osc9PolicyConfig = osc9Cfg.copy(cwd9_9 = it, promptStart9_12 = it)
                        )
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    text = "• OSC 9;7 (Run Process): Always Blocked (recorded in Status Inspector)\n• OSC 9;8 (Environment Variable): Always Ignored\n• OSC 9;10 (xterm Emulation) & OSC 9;11 (Comment): Silent No-Op",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // DEC Mode 2034 Semantic Block Query (SBQUERY) Security Gate Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "DEC Mode 2034: Semantic Block Query (SBQUERY)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = "Allows remote tools to query structured command blocks with a cryptographic 4-part token. Untrusted outputs are protected by visibility watermarks and control-character escaping.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("Remote SBQUERY Access", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("Allow or block CSI ? 2034 h requests from remote hosts", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(4.dp))
                    var currentSbqueryPolicy by remember { mutableStateOf(com.example.kitty.OscCommandPolicy.ALLOW) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            com.example.kitty.OscCommandPolicy.ALLOW,
                            com.example.kitty.OscCommandPolicy.IGNORE,
                            com.example.kitty.OscCommandPolicy.BLOCKED
                        ).forEach { policy ->
                            FilterChip(
                                selected = currentSbqueryPolicy == policy,
                                onClick = { currentSbqueryPolicy = policy },
                                label = { Text(policy.wireName.uppercase(), fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }

        // Phase 18: Device Security, FLAG_SECURE & Biometric Key Gate Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("phase18_security_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Session Privacy & Biometric Key Gate",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = "Protect terminal output from screenshots/Recents thumbnails and require device authentication before unlocking SSH private keys.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Block Screenshots & Recents Preview (FLAG_SECURE)",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp
                        )
                        Text(
                            text = "Applies WindowManager.LayoutParams.FLAG_SECURE to hide terminal contents in app switcher",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = notificationConfig.flagSecureEnabled,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, flagSecureEnabled = enabled)
                        },
                        modifier = Modifier.testTag("flag_secure_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Biometric / Device-Credential SSH Key Gate",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp
                        )
                        Text(
                            text = "Require biometric or lock-screen confirmation before unlocking stored SSH private keys",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = notificationConfig.biometricKeyGateEnabled,
                        onCheckedChange = { enabled ->
                            if (!enabled) {
                                com.example.data.security.BiometricKeyGate.lockNow()
                            }
                            TerminalNotificationManager.updateConfig(context, biometricKeyGateEnabled = enabled)
                        },
                        modifier = Modifier.testTag("biometric_key_gate_switch")
                    )
                }
            }
        }

        // 4. Device Speaker Audio & Terminal Bell Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Device Speaker Audio & Terminal Bell (\\a)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Play terminal Bell and session audio out of Android speakers",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = notificationConfig.speakerBellEnabled,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, speakerBellEnabled = enabled)
                        },
                        modifier = Modifier.testTag("speaker_bell_switch")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Also Vibrate on Terminal Bell",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Switch(
                        checked = notificationConfig.vibrateOnBell,
                        onCheckedChange = { enabled ->
                            TerminalNotificationManager.updateConfig(context, vibrateOnBell = enabled)
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = {
                        TerminalSoundPlayer.playBellToneAsync(frequencyHz = notificationConfig.bellFrequencyHz)
                        if (notificationConfig.vibrateOnBell) {
                            TerminalSoundPlayer.triggerVibration(context, durationMs = 55L)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("test_speaker_bell_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Play Test Terminal Bell Out of Speakers")
                }
            }
        }

        // 5. Global Command Palette & Launch Triggers Card (shortcuts.yml)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("command_palette_settings_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Global Command Palette & Launch Triggers",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Active Shortcut: ${paletteTriggerConfig.formatKeyboardShortcutBadge()} • Backed by shortcuts.yml",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenCommandPalette,
                        modifier = Modifier.testTag("settings_launch_command_palette_button")
                    ) {
                        Text("Open Palette", fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Option 1: Keyboard Shortcut Launch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Launch via Keyboard Shortcut", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text("Trigger Command Palette anywhere using a hardware or soft keyboard chord", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = paletteTriggerConfig.keyboardShortcutEnabled,
                        onCheckedChange = { enabled ->
                            ShortcutsYamlManager.updateTriggerConfig(context, keyboardShortcutEnabled = enabled)
                        },
                        modifier = Modifier.testTag("palette_kb_shortcut_switch")
                    )
                }

                if (paletteTriggerConfig.keyboardShortcutEnabled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Modifier Keys & Assignable Key:", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = paletteTriggerConfig.requiresCtrl,
                            onClick = {
                                val next = !paletteTriggerConfig.requiresCtrl
                                ShortcutsYamlManager.updateTriggerConfig(context, requiresCtrl = next)
                                TerminalNotificationManager.updateConfig(context, commandMenuRequiresCtrl = next)
                            },
                            label = { Text("Ctrl") }
                        )
                        FilterChip(
                            selected = paletteTriggerConfig.requiresAlt,
                            onClick = {
                                ShortcutsYamlManager.updateTriggerConfig(context, requiresAlt = !paletteTriggerConfig.requiresAlt)
                            },
                            label = { Text("Alt") }
                        )
                        FilterChip(
                            selected = paletteTriggerConfig.requiresShift,
                            onClick = {
                                ShortcutsYamlManager.updateTriggerConfig(context, requiresShift = !paletteTriggerConfig.requiresShift)
                            },
                            label = { Text("Shift") }
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("P", "K", "O", "B", "SPACE", "/").forEach { keyOption ->
                            val isSelected = paletteTriggerConfig.shortcutKey.equals(keyOption, ignoreCase = true)
                            val modPrefix = buildString {
                                if (paletteTriggerConfig.requiresCtrl) append("Ctrl+")
                                if (paletteTriggerConfig.requiresAlt) append("Alt+")
                                if (paletteTriggerConfig.requiresShift) append("Shift+")
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    ShortcutsYamlManager.updateTriggerConfig(context, shortcutKey = keyOption)
                                    TerminalNotificationManager.updateConfig(context, commandMenuShortcutKey = keyOption)
                                },
                                label = { Text("$modPrefix$keyOption") }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    androidx.compose.material3.OutlinedTextField(
                        value = paletteTriggerConfig.shortcutKey,
                        onValueChange = { customKey ->
                            val cleaned = customKey.trim().uppercase().take(5)
                            if (cleaned.isNotEmpty()) {
                                ShortcutsYamlManager.updateTriggerConfig(context, shortcutKey = cleaned)
                                TerminalNotificationManager.updateConfig(context, commandMenuShortcutKey = cleaned)
                            }
                        },
                        label = { Text("Custom Shortcut Key (A-Z, 0-9, SPACE, /)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("palette_custom_shortcut_key_input")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // Option 2: Touch Gestures
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Launch via Touch Gestures", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(paletteTriggerConfig.touchGestureType.description, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = paletteTriggerConfig.touchGestureEnabled,
                        onCheckedChange = { enabled ->
                            ShortcutsYamlManager.updateTriggerConfig(context, touchGestureEnabled = enabled)
                        },
                        modifier = Modifier.testTag("palette_gesture_switch")
                    )
                }

                if (paletteTriggerConfig.touchGestureEnabled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TouchGestureTrigger.entries.forEach { gestureOption ->
                            FilterChip(
                                selected = paletteTriggerConfig.touchGestureType == gestureOption,
                                onClick = {
                                    ShortcutsYamlManager.updateTriggerConfig(context, touchGestureType = gestureOption)
                                },
                                label = { Text(gestureOption.label, fontSize = 11.5.sp) }
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // Option 3: Floating Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Floating Command Palette Button", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text("Displays a quick-launch floating pill button across all app screens", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = paletteTriggerConfig.floatingButtonEnabled,
                        onCheckedChange = { enabled ->
                            ShortcutsYamlManager.updateTriggerConfig(context, floatingButtonEnabled = enabled)
                        },
                        modifier = Modifier.testTag("palette_floating_button_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // Option 4: Top Bar Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Button on Top Bar", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text("Shows the Command Palette shortcut badge in the top toolbar", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = paletteTriggerConfig.topBarButtonEnabled,
                        onCheckedChange = { enabled ->
                            ShortcutsYamlManager.updateTriggerConfig(context, topBarButtonEnabled = enabled)
                        },
                        modifier = Modifier.testTag("palette_topbar_button_switch")
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // Option 5: Button on the Bar Above the Keyboard (Keybar)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Button on Bar Above Keyboard", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text("Adds a 1-tap ⌘ Command Palette button directly on the quick keybar", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = paletteTriggerConfig.keybarButtonEnabled,
                        onCheckedChange = { enabled ->
                            ShortcutsYamlManager.updateTriggerConfig(context, keybarButtonEnabled = enabled)
                        },
                        modifier = Modifier.testTag("palette_keybar_button_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onOpenShortcutManager,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_open_shortcut_manager_button")
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Manage Shortcuts & shortcuts.yml")
                }
            }
        }

        // 6. Rainglow Theme Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Rainglow Theme",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Active: ${currentTheme.name}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedButton(onClick = { showThemeSheet = true }) {
                        Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Change Theme")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Live Preview Box
                Surface(
                    color = currentTheme.background,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "kitty@android:~$ tmux new -A -s main",
                            color = currentTheme.foreground,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val sampleColors = listOf(
                                currentTheme.ansiRed,
                                currentTheme.ansiGreen,
                                currentTheme.ansiYellow,
                                currentTheme.ansiBlue,
                                currentTheme.ansiMagenta,
                                currentTheme.ansiCyan
                            )
                            for (c in sampleColors) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(c)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 7. Cursor Style Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Cursor Style",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedCursorStyle == CursorStyle.BLOCK,
                        onClick = { selectedCursorStyle = CursorStyle.BLOCK },
                        label = { Text("Block █") }
                    )
                    FilterChip(
                        selected = selectedCursorStyle == CursorStyle.UNDERLINE,
                        onClick = { selectedCursorStyle = CursorStyle.UNDERLINE },
                        label = { Text("Underline   ") }
                    )
                    FilterChip(
                        selected = selectedCursorStyle == CursorStyle.BAR,
                        onClick = { selectedCursorStyle = CursorStyle.BAR },
                        label = { Text("Bar |") }
                    )
                }
            }
        }

        // 8. Kitty Terminal Protocol Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Kitty Terminal Protocol & Terminfo",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Version ${KittyProtocol.PROTOCOL_VERSION} • Auto-Terminfo Enabled",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Features progressive keyboard enhancement (CSI u), XTGETTCAP DCS terminfo responder for tmux, automatic ~/.terminfo provisioning on connect, Nerd Font PUA vector rendering, and background WakeLock/WifiLock session persistence.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
        }

        // 9. On-Device Speech AI & LiteRT Hardware Acceleration Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("speech_ai_settings_card")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "On-Device Speech AI & Acceleration",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "LiteRT Int8 • Asr4All-M STT & Phonon-40M TTS",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Inference Acceleration Engine",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = speechConfig.accelerationMode == AccelerationMode.AUTO,
                        onClick = {
                            TerminalSpeechManager.updateConfig(
                                speechConfig.copy(accelerationMode = AccelerationMode.AUTO)
                            )
                        },
                        label = { Text("Auto (XNNPACK)") }
                    )
                    FilterChip(
                        selected = speechConfig.accelerationMode == AccelerationMode.CPU_XNNPACK,
                        onClick = {
                            TerminalSpeechManager.updateConfig(
                                speechConfig.copy(accelerationMode = AccelerationMode.CPU_XNNPACK)
                            )
                        },
                        label = { Text("CPU XNNPACK") }
                    )
                    FilterChip(
                        selected = speechConfig.accelerationMode == AccelerationMode.GPU,
                        onClick = {
                            TerminalSpeechManager.updateConfig(
                                speechConfig.copy(accelerationMode = AccelerationMode.GPU)
                            )
                        },
                        label = { Text("GPU (OpenCL)") }
                    )
                    FilterChip(
                        selected = speechConfig.accelerationMode == AccelerationMode.NPU_NNAPI,
                        onClick = {
                            TerminalSpeechManager.updateConfig(
                                speechConfig.copy(accelerationMode = AccelerationMode.NPU_NNAPI)
                            )
                        },
                        label = { Text("NPU (NNAPI)") }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "CPU Thread / Core Allocation",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = speechConfig.corePreference == CpuCorePreference.AUTO,
                        onClick = {
                            TerminalSpeechManager.updateConfig(
                                speechConfig.copy(corePreference = CpuCorePreference.AUTO)
                            )
                        },
                        label = { Text("Auto (${speechConfig.effectiveNumThreads} threads)") }
                    )
                    FilterChip(
                        selected = speechConfig.corePreference == CpuCorePreference.SINGLE,
                        onClick = {
                            TerminalSpeechManager.updateConfig(
                                speechConfig.copy(corePreference = CpuCorePreference.SINGLE)
                            )
                        },
                        label = { Text("1 Core (Low Power)") }
                    )
                    FilterChip(
                        selected = speechConfig.corePreference == CpuCorePreference.DUAL,
                        onClick = {
                            TerminalSpeechManager.updateConfig(
                                speechConfig.copy(corePreference = CpuCorePreference.DUAL)
                            )
                        },
                        label = { Text("2 Cores") }
                    )
                    FilterChip(
                        selected = speechConfig.corePreference == CpuCorePreference.QUAD,
                        onClick = {
                            TerminalSpeechManager.updateConfig(
                                speechConfig.copy(corePreference = CpuCorePreference.QUAD)
                            )
                        },
                        label = { Text("4 Cores (Recommended)") }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "⚡ Pixel 8 Pro (Tensor G3) Architecture Note:\nAllocating 4 cores utilizes the high-performance Cortex-X3 and Cortex-A715 cluster for ~2.2x inference speedup. Using ≥ 6 cores causes straggler thread barrier latency on Cortex-A510 little cores and activates thermal throttling.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                        lineHeight = 15.sp
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            if (isSpeakingTest) {
                                TerminalSpeechManager.stopSpeaking()
                                ttsTestStatus = "Audio playback cancelled."
                            } else {
                                ttsTestStatus = "Streaming 24 kHz audio via LiteRT..."
                                TerminalSpeechManager.speakStreamingText(
                                    text = "Hello! This is a real-time speech test running on Android LiteRT.",
                                    scope = coroutineScope,
                                    onFinish = { ttsTestStatus = "Playback finished successfully." },
                                    onError = { err -> ttsTestStatus = "TTS Error: ${err.message}" }
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (isSpeakingTest) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isSpeakingTest) "Stop Test" else "Test Streaming TTS")
                    }
                }

                ttsTestStatus?.let { status ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = status,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }

    if (showThemeSheet) {
        ThemeSelectorSheet(
            currentTheme = currentTheme,
            onSelectTheme = {
                onThemeChanged(it)
                showThemeSheet = false
            },
            onDismiss = { showThemeSheet = false }
        )
    }

    if (showFontSheet) {
        TerminalFontSelectionSheet(
            theme = currentTheme,
            onDismissRequest = { showFontSheet = false }
        )
    }
}
