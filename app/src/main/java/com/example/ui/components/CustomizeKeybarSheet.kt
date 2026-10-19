package com.example.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MacroEntity
import com.example.kitty.KittyProtocol

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomizeKeybarSheet(
    keys: List<KeybarItem>,
    availableMacros: List<MacroEntity> = emptyList(),
    onKeysReordered: (List<KeybarItem>) -> Unit,
    onResetToDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var currentKeys by remember(keys) { mutableStateOf(keys) }

    var showAddKittyKeyMenu by remember { mutableStateOf(false) }
    var showAddMacroMenu by remember { mutableStateOf(false) }

    fun moveKey(fromIndex: Int, toIndex: Int) {
        if (fromIndex in currentKeys.indices && toIndex in currentKeys.indices) {
            val mutable = currentKeys.toMutableList()
            val item = mutable.removeAt(fromIndex)
            mutable.add(toIndex, item)
            currentKeys = mutable
            onKeysReordered(mutable)
        }
    }

    fun removeKey(index: Int) {
        if (index in currentKeys.indices) {
            val mutable = currentKeys.toMutableList()
            mutable.removeAt(index)
            currentKeys = mutable
            onKeysReordered(mutable)
        }
    }

    fun addKittyKey(desc: KittyProtocol.KeyDescriptor) {
        val newItem = KeybarItem(
            id = "kitty_${desc.code}_${System.currentTimeMillis()}",
            label = desc.label,
            type = KeyType.KITTY_KEY,
            kittyKeyCode = desc.code
        )
        val mutable = currentKeys.toMutableList()
        mutable.add(newItem)
        currentKeys = mutable
        onKeysReordered(mutable)
    }

    fun addMacroKey(macro: MacroEntity) {
        val newItem = KeybarItem(
            id = "macro_${macro.id}",
            label = macro.shortcutLabel,
            type = KeyType.MACRO,
            macroId = macro.id,
            colorHex = macro.colorHex
        )
        val mutable = currentKeys.toMutableList()
        mutable.add(newItem)
        currentKeys = mutable
        onKeysReordered(mutable)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Customize Keybar",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Reorder, add Kitty protocol keys or macros to scrolling keybar",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Action Buttons: Add Kitty Key, Add Macro, Reset
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Add Kitty Key Picker
                Box {
                    OutlinedButton(onClick = { showAddKittyKeyMenu = true }) {
                        Icon(Icons.Default.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("+ Kitty Key", fontSize = 12.sp)
                    }

                    androidx.compose.material3.DropdownMenu(
                        expanded = showAddKittyKeyMenu,
                        onDismissRequest = { showAddKittyKeyMenu = false }
                    ) {
                        for (desc in KittyProtocol.allKittyKeys) {
                            DropdownMenuItem(
                                text = { Text("${desc.label} (${desc.category})") },
                                onClick = {
                                    addKittyKey(desc)
                                    showAddKittyKeyMenu = false
                                }
                            )
                        }
                    }
                }

                // Add Macro Picker
                if (availableMacros.isNotEmpty()) {
                    Box {
                        OutlinedButton(onClick = { showAddMacroMenu = true }) {
                            Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("+ Macro", fontSize = 12.sp)
                        }

                        androidx.compose.material3.DropdownMenu(
                            expanded = showAddMacroMenu,
                            onDismissRequest = { showAddMacroMenu = false }
                        ) {
                            for (macro in availableMacros) {
                                DropdownMenuItem(
                                    text = { Text("${macro.name} (${macro.shortcutLabel})") },
                                    onClick = {
                                        addMacroKey(macro)
                                        showAddMacroMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                OutlinedButton(
                    onClick = {
                        onResetToDefault()
                        currentKeys = KeybarDefaults.defaultKeys
                    }
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset", fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Live horizontal preview of the ordered keybar
            Text(
                text = "Live Keybar Preview (Drag horizontally):",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (k in currentKeys) {
                        Surface(
                            color = if (k.type == KeyType.MACRO) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(4.dp),
                            shadowElevation = 1.dp
                        ) {
                            Text(
                                text = k.label,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = if (k.type == KeyType.MACRO) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Reorderable Key List
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(currentKeys, key = { index, item -> "${item.id}_$index" }) { index, item ->
                    KeyReorderRow(
                        index = index,
                        item = item,
                        isFirst = index == 0,
                        isLast = index == currentKeys.size - 1,
                        onMoveUp = { moveKey(index, index - 1) },
                        onMoveDown = { moveKey(index, index + 1) },
                        onRemove = { removeKey(index) }
                    )
                }
            }
        }
    }
}

@Composable
private fun KeyReorderRow(
    index: Int,
    item: KeybarItem,
    isFirst: Boolean,
    isLast: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${index + 1}.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(26.dp)
                )

                Surface(
                    color = if (item.type == KeyType.MACRO) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = item.label.take(5),
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (item.type == KeyType.MACRO) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Text(
                    text = when (item.type) {
                        KeyType.MODIFIER_CTRL -> "Modifier: CTRL"
                        KeyType.MODIFIER_ALT -> "Modifier: ALT"
                        KeyType.KITTY_KEY -> "Kitty: ${item.label}"
                        KeyType.TEXT_SYMBOL -> "Symbol: ${item.label}"
                        KeyType.MACRO -> "Macro Sequence"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = !isFirst,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Move Left",
                        tint = if (!isFirst) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = !isLast,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Move Right",
                        tint = if (!isLast) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Remove Key",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
