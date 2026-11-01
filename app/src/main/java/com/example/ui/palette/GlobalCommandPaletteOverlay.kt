package com.example.ui.palette

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardCommandKey
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.ViewColumn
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.shortcuts.PaletteCategory
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.shortcuts.ShortcutPayloadType
import com.example.data.shortcuts.ShortcutsYamlManager

/**
 * Global Command Palette overlay that can be launched from anywhere in VT-Neo.
 * Displays a compact, unified searchable list without category tabs. Each row renders:
 * Line 1: Plaintext Name + inline small color-coded category pill ("In App" or "In Server") on the left, Shortcut Key Combo on the right.
 * Line 2: Content / Prompt / Code / Docstring.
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
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(selectedIndex) {
        if (selectedIndex in filteredEntries.indices) {
            runCatching { listState.animateScrollToItem(selectedIndex) }
        }
    }

    fun triggerSelected() {
        val entry = filteredEntries.getOrNull(selectedIndex) ?: filteredEntries.firstOrNull()
        if (entry != null) {
            onExecuteEntry(entry)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onDismiss)
                .imePadding(),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .clickable(enabled = false, onClick = {})
                    .border(
                        width = 1.dp,
                        color = Color(0xFF1E293B),
                        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 8.dp, bottomEnd = 8.dp)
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
                shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 8.dp, bottomEnd = 8.dp),
                color = Color(0xFF0B111E),
                contentColor = Color(0xFFF8FAFC)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Compact Header Row: Title + Quick Action Icons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "Command Palette",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF1F5F9)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "⌘ In App & In Server",
                                fontSize = 11.sp,
                                color = Color(0xFF64748B),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isTerminalOpen && onOpenVoiceAndPasteSheet != null) {
                                IconButton(
                                    onClick = onOpenVoiceAndPasteSheet,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .testTag("palette_voice_composer_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = "Voice & Multi-line Composer",
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = onOpenShortcutManager,
                                modifier = Modifier
                                    .size(26.dp)
                                    .testTag("palette_open_shortcut_manager_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Manage shortcuts.yml",
                                    tint = Color(0xFF94A3B8),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .size(26.dp)
                                    .testTag("palette_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close Command Palette",
                                    tint = Color(0xFF94A3B8),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Compact Search Input Field
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF070C16))
                            .border(1.dp, Color(0xFF0284C7), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = if (isTerminalOpen) {
                                            "Search commands, shortcuts, or prompts..."
                                        } else {
                                            "Search in-app commands..."
                                        },
                                        color = Color(0xFF64748B),
                                        fontSize = 12.5.sp
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = Color(0xFFF8FAFC),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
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
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear search",
                                        tint = Color(0xFF64748B),
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = Color(0xFF1E293B), thickness = 1.dp)

                    // Results List
                    if (filteredEntries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp)
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "No matching commands found.",
                                    fontSize = 12.5.sp,
                                    color = Color(0xFF94A3B8),
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "Tap + to add an entry to shortcuts.yml",
                                    fontSize = 11.sp,
                                    color = Color(0xFF64748B)
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(vertical = 2.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp, max = 320.dp)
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
                                        modifier = Modifier.padding(horizontal = 10.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Compact Footer Bar: Match count + keyboard navigation hints + select checkmark
                    HorizontalDivider(color = Color(0xFF1E293B), thickness = 1.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF070C15))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "${filteredEntries.size} ${if (filteredEntries.size == 1) "MATCH" else "MATCHES"}",
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF94A3B8),
                                modifier = Modifier.testTag("command_palette_match_count")
                            )
                            Text(
                                text = "•",
                                fontSize = 10.5.sp,
                                color = Color(0xFF475569)
                            )
                            Text(
                                text = "↑↓ navigate  ↵ select  esc close",
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF94A3B8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Renders a compact Command Palette item in the exact 2-line layout:
 * Line 1: Plaintext Name ‹In App | In Server pill› (left)                  Shortcut Key Combo (right)
 * Line 2: Content / Prompt / Code / Docstring
 */
@Composable
private fun CommandPaletteRow(
    entry: ShortcutEntry,
    isHighlighted: Boolean,
    onClick: () -> Unit
) {
    val rowBg = if (isHighlighted) Color(0xFF131F33) else Color.Transparent
    val secondLineText = remember(entry) { resolveSecondLineContent(entry) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("palette_item_${entry.id}")
    ) {
        // 1st Line: Plaintext Name + inline small color-coded category pill on the left, Shortcut Key Combo on the right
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
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF1F5F9),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(6.dp))
                InlineCategoryPill(category = entry.resolvedScope)
            }

            if (entry.shortcut.isNotBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = Color(0xFF151E2E),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.border(0.75.dp, Color(0xFF223049), RoundedCornerShape(4.dp))
                ) {
                    Text(
                        text = entry.shortcut,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFCBD5E1),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                    )
                }
            }
        }

        // 2nd Line: Content / Prompt / Code / Docstring
        if (secondLineText.isNotBlank()) {
            Spacer(modifier = Modifier.height(1.5.dp))
            Text(
                text = secondLineText,
                fontSize = 11.5.sp,
                color = Color(0xFF64748B),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
        shape = RoundedCornerShape(4.dp),
        modifier = Modifier.border(0.75.dp, borderColor, RoundedCornerShape(4.dp))
    ) {
        Text(
            text = category.tabTitle,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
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
