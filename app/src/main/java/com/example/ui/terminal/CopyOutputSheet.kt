package com.example.ui.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.kitty.ExtractionOptions
import com.example.kitty.ExtractionScope
import com.example.kitty.ResolvedHyperlink
import com.example.kitty.TerminalBuffer
import com.example.kitty.TerminalTextExtractor

/**
 * Pure secret redaction filter for Phase 14 `Copy Output` sheet.
 * Masks Bearer tokens, common API keys (OpenAI/Anthropic/GitHub/AWS/Google/Slack/generic),
 * and PEM private key blocks before copying or sharing terminal output.
 */
object SecretRedactor {
    private val PEM_BLOCK_REGEX = Regex(
        """-----BEGIN ([A-Z0-9 ]*PRIVATE KEY)-----[\s\S]*?-----END \1-----"""
    )
    private val BEARER_TOKEN_REGEX = Regex(
        """(?i)\b(Bearer\s+)[A-Za-z0-9\-._~+/]{8,}=*"""
    )
    private val KNOWN_API_KEY_PREFIX_REGEX = Regex(
        """\b(sk-[A-Za-z0-9_\-]{12,}|gh[pousr]_[A-Za-z0-9]{16,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z\-_]{20,}|xox[baprs]-[A-Za-z0-9\-]{10,})\b"""
    )
    private val GENERIC_SECRET_KV_REGEX = Regex(
        """(?i)\b(api[_-]?key|secret[_-]?key|access[_-]?token|auth[_-]?token|password|passwd)\s*([:=])\s*(['"]?)([^\s'"]{8,})\3"""
    )

    private val AWS_AKIA_REGEX = Regex("""\bAKIA[0-9A-Z]{16}\b""")

    fun redact(input: String): String {
        if (input.isEmpty()) return input
        var result = PEM_BLOCK_REGEX.replace(input) {
            "-----BEGIN PRIVATE KEY-----\n[REDACTED]\n-----END PRIVATE KEY-----"
        }
        result = BEARER_TOKEN_REGEX.replace(result) { match ->
            "${match.groupValues[1]}[REDACTED]"
        }
        result = AWS_AKIA_REGEX.replace(result) {
            "AKIA[REDACTED]"
        }
        result = KNOWN_API_KEY_PREFIX_REGEX.replace(result) {
            "[REDACTED_KEY]"
        }
        result = GENERIC_SECRET_KV_REGEX.replace(result) { match ->
            val keyName = match.groupValues[1]
            val sep = match.groupValues[2]
            val quote = match.groupValues[3]
            "$keyName$sep$quote[REDACTED]$quote"
        }
        return result
    }

    fun redactSecrets(input: String): String {
        if (input.isEmpty()) return input
        var result = PEM_BLOCK_REGEX.replace(input) { match ->
            val keyType = match.groupValues[1]
            "-----BEGIN $keyType-----\n[REDACTED]\n-----END $keyType-----"
        }
        result = BEARER_TOKEN_REGEX.replace(result) { match ->
            "${match.groupValues[1]}[REDACTED]"
        }
        result = KNOWN_API_KEY_PREFIX_REGEX.replace(result) {
            "[REDACTED_KEY]"
        }
        result = GENERIC_SECRET_KV_REGEX.replace(result) { match ->
            val keyName = match.groupValues[1]
            val sep = match.groupValues[2]
            val quote = match.groupValues[3]
            "$keyName$sep$quote[REDACTED]$quote"
        }
        return result
    }
}

/**
 * Strips common shell prompt prefixes (`user@host:dir$ `, `% `, `# `, `❯ `) from lines.
 */
object PromptStripper {
    private val PROMPT_LINE_REGEX = Regex(
        """^(?:(?:\([^)]+\)\s*)?[A-Za-z0-9_.\-]+@[A-Za-z0-9_.\-]+:[^\r\n$#%❯>]*[$#%❯>]\s+|(?:PS\s+[A-Za-z]:\\[^>]*>\s+)|[$#%❯]\s+)"""
    )

    fun stripLeadingPrompts(input: String): String {
        if (input.isEmpty()) return input
        return input.lines().joinToString("\n") { line ->
            PROMPT_LINE_REGEX.replaceFirst(line, "")
        }
    }
}

