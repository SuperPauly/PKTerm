package com.example.feature.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** Live OSC program status / context / prompt-exit pill; tap opens the command menu. */
@Composable
internal fun TerminalOscPill(model: OscPillModel, onClick: () -> Unit) {
    val pillColor = model.toColor()
    Surface(
        onClick = onClick,
        color = pillColor.copy(alpha = 0.18f),
        border = BorderStroke(1.dp, pillColor.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .height(26.dp)
            .testTag("osc_header_status_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(7.dp).background(pillColor, CircleShape))
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = model.text,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
internal fun TerminalSbqueryBadge() {
    Surface(
        color = ToolbarIndigo.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, ToolbarIndigo.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.height(26.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(6.dp).background(ToolbarIndigo, CircleShape))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "SBQUERY",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = ToolbarIndigoLight
            )
        }
    }
}

private fun OscPillModel.toColor(): Color = when (tone) {
    OscPillTone.BLOCKED -> ToolbarAmber
    OscPillTone.ERROR -> ToolbarRed
    OscPillTone.WORKING -> ToolbarSky
    OscPillTone.DONE -> ToolbarGreen
    OscPillTone.CUSTOM -> parseHexColorOrDefault(indicatorHex, ToolbarPurple)
    OscPillTone.DEFAULT -> ToolbarSky
}

private fun parseHexColorOrDefault(hex: String?, defaultColor: Color): Color {
    if (hex.isNullOrBlank()) return defaultColor
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        defaultColor
    }
}
