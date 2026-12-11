package com.example.feature.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ssh.SessionTab

internal data class TerminalActionBarState(
    val activeTab: SessionTab?,
    val oscPill: OscPillModel?,
    val sbqueryEnabled: Boolean,
    val attentionAgentsCount: Int,
    val portForwardCount: Int,
    val splitPaneLayout: SplitPaneLayout,
    val searchOpen: Boolean,
    val paletteButtonEnabled: Boolean,
    val shortcutLabel: String,
)

internal data class TerminalActionBarCallbacks(
    val onThemeClick: () -> Unit,
    val onOscPillClick: () -> Unit,
    val onOpenAgents: () -> Unit,
    val onOpenPrompt: () -> Unit,
    val onOpenGit: () -> Unit,
    val onOpenPorts: () -> Unit,
    val onCycleSplit: () -> Unit,
    val onToggleSearch: () -> Unit,
    val onOpenPalette: () -> Unit,
    val onClearScreen: () -> Unit,
    val onOpenTranscript: () -> Unit,
    val onShowKeyboard: () -> Unit,
)

/** Terminal action bar: theme, OSC status, tool pills, quick copy, search, palette, clear, transcript, keyboard. */
@Composable
internal fun TerminalActionBar(
    state: TerminalActionBarState,
    callbacks: TerminalActionBarCallbacks,
    quickCopy: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
        modifier = modifier.fillMaxWidth().height(38.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            state.activeTab?.let { ThemePill(it, callbacks.onThemeClick) }
            state.oscPill?.let {
                Spacer(modifier = Modifier.width(6.dp))
                TerminalOscPill(it, callbacks.onOscPillClick)
            }
            if (state.sbqueryEnabled) {
                Spacer(modifier = Modifier.width(6.dp))
                TerminalSbqueryBadge()
            }
            Spacer(modifier = Modifier.weight(1f))
            ToolPills(state, callbacks)
            quickCopy()
            TrailingButtons(state, callbacks)
        }
    }
}

@Composable
private fun ThemePill(tab: SessionTab, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = tab.theme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.height(26.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Palette,
                contentDescription = "Rainglow Theme",
                tint = tab.theme.foreground,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(text = tab.theme.name, color = tab.theme.foreground, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ToolPills(state: TerminalActionBarState, callbacks: TerminalActionBarCallbacks) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val idle = MaterialTheme.colorScheme.surfaceContainerHighest
        val idleText = MaterialTheme.colorScheme.onSurface
        val attention = state.attentionAgentsCount > 0
        ToolbarPill(
            tag = "open_agents_screen_button",
            text = if (attention) "Agents (${state.attentionAgentsCount})" else "Agents",
            onClick = callbacks.onOpenAgents,
            container = if (attention) ToolbarAmber.copy(alpha = 0.2f) else idle,
            content = if (attention) ToolbarAmber else idleText,
            weight = FontWeight.Bold,
            border = BorderStroke(
                1.dp,
                if (attention) ToolbarAmber else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            ),
        )
        Spacer(modifier = Modifier.width(4.dp))
        ToolbarPill("open_prompt_composer_button", "Prompt", callbacks.onOpenPrompt, idle, idleText)
        Spacer(modifier = Modifier.width(4.dp))
        ToolbarPill("open_git_review_button", "Git", callbacks.onOpenGit, idle, idleText)
        Spacer(modifier = Modifier.width(4.dp))
        val ports = state.portForwardCount
        ToolbarPill(
            tag = "open_port_forwarding_button",
            text = if (ports > 0) "Ports ($ports)" else "Ports",
            onClick = callbacks.onOpenPorts,
            container = if (ports > 0) ToolbarBlue.copy(alpha = 0.22f) else idle,
            content = if (ports > 0) ToolbarSky else idleText,
        )
        Spacer(modifier = Modifier.width(4.dp))
        val split = state.splitPaneLayout != SplitPaneLayout.NONE
        ToolbarPill(
            tag = "toggle_split_pane_button",
            text = when (state.splitPaneLayout) {
                SplitPaneLayout.NONE -> "Split"
                SplitPaneLayout.HORIZONTAL -> "Split ◫"
                SplitPaneLayout.VERTICAL -> "Split ⊟"
            },
            onClick = callbacks.onCycleSplit,
            container = if (split) ToolbarGreen.copy(alpha = 0.22f) else idle,
            content = if (split) ToolbarGreen else idleText,
        )
        Spacer(modifier = Modifier.width(4.dp))
    }
}

@Composable
private fun ToolbarPill(
    tag: String,
    text: String,
    onClick: () -> Unit,
    container: Color,
    content: Color,
    weight: FontWeight = FontWeight.SemiBold,
    border: BorderStroke? = null,
) {
    Surface(
        onClick = onClick,
        color = container,
        border = border,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .height(26.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = text, fontSize = 10.sp, fontWeight = weight, color = content)
        }
    }
}

@Composable
private fun TrailingButtons(state: TerminalActionBarState, callbacks: TerminalActionBarCallbacks) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val tab = state.activeTab
        Spacer(modifier = Modifier.width(4.dp))
        IconButton(
            onClick = callbacks.onToggleSearch,
            modifier = Modifier
                .size(30.dp)
                .testTag("open_scrollback_search_button")
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search Scrollback",
                tint = if (state.searchOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(2.dp))
        if (state.paletteButtonEnabled) {
            PaletteButton(state.shortcutLabel, callbacks.onOpenPalette)
            Spacer(modifier = Modifier.width(4.dp))
        }
        IconButton(onClick = callbacks.onClearScreen, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Default.Clear,
                contentDescription = "Clear Terminal",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp)
            )
        }
        IconButton(onClick = callbacks.onOpenTranscript, modifier = Modifier.size(32.dp)) {
            val logging = tab?.isLoggingEnabled == true
            Box(contentAlignment = Alignment.TopEnd) {
                Icon(
                    imageVector = Icons.Default.Description,
                    contentDescription = "Session Transcript & Logging",
                    tint = if (logging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
                if (logging) {
                    Box(modifier = Modifier.size(6.dp).background(ToolbarRecordRed, CircleShape))
                }
            }
        }
        IconButton(onClick = callbacks.onShowKeyboard, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Default.Keyboard,
                contentDescription = "Open Keyboard",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun PaletteButton(shortcutLabel: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .height(26.dp)
            .testTag("open_command_menu_button")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Terminal,
                contentDescription = "Command Palette",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = shortcutLabel,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}
