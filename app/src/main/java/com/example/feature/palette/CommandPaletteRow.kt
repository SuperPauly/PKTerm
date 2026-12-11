package com.example.feature.palette

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.shortcuts.PaletteCategory
import com.example.data.shortcuts.ShortcutEntry
import com.example.data.shortcuts.ShortcutPayloadType

private const val HIGHLIGHTED_ROW_COLOR = 0xFF13233A
private const val COMMAND_TITLE_COLOR = 0xFFF1F5F9
private const val SHORTCUT_BADGE_COLOR = 0xFF151E2E
private const val SHORTCUT_BORDER_COLOR = 0xFF223049
private const val SHORTCUT_TEXT_COLOR = 0xFFCBD5E1
private const val COMMAND_PREVIEW_COLOR = 0xFF64748B
private const val APP_SCOPE_BACKGROUND = 0xFF0C2D48
private const val APP_SCOPE_BORDER = 0xFF0284C7
private const val APP_SCOPE_TEXT = 0xFF38BDF8
private const val SERVER_SCOPE_BACKGROUND = 0xFF063229
private const val SERVER_SCOPE_BORDER = 0xFF10B981
private const val SERVER_SCOPE_TEXT = 0xFF34D399
private val AppScopeColors = Triple(Color(APP_SCOPE_BACKGROUND), Color(APP_SCOPE_BORDER).copy(alpha = 0.65f), Color(APP_SCOPE_TEXT))
private val ServerScopeColors = Triple(
    Color(SERVER_SCOPE_BACKGROUND),
    Color(SERVER_SCOPE_BORDER).copy(alpha = 0.65f),
    Color(SERVER_SCOPE_TEXT)
)

/**
 * Concise VS Code Command Palette row:
 * Line 1: Name + Scope Pill (left) • Keybinding Badge (right)
 * Line 2: Compact description / command preview
 */
@Composable
internal fun CommandPaletteRow(
    entry: ShortcutEntry,
    isHighlighted: Boolean,
    onClick: () -> Unit
) {
    val rowBg = if (isHighlighted) Color(HIGHLIGHTED_ROW_COLOR) else Color.Transparent
    val secondLineText = remember(entry) { resolveSecondLineContent(entry) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .testTag("palette_item_${entry.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = entry.name,
                    fontSize = 11.5.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(COMMAND_TITLE_COLOR),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(5.dp))
                InlineCategoryPill(category = entry.resolvedScope)
            }

            if (entry.shortcut.isNotBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    color = Color(SHORTCUT_BADGE_COLOR),
                    shape = RoundedCornerShape(3.dp),
                    modifier = Modifier.border(0.5.dp, Color(SHORTCUT_BORDER_COLOR), RoundedCornerShape(3.dp))
                ) {
                    Text(
                        text = entry.shortcut,
                        fontSize = 9.5.sp,
                        lineHeight = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = Color(SHORTCUT_TEXT_COLOR),
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }

        if (secondLineText.isNotBlank()) {
            Text(
                text = secondLineText,
                fontSize = 10.sp,
                lineHeight = 11.5.sp,
                color = Color(COMMAND_PREVIEW_COLOR),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun InlineCategoryPill(category: PaletteCategory) {
    val (bgColor, borderColor, textColor) = when (category) {
        PaletteCategory.IN_APP -> AppScopeColors
        PaletteCategory.IN_SERVER -> ServerScopeColors
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(3.dp),
        modifier = Modifier.border(0.5.dp, borderColor, RoundedCornerShape(3.dp))
    ) {
        Text(
            text = category.tabTitle,
            fontSize = 8.5.sp,
            lineHeight = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp)
        )
    }
}

private fun resolveSecondLineContent(entry: ShortcutEntry): String {
    val cleanDescription = entry.description.trim()
    val cleanOutput = entry.output.trim().replace("\n", " ↵ ")

    return when (entry.type) {
        ShortcutPayloadType.SNIPPET -> {
            val modePrefix = if (!entry.autoExecute) "[Paste] " else ""
            when {
                cleanDescription.isNotBlank() && cleanOutput.isNotBlank() &&
                    !cleanDescription.equals(cleanOutput, ignoreCase = true) ->
                    "$modePrefix$cleanDescription — $cleanOutput"
                cleanOutput.isNotBlank() -> "$modePrefix$cleanOutput"
                else -> "$modePrefix$cleanDescription"
            }
        }
        ShortcutPayloadType.ACTION, ShortcutPayloadType.ANSI -> {
            if (cleanDescription.isNotBlank()) cleanDescription else cleanOutput
        }
    }
}
