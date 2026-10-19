package com.example.ui.terminal

import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theme.RainglowTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalFontSelectionSheet(
    theme: RainglowTheme,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val availableFonts by TerminalFontManager.availableFontsFlow.collectAsState()
    val typographyConfig by TerminalFontManager.configFlow.collectAsState()

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isErrorStatus by remember { mutableStateOf(false) }

    // File picker launcher for .ttf and .otf font files
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val result = TerminalFontManager.importFontFromUri(context, uri)
            result.onSuccess { importedFont ->
                statusMessage = "Successfully imported: ${importedFont.name}"
                isErrorStatus = false
                Toast.makeText(context, "Font ${importedFont.name} imported and applied", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                statusMessage = err.message ?: "Failed to import font"
                isErrorStatus = true
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 32.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.FormatSize,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Terminal Typography",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Configure monospaced fonts, sizing, and line height",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(onClick = onDismissRequest) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Status message banner if any
            if (statusMessage != null) {
                Surface(
                    color = if (isErrorStatus) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusMessage!!,
                            color = if (isErrorStatus) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { statusMessage = null },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Dismiss",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Live Preview Card
            Text(
                text = "Live Terminal Preview",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))

            TerminalTypographyPreview(
                theme = theme,
                fontId = typographyConfig.fontId,
                fontSizeSp = typographyConfig.fontSizeSp,
                lineSpacingMultiplier = typographyConfig.lineSpacingMultiplier,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(14.dp))

            // Font Sizing Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Font Sizing",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${String.format("%.1f", typographyConfig.fontSizeSp)} sp",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        val newSize = (typographyConfig.fontSizeSp - 0.5f).coerceAtLeast(8.5f)
                        TerminalFontManager.updateConfig(context, fontSizeSp = newSize)
                    }
                ) {
                    Text("-", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }

                Slider(
                    value = typographyConfig.fontSizeSp,
                    onValueChange = { TerminalFontManager.updateConfig(context, fontSizeSp = it) },
                    valueRange = 9f..24f,
                    steps = 30,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = {
                        val newSize = (typographyConfig.fontSizeSp + 0.5f).coerceAtMost(24f)
                        TerminalFontManager.updateConfig(context, fontSizeSp = newSize)
                    }
                ) {
                    Text("+", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Line Spacing / Height Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Line Spacing / Height",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${String.format("%.2f", typographyConfig.lineSpacingMultiplier)}x",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }

            Slider(
                value = typographyConfig.lineSpacingMultiplier,
                onValueChange = { TerminalFontManager.updateConfig(context, lineSpacingMultiplier = it) },
                valueRange = 0.95f..1.55f,
                steps = 12,
                modifier = Modifier.fillMaxWidth()
            )

            // Preset line spacing chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val presets = listOf(
                    "Compact (1.0x)" to 1.0f,
                    "Standard (1.15x)" to 1.15f,
                    "Spacious (1.3x)" to 1.30f,
                    "Tall (1.45x)" to 1.45f
                )
                for ((label, mult) in presets) {
                    val isSelected = Math.abs(typographyConfig.lineSpacingMultiplier - mult) < 0.04f
                    FilterChip(
                        selected = isSelected,
                        onClick = { TerminalFontManager.updateConfig(context, lineSpacingMultiplier = mult) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(14.dp))

            // Font Families Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Monospaced Fonts",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Select built-in or imported .ttf / .otf fonts",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Import Button
                OutlinedButton(
                    onClick = {
                        fontPickerLauncher.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-opentype", "application/octet-stream", "*/*"))
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.UploadFile,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import Font", fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // List of Fonts
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (font in availableFonts) {
                    val isSelected = font.id == typographyConfig.fontId
                    val itemTypeface = TerminalFontManager.getTypeface(context, font.id)

                    Surface(
                        onClick = { TerminalFontManager.updateConfig(context, fontId = font.id) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainer,
                        border = if (isSelected) androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { TerminalFontManager.updateConfig(context, fontId = font.id) },
                                modifier = Modifier.size(24.dp)
                            )

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = font.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (font.sourceType == FontSourceType.LOCAL_FILE) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = "IMPORTED",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = font.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                // Render sample glyphs in this font's specific typeface
                                FontGlyphSample(
                                    typeface = itemTypeface,
                                    theme = theme,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            // Delete button for custom user fonts
                            if (font.isDeletable) {
                                IconButton(
                                    onClick = {
                                        val deleted = TerminalFontManager.deleteCustomFont(context, font.id)
                                        if (deleted) {
                                            statusMessage = "Removed font: ${font.name}"
                                            isErrorStatus = false
                                        }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete custom font",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Reset to defaults
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        TerminalFontManager.updateConfig(
                            context = context,
                            fontId = TerminalFontManager.FONT_JETBRAINS_MONO,
                            fontSizeSp = 13.5f,
                            lineSpacingMultiplier = 1.15f
                        )
                        statusMessage = "Restored default typography settings"
                        isErrorStatus = false
                    }
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset to Defaults")
                }
            }
        }
    }
}

@Composable
private fun TerminalTypographyPreview(
    theme: RainglowTheme,
    fontId: String,
    fontSizeSp: Float,
    lineSpacingMultiplier: Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val typeface = remember(fontId) { TerminalFontManager.getTypeface(context, fontId) }

    val sampleLines = listOf(
        "user@termshark:~$ uname -a",
        "Linux mobile-terminal 6.1.0 #42 SMP PREEMPT aarch64",
        "[✓] SSH: root@192.168.1.100:22 (Ed25519 verified)",
        "┌──[ System Monitor ]─────────────────────────┐",
        "│ CPU: 14.2%  | RAM: 3.4G / 8.0G | STATUS: OK │",
        "└──[ 0 ERRORS ]───────────────────────────────┘"
    )

    Surface(
        color = theme.background,
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.heightIn(min = 140.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
                .height((sampleLines.size * fontSizeSp * lineSpacingMultiplier * 1.55f).coerceIn(120f, 220f).dp)
        ) {
            val textPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                isSubpixelText = true
                this.typeface = typeface
                this.textSize = with(density) { fontSizeSp.sp.toPx() }
                this.color = theme.foreground.toArgb()
            }

            val fontMetrics = textPaint.fontMetrics
            val rawCellHeight = fontMetrics.bottom - fontMetrics.top
            val cellHeight = rawCellHeight * lineSpacingMultiplier
            val extraPad = (cellHeight - rawCellHeight) / 2f

            for ((i, line) in sampleLines.withIndex()) {
                val yTop = i * cellHeight
                val yBaseline = yTop - fontMetrics.top + extraPad

                // Color coding for visual interest
                when {
                    line.startsWith("user@") -> textPaint.color = theme.ansiGreen.toArgb()
                    line.startsWith("[✓]") -> textPaint.color = theme.ansiCyan.toArgb()
                    line.startsWith("┌") || line.startsWith("│") || line.startsWith("└") -> textPaint.color = theme.ansiBlue.toArgb()
                    else -> textPaint.color = theme.foreground.toArgb()
                }

                drawIntoCanvas { composeCanvas ->
                    composeCanvas.nativeCanvas.drawText(line, 4f, yBaseline, textPaint)
                }
            }
        }
    }
}

@Composable
private fun FontGlyphSample(
    typeface: Typeface,
    theme: RainglowTheme,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    Canvas(
        modifier = modifier
            .height(20.dp)
            .fillMaxWidth()
    ) {
        val sampleText = "0123456789 ABCxyz => -> == != {} []"
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            isSubpixelText = true
            this.typeface = typeface
            this.textSize = with(density) { 11.sp.toPx() }
            this.color = theme.foreground.copy(alpha = 0.85f).toArgb()
        }
        val baseline = -paint.fontMetrics.top
        drawIntoCanvas { composeCanvas ->
            composeCanvas.nativeCanvas.drawText(sampleText, 0f, baseline, paint)
        }
    }
}
