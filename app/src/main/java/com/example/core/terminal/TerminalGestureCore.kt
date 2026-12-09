package com.example.core.terminal

import kotlin.math.abs

sealed interface GestureAction {
    data object FocusAndKeyboard : GestureAction
    data class SendMouseSequence(val sequence: String) : GestureAction
    data class LocalScrollbackPan(val rowsDelta: Int) : GestureAction
    data class AlternateScreenScroll(val rowsDelta: Int, val col1Based: Int, val row1Based: Int) : GestureAction
}

object TerminalGestureCore {
    private const val BUTTON_TRACKING = 1000
    private const val DRAG_TRACKING = 1002
    private const val ALL_MOTION_TRACKING = 1003
    private const val MAX_WHEEL_REPORTS = 10

    fun routeTap(col1Based: Int, row1Based: Int, mouseTrackingMode: Int, sgrMouseMode: Boolean = true): GestureAction {
        if (!reportsMouse(mouseTrackingMode)) return GestureAction.FocusAndKeyboard
        return GestureAction.SendMouseSequence(
            MouseEncoder.encode(0, col1Based, row1Based, sgrMouseMode) +
                MouseEncoder.encode(0, col1Based, row1Based, sgrMouseMode, pressed = false)
        )
    }

    fun routeVerticalPan(
        pointerCount: Int,
        rowsDelta: Int,
        col1Based: Int,
        row1Based: Int,
        mouseTrackingMode: Int,
        sgrMouseMode: Boolean = true,
        isAlternateBuffer: Boolean = false,
        alternateScrollMode: Boolean = true
    ): GestureAction = when {
        rowsDelta == 0 || pointerCount >= 2 -> GestureAction.LocalScrollbackPan(rowsDelta)
        reportsMouse(mouseTrackingMode) -> {
            val wheelButton = if (rowsDelta > 0) MouseEncoder.WHEEL_UP else MouseEncoder.WHEEL_DOWN
            val count = abs(rowsDelta.coerceIn(-MAX_WHEEL_REPORTS, MAX_WHEEL_REPORTS))
            GestureAction.SendMouseSequence(MouseEncoder.encode(wheelButton, col1Based, row1Based, sgrMouseMode).repeat(count))
        }
        isAlternateBuffer && alternateScrollMode -> GestureAction.AlternateScreenScroll(rowsDelta, col1Based, row1Based)
        else -> GestureAction.LocalScrollbackPan(rowsDelta)
    }

    private fun reportsMouse(mode: Int): Boolean = mode == BUTTON_TRACKING || mode == DRAG_TRACKING || mode == ALL_MOTION_TRACKING
}
