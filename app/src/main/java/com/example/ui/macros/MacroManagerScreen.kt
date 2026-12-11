package com.example.ui.macros

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.AppDatabase
import com.example.data.shortcuts.AnsiKeycodeEntry
import com.example.data.shortcuts.InAppActionId
import com.example.data.shortcuts.PaletteCategory
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.shortcuts.ShortcutPayloadType
import com.example.data.shortcuts.ShortcutsYamlManager
import com.example.data.shortcuts.shortcutsStore
import com.example.data.ssh.SessionManager
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MacroManagerScreen(
    database: AppDatabase,
    sessionManager: SessionManager,
    onNavigateBack: () -> Unit,
    onExecuteShortcutEntry: ((ShortcutEntry) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        context.shortcutsStore().init(context)
    }

    val shortcuts by context.shortcutsStore().shortcutsFlow.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategoryFilter by remember { mutableStateOf<PaletteCategory?>(null) }

    var showCreateOrEditDialog by remember { mutableStateOf(false) }
    var entryToEdit by remember { mutableStateOf<ShortcutEntry?>(null) }
    var entryToDelete by remember { mutableStateOf<ShortcutEntry?>(null) }
    var showAnsiReferenceDialog by remember { mutableStateOf(false) }
    var showYamlImportExportDialog by remember { mutableStateOf(false) }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(
                    uri
                )?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                if (!text.isNullOrBlank()) {
                    val res = context.shortcutsStore().importYamlString(context, text)
                    res.onSuccess { count ->
                        Toast.makeText(
                            context,
                            "Imported $count shortcuts into shortcuts.yml",
                            Toast.LENGTH_SHORT
                        ).show()
                    }.onFailure { err ->
                        Toast.makeText(context, "YAML Import Error: ${err.message}", Toast.LENGTH_LONG).show()
                    }.let {}
                }
            }.let {}
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-yaml")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val yaml = context.shortcutsStore().exportYamlString()
                context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(yaml)
                }
                Toast.makeText(context, "Exported shortcuts.yml successfully", Toast.LENGTH_SHORT).show()
            }.let {}
        }
    }

    fun triggerShortcutNow(entry: ShortcutEntry) {
        if (onExecuteShortcutEntry != null) {
            onExecuteShortcutEntry(entry)
            return
        }
        when (entry.type) {
            ShortcutPayloadType.ACTION -> {
                Toast.makeText(context, "Action: ${entry.name}", Toast.LENGTH_SHORT).show()
            }
            ShortcutPayloadType.ANSI -> {
                val bytes = ShortcutsYamlManager.resolveAnsiPayloadBytes(entry.output)
                sessionManager.sendBytesToActiveTab(bytes, normalizeNewlinesToCr = false)
                Toast.makeText(context, "Sent ANSI: ${entry.name}", Toast.LENGTH_SHORT).show()
            }
            ShortcutPayloadType.SNIPPET -> {
                val payload = if (entry.autoExecute) "${entry.output}\r" else entry.output
                sessionManager.sendTextToActiveTab(payload)
                Toast.makeText(
                    context,
                    if (entry.autoExecute) "Executed: ${entry.name}" else "Pasted: ${entry.name}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val filteredShortcuts = remember(shortcuts, searchQuery, selectedCategoryFilter) {
        shortcuts.filter { entry ->
            val matchesCat = selectedCategoryFilter == null || entry.resolvedScope == selectedCategoryFilter
            matchesCat && entry.matchesSearch(searchQuery)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Shortcut & YAML Manager", fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text(
                            text = "shortcuts.yml • In App & In Server shortcuts",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showAnsiReferenceDialog = true },
                        modifier = Modifier.testTag("open_ansi_reference_button")
                    ) {
                        Icon(Icons.Default.Code, contentDescription = "ANSI Keycode Catalog")
                    }
                    IconButton(
                        onClick = { showYamlImportExportDialog = true },
                        modifier = Modifier.testTag("open_yaml_import_export_button")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = "Import / Export shortcuts.yml")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    entryToEdit = null
                    showCreateOrEditDialog = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("create_shortcut_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Create Shortcut")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Quick Action Row: Import YAML | Export YAML | ANSI Catalog
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { importFileLauncher.launch("*/*") },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp).testTag("import_shortcuts_yml_button")
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Import YAML", fontSize = 11.sp)
                }

                OutlinedButton(
                    onClick = { exportFileLauncher.launch("shortcuts.yml") },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp).testTag("export_shortcuts_yml_button")
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export YAML", fontSize = 11.sp)
                }

                OutlinedButton(
                    onClick = { showYamlImportExportDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp).testTag("inspect_shortcuts_yml_button")
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("View / Paste YAML", fontSize = 11.sp)
                }

                OutlinedButton(
                    onClick = { showAnsiReferenceDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("ANSI Codes (${ShortcutsYamlManager.ansiKeycodeCatalog.size})", fontSize = 11.sp)
                }
            }

            // Search & Scope Filter
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        "Search by plain-text name, shortcut (Ctrl+R), or snippet...",
                        fontSize = 12.5.sp
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("shortcut_manager_search_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedCategoryFilter == null,
                    onClick = { selectedCategoryFilter = null },
                    label = { Text("All (${shortcuts.size})", fontSize = 11.5.sp) }
                )
                PaletteCategory.entries.forEach { cat ->
                    val count = shortcuts.count { it.resolvedScope == cat }
                    FilterChip(
                        selected = selectedCategoryFilter == cat,
                        onClick = {
                            selectedCategoryFilter = if (selectedCategoryFilter == cat) null else cat
                        },
                        label = { Text("${cat.tabTitle} Commands ($count)", fontSize = 11.5.sp) }
                    )
                }
            }

            if (filteredShortcuts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Keyboard,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No matching entries in shortcuts.yml",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                entryToEdit = null
                                showCreateOrEditDialog = true
                            }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Create Shortcut", fontSize = 12.sp)
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    items(filteredShortcuts, key = { it.id }) { entry ->
                        ShortcutEntryCard(
                            entry = entry,
                            onTrigger = { triggerShortcutNow(entry) },
                            onToggleKeybar = { pinned ->
                                context.shortcutsStore().setPinnedToKeybar(context, entry.id, pinned)
                            },
                            onEdit = {
                                entryToEdit = entry
                                showCreateOrEditDialog = true
                            },
                            onDelete = {
                                entryToDelete = entry
                            }
                        )
                    }
                }
            }
        }
    }

    if (showCreateOrEditDialog) {
        CreateOrEditShortcutDialog(
            initialEntry = entryToEdit,
            onSave = { saved ->
                context.shortcutsStore().upsertShortcut(context, saved)
                showCreateOrEditDialog = false
                Toast.makeText(context, "Saved '${saved.name}' to shortcuts.yml", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showCreateOrEditDialog = false }
        )
    }

    entryToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text("Delete Shortcut") },
            text = { Text("Remove '${target.name}' from shortcuts.yml?") },
            confirmButton = {
                Button(
                    onClick = {
                        context.shortcutsStore().deleteShortcut(context, target.id)
                        entryToDelete = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { entryToDelete = null }) { Text("Cancel") }
            }
        )
    }

    if (showAnsiReferenceDialog) {
        AnsiKeycodeReferenceDialog(
            onCreateShortcutFromAnsi = { ansi ->
                showAnsiReferenceDialog = false
                entryToEdit = ShortcutEntry(
                    name = ansi.label,
                    description = ansi.description,
                    category = PaletteCategory.IN_SERVER,
                    shortcut = "",
                    type = ShortcutPayloadType.ANSI,
                    output = ansi.codeId,
                    autoExecute = true
                )
                showCreateOrEditDialog = true
            },
            onCopyCodeId = { codeId ->
                clipboardManager.setText(AnnotatedString(codeId))
                Toast.makeText(context, "Copied $codeId", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showAnsiReferenceDialog = false }
        )
    }

    if (showYamlImportExportDialog) {
        YamlInspectAndPasteDialog(
            yamlContent = context.shortcutsStore().exportYamlString(),
            onApplyYaml = { editedYaml ->
                val result = context.shortcutsStore().importYamlString(context, editedYaml)
                result.onSuccess { count ->
                    Toast.makeText(context, "Updated shortcuts.yml ($count shortcuts)", Toast.LENGTH_SHORT).show()
                    showYamlImportExportDialog = false
                }.onFailure { err ->
                    Toast.makeText(context, "Invalid YAML: ${err.message}", Toast.LENGTH_LONG).show()
                }.let {}
            },
            onShareYaml = {
                val yaml = context.shortcutsStore().exportYamlString()
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "shortcuts.yml")
                    putExtra(Intent.EXTRA_TEXT, yaml)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Export shortcuts.yml"))
            },
            onResetDefaults = {
                context.shortcutsStore().resetToDefaults(context)
                Toast.makeText(context, "Reset shortcuts.yml to defaults", Toast.LENGTH_SHORT).show()
                showYamlImportExportDialog = false
            },
            onDismiss = { showYamlImportExportDialog = false }
        )
    }
}

