package com.example.ui.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.WrapText
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ssh.SessionTab
import com.example.data.ssh.TranscriptEntry
import com.example.data.ssh.TranscriptManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionTranscriptSheet(
    tab: SessionTab,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isLoggingEnabled by remember { mutableStateOf(tab.isLoggingEnabled) }
    var rawEntries by remember { mutableStateOf<List<TranscriptEntry>>(tab.getTranscriptSnapshot()) }

    // Search and filter state
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(LogCategory.ALL) }
    var isFilterOnlyMode by remember { mutableStateOf(true) }
    var isPrettyPrintMode by remember { mutableStateOf(true) }
    var isWrapTextEnabled by remember { mutableStateOf(true) }
    var isAutoScrollEnabled by remember { mutableStateOf(false) }
    var currentMatchIndex by remember { mutableIntStateOf(0) }

    // Periodically update preview while sheet is open
    LaunchedEffect(Unit) {
        while (true) {
            rawEntries = tab.getTranscriptSnapshot()
            delay(1000)
        }
    }

    // Parsed pretty items cache
    val parsedItems by remember(rawEntries) {
        derivedStateOf {
            rawEntries.mapIndexed { index, entry ->
                LogPrettyPrinter.parse(index + 1, entry)
            }
        }
    }

    // Category counts for quick filter chips
    val categoryCounts by remember(parsedItems) {
        derivedStateOf {
            val counts = mutableMapOf<LogCategory, Int>()
            counts[LogCategory.ALL] = parsedItems.size
            counts[LogCategory.ERROR] = parsedItems.count { it.category == LogCategory.ERROR }
            counts[LogCategory.WARN] = parsedItems.count { it.category == LogCategory.WARN }
            counts[LogCategory.AI_AGENT] = parsedItems.count { it.category == LogCategory.AI_AGENT }
            counts[LogCategory.COMMAND] = parsedItems.count { it.category == LogCategory.COMMAND }
            counts[LogCategory.METRICS] = parsedItems.count { it.category == LogCategory.METRICS }
            counts[LogCategory.OUTPUT] = parsedItems.count { it.category == LogCategory.OUTPUT }
            counts
        }
    }

    // Filtered items based on category and search query
    val displayedItems by remember(parsedItems, searchQuery, selectedCategory, isFilterOnlyMode) {
        derivedStateOf {
            parsedItems.filter { item ->
                val matchesCategory = (selectedCategory == LogCategory.ALL || item.category == selectedCategory)
                val matchesQuery = if (searchQuery.isBlank() || !isFilterOnlyMode) {
                    true
                } else {
                    item.cleanedText.contains(searchQuery, ignoreCase = true) ||
                        (item.httpStatus?.contains(searchQuery, ignoreCase = true) == true) ||
                        (item.modelTag?.contains(searchQuery, ignoreCase = true) == true)
                }
                matchesCategory && matchesQuery
            }
        }
    }

    // Matching items indices for search jump navigation
    val matchingIndices by remember(displayedItems, searchQuery) {
        derivedStateOf {
            if (searchQuery.isBlank()) emptyList<Int>()
            else {
                displayedItems.mapIndexedNotNull { idx, item ->
                    if (item.cleanedText.contains(searchQuery, ignoreCase = true) ||
                        item.httpStatus?.contains(searchQuery, ignoreCase = true) == true ||
                        item.modelTag?.contains(searchQuery, ignoreCase = true) == true
                    ) idx else null
                }
            }
        }
    }

    val listState = rememberLazyListState()

    // Auto-scroll when new items arrive if enabled and not actively searching
    LaunchedEffect(displayedItems.size, isAutoScrollEnabled) {
        if (isAutoScrollEnabled && displayedItems.isNotEmpty() && searchQuery.isBlank()) {
            listState.animateScrollToItem(displayedItems.size - 1)
        }
    }

    // Function to jump to next / previous match
    fun jumpToMatch(next: Boolean) {
        if (matchingIndices.isEmpty()) return
        val newIndex = if (next) {
            (currentMatchIndex + 1) % matchingIndices.size
        } else {
            if (currentMatchIndex - 1 < 0) matchingIndices.size - 1 else currentMatchIndex - 1
        }
        currentMatchIndex = newIndex
        val targetItemIndex = matchingIndices[newIndex]
        scope.launch {
            listState.animateScrollToItem(targetItemIndex)
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "recording_pulse")
    val recordingAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )

    // Document creation launcher for saving to SAF
    var fullTranscriptCache by remember { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(fullTranscriptCache.toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(context, "Transcript successfully exported to file!", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            // Header Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Live recording dot
                if (isLoggingEnabled) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .alpha(recordingAlpha)
                            .background(Color(0xFFE53935), CircleShape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(MaterialTheme.colorScheme.outline, CircleShape)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Session Transcript & Logging",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (displayedItems.size == rawEntries.size) {
                            "Tab: ${tab.title} • ${rawEntries.size} timestamped entries"
                        } else {
                            "Tab: ${tab.title} • ${displayedItems.size} of ${rawEntries.size} entries"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Logging toggle switch
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (isLoggingEnabled) "REC" else "PAUSED",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isLoggingEnabled) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Switch(
                        checked = isLoggingEnabled,
                        onCheckedChange = { checked ->
                            isLoggingEnabled = checked
                            tab.isLoggingEnabled = checked
                        }
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Close Button
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close sheet",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Action Buttons Bar (Compact, responsive single-line toolbar)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val compactButtonPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 10.dp,
                    vertical = 0.dp
                )
                val compactButtonShape = RoundedCornerShape(8.dp)

                // Save to local file in app transcripts dir
                Button(
                    onClick = {
                        val transcript = TranscriptManager.generateTranscript(rawEntries, tab.title)
                        val file = TranscriptManager.saveTranscriptToFile(context, tab.title, transcript)
                        Toast.makeText(context, "Saved to ${file.name}", Toast.LENGTH_LONG).show()
                    },
                    shape = compactButtonShape,
                    contentPadding = compactButtonPadding,
                    modifier = Modifier
                        .weight(1.1f)
                        .height(34.dp)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Save File",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Export to external storage via SAF
                OutlinedButton(
                    onClick = {
                        fullTranscriptCache = TranscriptManager.generateTranscript(rawEntries, tab.title)
                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                        val safeTitle = tab.title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        exportLauncher.launch("transcript_${safeTitle}_$timeStamp.txt")
                    },
                    shape = compactButtonShape,
                    contentPadding = compactButtonPadding,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Export",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Share intent
                OutlinedButton(
                    onClick = {
                        val transcript = TranscriptManager.generateTranscript(rawEntries, tab.title)
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, transcript)
                            putExtra(Intent.EXTRA_SUBJECT, "Terminal Transcript - ${tab.title}")
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share Terminal Transcript"))
                    },
                    shape = compactButtonShape,
                    contentPadding = compactButtonPadding,
                    modifier = Modifier
                        .weight(0.95f)
                        .height(34.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Share",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Copy to clipboard
                IconButton(
                    onClick = {
                        val transcript = TranscriptManager.generateTranscript(rawEntries, tab.title)
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Terminal Transcript", transcript))
                        Toast.makeText(context, "Copied transcript to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = "Copy all",
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Clear button
                IconButton(
                    onClick = {
                        tab.clearTranscript()
                        rawEntries = emptyList()
                        Toast.makeText(context, "Transcript cleared", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = "Clear transcript",
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Dedicated Search & Filter Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = {
                    searchQuery = it
                    currentMatchIndex = 0
                },
                placeholder = {
                    Text(
                        "Search logs, errors, commands, tokens...",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        if (searchQuery.isNotBlank()) {
                            // Match Count Badge
                            val matchCount = matchingIndices.size
                            Surface(
                                color = if (matchCount > 0) Color(0xFFEAB308).copy(alpha = 0.2f) else MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                Text(
                                    text = if (matchCount > 0) "${currentMatchIndex + 1}/$matchCount" else "0 matches",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (matchCount > 0) Color(0xFFFACC15) else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }

                            // Match Navigation: Previous
                            IconButton(
                                onClick = { jumpToMatch(next = false) },
                                enabled = matchingIndices.isNotEmpty(),
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowUp,
                                    contentDescription = "Previous match",
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Match Navigation: Next
                            IconButton(
                                onClick = { jumpToMatch(next = true) },
                                enabled = matchingIndices.isNotEmpty(),
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Next match",
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Clear Search Query
                            IconButton(
                                onClick = {
                                    searchQuery = ""
                                    currentMatchIndex = 0
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                    unfocusedIndicatorColor = MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Category Filter Chips & View Mode Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Category chips
                LogCategory.entries.forEach { category ->
                    val count = categoryCounts[category] ?: 0
                    if (category == LogCategory.ALL || count > 0) {
                        val isSelected = selectedCategory == category
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedCategory = category },
                            label = {
                                Text(
                                    text = "${category.displayName} ($count)",
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = if (category != LogCategory.ALL) {
                                {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(category.badgeColor, CircleShape)
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = category.badgeColor.copy(alpha = 0.25f),
                                selectedLabelColor = category.badgeColor
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(30.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Pretty / Raw Toggle
                FilterChip(
                    selected = isPrettyPrintMode,
                    onClick = { isPrettyPrintMode = !isPrettyPrintMode },
                    label = {
                        Text(
                            text = if (isPrettyPrintMode) "Pretty Print" else "Raw Monospace",
                            fontSize = 11.sp
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(30.dp)
                )

                // Wrap Text Toggle
                FilterChip(
                    selected = isWrapTextEnabled,
                    onClick = { isWrapTextEnabled = !isWrapTextEnabled },
                    label = {
                        Text(
                            text = if (isWrapTextEnabled) "Wrap" else "Scroll X",
                            fontSize = 11.sp
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(30.dp)
                )

                // Auto Scroll Toggle
                FilterChip(
                    selected = isAutoScrollEnabled,
                    onClick = { isAutoScrollEnabled = !isAutoScrollEnabled },
                    label = {
                        Text(
                            text = "Auto-scroll",
                            fontSize = 11.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.VerticalAlignBottom,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp)
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(30.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Pretty-Printed Logs Container
            Surface(
                color = Color(0xFF090D14), // Deep high-contrast terminal slate
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF1E293B)),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (displayedItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                imageVector = if (searchQuery.isNotBlank()) Icons.Default.Search else Icons.Default.FilterList,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = if (searchQuery.isNotBlank()) {
                                    "No log entries matching \"$searchQuery\""
                                } else if (selectedCategory != LogCategory.ALL) {
                                    "No log entries in category ${selectedCategory.displayName}"
                                } else {
                                    "No output logged yet. Run commands in the terminal to capture live output."
                                },
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            if (searchQuery.isNotBlank() || selectedCategory != LogCategory.ALL) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        searchQuery = ""
                                        selectedCategory = LogCategory.ALL
                                    }
                                ) {
                                    Text("Reset Filters", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .padding(6.dp)
                    ) {
                        itemsIndexed(displayedItems) { _, item ->
                            if (isPrettyPrintMode) {
                                PrettyLogRow(
                                    item = item,
                                    searchQuery = searchQuery,
                                    isWrapText = isWrapTextEnabled,
                                    onCopyLine = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Log Entry", item.cleanedText))
                                        Toast.makeText(context, "Copied log line", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            } else {
                                RawLogRow(
                                    item = item,
                                    searchQuery = searchQuery,
                                    isWrapText = isWrapTextEnabled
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
 * Concise, structured, and colourised Pretty-Print Log Row.
 */
@Composable
private fun PrettyLogRow(
    item: PrettyLogItem,
    searchQuery: String,
    isWrapText: Boolean,
    onCopyLine: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isExpanded by remember { mutableStateOf(false) }

    val formattedAnnotated = remember(item, searchQuery) {
        LogPrettyPrinter.buildColorizedText(item, searchQuery)
    }

    // Row Container with semantic background tint for errors / warnings
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.5.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(item.category.rowBackground)
            .clickable { isExpanded = !isExpanded }
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top Gutter: Line number, timestamp, category pill, and extracted metadata tags
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Line Number
                Text(
                    text = String.format(Locale.ROOT, "%04d", item.index),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = Color(0xFF475569),
                    fontWeight = FontWeight.Medium
                )

                Spacer(modifier = Modifier.width(6.dp))

                // Short Timestamp
                Text(
                    text = item.rawEntry.formattedShortTime(),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = Color(0xFF64748B)
                )

                Spacer(modifier = Modifier.width(6.dp))

                // Category Badge Pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(item.category.badgeBackground)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = item.category.badgeLabel,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = item.category.badgeColor,
                        fontFamily = FontFamily.Monospace
                    )
                }

                // Extracted HTTP Status Badge (e.g. HTTP 502)
                item.httpStatus?.let { status ->
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0x33EF4444))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = status,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF87171),
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Extracted Model Tag (e.g. gpt-6.1-sol)
                item.modelTag?.let { model ->
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0x33C084FC))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = model.substringAfterLast('/'),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFE879F9),
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Extracted Metric / Duration Tag (e.g. 7m 27s)
                item.durationOrMetric?.let { metric ->
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0x2210B981))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = metric,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF34D399),
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Copy single line icon
                IconButton(
                    onClick = onCopyLine,
                    modifier = Modifier.size(20.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy log line",
                        tint = Color(0xFF475569),
                        modifier = Modifier.size(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            // Body: Syntax Highlighted Log Text
            SelectionContainer {
                Text(
                    text = formattedAnnotated,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFE2E8F0),
                    maxLines = if (!isWrapText && !isExpanded) 1 else Int.MAX_VALUE,
                    overflow = if (!isWrapText && !isExpanded) TextOverflow.Ellipsis else TextOverflow.Clip,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
        }
    }
}

/**
 * Traditional Raw Terminal Monospace Line.
 */
@Composable
private fun RawLogRow(
    item: PrettyLogItem,
    searchQuery: String,
    isWrapText: Boolean,
    modifier: Modifier = Modifier
) {
    val annotated = remember(item, searchQuery) {
        LogPrettyPrinter.buildColorizedText(item, searchQuery)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
    ) {
        Text(
            text = "[${item.rawEntry.formattedShortTime()}] ",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = annotated,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            maxLines = if (isWrapText) Int.MAX_VALUE else 1,
            overflow = if (isWrapText) TextOverflow.Clip else TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
