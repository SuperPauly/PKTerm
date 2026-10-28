package com.example.ui.terminal

/**
 * State helper for long-press interactions on the terminal canvas.
 * Disambiguates between:
 * 1. Stationary long-press release -> opens the contextual popup menu at touch point.
 * 2. Long-press followed by horizontal drag past [slopThresholdPx] -> invokes tab/menu swipe navigation.
 */
class LongPressGestureStateHelper(
    val slopThresholdPx: Float = 36f
) {
    enum class State {
        IDLE,
        LONG_PRESSED_STATIONARY,
        HORIZONTAL_DRAG_ACTIVE,
        CANCELLED
    }

    sealed interface ReleaseResult {
        object None : ReleaseResult
        data class OpenContextMenu(val touchX: Float, val touchY: Float) : ReleaseResult
    }

    var state: State = State.IDLE
        private set

    var touchX: Float = 0f
        private set

    var touchY: Float = 0f
        private set

    var accumulatedDeltaX: Float = 0f
        private set

    var accumulatedDeltaY: Float = 0f
        private set

    /**
     * Called when a long-press gesture is recognized by the touch detector.
     */
    fun onLongPress(x: Float, y: Float) {
        state = State.LONG_PRESSED_STATIONARY
        touchX = x
        touchY = y
        accumulatedDeltaX = 0f
        accumulatedDeltaY = 0f
    }

    /**
     * Called during pointer dragging after long-press recognition.
     * Returns true if the accumulated horizontal drag has exceeded the slop threshold
     * and transitioned to horizontal swipe mode.
     */
    fun onDrag(dragAmountX: Float, dragAmountY: Float = 0f): Boolean {
        if (state == State.IDLE || state == State.CANCELLED) return false

        accumulatedDeltaX += dragAmountX
        accumulatedDeltaY += dragAmountY

        if (state == State.LONG_PRESSED_STATIONARY) {
            if (kotlin.math.abs(accumulatedDeltaX) >= slopThresholdPx) {
                state = State.HORIZONTAL_DRAG_ACTIVE
                return true
            }
        }
        return false
    }

    /**
     * Called when the finger lifts. If released while still stationary,
     * returns [ReleaseResult.OpenContextMenu].
     */
    fun onRelease(): ReleaseResult {
        val result = if (state == State.LONG_PRESSED_STATIONARY) {
            ReleaseResult.OpenContextMenu(touchX, touchY)
        } else {
            ReleaseResult.None
        }
        state = State.IDLE
        accumulatedDeltaX = 0f
        accumulatedDeltaY = 0f
        return result
    }

    fun onCancel() {
        state = State.CANCELLED
        accumulatedDeltaX = 0f
        accumulatedDeltaY = 0f
    }

    fun reset() {
        state = State.IDLE
        accumulatedDeltaX = 0f
        accumulatedDeltaY = 0f
    }
}