@Composable
private fun ShortcutEntryCard(
    entry: ShortcutEntry,
    onTrigger: () -> Unit,
    onToggleKeybar: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val scope = entry.resolvedScope
    val (pillBg, pillBorder, pillText) = when (scope) {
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

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            // Line 1: Plaintext Name + Inline Category Pill on left, Shortcut Key Combo + actions on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Text(
                        text = entry.name,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = pillBg,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.border(0.75.dp, pillBorder, RoundedCornerShape(4.dp))
                    ) {
                        Text(
                            text = scope.tabTitle,
                            color = pillText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 9.5.sp,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (entry.shortcut.isNotBlank()) {
                        Surface(
                            color = Color(0xFF0F172A),
                            border = BorderStroke(0.75.dp, Color(0xFF334155)),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Text(
                                text = entry.shortcut,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFFE2E8F0),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    IconButton(onClick = onTrigger, modifier = Modifier.size(26.dp)) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "Run",
                            tint = Color(0xFF22D3EE),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = onEdit, modifier = Modifier.size(26.dp)) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Edit",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // Line 2: Content / Prompt / Code / Docstring + compact keybar pin toggle
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val docstringOrOutput = buildString {
                    if (entry.description.isNotBlank()) append(entry.description)
                    if (entry.output.isNotBlank() && !entry.description.equals(entry.output, ignoreCase = true)) {
                        if (isNotEmpty()) append(" • ")
                        append(entry.output.replace("\n", " ↵ "))
                    }
                }
                Text(
                    text = docstringOrOutput,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (entry.pinToKeybar) "★ Keybar" else "☆ Keybar",
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (entry.pinToKeybar) Color(0xFF38BDF8) else MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .clickable { onToggleKeybar(!entry.pinToKeybar) }
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CreateOrEditShortcutDialog(
    initialEntry: ShortcutEntry?,
    onSave: (ShortcutEntry) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialEntry?.name ?: "") }
    var description by remember { mutableStateOf(initialEntry?.description ?: "") }
    var type by remember { mutableStateOf(initialEntry?.type ?: ShortcutPayloadType.SNIPPET) }
    var category by remember {
        mutableStateOf(
            if ((initialEntry?.type ?: ShortcutPayloadType.SNIPPET) == ShortcutPayloadType.ACTION) {
                PaletteCategory.IN_APP
            } else {
                PaletteCategory.IN_SERVER
            }
        )
    }
    var shortcut by remember { mutableStateOf(initialEntry?.shortcut ?: "") }
    var output by remember {
        mutableStateOf(
            initialEntry?.output ?: when (type) {
                ShortcutPayloadType.ACTION -> InAppActionId.NEW_TERMINAL.actionId
                ShortcutPayloadType.ANSI -> ShortcutsYamlManager.ansiKeycodeCatalog.first().codeId
                ShortcutPayloadType.SNIPPET -> ""
            }
        )
    }
    var autoExecute by remember { mutableStateOf(initialEntry?.autoExecute ?: true) }
    var pinToKeybar by remember { mutableStateOf(initialEntry?.pinToKeybar ?: false) }

    var actionDropdownExpanded by remember { mutableStateOf(false) }
    var ansiDropdownExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialEntry == null) "Create Shortcut" else "Edit Shortcut",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Scope Selection: Strictly either In App Command or In Server Command
                Text("Command Scope (Mutually Exclusive):", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = category == PaletteCategory.IN_APP,
                        onClick = {
                            category = PaletteCategory.IN_APP
                            type = ShortcutPayloadType.ACTION
                            if (InAppActionId.fromId(output) == null) {
                                output = InAppActionId.NEW_TERMINAL.actionId
                            }
                        },
                        label = { Text("In App Command", fontSize = 11.5.sp) }
                    )
                    FilterChip(
                        selected = category == PaletteCategory.IN_SERVER,
                        onClick = {
                            category = PaletteCategory.IN_SERVER
                            if (type == ShortcutPayloadType.ACTION) {
                                type = ShortcutPayloadType.SNIPPET
                                output = ""
                            }
                        },
                        label = { Text("In Server Command", fontSize = 11.5.sp) }
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Plaintext Name *") },
                    placeholder = { Text("e.g. Split Right, Deploy Staging") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("shortcut_creator_name_input")
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Docstring / Description") },
                    placeholder = { Text("Shown on 2nd line in Command Palette") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = shortcut,
                    onValueChange = { shortcut = it },
                    label = { Text("Shortcut Key Combo (Optional)") },
                    placeholder = { Text("e.g. Ctrl+R, Alt+0") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("shortcut_creator_chord_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Ctrl+", "Alt+", "Shift+").forEach { modPrefix ->
                        FilterChip(
                            selected = shortcut.contains(modPrefix, ignoreCase = true),
                            onClick = {
                                if (!shortcut.contains(modPrefix, ignoreCase = true)) {
                                    shortcut = modPrefix + shortcut
                                }
                            },
                            label = { Text("+ $modPrefix", fontSize = 11.sp) }
                        )
                    }
                }

                if (category == PaletteCategory.IN_SERVER) {
                    Text("Server Payload Type:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = type == ShortcutPayloadType.SNIPPET,
                            onClick = { type = ShortcutPayloadType.SNIPPET },
                            label = { Text("Shell / Prompt / Code", fontSize = 11.5.sp) }
                        )
                        FilterChip(
                            selected = type == ShortcutPayloadType.ANSI,
                            onClick = {
                                type = ShortcutPayloadType.ANSI
                                if (ShortcutsYamlManager.ansiKeycodeCatalog.none { it.codeId == output }) {
                                    output = ShortcutsYamlManager.ansiKeycodeCatalog.first().codeId
                                }
                            },
                            label = { Text("ANSI / Tmux Keycode", fontSize = 11.5.sp) }
                        )
                    }
                }

                when (type) {
                    ShortcutPayloadType.ACTION -> {
                        val currentAction = InAppActionId.fromId(output) ?: InAppActionId.NEW_TERMINAL
                        ExposedDropdownMenuBox(
                            expanded = actionDropdownExpanded,
                            onExpandedChange = { actionDropdownExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = "${currentAction.title} (${currentAction.actionId})",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Select In-App Action") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(
                                        expanded = actionDropdownExpanded
                                    )
                                },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = actionDropdownExpanded,
                                onDismissRequest = { actionDropdownExpanded = false }
                            ) {
                                InAppActionId.entries.forEach { act ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(act.title, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                                Text(
                                                    act.description,
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            output = act.actionId
                                            if (name.isBlank()) name = act.title
                                            if (description.isBlank()) description = act.description
                                            actionDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    ShortcutPayloadType.ANSI -> {
                        val currentAnsi = ShortcutsYamlManager.ansiKeycodeCatalog.firstOrNull { it.codeId == output }
                        ExposedDropdownMenuBox(
                            expanded = ansiDropdownExpanded,
                            onExpandedChange = { ansiDropdownExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = currentAnsi?.let { "${it.codeId} — ${it.label}" } ?: output,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Choose from ANSI Keycode Reference") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(
                                        expanded = ansiDropdownExpanded
                                    )
                                },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = ansiDropdownExpanded,
                                onDismissRequest = { ansiDropdownExpanded = false }
                            ) {
                                ShortcutsYamlManager.ansiKeycodeCatalog.forEach { ansi ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    "${ansi.codeId} (${ansi.escapedSequence})",
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.5.sp
                                                )
                                                Text(
                                                    "${ansi.label} • ${ansi.description}",
                                                    fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            output = ansi.codeId
                                            if (name.isBlank()) name = ansi.label
                                            if (description.isBlank()) description = ansi.description
                                            ansiDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = output,
                            onValueChange = { output = it },
                            label = { Text("ANSI Keycode ID or Raw Sequence (e.g. \\x1b[A)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    ShortcutPayloadType.SNIPPET -> {
                        OutlinedTextField(
                            value = output,
                            onValueChange = { output = it },
                            label = { Text("Content / Prompt / Code Snippet *") },
                            placeholder = { Text("e.g. tmux new-session -A -s main") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().testTag("shortcut_creator_output_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (autoExecute) "Execute Immediately (Enter)" else "Paste Only (No Enter)",
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = autoExecute,
                                onCheckedChange = { autoExecute = it },
                                modifier = Modifier.testTag("shortcut_creator_auto_execute_switch")
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pin to Keybar Above Keyboard", fontWeight = FontWeight.Medium, fontSize = 12.sp)
                    Switch(
                        checked = pinToKeybar,
                        onCheckedChange = { pinToKeybar = it }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && output.isNotBlank(),
                onClick = {
                    val resolvedScope = if (type == ShortcutPayloadType.ACTION) PaletteCategory.IN_APP else PaletteCategory.IN_SERVER
                    val entry = ShortcutEntry(
                        id = initialEntry?.id ?: UUID.randomUUID().toString(),
                        name = name.trim(),
                        description = description.trim(),
                        category = resolvedScope,
                        shortcut = shortcut.trim(),
                        type = type,
                        output = output.trim(),
                        autoExecute = autoExecute,
                        pinToKeybar = pinToKeybar,
                        terminalOnly = resolvedScope == PaletteCategory.IN_SERVER ||
                            InAppActionId.fromId(output.trim())?.terminalOnly == true
                    )
                    onSave(entry)
                },
                modifier = Modifier.testTag("shortcut_creator_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AnsiKeycodeReferenceDialog(
    onCreateShortcutFromAnsi: (AnsiKeycodeEntry) -> Unit,
    onCopyCodeId: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var filterQuery by remember { mutableStateOf("") }
    val filteredCatalog = remember(filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) {
            ShortcutsYamlManager.ansiKeycodeCatalog
        } else {
            ShortcutsYamlManager.ansiKeycodeCatalog.filter {
                it.codeId.lowercase().contains(q) ||
                    it.label.lowercase().contains(q) ||
                    it.description.lowercase().contains(q) ||
                    it.category.lowercase().contains(q)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("ANSI Keycode Reference Catalog", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    text = "All symbolic ANSI keycodes embedded in shortcuts.yml",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("Filter ANSI keycodes (e.g. TMUX, F1, CTRL)...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    items(filteredCatalog, key = { it.codeId }) { ansi ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onCreateShortcutFromAnsi(ansi) }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = ansi.codeId,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = ansi.escapedSequence,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = Color(0xFF10B981)
                                        )
                                    }
                                    Text(
                                        text = "${ansi.label} — ${ansi.description}",
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onCopyCodeId(ansi.codeId) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Copy ANSI ID",
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun YamlInspectAndPasteDialog(
    yamlContent: String,
    onApplyYaml: (String) -> Unit,
    onShareYaml: () -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    var editableYaml by remember(yamlContent) { mutableStateOf(yamlContent) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("shortcuts.yml Configuration", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                IconButton(onClick = onResetDefaults) {
                    Icon(Icons.Default.Restore, contentDescription = "Reset Defaults")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Inspect, paste, or export your shortcuts.yml file (includes the full ANSI keycodes catalog and all searchable shortcuts).",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = editableYaml,
                    onValueChange = { editableYaml = it },
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    ),
                    minLines = 10,
                    maxLines = 16,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("yaml_raw_editor_input")
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onShareYaml) {
                    Text("Share YAML")
                }
                Button(onClick = { onApplyYaml(editableYaml) }) {
                    Text("Save YAML")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
