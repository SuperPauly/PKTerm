package com.example.feature.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun TerminalPaneContent(
    layout: SplitPaneLayout,
    primary: @Composable (Modifier) -> Unit,
    secondary: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize().testTag("split_pane_container")) {
        val resolved = resolveTerminalPaneLayout(layout, maxWidth.value, maxHeight.value)
        val panes: @Composable (Modifier) -> Unit = { paneModifier ->
            primary(paneModifier)
            if (resolved != SplitPaneLayout.NONE) secondary(paneModifier)
        }
        when (resolved) {
            SplitPaneLayout.NONE -> panes(Modifier.fillMaxSize())
            SplitPaneLayout.HORIZONTAL -> Row(Modifier.fillMaxSize()) {
                panes(Modifier.weight(1f).fillMaxHeight())
            }
            SplitPaneLayout.VERTICAL -> Column(Modifier.fillMaxSize()) {
                panes(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun TerminalReconnectBanner(
    statusText: String,
    workingDirectory: String?,
    onReconnect: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(color = Color(0xFF3B1D0A), modifier = modifier.fillMaxWidth().testTag("ssh_auto_reconnect_banner")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(statusText, color = Color(0xFFFDE68A), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                workingDirectory?.takeIf(String::isNotBlank)?.let { cwd ->
                    Text("Preserving directory: $cwd", color = Color(0xFFFDE68A).copy(alpha = 0.8f), fontSize = 9.5.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onReconnect, modifier = Modifier.testTag("reconnect_now_button")) {
                    Text("Reconnect Now", color = Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onCancel, modifier = Modifier.testTag("reconnect_cancel_button")) {
                    Text("Cancel", color = Color(0xFFFCA5A5), fontSize = 11.sp)
                }
            }
        }
    }
}
