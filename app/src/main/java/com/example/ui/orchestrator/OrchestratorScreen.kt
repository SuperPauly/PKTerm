package com.example.ui.orchestrator

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.agents.AgentRecord
import com.example.data.agents.AgentRepository
import com.example.data.agents.AgentTreeNode
import com.example.data.ssh.SessionManager
import com.example.kitty.Osc7501State
import com.example.ui.composer.PromptComposerSheet

private data class PendingOrchestratorConfirm(
    val record: AgentRecord,
    val action: String // "INTERRUPT", "RESTART", "KILL"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrchestratorScreen(
    promptHistory: com.example.ui.composer.PromptHistoryBinding,
    sessionManager: SessionManager,
    agentRepository: AgentRepository = AgentRepository.shared,
    onOpenMenu: () -> Unit,
    onNavigateToTerminalTab: (String) -> Unit,
    onNavigateToAgents: () -> Unit = {}
) {
    BackHandler {
        onNavigateToTerminalTab(sessionManager.activeTabId.value)
    }

    val tabs by sessionManager.tabs.collectAsState()
    LaunchedEffect(tabs) {
        agentRepository.syncFromTabs(tabs)
    }
    val allRecords = remember(tabs) {
        AgentRepository.buildCrossTabRecords(tabs)
    }

    var selectedHostFilter by remember { mutableStateOf<String?>(null) }
    var selectedAppFilter by remember { mutableStateOf<String?>(null) }
    var selectedStateFilter by remember { mutableStateOf<Osc7501State?>(null) }

    var promptTargetRecord by remember { mutableStateOf<AgentRecord?>(null) }
    var pendingConfirm by remember { mutableStateOf<PendingOrchestratorConfirm?>(null) }

    val availableHosts = remember(allRecords) {
        allRecords.map { it.hostLabel }.distinct()
    }
    val availableApps = remember(allRecords) {
        allRecords.map { it.app }.distinct()
    }

    val filteredRecords = remember(allRecords, selectedHostFilter, selectedAppFilter, selectedStateFilter) {
        allRecords.filter { rec ->
            (selectedHostFilter == null || rec.hostLabel == selectedHostFilter) &&
                (selectedAppFilter == null || rec.app == selectedAppFilter) &&
                (selectedStateFilter == null || rec.state == selectedStateFilter)
        }
    }

    val treeRoots = remember(filteredRecords) {
        AgentRepository.buildHierarchyTree(filteredRecords)
    }

    fun flattenTree(nodes: List<AgentTreeNode>): List<AgentRecord> {
        val out = ArrayList<AgentRecord>()
        fun visit(node: AgentTreeNode) {
            out.add(node.record)
            node.children.forEach { visit(it) }
        }
        nodes.forEach { visit(it) }
        return out
    }

    val flattenedTreeRecords = remember(treeRoots) {
        flattenTree(treeRoots)
    }

    val blockedCount = allRecords.count { it.state == Osc7501State.BLOCKED }
    val workingCount = allRecords.count { it.state == Osc7501State.WORKING }
    val doneCount = allRecords.count { it.state == Osc7501State.DONE }
    val errorCount = allRecords.count { it.state == Osc7501State.ERROR }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "ADE Orchestrator Tree",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Blocked: $blockedCount • Working: $workingCount • Done: $doneCount • Errors: $errorCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onOpenMenu,
                        modifier = Modifier.testTag("orchestrator_menu_button")
                    ) {
                        Icon(Icons.Default.Menu, contentDescription = "Open Menu")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onNavigateToAgents,
                        modifier = Modifier.testTag("orchestrator_open_agents_button")
                    ) {
                        Icon(Icons.Default.SmartToy, contentDescription = "ADE Agents")
                    }
                    IconButton(
                        onClick = { onNavigateToTerminalTab(sessionManager.activeTabId.value) },
                        modifier = Modifier.testTag("orchestrator_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Terminal")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        },
        containerColor = Color(0xFF0B1120)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // ADE Agents Menu Card inside ADE Tree Menu
            Card(
                onClick = onNavigateToAgents,
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xFF1E293B)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .border(1.dp, Color(0xFF10B981).copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .testTag("orchestrator_ade_agents_card"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color(0xFF10B981).copy(alpha = 0.15f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.SmartToy,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "ADE Agents",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = Color.White,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = Color(0xFF10B981).copy(alpha = 0.18f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "ADE",
                                    color = Color(0xFF10B981),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.padding(top = 2.dp))
                        Text(
                            text = "Cross-tab agent status, blocked approvals, replies & progress",
                            fontSize = 12.sp,
                            color = Color(0xFF94A3B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 16.sp
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Filter bar for Host, App, and State
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedHostFilter == null && selectedAppFilter == null && selectedStateFilter == null,
                    onClick = {
                        selectedHostFilter = null
                        selectedAppFilter = null
                        selectedStateFilter = null
                    },
                    label = { Text("All (${allRecords.size})") }
                )
                Osc7501State.entries.forEach { st ->
                    FilterChip(
                        selected = selectedStateFilter == st,
                        onClick = {
                            selectedStateFilter = if (selectedStateFilter == st) null else st
                        },
                        label = { Text(st.wireName.uppercase()) }
                    )
                }
                availableHosts.forEach { hostLabel ->
                    FilterChip(
                        selected = selectedHostFilter == hostLabel,
                        onClick = {
                            selectedHostFilter = if (selectedHostFilter == hostLabel) null else hostLabel
                        },
                        label = { Text("Host: $hostLabel") }
                    )
                }
                availableApps.forEach { appName ->
                    FilterChip(
                        selected = selectedAppFilter == appName,
                        onClick = {
                            selectedAppFilter = if (selectedAppFilter == appName) null else appName
                        },
                        label = { Text("App: $appName") }
                    )
                }
            }

            if (flattenedTreeRecords.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountTree,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "No Orchestrator Nodes Match Filters",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Hierarchical agent and sub-agent trees (e.g. claude -> claude/sub-1) across all connected hosts appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("orchestrator_tree_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(flattenedTreeRecords, key = { it.compositeKey }) { rec ->
                        OrchestratorTreeNodeCard(
                            record = rec,
                            onFocusTab = {
                                sessionManager.selectTab(rec.tabId)
                                onNavigateToTerminalTab(rec.tabId)
                            },
                            onSendPrompt = {
                                promptTargetRecord = rec
                            },
                            onInterrupt = {
                                pendingConfirm = PendingOrchestratorConfirm(rec, "INTERRUPT")
                            },
                            onRestart = {
                                pendingConfirm = PendingOrchestratorConfirm(rec, "RESTART")
                            },
                            onKill = {
                                pendingConfirm = PendingOrchestratorConfirm(rec, "KILL")
                            }
                        )
                    }
                }
            }
        }
    }

    promptTargetRecord?.let { target ->
        PromptComposerSheet(
            promptHistory = promptHistory,
            targetHostLabel = target.hostLabel,
            targetTabTitle = target.tabTitle,
            targetAgentLabel = "${target.app} (${target.id})",
            remoteCwd = target.cwd,
            onSendBracketedPayload = { bracketedPayload ->
                val tab = sessionManager.tabs.value.find { it.id == target.tabId }
                if (tab != null) {
                    tab.buffer.recordUserInput()
                    val bytes = bracketedPayload.toByteArray(Charsets.UTF_8)
                    if (tab.sshClient != null) {
                        tab.sshClient?.sendBytes(bytes)
                    } else {
                        tab.stdinFlow.emitBytes(bytes, normalizeNewlinesToCr = false)
                    }
                }
                promptTargetRecord = null
            },
            onDismiss = { promptTargetRecord = null }
        )
    }

    pendingConfirm?.let { confirm ->
        val rec = confirm.record
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = {
                Text(
                    text = when (confirm.action) {
                        "INTERRUPT" -> "Confirm Interrupt (Ctrl+C)"
                        "RESTART" -> "Confirm Agent Restart"
                        else -> "Confirm Kill Agent"
                    },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Target Host: ${rec.hostLabel}\nTarget Tab: ${rec.tabTitle}\nTarget Agent: ${rec.app} (${rec.id})",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = when (confirm.action) {
                            "INTERRUPT" -> "Sends SIGINT (Ctrl+C) to '${rec.tabTitle}'."
                            "RESTART" -> "Sends Ctrl+C followed by re-running '${rec.lastCommand ?: rec.app}'."
                            else -> "Sends Ctrl+C and clears '${rec.id}' from active agent status."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val tab = sessionManager.tabs.value.find { it.id == rec.tabId }
                        if (tab != null) {
                            when (confirm.action) {
                                "INTERRUPT" -> {
                                    AgentRepository.interruptAgent(sessionManager, rec.tabId, rec.id)
                                }
                                "RESTART" -> {
                                    val cmd = rec.lastCommand?.takeIf { it.isNotBlank() } ?: rec.app
                                    val payload = "\u0003$cmd\r".toByteArray(Charsets.UTF_8)
                                    if (tab.sshClient != null) {
                                        tab.sshClient?.sendBytes(payload)
                                    } else {
                                        tab.stdinFlow.emitBytes(payload, normalizeNewlinesToCr = false)
                                    }
                                }
                                "KILL" -> {
                                    AgentRepository.interruptAgent(sessionManager, rec.tabId, rec.id)
                                    tab.buffer.oscState.update7501Task(
                                        id = rec.id,
                                        stateStr = "clear",
                                        kind = null,
                                        progress = null,
                                        app = null,
                                        title = null,
                                        message = null
                                    )
                                }
                            }
                            agentRepository.syncFromTabs(sessionManager.tabs.value)
                        }
                        pendingConfirm = null
                    },
                    colors = if (confirm.action == "KILL") {
                        ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_orchestrator_action_button")
                ) {
                    Text(confirm.action)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingConfirm = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun OrchestratorTreeNodeCard(
    record: AgentRecord,
    onFocusTab: () -> Unit,
    onSendPrompt: () -> Unit,
    onInterrupt: () -> Unit,
    onRestart: () -> Unit,
    onKill: () -> Unit
) {
    val stateColor = when (record.state) {
        Osc7501State.BLOCKED -> Color(0xFFF59E0B)
        Osc7501State.ERROR -> Color(0xFFEF4444)
        Osc7501State.DONE -> Color(0xFF10B981)
        Osc7501State.WORKING -> Color(0xFF38BDF8)
        Osc7501State.IDLE -> Color(0xFF64748B)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (record.depth * 18).coerceAtMost(54).dp)
            .border(1.dp, stateColor.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .testTag("orchestrator_node_${record.id}"),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${record.hostLabel} • ${record.tabTitle}",
                        color = Color(0xFF38BDF8),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = if (record.depth > 0) "└─ ${record.app} (${record.id})" else "${record.app} (${record.id})",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = stateColor.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = record.state.wireName.uppercase(),
                        color = stateColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (record.title.isNotBlank() || !record.message.isNullOrBlank()) {
                Text(
                    text = listOfNotNull(
                        record.title.takeIf { it.isNotBlank() },
                        record.message?.takeIf { it.isNotBlank() }
                    ).joinToString(" — "),
                    color = Color(0xFFE2E8F0),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val btnPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                val btnShape = RoundedCornerShape(8.dp)
                OutlinedButton(
                    onClick = onFocusTab,
                    shape = btnShape,
                    contentPadding = btnPadding,
                    modifier = Modifier.heightIn(min = 34.dp, max = 34.dp)
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = "Focus Tab", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Focus", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = onSendPrompt,
                    shape = btnShape,
                    contentPadding = btnPadding,
                    modifier = Modifier
                        .heightIn(min = 34.dp, max = 34.dp)
                        .testTag("orchestrator_send_prompt_${record.id}")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send Prompt",
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Send Prompt", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onInterrupt,
                    shape = btnShape,
                    contentPadding = btnPadding,
                    modifier = Modifier.heightIn(min = 34.dp, max = 34.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Interrupt Ctrl+C", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Ctrl+C", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onRestart,
                    shape = btnShape,
                    contentPadding = btnPadding,
                    modifier = Modifier.heightIn(min = 34.dp, max = 34.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Restart", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Restart", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onKill,
                    shape = btnShape,
                    contentPadding = btnPadding,
                    modifier = Modifier.heightIn(min = 34.dp, max = 34.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Kill", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Kill", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
