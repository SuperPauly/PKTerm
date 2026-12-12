package com.example.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.shortcuts.shortcutsStore
import com.example.feature.voice.VoiceShell
import com.example.kitty.CursorStyle
import com.example.theme.RainglowTheme
import com.example.theme.RainglowThemes
import com.example.ui.terminal.TerminalFontSelectionSheet
import com.example.ui.terminal.UiScalePreset
import com.example.ui.terminal.terminalFonts
import com.example.ui.terminal.terminalNotifications

enum class SettingsSubWindow(val title: String, val subtitle: String) {
    ROOT("Settings", "General options, UI scale, theme, and modular category windows"),
    OSC_SETTINGS(
        "OSC & Protocol Settings",
        "OSC 9/99/777 notifications, ConEmu 9;1–9;12 policies, OSC 52/88 & SBQUERY accordions"
    ),
    PALETTE_AND_SHORTCUTS(
        "Command Palette & Shortcuts",
        "VS Code top-centered palette triggers, custom shortcut keys & keybar bindings"
    ),
    SECURITY_AND_PRIVACY(
        "Security & Privacy",
        "FLAG_SECURE screen capture protection & biometric SSH key decryption gate"
    ),
    AUDIO_AND_SPEECH(
        "Audio, Bell & Speech (STT/TTS)",
        "Synthesized terminal audio, audible bell, voice dictation & speech output"
    ),
    KITTY_PROTOCOL(
        "Kitty Protocol & Rendering",
        "Hardware canvas rendering, CSI u progressive enhancement & APC graphics"
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("CyclomaticComplexMethod")
fun SettingsScreen(
    voiceShell: VoiceShell,
    currentTheme: RainglowTheme,
    onThemeChanged: (RainglowTheme) -> Unit,
    onOpenShortcutManager: () -> Unit = {},
    onOpenCommandPalette: () -> Unit = {},
    onNavigateBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var activeSubWindow by remember { mutableStateOf(SettingsSubWindow.ROOT) }
    val typographyConfig by context.terminalFonts.configFlow.collectAsState()
    val availableFonts by context.terminalFonts.availableFontsFlow.collectAsState()
    var showFontPickerSheet by remember { mutableStateOf(false) }
    var showAllThemes by remember { mutableStateOf(false) }

    val notifConfig by context.terminalNotifications.configFlow.collectAsState()
    val triggerConfig by context.shortcutsStore().triggerConfigFlow.collectAsState()

    val selectedFontObj = remember(typographyConfig.fontId, availableFonts) {
        availableFonts.find { it.id == typographyConfig.fontId } ?: availableFonts.firstOrNull()
    }

    BackHandler(enabled = activeSubWindow != SettingsSubWindow.ROOT) {
        activeSubWindow = SettingsSubWindow.ROOT
    }

    LaunchedEffect(Unit) {
        context.terminalFonts.init(context)
        context.terminalNotifications.init(context)
        context.shortcutsStore().init(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = activeSubWindow.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeSubWindow.subtitle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    if (activeSubWindow != SettingsSubWindow.ROOT) {
                        IconButton(
                            onClick = { activeSubWindow = SettingsSubWindow.ROOT },
                            modifier = Modifier.testTag("settings_subwindow_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Root Settings",
                                tint = currentTheme.ansiCyan
                            )
                        }
                    } else if (onNavigateBack != null) {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("settings_root_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = currentTheme.ansiCyan
                            )
                        }
                    }
                },
                actions = {
                    if (triggerConfig.topBarButtonEnabled) {
                        IconButton(
                            onClick = onOpenCommandPalette,
                            modifier = Modifier.testTag("topbar_command_palette_settings")
                        ) {
                            Icon(
                                Icons.Default.Terminal,
                                contentDescription = "Open Command Palette",
                                tint = currentTheme.ansiCyan
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (activeSubWindow) {
                SettingsSubWindow.ROOT -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Spacer(modifier = Modifier.height(4.dp))

                        // 1. UI Resolution & Density Scale (Root General Option)
                        Text(
                            "UI Resolution & Density Scale",
                            style = MaterialTheme.typography.labelLarge,
                            color = currentTheme.ansiCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ui_scale_settings_card")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Interface Scale Preset",
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                        Text(
                                            "Active: ${typographyConfig.uiScalePreset.label} — ${typographyConfig.uiScalePreset.description}",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = currentTheme.ansiCyan.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = "${typographyConfig.uiScalePreset.label} (${String.format(
                                                    "%.2fx",
                                                    typographyConfig.uiScalePreset.densityScale
                                                )})",
                                                color = currentTheme.ansiCyan,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace,
                                                modifier = Modifier
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                                    .testTag("ui_scale_multiplier_badge")
                                            )
                                        }
                                        if (typographyConfig.uiScalePreset != UiScalePreset.XSMALL) {
                                            TextButton(
                                                onClick = {
                                                    context.terminalFonts.updateConfig(
                                                        context,
                                                        uiScalePreset = UiScalePreset.XSMALL
                                                    )
                                                },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                modifier = Modifier
                                                    .height(28.dp)
                                                    .testTag("reset_ui_scale_button")
                                            ) {
                                                Text("Reset", fontSize = 10.sp, color = currentTheme.ansiCyan)
                                            }
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    UiScalePreset.entries.forEach { preset ->
                                        val isSelected = typographyConfig.uiScalePreset == preset
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                context.terminalFonts.updateConfig(
                                                    context,
                                                    uiScalePreset = preset
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = "${preset.label} (${String.format(
                                                        "%.2fx",
                                                        preset.densityScale
                                                    )})",
                                                    fontSize = 11.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                                )
                                            },
                                            modifier = Modifier.testTag("ui_scale_chip_${preset.id}")
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Rainglow Theme Collection & Live ANSI Preview (Root General Option)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Appearance & Theme (${RainglowThemes.allThemes.size} Rainglow Themes)",
                                style = MaterialTheme.typography.labelLarge,
                                color = currentTheme.ansiCyan,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(
                                onClick = { showAllThemes = !showAllThemes },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp).testTag("toggle_all_themes_button")
                            ) {
                                Text(
                                    text = if (showAllThemes) "Show Compact (6)" else "Show All (${RainglowThemes.allThemes.size})",
                                    fontSize = 11.sp,
                                    color = currentTheme.ansiCyan
                                )
                            }
                        }

