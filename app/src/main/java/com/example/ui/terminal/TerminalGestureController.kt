package com.example.ui.terminal

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.example.kitty.ResolvedHyperlink
import com.example.kitty.TerminalBuffer

/**
 * Callbacks for the unified terminal gesture controller.
 */
interface TerminalGestureCallbacks {
    fun onSingleTap(col: Int, row: Int, resolvedLink: ResolvedHyperlink?)
    fun onDoubleTap(col: Int, row: Int)
    fun onTripleTap(row: Int)
    fun onLongPressStationaryRelease(touchOffset: Offset)
    fun onLongPressHorizontalSwipe(deltaX: Float)
    fun onScroll(rowsDelta: Int, touchCol: Int, touchRow: Int)
    fun onFling(velocityY: Float)
    fun onPinchZoom(zoomFactor: Float)
    fun onMouseClick(button: Int, col: Int, row: Int)
    fun onMouseDrag(button: Int, col: Int, row: Int)
    fun onMouseRelease(button: Int, col: Int, row: Int)
}

/**
 * Unified pointer input modifier that reconciles:
 * - SGR Mouse reporting Mode 1000/1002/1003 vs Local Terminal Gestures
 * - Two-finger vertical scrollback bypass (always scrolls locally)
 * - Two-finger long-press context menu bypass in mouse mode
 * - Single-finger tap, double-tap (word select), triple-tap (line select)
 * - Stationary long-press release (context menu) vs horizontal hold-drag (tab swipe)
 * - Momentum fling scrollback and pinch-to-zoom font scaling
 */
