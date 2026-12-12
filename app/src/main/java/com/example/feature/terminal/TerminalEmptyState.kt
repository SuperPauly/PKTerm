package com.example.feature.terminal

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val EMPTY_PADDING_DP = 24
private const val EMPTY_ICON_DP = 48
private const val EMPTY_GAP_LARGE_DP = 16
private const val EMPTY_GAP_SMALL_DP = 8
private const val EMPTY_BUTTON_ICON_DP = 16

/** Shown when there is no active SSH session. */
@Composable
internal fun TerminalEmptyState(onOpenSavedSessions: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(EMPTY_PADDING_DP.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(EMPTY_ICON_DP.dp),
            )
            Spacer(modifier = Modifier.height(EMPTY_GAP_LARGE_DP.dp))
            Text(
                text = "No Active SSH Session",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(EMPTY_GAP_SMALL_DP.dp))
            Text(
                text = "Connect to a remote server or VPS to open an interactive terminal session.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(EMPTY_GAP_LARGE_DP.dp))
            Button(onClick = onOpenSavedSessions, modifier = Modifier.testTag("connect_server_empty_state_button")) {
                Icon(Icons.Default.Lan, contentDescription = null, modifier = Modifier.size(EMPTY_BUTTON_ICON_DP.dp))
                Spacer(modifier = Modifier.width(EMPTY_GAP_SMALL_DP.dp))
                Text("Open Saved Sessions")
            }
        }
    }
}