                        // Live ANSI Color Preview Banner
                        Surface(
                            color = currentTheme.background,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, currentTheme.ansiCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .testTag("live_ansi_preview_card")
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "root@vt-neo:~# neofetch --theme ${currentTheme.name}",
                                        color = currentTheme.foreground,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = currentTheme.name,
                                        color = currentTheme.ansiCyan,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ColorDot(currentTheme.ansiRed)
                                    ColorDot(currentTheme.ansiGreen)
                                    ColorDot(currentTheme.ansiYellow)
                                    ColorDot(currentTheme.ansiBlue)
                                    ColorDot(currentTheme.ansiMagenta)
                                    ColorDot(currentTheme.ansiCyan)
                                    ColorDot(currentTheme.foreground)
                                    ColorDot(currentTheme.cursor)
                                }
                            }
                        }

                        val displayedThemes = remember(showAllThemes, currentTheme) {
                            if (showAllThemes) {
                                RainglowThemes.allThemes
                            } else {
                                val base = RainglowThemes.allThemes.take(6).toMutableList()
                                if (base.none { it.id == currentTheme.id }) {
                                    base[base.lastIndex] = currentTheme
                                }
                                base
                            }
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            displayedThemes.chunked(2).forEach { rowThemes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowThemes.forEach { theme ->
                                        Box(modifier = Modifier.weight(1f)) {
                                            ThemePreviewCard(
                                                theme = theme,
                                                isSelected = theme.id == currentTheme.id,
                                                onClick = { onThemeChanged(theme) }
                                            )
                                        }
                                    }
                                    if (rowThemes.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        // 3. Terminal Font, Cursor Style, Size & Scroll Direction (Root General Option)
                        Text(
                            "Terminal Font, Cursor & Scroll Direction",
                            style = MaterialTheme.typography.labelLarge,
                            color = currentTheme.ansiCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Active Font Family",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.sp
                                        )
                                        Text(
                                            text = selectedFontObj?.name ?: "JetBrains Mono Nerd Font",
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                        Text(
                                            text = selectedFontObj?.description ?: "Nerd Font v3 compatible monospace",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 10.sp
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { showFontPickerSheet = true },
                                        modifier = Modifier.testTag("open_font_picker_button")
                                    ) {
                                        Icon(
                                            Icons.Default.FontDownload,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Browse (${availableFonts.size})", fontSize = 11.sp)
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    "Cursor Style",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CursorStyle.entries.forEach { style ->
                                        val isSelected = typographyConfig.cursorStyle == style
                                        val label = when (style) {
                                            CursorStyle.BLOCK -> "█ Block"
                                            CursorStyle.UNDERLINE -> "▁ Underline"
                                            CursorStyle.BAR -> "▏ Bar"
                                        }
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                context.terminalFonts.updateConfig(
                                                    context,
                                                    cursorStyle = style
                                                )
                                            },
                                            label = { Text(label, fontSize = 11.sp) },
                                            modifier = Modifier.testTag("cursor_style_chip_${style.name.lowercase()}")
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    "Font Size: ${typographyConfig.fontSizeSp.toInt()} sp",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 12.sp
                                )
                                Slider(
                                    value = typographyConfig.fontSizeSp,
                                    onValueChange = { context.terminalFonts.updateConfig(context, fontSizeSp = it) },
                                    valueRange = 8.5f..26f,
                                    modifier = Modifier.testTag("settings_font_size_slider")
                                )

                                Text(
                                    "Line Spacing: ${String.format("%.2fx", typographyConfig.lineSpacingMultiplier)}",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 12.sp
                                )
                                Slider(
                                    value = typographyConfig.lineSpacingMultiplier,
                                    onValueChange = {
                                        context.terminalFonts.updateConfig(
                                            context,
                                            lineSpacingMultiplier = it
                                        )
                                    },
                                    valueRange = 0.9f..1.8f,
                                    modifier = Modifier.testTag("settings_line_spacing_slider")
                                )

                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Invert Vertical Touch Scroll Direction",
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp
                                        )
                                        Text(
                                            "Reverse swipe-to-scroll direction in terminal history & mouse wheel",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 10.sp
                                        )
                                    }
                                    Switch(
                                        checked = typographyConfig.invertScrollDirection,
                                        onCheckedChange = {
                                            context.terminalFonts.updateConfig(
                                                context,
                                                invertScrollDirection = it
                                            )
                                        },
                                        modifier = Modifier.testTag("invert_scroll_direction_switch")
                                    )
                                }
                            }
                        }

                        // 4. Dedicated Settings Sub-Windows
                        Text(
                            "Connected Feature Windows & Submenus",
                            style = MaterialTheme.typography.labelLarge,
                            color = currentTheme.ansiCyan,
                            fontWeight = FontWeight.Bold
                        )

                        SettingsSubmenuNavigationCard(
                            title = "OSC & Protocol Settings",
                            subtitle = "OSC 99/9/777 notifications, ConEmu OSC 9;1–9;12 security policies, OSC 52/88 & SBQUERY accordions",
                            badgeText = if (notifConfig.popupEnabled) "ACTIVE" else "MUTED",
                            icon = Icons.Default.NotificationsActive,
                            theme = currentTheme,
                            testTag = "open_osc_settings_window_card",
                            onClick = { activeSubWindow = SettingsSubWindow.OSC_SETTINGS }
                        )

                        SettingsSubmenuNavigationCard(
                            title = "Command Palette & Shortcuts",
                            subtitle = "VS Code top-centered 70%×40% Command Palette triggers, shortcut keys & keybar bindings",
                            badgeText = triggerConfig.formatKeyboardShortcutBadge(),
                            icon = Icons.Default.Terminal,
                            theme = currentTheme,
                            testTag = "open_palette_settings_window_card",
                            onClick = { activeSubWindow = SettingsSubWindow.PALETTE_AND_SHORTCUTS }
                        )

                        SettingsSubmenuNavigationCard(
                            title = "Security & Privacy",
                            subtitle = "Screen capture protection (FLAG_SECURE) & biometric SSH private key gate",
                            badgeText = if (notifConfig.flagSecureEnabled) "SECURE" else "STANDARD",
                            icon = Icons.Default.Security,
                            theme = currentTheme,
                            testTag = "open_security_settings_window_card",
                            onClick = { activeSubWindow = SettingsSubWindow.SECURITY_AND_PRIVACY }
                        )

                        SettingsSubmenuNavigationCard(
                            title = "Audio, Bell & Speech (STT/TTS)",
                            subtitle = "Synthesized terminal audio, 880Hz audible bell, voice dictation & TTS readout",
                            badgeText = "${notifConfig.bellFrequencyHz}Hz",
                            icon = Icons.AutoMirrored.Filled.VolumeUp,
                            theme = currentTheme,
                            testTag = "open_audio_settings_window_card",
                            onClick = { activeSubWindow = SettingsSubWindow.AUDIO_AND_SPEECH }
                        )

                        SettingsSubmenuNavigationCard(
                            title = "Kitty Protocol & Rendering",
                            subtitle = "Hardware-accelerated glyph atlas, CSI > flags u keyboard & APC _G graphics",
                            badgeText = "GPU",
                            icon = Icons.Default.Memory,
                            theme = currentTheme,
                            testTag = "open_kitty_protocol_window_card",
                            onClick = { activeSubWindow = SettingsSubWindow.KITTY_PROTOCOL }
                        )

                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }

                SettingsSubWindow.OSC_SETTINGS -> {
                    OscSettingsSubWindow(
                        context = context,
                        theme = currentTheme,
                        notifConfig = notifConfig
                    )
                }

                SettingsSubWindow.PALETTE_AND_SHORTCUTS -> {
                    PaletteAndShortcutsSubWindow(
                        context = context,
                        theme = currentTheme,
                        triggerConfig = triggerConfig,
                        onOpenShortcutManager = onOpenShortcutManager
                    )
                }

                SettingsSubWindow.SECURITY_AND_PRIVACY -> {
                    SecurityAndPrivacySubWindow(
                        context = context,
                        theme = currentTheme,
                        notifConfig = notifConfig
                    )
                }

                SettingsSubWindow.AUDIO_AND_SPEECH -> {
                    AudioAndSpeechSubWindow(
                        context = context,
                        voiceShell = voiceShell,
                        theme = currentTheme,
                        notifConfig = notifConfig
                    )
                }

                SettingsSubWindow.KITTY_PROTOCOL -> {
                    KittyProtocolSubWindow(theme = currentTheme)
                }
            }
        }
    }

    if (showFontPickerSheet) {
        TerminalFontSelectionSheet(
            theme = currentTheme,
            onDismissRequest = { showFontPickerSheet = false }
        )
    }
}

@Composable
fun ThemePreviewCard(
    theme: RainglowTheme,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(theme.background)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) theme.ansiCyan else theme.foreground.copy(alpha = 0.25f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(10.dp)
            .testTag("theme_card_${theme.id}")
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = theme.name,
                    color = theme.foreground,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isSelected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = theme.ansiCyan,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ColorDot(theme.ansiCyan)
                ColorDot(theme.ansiMagenta)
                ColorDot(theme.ansiGreen)
                ColorDot(theme.ansiRed)
            }
        }
    }
}

@Composable
fun ColorDot(color: Color) {
    Box(
        modifier = Modifier
            .size(11.dp)
            .clip(CircleShape)
            .background(color)
    )
}
