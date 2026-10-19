package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.kitty.KittyProtocol

@Composable
fun QuickKeysBar(
    keys: List<KeybarItem>,
    isCtrlActive: Boolean,
    onToggleCtrl: () -> Unit,
    isAltActive: Boolean,
    onToggleAlt: () -> Unit,
    onKeySend: (Int) -> Unit,
    onTextSend: (String) -> Unit,
    onTriggerMacro: (String) -> Unit = {},
    onOpenCustomize: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Drag Left & Right keys row
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (item in keys) {
                    when (item.type) {
                        KeyType.MODIFIER_CTRL -> {
                            KeyButton(
                                label = item.label,
                                isActive = isCtrlActive,
                                activeColor = MaterialTheme.colorScheme.primary,
                                onClick = onToggleCtrl,
                                onLongClick = onOpenCustomize
                            )
                        }
                        KeyType.MODIFIER_ALT -> {
                            KeyButton(
                                label = item.label,
                                isActive = isAltActive,
                                activeColor = MaterialTheme.colorScheme.tertiary,
                                onClick = onToggleAlt,
                                onLongClick = onOpenCustomize
                            )
                        }
                        KeyType.KITTY_KEY -> {
                            if (item.icon != null) {
                                KeyIconButton(
                                    item = item,
                                    onClick = { item.kittyKeyCode?.let { onKeySend(it) } },
                                    onLongClick = onOpenCustomize
                                )
                            } else {
                                KeyButton(
                                    label = item.label,
                                    onClick = { item.kittyKeyCode?.let { onKeySend(it) } },
                                    onLongClick = onOpenCustomize
                                )
                            }
                        }
                        KeyType.TEXT_SYMBOL -> {
                            KeyButton(
                                label = item.label,
                                onClick = { item.textPayload?.let { onTextSend(it) } },
                                onLongClick = onOpenCustomize
                            )
                        }
                        KeyType.MACRO -> {
                            val defaultMacroColor = MaterialTheme.colorScheme.tertiary
                            val parsedColor = remember(item.colorHex) {
                                if (!item.colorHex.isNullOrBlank()) {
                                    try {
                                        Color(android.graphics.Color.parseColor(item.colorHex))
                                    } catch (e: Exception) {
                                        null
                                    }
                                } else null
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
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Customize button directly on keybar
            IconButton(
                onClick = onOpenCustomize,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Customize Keybar Order",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeyButton(
    label: String,
    isActive: Boolean = false,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val bg = if (isActive) activeColor else MaterialTheme.colorScheme.surface
    val fg = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface

    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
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
        shape = RoundedCornerShape(6.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (item.icon != null) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.label,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Text(
                    text = item.label,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
