package com.example.feature.terminal

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import com.example.core.terminal.HoldSwipeDestination
import com.example.core.terminal.LongPressCore

private const val SWIPE_THRESHOLD_PX = 36f

/** Targets of a medium-hold gesture: a stationary release opens the context menu, a swipe navigates. */
internal class TerminalHoldActions(
    val onOpenContextMenu: (Offset) -> Unit,
    val onSwitchTab: (String) -> Unit,
    val onOpenMenu: () -> Unit,
    val onOpenSettings: () -> Unit,
) {
    fun dispatch(destination: HoldSwipeDestination) = when (destination) {
        is HoldSwipeDestination.SwitchToTab -> onSwitchTab(destination.tabId)
        HoldSwipeDestination.OpenMainMenu -> onOpenMenu()
        HoldSwipeDestination.OpenOptionsSettings -> onOpenSettings()
        HoldSwipeDestination.None -> Unit
    }
}

private class HoldDragState {
    var x = 0f
    var y = 0f
    var handled = false
    var origin = Offset.Zero

    fun reset() {
        x = 0f
        y = 0f
        handled = false
    }
}

/** Box that recognises long-press-and-drag: medium-hold swipes switch tabs or open menus. */
@Composable
internal fun TerminalHoldGestureBox(
    tabIds: List<String>,
    activeTabId: String,
    actions: TerminalHoldActions,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val drag = remember { HoldDragState() }
    Box(
        modifier = modifier.pointerInput(tabIds, activeTabId) {
            detectDragGesturesAfterLongPress(
                onDragStart = { startOffset ->
                    drag.reset()
                    drag.origin = startOffset
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                onDragEnd = {
                    if (LongPressCore.opensContextMenu(drag.x, drag.y, drag.handled)) {
                        actions.onOpenContextMenu(drag.origin)
                    }
                    drag.reset()
                },
                onDragCancel = { drag.reset() },
                onDrag = { change, dragAmount ->
                    if (!drag.handled) {
                        drag.x += dragAmount.x
                        drag.y += dragAmount.y
                        val destination = LongPressCore.resolveMediumHoldSwipeDestination(
                            tabIds = tabIds,
                            activeTabId = activeTabId,
                            dragDeltaX = drag.x,
                            thresholdPx = SWIPE_THRESHOLD_PX
                        )
                        if (destination != HoldSwipeDestination.None) {
                            drag.handled = true
                            change.consume()
                            actions.dispatch(destination)
                        }
                    }
                }
            )
        },
        content = content
    )
}
