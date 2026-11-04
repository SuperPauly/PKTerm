package com.example.ui.agents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.agents.AgentRecord
import com.example.data.agents.AgentRepository
import com.example.data.ssh.SessionManager
import com.example.kitty.Osc7501State

private data class PendingAgentAction(
    val record: AgentRecord,
    val actionType: String, // "APPROVE", "DENY", "REPLY"
    val defaultPayload: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentsScreen(
    sessionManager: SessionManager,
    agentRepository: AgentRepository = AgentRepository.shared,
    onOpenMenu: () -> Unit,
    onNavigateToTerminalTab: (String) -> Unit,
    onNavigateToOrchestrator: () -> Unit = {}
) {
    BackHandler {
        onNavigateToOrchestrator()
    }

    val tabs by sessionManager.tabs.collectAsState()
    LaunchedEffect(tabs) {
        agentRepository.syncFromTabs(tabs)
    }
    val allRecords = remember(tabs) {
        AgentRepository.buildCrossTabRecords(tabs)
    }

    var pendingAction by remember { mutableStateOf<PendingAgentAction?>(null) }
    var replyText by remember { mutableStateOf("") }

    val blockedCount = allRecords.count { it.state == Osc7501State.BLOCKED }
    val workingCount = allRecords.count { it.state == Osc7501State.WORKING }
    val errorCount = allRecords.count { it.state == Osc7501State.ERROR && !it.seen }

    // Group by hostLabel + tabTitle while preserving priority ordering
    val groupedByHostAndTab = remember(allRecords) {
        allRecords.groupBy { "${it.hostLabel} • ${it.tabTitle}" }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "ADE Agents",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "$blockedCount blocked • $workingCount working • $errorCount unseen errors",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onOpenMenu,
                        modifier = Modifier.testTag("agents_menu_button")
                    ) {
                        Icon(Icons.Default.Menu, contentDescription = "Open Navigation Menu")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onNavigateToOrchestrator,
                        modifier = Modifier.testTag("agents_open_orchestrator_button")
                    ) {
                        Icon(Icons.Default.AccountTree, contentDescription = "Open Orchestrator Tree")
                    }
                    IconButton(
                        onClick = { onNavigateToTerminalTab(sessionManager.activeTabId.value) },
                        modifier = Modifier.testTag("agents_back_to_terminal_button")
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
        if (allRecords.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SmartToy,
                        contentDescription = null,
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "No Active ADE Agents Reported",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Agents emitting OSC 7501 Program Status (Claude Code, Aider, Codex, build scripts) or OSC 3008 Hierarchical Contexts across your open SSH tabs appear here automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .testTag("agents_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                groupedByHostAndTab.forEach { (groupHeader, records) ->
                    item(key = "header_$groupHeader") {
                        Text(
                            text = groupHeader,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                        )
                    }
                    items(records, key = { it.compositeKey }) { record ->
                        AgentStatusCard(
                            record = record,
                            onFocusTab = {
                                sessionManager.selectTab(record.tabId)
                                onNavigateToTerminalTab(record.tabId)
                            },
                            onApprove = {
                                pendingAction = PendingAgentAction(record, "APPROVE", "y")
                            },
                            onDeny = {
                                pendingAction = PendingAgentAction(record, "DENY", "n")
                            },
                            onReply = {
                                replyText = ""
                                pendingAction = PendingAgentAction(record, "REPLY", "")
                            }
                        )
                    }
                }
            }
        }
    }

    pendingAction?.let { action ->
        val rec = action.record
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = {
                Text(
                    text = when (action.actionType) {
                        "APPROVE" -> "Confirm Agent Approval"
                        "DENY" -> "Confirm Agent Denial"
                        else -> "Reply to Agent"
                    },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Target Host: ${rec.hostLabel}\nTarget Tab: ${rec.tabTitle}\nTarget Agent: ${rec.app} (${rec.id})",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (!rec.message.isNullOrBlank()) {
                        Text(
                            text = "Prompt: ${rec.message}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (action.actionType == "REPLY") {
                        OutlinedTextField(
                            value = replyText,
                            onValueChange = { replyText = it },
                            label = { Text("Reply text to inject into session") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("agent_reply_input")
                        )
                    } else {
                        Text(
                            text = if (action.actionType == "APPROVE") {
                                "This will send 'y\\r' directly to session '${rec.tabTitle}'."
                            } else {
                                "This will send 'n\\r' directly to session '${rec.tabTitle}'."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (action.actionType) {
                            "APPROVE" -> AgentRepository.approveAgent(sessionManager, rec.tabId, rec.id)
                            "DENY" -> AgentRepository.denyAgent(sessionManager, rec.tabId, rec.id)
                            "REPLY" -> if (replyText.isNotBlank()) {
                                AgentRepository.replyToAgent(sessionManager, rec.tabId, rec.id, replyText)
                            }
                        }
                        agentRepository.syncFromTabs(sessionManager.tabs.value)
                        pendingAction = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_agent_action_button")
                ) {
                    Text(
                        text = when (action.actionType) {
                            "APPROVE" -> "Send Approval"
                            "DENY" -> "Send Denial"
                            else -> "Send Reply"
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingAction = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AgentStatusCard(
    record: AgentRecord,
    onFocusTab: () -> Unit,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onReply: () -> Unit
) {
    val stateColor = when (record.state) {
        Osc7501State.BLOCKED -> Color(0xFFF59E0B)
        Osc7501State.ERROR -> Color(0xFFEF4444)
        Osc7501State.DONE -> Color(0xFF10B981)
        Osc7501State.WORKING -> Color(0xFF38BDF8)
        Osc7501State.IDLE -> Color(0xFF64748B)
    }
    val elapsedSec = ((System.currentTimeMillis() - record.updatedAtMs).coerceAtLeast(0L)) / 1000L
    val elapsedLabel = when {
        elapsedSec < 60 -> "${elapsedSec}s ago"
        elapsedSec < 3600 -> "${elapsedSec / 60}m ago"
        else -> "${elapsedSec / 3600}h ago"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (record.depth * 14).coerceAtMost(42).dp)
            .border(
                width = if (record.isAttentionNeeded) 1.5.dp else 1.dp,
                color = if (record.isAttentionNeeded) stateColor else Color(0xFF1E293B),
                shape = RoundedCornerShape(12.dp)
            )
            .testTag("agent_card_${record.id}"),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = stateColor.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = buildString {
                                append(record.state.wireName.uppercase())
                                if (!record.kind.isNullOrBlank()) {
                                    append(" • ${record.kind.uppercase()}")
                                }
                            },
                            color = stateColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = record.app,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (record.parentId != null) {
                        Text(
                            text = "(${record.id})",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!record.seen) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(stateColor)
                        )
                    }
                }
                Text(
                    text = elapsedLabel,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
            }

            if (record.title.isNotBlank()) {
                Text(
                    text = record.title,
                    color = Color(0xFFE2E8F0),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }

            if (!record.message.isNullOrBlank()) {
                Text(
                    text = record.message,
                    color = Color(0xFFCBD5E1),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            record.progress?.let { pct ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { (pct.coerceIn(0, 100)) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = stateColor,
                        trackColor = Color(0xFF0F172A)
                    )
                    Text(
                        text = "$pct%",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!record.cwd.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = record.cwd,
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!record.lastCommand.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = buildString {
                                append(record.lastCommand)
                                if (record.lastExitCode != null) {
                                    append(" [exit ${record.lastExitCode}]")
                                }
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                val btnPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                val btnShape = RoundedCornerShape(8.dp)
                if (record.state == Osc7501State.BLOCKED) {
                    Button(
                        onClick = onApprove,
                        shape = btnShape,
                        contentPadding = btnPadding,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                        modifier = Modifier
                            .height(34.dp)
                            .weight(1f)
                            .testTag("agent_approve_${record.id}")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Approve", modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Approve",
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onDeny,
                        shape = btnShape,
                        contentPadding = btnPadding,
                        modifier = Modifier
                            .height(34.dp)
                            .weight(1f)
                            .testTag("agent_deny_${record.id}")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Deny", modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Deny",
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onReply,
                        shape = btnShape,
                        contentPadding = btnPadding,
                        modifier = Modifier
                            .height(34.dp)
                            .weight(1f)
                            .testTag("agent_reply_${record.id}")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Reply",
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Reply",
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onFocusTab,
                        shape = btnShape,
                        contentPadding = btnPadding,
                        modifier = Modifier
                            .height(34.dp)
                            .testTag("agent_focus_${record.id}")
                    ) {
                        Icon(Icons.Default.Terminal, contentDescription = "Focus Tab", modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            "Focus Session (${record.tabTitle})",
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
