package com.example.ui.palette

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.shortcuts.PaletteCategory
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.shortcuts.ShortcutPayloadType
import com.example.data.shortcuts.ShortcutsYamlManager

/**
 * VS Code-style Global Command Palette overlay:
 * - Anchored at the top center of the screen
 * - Exactly 70% of screen width (`maxWidth * 0.70f`)
 * - At most 40% of screen height (`maxHeight * 0.40f`), vertically scrollable for more items
 * - Non-blocking see-through backdrop so the live terminal view remains clearly visible behind it
 */
@Composable
fun GlobalCommandPaletteOverlay(
    isTerminalOpen: Boolean,
    initialCategory: PaletteCategory = PaletteCategory.IN_SERVER,
    initialSearchQuery: String = "",
    onExecuteEntry: (ShortcutEntry) -> Unit,
    onOpenShortcutManager: () -> Unit,
    onOpenVoiceAndPasteSheet: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        ShortcutsYamlManager.init(context)
    }

    val allShortcuts by ShortcutsYamlManager.shortcutsFlow.collectAsState()
    var searchQuery by remember(initialSearchQuery) { mutableStateOf(initialSearchQuery) }
    var selectedIndex by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val dismissInteractionSource = remember { MutableInteractionSource() }
    val cardInteractionSource = remember { MutableInteractionSource() }

    // Filter entries across both In-App and In-Server scopes based on context and search query
    val filteredEntries = remember(allShortcuts, isTerminalOpen, searchQuery) {
        allShortcuts
            .filter { it.isVisibleInContext(isTerminalOpen) }
            .filter { it.matchesSearch(searchQuery) }
    }

    LaunchedEffect(filteredEntries.size, searchQuery) {
        selectedIndex = 0
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }.let {}
    }

    LaunchedEffect(selectedIndex) {
        if (selectedIndex in filteredEntries.indices) {
            runCatching { listState.animateScrollToItem(selectedIndex) }.let {}
        }
    }

    fun triggerSelected() {
        val entry = filteredEntries.getOrNull(selectedIndex) ?: filteredEntries.firstOrNull()
        if (entry != null) {
            onExecuteEntry(entry)
        }
    }

    BackHandler(onBack = onDismiss)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
            .background(Color.Black.copy(alpha = 0.08f))
            .clickable(
                interactionSource = dismissInteractionSource,
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        val paletteWidth = maxWidth * 0.70f
        val maxPaletteHeight = maxHeight * 0.40f

        Surface(
            modifier = Modifier
                .padding(top = 14.dp)
                .width(paletteWidth)
                .heightIn(max = maxPaletteHeight)
                .clickable(
                    interactionSource = cardInteractionSource,
                    indication = null,
                    onClick = {}
                )
                .border(
                    width = 1.dp,
                    color = Color(0xFF0284C7).copy(alpha = 0.75f),
                    shape = RoundedCornerShape(8.dp)
                )
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (keyEvent.key) {
                        Key.DirectionDown -> {
                            if (filteredEntries.isNotEmpty()) {
                                selectedIndex = (selectedIndex + 1) % filteredEntries.size
                            }
                            true
                        }
                        Key.DirectionUp -> {
                            if (filteredEntries.isNotEmpty()) {
                                selectedIndex = if (selectedIndex - 1 < 0) filteredEntries.lastIndex else selectedIndex - 1
                            }
                            true
                        }
                        Key.Enter, Key.NumPadEnter -> {
                            triggerSelected()
                            true
                        }
                        Key.Escape -> {
                            onDismiss()
                            true
                        }
                        else -> false
                    }
                }
                .testTag("global_command_palette_overlay"),
            shape = RoundedCornerShape(8.dp),
            shadowElevation = 10.dp,
            color = Color(0xEE0B111E),
            contentColor = Color(0xFFF8FAFC)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                // VS Code Top Search Input Bar + Inline Action Icons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xFF060A12))
                            .border(0.75.dp, Color(0xFF0284C7), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = ">",
                                color = Color(0xFF38BDF8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = if (isTerminalOpen) {
                                            "Type a command, shortcut, or prompt..."
                                        } else {
                                            "Type an in-app command..."
                                        },
                                        color = Color(0xFF64748B),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = Color(0xFFF8FAFC),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    ),
                                    cursorBrush = SolidColor(Color(0xFF38BDF8)),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(onGo = { triggerSelected() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .testTag("command_palette_search_input")
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.size(18.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear search",
                                        tint = Color(0xFF64748B),
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Match count badge
                    Text(
                        text = "${filteredEntries.size}",
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF94A3B8),
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .testTag("command_palette_match_count")
                    )

                    if (isTerminalOpen && onOpenVoiceAndPasteSheet != null) {
                        IconButton(
                            onClick = onOpenVoiceAndPasteSheet,
                            modifier = Modifier
                                .size(22.dp)
                                .testTag("palette_voice_composer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = "Voice & Multi-line Composer",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onOpenShortcutManager,
                        modifier = Modifier
                            .size(22.dp)
                            .testTag("palette_open_shortcut_manager_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Manage shortcuts.yml",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(14.dp)
                        )
                    }

                    IconButton(
                        onClick = { triggerSelected() },
                        enabled = filteredEntries.isNotEmpty(),
                        modifier = Modifier
                            .size(22.dp)
                            .testTag("command_palette_confirm_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Execute selected command",
                            tint = if (filteredEntries.isNotEmpty()) Color(0xFF22D3EE) else Color(0xFF475569),
                            modifier = Modifier.size(13.dp)
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(22.dp)
                            .testTag("palette_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Command Palette",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                HorizontalDivider(color = Color(0xFF1E293B), thickness = 0.75.dp)

                // Vertically Scrollable Concise Results List (constrained by parent 40% screen height)
                if (filteredEntries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp, horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No matching commands • Tap + to add to shortcuts.yml",
                            fontSize = 10.5.sp,
                            color = Color(0xFF94A3B8)
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(vertical = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .testTag("command_palette_results_list")
                    ) {
                        itemsIndexed(
                            items = filteredEntries,
                            key = { _, item -> item.id }
                        ) { index, entry ->
                            val isHighlighted = index == selectedIndex
                            CommandPaletteRow(
                                entry = entry,
                                isHighlighted = isHighlighted,
                                onClick = {
                                    selectedIndex = index
                                    onExecuteEntry(entry)
                                }
                            )
                            if (index < filteredEntries.lastIndex) {
                                HorizontalDivider(
                                    color = Color(0xFF162032),
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Concise VS Code Command Palette row:
 * Line 1: Name + Scope Pill (left) • Keybinding Badge (right)
 * Line 2: Compact description / command preview
 */
@Composable
private fun CommandPaletteRow(
    entry: ShortcutEntry,
    isHighlighted: Boolean,
    onClick: () -> Unit
) {
    val rowBg = if (isHighlighted) Color(0xFF13233A) else Color.Transparent
    val secondLineText = remember(entry) { resolveSecondLineContent(entry) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .testTag("palette_item_${entry.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = entry.name,
                    fontSize = 11.5.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF1F5F9),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(5.dp))
                InlineCategoryPill(category = entry.resolvedScope)
            }

            if (entry.shortcut.isNotBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    color = Color(0xFF151E2E),
                    shape = RoundedCornerShape(3.dp),
                    modifier = Modifier.border(0.5.dp, Color(0xFF223049), RoundedCornerShape(3.dp))
                ) {
                    Text(
                        text = entry.shortcut,
                        fontSize = 9.5.sp,
                        lineHeight = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFCBD5E1),
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }

        if (secondLineText.isNotBlank()) {
            Text(
                text = secondLineText,
                fontSize = 10.sp,
                lineHeight = 11.5.sp,
                color = Color(0xFF64748B),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun InlineCategoryPill(category: PaletteCategory) {
    val (bgColor, borderColor, textColor) = when (category) {
        PaletteCategory.IN_APP -> Triple(
            Color(0xFF0C2D48),
            Color(0xFF0284C7).copy(alpha = 0.65f),
            Color(0xFF38BDF8)
        )
        PaletteCategory.IN_SERVER -> Triple(
            Color(0xFF063229),
            Color(0xFF10B981).copy(alpha = 0.65f),
            Color(0xFF34D399)
        )
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(3.dp),
        modifier = Modifier.border(0.5.dp, borderColor, RoundedCornerShape(3.dp))
    ) {
        Text(
            text = category.tabTitle,
            fontSize = 8.5.sp,
            lineHeight = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp)
        )
    }
}

private fun resolveSecondLineContent(entry: ShortcutEntry): String {
    val cleanDescription = entry.description.trim()
    val cleanOutput = entry.output.trim().replace("\n", " ↵ ")

    return when (entry.type) {
        ShortcutPayloadType.SNIPPET -> {
            val modePrefix = if (!entry.autoExecute) "[Paste] " else ""
            when {
                cleanDescription.isNotBlank() && cleanOutput.isNotBlank() &&
                    !cleanDescription.equals(cleanOutput, ignoreCase = true) ->
                    "$modePrefix$cleanDescription — $cleanOutput"
                cleanOutput.isNotBlank() -> "$modePrefix$cleanOutput"
                else -> "$modePrefix$cleanDescription"
            }
        }
        ShortcutPayloadType.ACTION, ShortcutPayloadType.ANSI -> {
            if (cleanDescription.isNotBlank()) cleanDescription else cleanOutput
        }
    }
}
