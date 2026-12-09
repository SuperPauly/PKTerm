package com.example.core.terminal

import kotlin.math.abs

sealed interface HoldSwipeDestination {
    data object None : HoldSwipeDestination
    data class SwitchToTab(val tabId: String) : HoldSwipeDestination
    data object OpenMainMenu : HoldSwipeDestination
    data object OpenOptionsSettings : HoldSwipeDestination
}

object LongPressCore {
    private const val CONTEXT_MENU_SLOP_PX = 24f

    fun opensContextMenu(totalDragX: Float, totalDragY: Float, swipeAlreadyTriggered: Boolean): Boolean =
        !swipeAlreadyTriggered && abs(totalDragX) < CONTEXT_MENU_SLOP_PX && abs(totalDragY) < CONTEXT_MENU_SLOP_PX

    fun resolveMediumHoldSwipeDestination(
        tabIds: List<String>,
        activeTabId: String,
        dragDeltaX: Float,
        thresholdPx: Float = 36f
    ): HoldSwipeDestination {
        if (abs(dragDeltaX) < thresholdPx) return HoldSwipeDestination.None
        val activeIndex = tabIds.indexOf(activeTabId).coerceAtLeast(0)
        return if (dragDeltaX < 0f) {
            if (activeIndex > 0) {
                HoldSwipeDestination.SwitchToTab(tabIds[activeIndex - 1])
            } else {
                HoldSwipeDestination.OpenMainMenu
            }
        } else {
            if (activeIndex < tabIds.lastIndex) {
                HoldSwipeDestination.SwitchToTab(tabIds[activeIndex + 1])
            } else {
                HoldSwipeDestination.OpenOptionsSettings
            }
        }
    }
}
