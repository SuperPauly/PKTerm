package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.shortcuts.ShortcutEntry
import com.example.kitty.KittyProtocol
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun QuickKeysBar(
    keys: List<KeybarItem>,
    isCtrlActive: Boolean,
    onToggleCtrl: () -> Unit,
    isAltActive: Boolean,
    onToggleAlt: () -> Unit,
    ctrlLatchState: ModifierLatchState = if (isCtrlActive) ModifierLatchState.LATCHED else ModifierLatchState.OFF,
    altLatchState: ModifierLatchState = if (isAltActive) ModifierLatchState.LATCHED else ModifierLatchState.OFF,
    shiftLatchState: ModifierLatchState = ModifierLatchState.OFF,
    onToggleShift: () -> Unit = {},
    onKeySend: (Int) -> Unit,
    onTextSend: (String) -> Unit,
    onRawBytesSend: ((ByteArray) -> Unit)? = null,
    onTriggerMacro: (String) -> Unit = {},
    pinnedShortcuts: List<ShortcutEntry> = emptyList(),
    onTriggerShortcutEntry: (ShortcutEntry) -> Unit = {},
    showCommandPaletteButton: Boolean = true,
    onOpenCommandPalette: (() -> Unit)? = null,
    onOpenCustomize: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val secondaryScrollState = rememberScrollState()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showFunctionRow by remember { mutableStateOf(false) }
    val trackpadAccumulator = remember { TrackpadCursorAccumulator(stepPx = 20f) }

    val functionAndNavKeys = remember {
        listOf(
            KeybarItem("home", "HOME", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_HOME),
            KeybarItem("end", "END", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_END),
            KeybarItem("pgup", "PGUP", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_PAGE_UP),
            KeybarItem("pgdn", "PGDN", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_PAGE_DOWN),
            KeybarItem("f1", "F1", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F1),
            KeybarItem("f2", "F2", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F2),
            KeybarItem("f3", "F3", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F3),
            KeybarItem("f4", "F4", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F4),
            KeybarItem("f5", "F5", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F5),
            KeybarItem("f6", "F6", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F6),
            KeybarItem("f7", "F7", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F7),
            KeybarItem("f8", "F8", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F8),
            KeybarItem("f9", "F9", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F9),
            KeybarItem("f10", "F10", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F10),
            KeybarItem("f11", "F11", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F11),
            KeybarItem("f12", "F12", KeyType.KITTY_KEY, kittyKeyCode = KittyProtocol.KEY_F12)
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.98f),
        tonalElevation = 4.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Expandable Secondary Function & Navigation Row (50% reduced height: 24.dp)
            AnimatedVisibility(visible = showFunctionRow) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .padding(horizontal = 3.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Trackpad Spacebar Strip: drag horizontally/vertically for smooth rate-controlled cursor keys
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(5.dp),
                        modifier = Modifier
                            .height(21.dp)
                            .width(84.dp)
                            .testTag("keybar_trackpad_strip")
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = {
                                        trackpadAccumulator.reset()
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val arrows = trackpadAccumulator.onDragDelta(dragAmount.x, dragAmount.y)
                                        if (arrows.isNotEmpty()) {
                                            arrows.forEach { keyCode -> onKeySend(keyCode) }
                                        }
                                    }
                                )
                            }
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = { onTextSend(" ") }
                                )
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "⇄ TRACKPAD",
                                fontSize = 8.5.sp,
                                lineHeight = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(secondaryScrollState),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        functionAndNavKeys.forEach { fnItem ->
                            KeyButton(
                                label = fnItem.label,
                                onClick = { fnItem.kittyKeyCode?.let { onKeySend(it) } },
                                onLongClick = onOpenCustomize
                            )
                        }
                    }
                }
            }

            // Primary Slim Keybar Row (50% reduced height: 25.dp total row height, 21.dp key buttons)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(25.dp)
                    .padding(horizontal = 3.dp, vertical = 1.5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(scrollState),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Built-in SHIFT modifier with Latch/Lock badge
                    ModifierKeyButton(
                        label = "SHIFT",
                        latchState = shiftLatchState,
                        activeColor = MaterialTheme.colorScheme.secondary,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleShift()
                        },
                        onLongClick = onOpenCustomize,
                        modifier = Modifier.testTag("keybar_modifier_shift")
                    )

                    for (item in keys) {
                        val swipeAlt = remember(item) { HardwareKeyMapper.resolveSwipeUpAlternate(item) }
                        val isRepeatableArrow = item.id in setOf("left", "right", "up", "down", "del")

                        when (item.type) {
                            KeyType.MODIFIER_CTRL -> {
                                ModifierKeyButton(
                                    label = item.label,
                                    latchState = ctrlLatchState,
                                    activeColor = MaterialTheme.colorScheme.primary,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleCtrl()
                                    },
                                    onLongClick = onOpenCustomize,
                                    modifier = Modifier.testTag("keybar_modifier_ctrl")
                                )
                            }
                            KeyType.MODIFIER_ALT -> {
                                ModifierKeyButton(
                                    label = item.label,
                                    latchState = altLatchState,
                                    activeColor = MaterialTheme.colorScheme.tertiary,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleAlt()
                                    },
                                    onLongClick = onOpenCustomize,
                                    modifier = Modifier.testTag("keybar_modifier_alt")
                                )
                            }
                            KeyType.KITTY_KEY -> {
                                if (isRepeatableArrow && item.kittyKeyCode != null) {
                                    RepeatableKeyButton(
                                        item = item,
                                        onRepeatFire = {
                                            onKeySend(item.kittyKeyCode)
                                        },
                                        scope = scope
                                    )
                                } else if (item.icon != null) {
                                    KeyIconButton(
                                        item = item,
                                        onClick = { item.kittyKeyCode?.let { onKeySend(it) } },
                                        onLongClick = onOpenCustomize
                                    )
                                } else {
                                    KeyButton(
                                        label = item.label,
                                        swipeUpHint = if (item.id == "tab") "⇤" else swipeAlt,
                                        onClick = { item.kittyKeyCode?.let { onKeySend(it) } },
                                        onSwipeUp = if (swipeAlt != null) {
                                            {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (onRawBytesSend != null && swipeAlt.startsWith("\u001b")) {
                                                    onRawBytesSend(swipeAlt.toByteArray(Charsets.UTF_8))
                                                } else {
                                                    onTextSend(swipeAlt)
                                                }
                                            }
                                        } else {
                                            null
                                        },
                                        onLongClick = onOpenCustomize
                                    )
                                }
                            }
                            KeyType.TEXT_SYMBOL -> {
                                KeyButton(
                                    label = item.label,
                                    swipeUpHint = swipeAlt,
                                    onClick = { item.textPayload?.let { onTextSend(it) } },
                                    onSwipeUp = if (swipeAlt != null) {
                                        {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onTextSend(swipeAlt)
                                        }
                                    } else {
                                        null
                                    },
                                    onLongClick = onOpenCustomize
                                )
                            }
                            KeyType.MACRO -> {
                                val defaultMacroColor = MaterialTheme.colorScheme.tertiary
                                val parsedColor = remember(item.colorHex) {
                                    if (!item.colorHex.isNullOrBlank()) {
                                        try {
                                            Color(android.graphics.Color.parseColor(item.colorHex))
                                        } catch (_: Exception) {
                                            null
                                        }
                                    } else {
                                        null
                                    }
                                }
                                val macroColor = parsedColor ?: defaultMacroColor
                                KeyButton(
                                    label = "⚡${item.label}",
                                    isActive = true,
                                    activeColor = macroColor,
                                    onClick = {
                                        item.macroId?.let { onTriggerMacro(it) }
                                    },
                                    onLongClick = onOpenCustomize
                                )
                            }
                        }
                    }

                    // Pinned shortcuts from shortcuts.yml
                    for (pinned in pinnedShortcuts) {
                        val shortLabel = pinned.name.take(9)
                        KeyButton(
                            label = "⌘ $shortLabel",
                            isActive = true,
                            activeColor = Color(0xFF0284C7),
                            onClick = { onTriggerShortcutEntry(pinned) },
                            onLongClick = onOpenCustomize
                        )
                    }
                }

                Spacer(modifier = Modifier.width(2.dp))

                // Command Palette Launch Button on Keybar Above Keyboard (when enabled in Settings)
                if (showCommandPaletteButton && onOpenCommandPalette != null) {
                    KeyButton(
                        label = "⌘",
                        isActive = true,
                        activeColor = MaterialTheme.colorScheme.primary,
                        onClick = onOpenCommandPalette,
                        onLongClick = onOpenCustomize
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                }

                // Toggle Function Row & Trackpad Button (24.dp slim height)
                IconButton(
                    onClick = { showFunctionRow = !showFunctionRow },
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("toggle_fn_trackpad_row_button")
                ) {
                    Icon(
                        imageVector = if (showFunctionRow) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                        contentDescription = "Toggle Function Keys & Trackpad Row",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }

                // Customize button directly on keybar (24.dp slim height)
                IconButton(
                    onClick = onOpenCustomize,
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("customize_keybar_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Customize Keybar Order",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModifierKeyButton(
    label: String,
    latchState: ModifierLatchState,
    activeColor: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val isActive = latchState != ModifierLatchState.OFF
    val isLocked = latchState == ModifierLatchState.LOCKED
    val bg = when (latchState) {
        ModifierLatchState.OFF -> MaterialTheme.colorScheme.surface
        ModifierLatchState.LATCHED -> activeColor.copy(alpha = 0.85f)
        ModifierLatchState.LOCKED -> activeColor
    }
    val fg = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface

    Surface(
        color = bg,
        border = if (isLocked) BorderStroke(1.dp, Color.White.copy(alpha = 0.85f)) else null,
        shape = RoundedCornerShape(5.dp),
        shadowElevation = if (isActive) 2.dp else 1.dp,
        modifier = modifier
            .height(21.dp)
            .widthIn(min = 32.dp)
            .clip(RoundedCornerShape(5.dp))
            .combinedClickable(
                onClick = onClick,
                onDoubleClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    color = fg,
                    fontSize = 9.5.sp,
                    lineHeight = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                if (isLocked) {
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Locked",
                        tint = fg,
                        modifier = Modifier.size(8.dp)
                    )
                } else if (latchState == ModifierLatchState.LATCHED) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Box(
                        modifier = Modifier
                            .size(4.5.dp)
                            .background(fg, CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun RepeatableKeyButton(
    item: KeybarItem,
    onRepeatFire: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope
) {
    var isPressed by remember { mutableStateOf(false) }

    Surface(
        color = if (isPressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(5.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .height(21.dp)
            .widthIn(min = 28.dp)
            .clip(RoundedCornerShape(5.dp))
            .pointerInput(item.id) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        onRepeatFire()
                        val repeatJob: Job = scope.launch {
                            delay(350L) // Initial hold delay before key repeat
                            while (isActive) {
                                onRepeatFire()
                                delay(55L) // Rapid key repeat interval
                            }
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            repeatJob.cancel()
                            isPressed = false
                        }
                    }
                )
            }
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            if (item.icon != null) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.label,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(13.dp)
                )
            } else {
                Text(
                    text = item.label,
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeyButton(
    label: String,
    swipeUpHint: String? = null,
    isActive: Boolean = false,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    onSwipeUp: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null
) {
    val bg = if (isActive) activeColor else MaterialTheme.colorScheme.surface
    val fg = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    var verticalDragAccum by remember { mutableFloatStateOf(0f) }

    Surface(
        color = bg,
        shape = RoundedCornerShape(5.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .height(21.dp)
            .widthIn(min = 28.dp)
            .clip(RoundedCornerShape(5.dp))
            .then(
                if (onSwipeUp != null) {
                    Modifier.pointerInput(label) {
                        detectVerticalDragGestures(
                            onDragStart = { verticalDragAccum = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                verticalDragAccum += dragAmount
                                if (verticalDragAccum < -18f) {
                                    verticalDragAccum = 0f
                                    change.consume()
                                    onSwipeUp()
                                }
                            }
                        )
                    }
                } else {
                    Modifier
                }
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center
        ) {
            if (swipeUpHint != null && swipeUpHint.length <= 2) {
                Text(
                    text = swipeUpHint,
                    color = fg.copy(alpha = 0.55f),
                    fontSize = 6.5.sp,
                    lineHeight = 7.sp,
                    fontFamily = FontFamily.Monospace,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
            Text(
                text = label,
                color = fg,
                fontSize = 9.5.sp,
                lineHeight = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeyIconButton(
    item: KeybarItem,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(5.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .height(21.dp)
            .widthIn(min = 28.dp)
            .clip(RoundedCornerShape(5.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            if (item.icon != null) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.label,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(13.dp)
                )
            } else {
                Text(
                    text = item.label,
                    fontSize = 9.5.sp,
                    lineHeight = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        }
    }
}
