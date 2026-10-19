package com.example.ui.macros

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.AppDatabase
import com.example.data.model.MacroEntity
import com.example.data.model.MacroStep
import com.example.data.model.MacroStepType
import com.example.data.ssh.SessionManager
import com.example.kitty.KittyProtocol
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacroManagerScreen(
    database: AppDatabase,
    sessionManager: SessionManager,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val macros by database.macroDao().getAllMacros().collectAsState(initial = emptyList())

    var showCreateDialog by remember { mutableStateOf(false) }
    var macroToEdit by remember { mutableStateOf<MacroEntity?>(null) }
    var macroToDelete by remember { mutableStateOf<MacroEntity?>(null) }

    fun executeMacro(macro: MacroEntity) {
        val steps = macro.parseSteps()
        scope.launch {
            Toast.makeText(context, "Running macro: ${macro.name}", Toast.LENGTH_SHORT).show()
            for (step in steps) {
                when (step.type) {
                    MacroStepType.SEND_TEXT -> {
                        sessionManager.sendTextToActiveTab(step.payload)
                    }
                    MacroStepType.PRESS_KEY -> {
                        sessionManager.sendKeyToActiveTab(step.keyCode)
                    }
                    MacroStepType.CTRL_COMBO -> {
                        val key = step.payload.firstOrNull() ?: 'c'
                        val ctrlCode = if (key in 'a'..'z') key.code - 96 else if (key in 'A'..'Z') key.code - 64 else key.code
                        val tab = sessionManager.getActiveTab()
                        tab?.sshClient?.sendBytes(byteArrayOf(ctrlCode.toByte()))
                        tab?.localShell?.handleInput(ctrlCode.toChar().toString())
                    }
                    MacroStepType.DELAY -> {
                        delay(step.delayMs)
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Terminal Macro Manager", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("One-tap command sequences on the scrolling keybar", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    macroToEdit = null
                    showCreateDialog = true
                },
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Create Macro")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Explanatory Banner
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Macros send automated command sequences to the terminal. When 'Pinned to Keybar' is active, the macro appears as a custom touch key on the terminal keybar.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        lineHeight = 16.sp
                    )
                }
            }

            if (macros.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Keyboard,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No macros created yet",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap + to record or compose your first automated command",
                            color = MaterialTheme.colorScheme.outline,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    // Provision sample developer macros
                                    database.macroDao().insertMacro(
                                        MacroEntity.createSimpleCommand("Git Status", "git status", "GIT-ST", "#10B981")
                                    )
                                    database.macroDao().insertMacro(
                                        MacroEntity.createSimpleCommand("Docker Ps", "docker ps -a", "DKR", "#38BDF8")
                                    )
                                    database.macroDao().insertMacro(
                                        MacroEntity.createSimpleCommand("Htop Process Monitor", "htop", "HTOP", "#F59E0B")
                                    )
                                }
                            }
                        ) {
                            Text("Add Sample Macros")
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    items(macros, key = { it.id }) { macro ->
                        MacroItemCard(
                            macro = macro,
                            onExecute = { executeMacro(macro) },
                            onToggleKeybar = { enabled ->
                                scope.launch {
                                    database.macroDao().updateAddedToKeybar(macro.id, enabled)
                                }
                            },
                            onEdit = {
                                macroToEdit = macro
                                showCreateDialog = true
                            },
                            onDelete = {
                                macroToDelete = macro
                            }
                        )
                    }
                }
            }
        }
    }

    // Create / Edit Macro Dialog
    if (showCreateDialog) {
        CreateOrEditMacroDialog(
            initialMacro = macroToEdit,
            onSave = { newMacro ->
                scope.launch {
                    database.macroDao().insertMacro(newMacro)
                    showCreateDialog = false
                    Toast.makeText(context, "Saved macro: ${newMacro.name}", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    // Delete Confirmation
    macroToDelete?.let { macro ->
        AlertDialog(
            onDismissRequest = { macroToDelete = null },
            title = { Text("Delete Macro") },
            text = { Text("Are you sure you want to delete macro '${macro.name}'?") },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            database.macroDao().deleteMacro(macro)
                            macroToDelete = null
                        }
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { macroToDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MacroItemCard(
    macro: MacroEntity,
    onExecute: () -> Unit,
    onToggleKeybar: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val steps = remember(macro.stepsJson) { macro.parseSteps() }
    val parsedColor = remember(macro.colorHex) {
        try {
            Color(android.graphics.Color.parseColor(macro.colorHex))
        } catch (e: Exception) {
            Color(0xFF38BDF8)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = parsedColor.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text(
                            text = macro.shortcutLabel,
                            color = parsedColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = macro.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Steps overview
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(6.dp))
                    .padding(8.dp)
                    .fillMaxWidth()
            ) {
                for (s in steps.take(4)) {
                    val stepDesc = when (s.type) {
                        MacroStepType.SEND_TEXT -> "Send: \"${s.payload}\""
                        MacroStepType.PRESS_KEY -> "Key: ${KittyProtocol.allKittyKeys.find { it.code == s.keyCode }?.label ?: "Code ${s.keyCode}"}"
                        MacroStepType.CTRL_COMBO -> "Ctrl + ${s.payload}"
                        MacroStepType.DELAY -> "Wait ${s.delayMs}ms"
                    }
                    Text(
                        text = "• $stepDesc",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = macro.addedToKeybar,
                        onCheckedChange = onToggleKeybar
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (macro.addedToKeybar) "On Keybar" else "Hidden",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(
                    onClick = onExecute,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Trigger Now", fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateOrEditMacroDialog(
    initialMacro: MacroEntity? = null,
    onSave: (MacroEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialMacro?.name ?: "") }
    var shortcut by remember { mutableStateOf(initialMacro?.shortcutLabel ?: "") }
    var colorHex by remember { mutableStateOf(initialMacro?.colorHex ?: "#38BDF8") }

    val steps = remember {
        mutableStateListOf<MacroStep>().apply {
            if (initialMacro != null) {
                addAll(initialMacro.parseSteps())
            } else {
                add(MacroStep(MacroStepType.SEND_TEXT, "git status"))
                add(MacroStep(MacroStepType.PRESS_KEY, keyCode = KittyProtocol.KEY_ENTER))
            }
        }
    }

    var selectedKittyKeyToInsert by remember { mutableStateOf(KittyProtocol.allKittyKeys.first()) }
    var kittyKeyMenuExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialMacro == null) "New Terminal Macro" else "Edit Macro") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        if (shortcut.isEmpty() && it.isNotEmpty()) {
                            shortcut = it.take(4).uppercase()
                        }
                    },
                    label = { Text("Macro Name (e.g. Git Pull)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = shortcut,
                        onValueChange = { shortcut = it.take(6) },
                        label = { Text("Keybar Label (Max 6)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = colorHex,
                        onValueChange = { colorHex = it },
                        label = { Text("Color Hex") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("Macro Steps Sequence:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)

                for (idx in steps.indices) {
                    val step = steps[idx]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("${idx + 1}.", fontSize = 12.sp, modifier = Modifier.width(20.dp))
                        when (step.type) {
                            MacroStepType.SEND_TEXT -> {
                                OutlinedTextField(
                                    value = step.payload,
                                    onValueChange = { steps[idx] = step.copy(payload = it) },
                                    label = { Text("Send Command Text") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            MacroStepType.PRESS_KEY -> {
                                val label = KittyProtocol.allKittyKeys.find { it.code == step.keyCode }?.label ?: "Key ${step.keyCode}"
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 12.dp)) {
                                        Text("Kitty Key: $label", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                    }
                                }
                            }
                            MacroStepType.CTRL_COMBO -> {
                                OutlinedTextField(
                                    value = step.payload,
                                    onValueChange = { steps[idx] = step.copy(payload = it.take(1)) },
                                    label = { Text("Ctrl + Key (e.g. c)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            MacroStepType.DELAY -> {
                                OutlinedTextField(
                                    value = step.delayMs.toString(),
                                    onValueChange = { steps[idx] = step.copy(delayMs = it.toLongOrNull() ?: 200L) },
                                    label = { Text("Pause (ms)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        IconButton(onClick = { if (steps.size > 1) steps.removeAt(idx) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove step", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Step Adder Buttons
                Text("Add Next Step:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { steps.add(MacroStep(MacroStepType.SEND_TEXT, "")) },
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("+ Text", fontSize = 11.sp)
                    }
                    Button(
                        onClick = { steps.add(MacroStep(MacroStepType.PRESS_KEY, keyCode = selectedKittyKeyToInsert.code)) },
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("+ Kitty Key", fontSize = 11.sp)
                    }
                    Button(
                        onClick = { steps.add(MacroStep(MacroStepType.CTRL_COMBO, payload = "c")) },
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("+ Ctrl+C", fontSize = 11.sp)
                    }
                    Button(
                        onClick = { steps.add(MacroStep(MacroStepType.DELAY, delayMs = 300L)) },
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("+ Wait", fontSize = 11.sp)
                    }
                }

                // Dropdown to choose which Kitty Protocol key to insert
                ExposedDropdownMenuBox(
                    expanded = kittyKeyMenuExpanded,
                    onExpandedChange = { kittyKeyMenuExpanded = it }
                ) {
                    OutlinedTextField(
                        value = "${selectedKittyKeyToInsert.label} (${selectedKittyKeyToInsert.category})",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Choose Kitty Functional Key") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = kittyKeyMenuExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = kittyKeyMenuExpanded,
                        onDismissRequest = { kittyKeyMenuExpanded = false }
                    ) {
                        for (k in KittyProtocol.allKittyKeys) {
                            DropdownMenuItem(
                                text = { Text("${k.label} - ${k.category}") },
                                onClick = {
                                    selectedKittyKeyToInsert = k
                                    kittyKeyMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    val macro = (initialMacro ?: MacroEntity.createWithSteps(name, shortcut, steps, colorHex)).copy(
                        name = name.trim(),
                        shortcutLabel = shortcut.trim().ifEmpty { name.take(4).uppercase() },
                        stepsJson = org.json.JSONArray().apply {
                            for (s in steps) put(s.toJson())
                        }.toString(),
                        colorHex = colorHex
                    )
                    onSave(macro)
                }
            ) {
                Text("Save Macro")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