enum class CopyScopeOption(val label: String) {
    LAST_COMMAND_OUTPUT("Last command output"),
    COMMANDS_ONLY("Commands only"),
    VISIBLE_SCREEN("Visible screen"),
    LAST_N_LINES("Last N lines"),
    EVERYTHING("Everything")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CopyOutputSheet(
    buffer: TerminalBuffer,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val bufferVersion by buffer.versionFlow.collectAsState()

    val hasCommandBlocks = remember(buffer) {
        buffer.oscState.commandBlocks.isNotEmpty()
    }

    var selectedScope by remember {
        mutableStateOf(
            if (hasCommandBlocks) CopyScopeOption.LAST_COMMAND_OUTPUT else CopyScopeOption.VISIBLE_SCREEN
        )
    }
    var lastNCount by remember { mutableIntStateOf(100) }
    var includeAltScreen by remember { mutableStateOf(false) }
    var joinSoftWraps by remember { mutableStateOf(true) }
    var wrapLines by remember { mutableStateOf(true) }
    var showLineNumbers by remember { mutableStateOf(false) }
    var stripPrompts by remember { mutableStateOf(false) }
    var redactSecrets by remember { mutableStateOf(false) }
    var useRangePickerMode by remember { mutableStateOf(false) }

    // Immutable snapshot version trigger: only updates when user opens sheet, changes scope/options, or taps Refresh
    var snapshotTrigger by remember { mutableIntStateOf(0) }
    var snapshotLinesWritten by remember { mutableLongStateOf(buffer.currentAbsoluteRowLong()) }

    val isAltScreenActive = buffer.isAlternateBuffer
    val currentLinesWritten = remember(bufferVersion) { buffer.currentAbsoluteRowLong() }
    val newLinesSinceSnapshot = (currentLinesWritten - snapshotLinesWritten).coerceAtLeast(0L)

    val rawSnapshotText = remember(
        snapshotTrigger,
        selectedScope,
        lastNCount,
        includeAltScreen,
        joinSoftWraps
    ) {
        snapshotLinesWritten = buffer.currentAbsoluteRowLong()
        val scope = when (selectedScope) {
            CopyScopeOption.LAST_COMMAND_OUTPUT -> ExtractionScope.LastCommandOutput
            CopyScopeOption.COMMANDS_ONLY -> ExtractionScope.CommandsOnly
            CopyScopeOption.VISIBLE_SCREEN -> ExtractionScope.VisibleScreen
            CopyScopeOption.LAST_N_LINES -> ExtractionScope.LastNLines(lastNCount)
            CopyScopeOption.EVERYTHING -> ExtractionScope.Everything
        }
        TerminalTextExtractor.extractText(
            buffer = buffer,
            scope = scope,
            options = ExtractionOptions(
                joinSoftWrappedRows = joinSoftWraps,
                trimTrailingWhitespace = true,
                includeAlternateScreen = includeAltScreen
            )
        )
    }

    val processedText = remember(rawSnapshotText, stripPrompts, redactSecrets) {
        var text = rawSnapshotText
        if (stripPrompts) {
            text = PromptStripper.stripLeadingPrompts(text)
        }
        if (redactSecrets) {
            text = SecretRedactor.redactSecrets(text)
        }
        text
    }

    val lines = remember(processedText) {
        if (processedText.isEmpty()) emptyList() else processedText.lines()
    }

    var rangeStartLine by remember(lines.size) { mutableIntStateOf(0) }
    var rangeEndLine by remember(lines.size) { mutableIntStateOf((lines.size - 1).coerceAtLeast(0)) }

    val finalSelectedText = remember(processedText, lines, useRangePickerMode, rangeStartLine, rangeEndLine) {
        if (!useRangePickerMode || lines.isEmpty()) {
            processedText
        } else {
            val s = minOf(rangeStartLine, rangeEndLine).coerceIn(0, lines.lastIndex)
            val e = maxOf(rangeStartLine, rangeEndLine).coerceIn(0, lines.lastIndex)
            lines.subList(s, e + 1).joinToString("\n")
        }
    }

    // Collect visible OSC 8 hyperlinks for quick Link Text vs URL copy
    val visibleHyperlinks = remember(snapshotTrigger, buffer) {
        val found = LinkedHashMap<String, ResolvedHyperlink>()
        for (r in 0 until buffer.rows) {
            for (c in 0 until buffer.cols) {
                val resolved = buffer.resolveHyperlinkAt(r, c)
                if (resolved != null && !found.containsKey(resolved.uri)) {
                    found[resolved.uri] = resolved
                }
            }
        }
        found.values.toList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("copy_output_modal_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header + New Lines Refresh Chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Copy Terminal Output",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${lines.size} lines • ${finalSelectedText.length} chars",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (newLinesSinceSnapshot > 0L) {
                    Surface(
                        onClick = { snapshotTrigger++ },
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.testTag("copy_output_refresh_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh output snapshot",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "$newLinesSinceSnapshot new lines - Refresh",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            // Alternate Screen Isolation Banner
            if (isAltScreenActive) {
                Surface(
                    color = Color(0xFF451A03),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alt_screen_excluded_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (includeAltScreen) {
                                    "Full-screen app active: current screen included"
                                } else {
                                    "Full-screen app active: screen excluded"
                                },
                                fontSize = 11.5.sp,
                                color = Color(0xFFFDE68A),
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Include current screen",
                                fontSize = 11.sp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Switch(
                                checked = includeAltScreen,
                                onCheckedChange = { includeAltScreen = it },
                                modifier = Modifier.testTag("include_alt_screen_switch")
                            )
                        }
                    }
                }
            }

            // Scope Chips Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CopyScopeOption.entries.forEach { option ->
                    FilterChip(
                        selected = selectedScope == option,
                        onClick = { selectedScope = option },
                        label = { Text(option.label, fontSize = 11.5.sp) },
                        modifier = Modifier.testTag("scope_chip_${option.name.lowercase()}")
                    )
                }
            }

            if (selectedScope == CopyScopeOption.LAST_N_LINES) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Lines:", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    listOf(25, 50, 100, 250, 500).forEach { count ->
                        FilterChip(
                            selected = lastNCount == count,
                            onClick = { lastNCount = count },
                            label = { Text("$count", fontSize = 11.sp) }
                        )
                    }
                }
            }

            // Formatting & Security Filter Toggles
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = wrapLines,
                    onClick = { wrapLines = !wrapLines },
                    label = { Text("Wrap", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = showLineNumbers,
                    onClick = { showLineNumbers = !showLineNumbers },
                    label = { Text("Line #", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = stripPrompts,
                    onClick = { stripPrompts = !stripPrompts },
                    label = { Text("Strip prompts", fontSize = 11.sp) },
                    modifier = Modifier.testTag("strip_prompts_chip")
                )
                FilterChip(
                    selected = redactSecrets,
                    onClick = { redactSecrets = !redactSecrets },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = { Text("Redact secrets", fontSize = 11.sp) },
                    modifier = Modifier.testTag("redact_secrets_chip")
                )
                FilterChip(
                    selected = useRangePickerMode,
                    onClick = { useRangePickerMode = !useRangePickerMode },
                    label = { Text("Tap Line Range", fontSize = 11.sp) },
                    modifier = Modifier.testTag("tap_line_range_chip")
                )
            }

            // OSC 8 Hyperlink Copy Bar (Link Text vs URL)
            if (visibleHyperlinks.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(
                            text = "Detected Links (OSC 8)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            visibleHyperlinks.forEach { link ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Link,
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        TextButton(
                                            onClick = {
                                                copyToClipboard(
                                                    context,
                                                    "Link Text",
                                                    link.displayText.ifBlank { link.uri }
                                                )
                                            }
                                        ) {
                                            Text("Copy Text", fontSize = 10.5.sp)
                                        }
                                        TextButton(
                                            onClick = {
                                                copyToClipboard(context, "Link URL", link.uri)
                                            }
                                        ) {
                                            Text("Copy URL", fontSize = 10.5.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Main Output Viewer: Either Tap-Start/End Line Picker or Native Selectable TextView
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (lines.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No output in selected scope.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (useRangePickerMode) {
                    val minSel = minOf(rangeStartLine, rangeEndLine)
                    val maxSel = maxOf(rangeStartLine, rangeEndLine)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    ) {
                        itemsIndexed(lines) { index, lineText ->
                            val isSelected = index in minSel..maxSel
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        } else {
                                            Color.Transparent
                                        },
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable {
                                        if (rangeStartLine == rangeEndLine) {
                                            rangeEndLine = index
                                        } else {
                                            rangeStartLine = index
                                            rangeEndLine = index
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "${index + 1}".padStart(4, ' ') + " ",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = lineText,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    softWrap = wrapLines,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                } else {
                    val displayWithLineNumbers = remember(processedText, lines, showLineNumbers) {
                        if (!showLineNumbers) {
                            processedText
                        } else {
                            lines.mapIndexed { idx, ln ->
                                "${(idx + 1).toString().padStart(4, ' ')} | $ln"
                            }.joinToString("\n")
                        }
                    }
                    val textColorArgb = MaterialTheme.colorScheme.onSurface.toArgb()

                    AndroidView(
                        factory = { ctx ->
                            TextView(ctx).apply {
                                typeface = Typeface.MONOSPACE
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                                setTextIsSelectable(true)
                                setPadding(24, 24, 24, 24)
                            }
                        },
                        update = { tv ->
                            tv.setTextColor(textColorArgb)
                            tv.setHorizontallyScrolling(!wrapLines)
                            if (tv.text.toString() != displayWithLineNumbers) {
                                tv.text = displayWithLineNumbers
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("copy_output_selectable_textview")
                    )
                }
            }

            HorizontalDivider()

            // Bottom Action Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        if (finalSelectedText.isNotEmpty()) {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, finalSelectedText)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Share Terminal Output"))
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("share_output_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share")
                }

                Button(
                    onClick = {
                        copyToClipboard(context, "Terminal Output", finalSelectedText)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("copy_output_confirm_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (useRangePickerMode) "Copy Range" else "Copy Output")
                }
            }
        }
    }
}

internal fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}
