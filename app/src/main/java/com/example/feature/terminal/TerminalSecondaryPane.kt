package com.example.feature.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ssh.SessionTab
import com.example.ui.components.KittyHardwareCanvas

/** Second split pane: a titled canvas for [tab], or an empty-state prompt when there is no second tab. */
@Composable
internal fun TerminalSecondaryPane(
    tab: SessionTab?,
    font: TerminalCanvasFont,
    onFocus: (String) -> Unit,
    onOpenSecondTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier.testTag("secondary_split_pane")
    ) {
        if (tab != null) {
            Column(modifier = Modifier.fillMaxSize()) {
                SecondaryPaneHeader(title = tab.title, onFocus = { onFocus(tab.id) })
                KittyHardwareCanvas(
                    buffer = tab.buffer,
                    theme = tab.theme,
                    fontSizeSp = font.fontSizeSp,
                    typeface = font.typeface,
                    lineSpacingMultiplier = font.lineSpacingMultiplier,
                    invertScrollDirection = font.invertScrollDirection,
                    onFontSizeChanged = font.onFontSizeChanged,
                    onPtyResize = { cols, rows, widthPx, heightPx -> tab.updatePtySize(cols, rows, widthPx, heightPx) },
                    onSendRawBytes = { bytes -> tab.stdinFlow.emitBytes(bytes, normalizeNewlinesToCr = false) },
                    onTap = { onFocus(tab.id) },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            SecondaryPaneEmpty(onOpenSecondTab)
        }
    }
}

@Composable
private fun SecondaryPaneHeader(title: String, onFocus: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Split Pane: $title",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Surface(
                onClick = onFocus,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.testTag("split_pane_focus_button")
            ) {
                Text(
                    text = "Focus",
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun SecondaryPaneEmpty(onOpenSecondTab: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Text(text = "No Second Tab Open for Split View", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Button(onClick = onOpenSecondTab, modifier = Modifier.testTag("split_pane_open_second_tab_button")) {
                Text("Open Second Split Tab", fontSize = 11.sp)
            }
        }
    }
}
