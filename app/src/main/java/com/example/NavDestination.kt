package com.example

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.ui.graphics.vector.ImageVector

enum class NavDestination(val label: String, val icon: ImageVector) {
    TERMINAL("Terminal", Icons.Default.Terminal),
    APP_MENU("Menu & Hub", Icons.Default.Menu),
    AGENTS("ADE Agents", Icons.Default.SmartToy),
    ORCHESTRATOR("Orchestrator Tree", Icons.Default.AccountTree),
    SFTP("SFTP Files", Icons.Default.Folder),
    SAVED_SESSIONS("Saved Sessions", Icons.Default.Lan),
    SERVERS("Host Keys", Icons.Default.Lock),
    KEYS("SSH Keys & Verification", Icons.Default.Key),
    SETTINGS("Settings", Icons.Default.Settings),
    MACROS("Macros", Icons.Default.PlayArrow),
    WORKSPACE("Workspace", Icons.Default.ViewColumn),
}