fun Modifier.terminalGestureController(
    buffer: TerminalBuffer,
    cellWidth: Float,
    cellHeight: Float,
    hapticFeedback: HapticFeedback,
    invertScrollDirection: Boolean,
    callbacks: TerminalGestureCallbacks
): Modifier = this.pointerInput(buffer, cellWidth, cellHeight, invertScrollDirection) {
    val longPressTimeoutMs = 400L
    val doubleTapTimeoutMs = 300L
    val doubleTapSlopSq = 48f * 48f
    val longPressHelper = LongPressGestureStateHelper(slopThresholdPx = 36f)

    var lastTapTime = 0L
    var lastTapOffset = Offset.Zero
    var tapCount = 0

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val downTime = System.currentTimeMillis()
        val downOffset = down.position
        val velocityTracker = VelocityTracker()
        velocityTracker.addPosition(down.uptimeMillis, down.position)

        val mouseMode = buffer.mouseTrackingMode
        val isMouseActive = mouseMode > 0
        val sgrMode = buffer.sgrMouseMode

        var isLongPressTriggered = false
        var isTwoFingerGesture = false
        var scrollRemainderPx = 0f
        var hasMoved = false

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val activePointers = event.changes.filter { it.pressed }

            if (activePointers.isEmpty()) {
                // All pointers released
                val upTime = System.currentTimeMillis()
                val duration = upTime - downTime

                if (isTwoFingerGesture) {
                    // Finished two-finger gesture
                } else if (isLongPressTriggered) {
                    // Finger lifted after long-press
                    val releaseResult = longPressHelper.onRelease()
                    if (releaseResult is LongPressGestureStateHelper.ReleaseResult.OpenContextMenu) {
                        callbacks.onLongPressStationaryRelease(Offset(releaseResult.touchX, releaseResult.touchY))
                    }
                } else if (!hasMoved && duration < longPressTimeoutMs) {
                    // Tap recognized!
                    val distSq = (downOffset - lastTapOffset).getDistanceSquared()
                    if (upTime - lastTapTime < doubleTapTimeoutMs && distSq < doubleTapSlopSq) {
                        tapCount++
                    } else {
                        tapCount = 1
                    }
                    lastTapTime = upTime
                    lastTapOffset = downOffset

                    val tappedCol = (downOffset.x / cellWidth).toInt().coerceIn(0, (buffer.cols - 1).coerceAtLeast(0))
                    val tappedRow = (downOffset.y / cellHeight).toInt().coerceIn(0, (buffer.rows - 1).coerceAtLeast(0))

                    if (isMouseActive) {
                        callbacks.onMouseClick(TerminalMouseReporter.BUTTON_LEFT, tappedCol + 1, tappedRow + 1)
                    } else {
                        when (tapCount) {
                            1 -> {
                                val link = buffer.resolveHyperlinkNear(tappedRow, tappedCol, 1, 1)
                                callbacks.onSingleTap(tappedCol, tappedRow, link)
                            }
                            2 -> callbacks.onDoubleTap(tappedCol, tappedRow)
                            else -> {
                                callbacks.onTripleTap(tappedRow)
                                tapCount = 0
                            }
                        }
                    }
                } else if (!isMouseActive && hasMoved) {
                    // Check for fling velocity on scroll
                    val velocity = velocityTracker.calculateVelocity()
                    if (kotlin.math.abs(velocity.y) > 500f) {
                        val multiplier = if (invertScrollDirection) -1f else 1f
                        callbacks.onFling(velocity.y * multiplier)
                    }
                }

                if (isMouseActive && hasMoved && TerminalMouseReporter.shouldReportDrag(mouseMode)) {
                    val lastCol = (downOffset.x / cellWidth).toInt().coerceIn(0, (buffer.cols - 1).coerceAtLeast(0))
                    val lastRow = (downOffset.y / cellHeight).toInt().coerceIn(0, (buffer.rows - 1).coerceAtLeast(0))
                    callbacks.onMouseRelease(TerminalMouseReporter.BUTTON_LEFT, lastCol + 1, lastRow + 1)
                }

                longPressHelper.reset()
                break
            }

            if (activePointers.size >= 2) {
                // Two or more fingers active: bypass mouse tracking and pinch/scroll locally
                isTwoFingerGesture = true
                if (isLongPressTriggered) {
                    isLongPressTriggered = false
                    longPressHelper.onCancel()
                }

                val zoom = event.calculateZoom()
                val pan = event.calculatePan()

                if (zoom !in 0.985f..1.015f) {
                    callbacks.onPinchZoom(zoom)
                } else if (kotlin.math.abs(pan.y) > 2f) {
                    val multiplier = if (invertScrollDirection) 1f else -1f
                    scrollRemainderPx += pan.y * multiplier
                    val rowsScrolled = (scrollRemainderPx / cellHeight).toInt()
                    if (rowsScrolled != 0) {
                        scrollRemainderPx -= rowsScrolled * cellHeight
                        val centroid = event.calculateCentroid()
                        val touchCol = ((centroid.x / cellWidth).toInt() + 1).coerceIn(1, buffer.cols.coerceAtLeast(1))
                        val touchRow = ((centroid.y / cellHeight).toInt() + 1).coerceIn(1, buffer.rows.coerceAtLeast(1))
                        callbacks.onScroll(rowsScrolled, touchCol, touchRow)
                    }
                }

                // Two-finger long-press bypass to open context menu even in mouse mode
                val elapsed = System.currentTimeMillis() - downTime
                if (!hasMoved && elapsed > 650L && !isLongPressTriggered) {
                    isLongPressTriggered = true
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    val centroid = event.calculateCentroid()
                    callbacks.onLongPressStationaryRelease(centroid)
                }

                activePointers.forEach { it.consume() }
            } else if (activePointers.size == 1) {
                val pointer = activePointers[0]
                velocityTracker.addPosition(pointer.uptimeMillis, pointer.position)

                val elapsed = System.currentTimeMillis() - downTime
                val deltaX = pointer.position.x - downOffset.x
                val deltaY = pointer.position.y - downOffset.y
                val distSq = deltaX * deltaX + deltaY * deltaY

                if (distSq > 16f) {
                    hasMoved = true
                }

                // Check long-press trigger condition
                if (!isLongPressTriggered && !hasMoved && elapsed >= longPressTimeoutMs) {
                    isLongPressTriggered = true
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    longPressHelper.onLongPress(pointer.position.x, pointer.position.y)
                }

                if (isLongPressTriggered) {
                    val dx = pointer.position.x - downOffset.x
                    val swipeExceeded = longPressHelper.onDrag(dx)
                    if (swipeExceeded) {
                        callbacks.onLongPressHorizontalSwipe(dx)
                    }
                    pointer.consume()
                } else if (hasMoved) {
                    if (isMouseActive && TerminalMouseReporter.shouldReportDrag(mouseMode)) {
                        val touchCol = (pointer.position.x / cellWidth).toInt().coerceIn(
                            0,
                            (buffer.cols - 1).coerceAtLeast(0)
                        )
                        val touchRow = (pointer.position.y / cellHeight).toInt().coerceIn(
                            0,
                            (buffer.rows - 1).coerceAtLeast(0)
                        )
                        callbacks.onMouseDrag(TerminalMouseReporter.BUTTON_LEFT, touchCol + 1, touchRow + 1)
                        pointer.consume()
                    } else if (!isMouseActive) {
                        // Vertical scrolling with single finger
                        val panY = deltaY
                        val multiplier = if (invertScrollDirection) 1f else -1f
                        scrollRemainderPx += (pointer.position.y - down.position.y) * multiplier
                        val rowsScrolled = (scrollRemainderPx / cellHeight).toInt()
                        if (rowsScrolled != 0) {
                            scrollRemainderPx -= rowsScrolled * cellHeight
                            val touchCol = ((pointer.position.x / cellWidth).toInt() + 1).coerceIn(
                                1,
                                buffer.cols.coerceAtLeast(1)
                            )
                            val touchRow = ((pointer.position.y / cellHeight).toInt() + 1).coerceIn(
                                1,
                                buffer.rows.coerceAtLeast(1)
                            )
                            callbacks.onScroll(rowsScrolled, touchCol, touchRow)
                        }
                        pointer.consume()
                    }
                }
            }
        }
    }
}
