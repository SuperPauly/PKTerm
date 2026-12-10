package com.example.ui.components

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.core.terminal.GestureAction
import com.example.core.terminal.TerminalCellCoord
import com.example.core.terminal.TerminalGestureCore
import com.example.core.terminal.TerminalSelectionRange
import com.example.kitty.CursorStyle
import com.example.kitty.ResolvedHyperlink
import com.example.kitty.TerminalBuffer
import com.example.theme.RainglowTheme
import kotlinx.coroutines.delay

/**
 * Computes the updated terminal font size (in sp) for a pinch gesture where:
 * - Pinching inwards (`zoomFactor < 1f`) INCREASES the font size.
 * - Pinching outwards (`zoomFactor > 1f`) DECREASES the font size.
 */
fun computePinchZoomFontSize(currentFontSizeSp: Float, zoomFactor: Float): Float {
    val safeZoom = zoomFactor.coerceIn(0.5f, 2.0f)
    return (currentFontSizeSp / safeZoom).coerceIn(8.5f, 26f)
}

/**
 * Computes the number of terminal rows scrolled for a vertical pan delta,
 * respecting the user's [invertScrollDirection] setting.
 */
fun computeTouchScrollRowDelta(
    panY: Float,
    cellHeight: Float,
    invertScrollDirection: Boolean
): Int {
    val safeCellHeight = cellHeight.coerceAtLeast(1f)
    val multiplier = if (invertScrollDirection) 1f else -1f
    return ((panY * multiplier) / safeCellHeight).toInt()
}

@Composable
fun KittyHardwareCanvas(
    buffer: TerminalBuffer,
    theme: RainglowTheme,
    fontSizeSp: Float = 12.5f,
    typeface: Typeface = Typeface.MONOSPACE,
    lineSpacingMultiplier: Float = 1.0f,
    invertScrollDirection: Boolean = false,
    selectionRange: TerminalSelectionRange? = null,
    onSelectionChanged: ((TerminalSelectionRange?) -> Unit)? = null,
    onSelectionFinished: ((TerminalSelectionRange) -> Unit)? = null,
    onSendRawBytes: ((ByteArray) -> Unit)? = null,
    onOpenContextMenu: ((Offset) -> Unit)? = null,
    onFontSizeChanged: ((Float) -> Unit)? = null,
    onPtyResize: ((cols: Int, rows: Int, widthPx: Int, heightPx: Int) -> Unit)? = null,
    onAlternateScreenScroll: ((linesDelta: Int, col: Int, row: Int) -> Unit)? = null,
    onHyperlinkTapped: ((ResolvedHyperlink) -> Unit)? = null,
    onTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var currentFontSize by remember(fontSizeSp) { mutableFloatStateOf(fontSizeSp) }
    var scrollRemainderPx by remember { mutableFloatStateOf(0f) }
    var canvasSizePx by remember { mutableStateOf(IntSize.Zero) }
    var lastDoubleTapMs by remember { androidx.compose.runtime.mutableLongStateOf(0L) }

    // Subscribe to buffer version changes (read inside DrawScope so only the Canvas draw phase invalidates)
    val bufferVersionState = buffer.versionFlow.collectAsState()

    // Low-CPU discrete 500ms cursor blink timer (stays solid while user is actively typing)
    var cursorBlinkOn by remember { mutableStateOf(true) }
    LaunchedEffect(buffer) {
        while (true) {
            delay(500L)
            val recentlyTyped = (System.currentTimeMillis() - buffer.lastInputTimestamp) < 550L
            cursorBlinkOn = if (recentlyTyped) true else !cursorBlinkOn
        }
    }

    // Hardware-accelerated text paint cached with configured typeface
    val textPaint = remember(currentFontSize, density, typeface) {
        val px = with(density) { currentFontSize.toDp().toPx() }
        Paint().apply {
            isAntiAlias = true
            isSubpixelText = true
            this.typeface = typeface
            textSize = px
        }
    }

    val fontMetrics = textPaint.fontMetrics
    val cellWidth = textPaint.measureText("M").coerceAtLeast(1f)
    val rawCellHeight = (fontMetrics.bottom - fontMetrics.top).coerceAtLeast(1f)
    val cellHeight = rawCellHeight * lineSpacingMultiplier
    val verticalCenterOffset = (cellHeight - rawCellHeight) / 2f

    // Resize terminal buffer and notify PTY when layout size or font metrics change (outside DrawScope)
    LaunchedEffect(buffer, canvasSizePx, cellWidth, cellHeight) {
        if (canvasSizePx.width > 0 && canvasSizePx.height > 0) {
            val availableCols = (canvasSizePx.width / cellWidth).toInt().coerceAtLeast(20)
            val availableRows = (canvasSizePx.height / cellHeight).toInt().coerceAtLeast(10)
            buffer.updateCellMetrics(
                cellWidthPx = cellWidth,
                cellHeightPx = cellHeight,
                pixelWidth = canvasSizePx.width,
                pixelHeight = canvasSizePx.height
            )
            if (buffer.cols != availableCols || buffer.rows != availableRows) {
                if (buffer.resize(availableCols, availableRows)) {
                    onPtyResize?.invoke(availableCols, availableRows, canvasSizePx.width, canvasSizePx.height)
                }
            }
        }
    }

    val bgPaint = remember { Paint().apply { style = Paint.Style.FILL } }
    val undercurlPath = remember { Path() }
    val imagePaint = remember { androidx.compose.ui.graphics.Paint() }
    var rowCharBuffer by remember { mutableStateOf(CharArray(512)) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { newSize ->
                canvasSizePx = newSize
                if (newSize.width > 0 && newSize.height > 0) {
                    val availableCols = (newSize.width / cellWidth).toInt().coerceAtLeast(20)
                    val availableRows = (newSize.height / cellHeight).toInt().coerceAtLeast(10)
                    buffer.updateCellMetrics(
                        cellWidthPx = cellWidth,
                        cellHeightPx = cellHeight,
                        pixelWidth = newSize.width,
                        pixelHeight = newSize.height
                    )
                    if (buffer.cols != availableCols || buffer.rows != availableRows) {
                        if (buffer.resize(availableCols, availableRows)) {
                            onPtyResize?.invoke(availableCols, availableRows, newSize.width, newSize.height)
                        }
                    }
                }
            }
            .pointerInput(selectionRange, cellWidth, cellHeight, onSelectionChanged, onSelectionFinished) {
                var draggingStartHandle = false
                var activeRange: TerminalSelectionRange? = selectionRange
                detectDragGestures(
                    onDragStart = { startOffset ->
                        val startCol = (startOffset.x / cellWidth).toInt().coerceIn(
                            0,
                            (buffer.cols - 1).coerceAtLeast(0)
                        )
                        val startRow = (startOffset.y / cellHeight).toInt().coerceIn(
                            0,
                            (buffer.rows - 1).coerceAtLeast(0)
                        )
                        val startCoord = TerminalCellCoord(row = startRow, col = startCol)
                        val existing = selectionRange
                        if (existing == null) {
                            draggingStartHandle = false
                            val initial = TerminalSelectionRange(start = startCoord, end = startCoord)
                            activeRange = initial
                            onSelectionChanged?.invoke(initial)
                        } else {
                            val s = existing.orderedStart
                            val e = existing.orderedEnd
                            val startHandlePos = Offset(
                                x = s.col * cellWidth,
                                y = (s.row + 1) * cellHeight
                            )
                            val endHandlePos = Offset(
                                x = (e.col + 1) * cellWidth,
                                y = (e.row + 1) * cellHeight
                            )
                            val dxStart = startOffset.x - startHandlePos.x
                            val dyStart = startOffset.y - startHandlePos.y
                            val dxEnd = startOffset.x - endHandlePos.x
                            val dyEnd = startOffset.y - endHandlePos.y
                            val distStartSq = dxStart * dxStart + dyStart * dyStart
                            val distEndSq = dxEnd * dxEnd + dyEnd * dyEnd
                            val handleHitThresholdSq = (cellHeight * 2.2f) * (cellHeight * 2.2f)
                            if (minOf(distStartSq, distEndSq) <= handleHitThresholdSq) {
                                draggingStartHandle = distStartSq < distEndSq
                                activeRange = existing
                            } else {
                                draggingStartHandle = false
                                val fresh = TerminalSelectionRange(start = startCoord, end = startCoord)
                                activeRange = fresh
                                onSelectionChanged?.invoke(fresh)
                            }
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val col = (change.position.x / cellWidth).toInt().coerceIn(
                            0,
                            (buffer.cols - 1).coerceAtLeast(0)
                        )
                        val row = (change.position.y / cellHeight).toInt().coerceIn(
                            0,
                            (buffer.rows - 1).coerceAtLeast(0)
                        )
                        val newCoord = TerminalCellCoord(row = row, col = col)
                        val current = activeRange ?: TerminalSelectionRange(start = newCoord, end = newCoord)
                        val updated = if (draggingStartHandle) {
                            TerminalSelectionRange(start = newCoord, end = current.orderedEnd)
                        } else {
                            TerminalSelectionRange(start = current.start, end = newCoord)
                        }
                        activeRange = updated
                        onSelectionChanged?.invoke(updated)
                    },
                    onDragEnd = {
                        activeRange?.let { finished ->
                            onSelectionFinished?.invoke(finished)
                        }
                    }
                )
            }
            .pointerInput(invertScrollDirection, cellHeight, cellWidth, selectionRange) {
                if (selectionRange != null) return@pointerInput
                detectTransformGestures { centroid, pan, zoom, _ ->
                    // Pinch-to-zoom font scaling:
                    // Inwards pinch (zoom < 1f) increases font size; outwards pinch (zoom > 1f) decreases font size.
                    val isZoomGesture = zoom !in 0.985f..1.015f
                    if (isZoomGesture) {
                        val newSize = computePinchZoomFontSize(currentFontSize, zoom)
                        if (kotlin.math.abs(newSize - currentFontSize) >= 0.05f) {
                            currentFontSize = newSize
                            onFontSizeChanged?.invoke(newSize)
                        }
                    } else if (kotlin.math.abs(pan.y) > 2f) {
                        val multiplier = if (invertScrollDirection) 1f else -1f
                        scrollRemainderPx += pan.y * multiplier
                        val rowsScrolled = (scrollRemainderPx / cellHeight).toInt()
                        if (rowsScrolled != 0) {
                            scrollRemainderPx -= rowsScrolled * cellHeight
                            val touchCol = ((centroid.x / cellWidth).toInt() + 1).coerceIn(
                                1,
                                buffer.cols.coerceAtLeast(1)
                            )
                            val touchRow = ((centroid.y / cellHeight).toInt() + 1).coerceIn(
                                1,
                                buffer.rows.coerceAtLeast(1)
                            )
                            val action = TerminalGestureCore.routeVerticalPan(
                                pointerCount = 1,
                                rowsDelta = rowsScrolled,
                                col1Based = touchCol,
                                row1Based = touchRow,
                                mouseTrackingMode = buffer.mouseTrackingMode,
                                sgrMouseMode = buffer.sgrMouseMode,
                                isAlternateBuffer = buffer.isAlternateBuffer,
                                alternateScrollMode = buffer.alternateScrollMode
                            )
                            when (action) {
                                is GestureAction.SendMouseSequence -> {
                                    onSendRawBytes?.invoke(action.sequence.toByteArray(Charsets.UTF_8))
                                }
                                is GestureAction.AlternateScreenScroll -> {
                                    onAlternateScreenScroll?.invoke(
                                        action.rowsDelta,
                                        action.col1Based,
                                        action.row1Based
                                    )
                                }
                                is GestureAction.LocalScrollbackPan -> {
                                    val maxOffset = buffer.getScrollbackLinesCount()
                                    buffer.scrollOffset = (buffer.scrollOffset + action.rowsDelta).coerceIn(0, maxOffset)
                                    buffer.markAllDirty()
                                }
                                else -> {}
                            }
                        }
                    }
                }
            }
            .pointerInput(
                cellWidth,
                cellHeight,
                onHyperlinkTapped,
                onTap,
                onSelectionChanged,
                onSelectionFinished,
                onSendRawBytes,
                selectionRange
            ) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val now = System.currentTimeMillis()
                        val tappedCol = (tapOffset.x / cellWidth).toInt().coerceIn(
                            0,
                            (buffer.cols - 1).coerceAtLeast(0)
                        )
                        val tappedRow = (tapOffset.y / cellHeight).toInt().coerceIn(
                            0,
                            (buffer.rows - 1).coerceAtLeast(0)
                        )
                        if (now - lastDoubleTapMs < 450L) {
                            // Triple-tap -> select full logical line & auto-copy
                            val lineRange = TerminalSelectionController.selectLineAt(buffer, tappedRow)
                            onSelectionChanged?.invoke(lineRange)
                            onSelectionFinished?.invoke(lineRange)
                        } else {
                            // Double-tap -> select word & auto-copy
                            val wordRange = TerminalSelectionController.selectWordAt(buffer, tappedRow, tappedCol)
                            onSelectionChanged?.invoke(wordRange)
                            onSelectionFinished?.invoke(wordRange)
                        }
                        lastDoubleTapMs = now
                    },
                    onTap = { tapOffset ->
                        if (selectionRange != null) {
                            onSelectionChanged?.invoke(null)
                            return@detectTapGestures
                        }
                        val tappedCol = (tapOffset.x / cellWidth).toInt().coerceIn(
                            0,
                            (buffer.cols - 1).coerceAtLeast(0)
                        )
                        val tappedRow = (tapOffset.y / cellHeight).toInt().coerceIn(
                            0,
                            (buffer.rows - 1).coerceAtLeast(0)
                        )
                        val minTouchRadiusPx = with(density) { 24.dp.toPx() }
                        val colTolerance = kotlin.math.ceil(minTouchRadiusPx / cellWidth).toInt().coerceIn(0, 2)
                        val rowTolerance = kotlin.math.ceil(minTouchRadiusPx / cellHeight).toInt().coerceIn(0, 1)
                        val resolvedLink = buffer.resolveHyperlinkNear(
                            screenRow = tappedRow,
                            col = tappedCol,
                            colTolerance = colTolerance,
                            rowTolerance = rowTolerance
                        )
                        if (resolvedLink != null && onHyperlinkTapped != null) {
                            onHyperlinkTapped(resolvedLink)
                        } else {
                            val tapAction = TerminalGestureCore.routeTap(
                                col1Based = tappedCol + 1,
                                row1Based = tappedRow + 1,
                                mouseTrackingMode = buffer.mouseTrackingMode,
                                sgrMouseMode = buffer.sgrMouseMode
                            )
                            when (tapAction) {
                                is GestureAction.SendMouseSequence -> {
                                    onSendRawBytes?.invoke(tapAction.sequence.toByteArray(Charsets.UTF_8))
                                }
                                else -> {
                                    onTap?.invoke()
                                }
                            }
                        }
                    }
                )
            }
    ) {
        // Read bufferVersionState.value inside DrawScope to subscribe ONLY the draw phase to stdout updates
        @Suppress("UNUSED_VARIABLE")
        val observedVersion = bufferVersionState.value

        val themePalette = com.example.theme.ThemeRenderPalette(theme)
        val effectiveFgColor = buffer.dynamicFgOverride ?: theme.foreground
        val effectiveBgColor = buffer.dynamicBgOverride ?: theme.background
        val effectiveCursorColor = buffer.dynamicCursorOverride ?: theme.cursor
        val defaultFgArgb = effectiveFgColor.toArgb()
        val defaultBgArgb = effectiveBgColor.toArgb()
        val cursorArgb = effectiveCursorColor.toArgb()

        val requiredCols = buffer.cols.coerceAtLeast(20)
        if (rowCharBuffer.size < requiredCols) {
            rowCharBuffer = CharArray(requiredCols.coerceAtLeast(512))
        }
        val chars = rowCharBuffer

        // Draw solid background with Rainglow theme color (or dynamic OSC 11 override)
        drawRect(
            color = effectiveBgColor,
            topLeft = Offset.Zero,
            size = size
        )

        drawIntoCanvas { composeCanvas ->
            val nativeCanvas = composeCanvas.nativeCanvas
            val totalRows = buffer.rows
            val totalCols = buffer.cols

            // Render each row directly from primitive CharArray & IntArray buffers
            for (r in 0 until totalRows) {
                val primRow = buffer.getVisiblePrimitiveRow(r)
                val maxCols = minOf(totalCols, primRow.capacity)
                if (maxCols <= 0) continue

                val rowChars = primRow.chars
                val rowGraphemes = primRow.graphemes
                val rowFg = primRow.fgArgb
                val rowBg = primRow.bgArgb
                val rowUl = primRow.underlineArgb
                val rowFlags = primRow.styleFlags
                val rowLinks = primRow.hyperlinkIds

                val yTop = r * cellHeight
                val yBaseline = yTop - fontMetrics.top + verticalCenterOffset

                // Pass 1: Batch contiguous background rectangles of identical color
                var bgStartCol = -1
                var currentBgColor = 0
                for (c in 0 until maxCols) {
                    val flags = rowFlags[c]
                    val isInverse = (flags and TerminalBuffer.STYLE_INVERSE) != 0
                    val hasCellBg: Boolean
                    val cellBgColor: Int

                    if (isInverse) {
                        hasCellBg = true
                        cellBgColor = if ((flags and TerminalBuffer.STYLE_HAS_FG) != 0) {
                            themePalette.resolveCellFg(rowFg[c])
                        } else {
                            defaultFgArgb
                        }
                    } else if ((flags and TerminalBuffer.STYLE_HAS_BG) != 0) {
                        val resolvedBg = themePalette.resolveCellBg(rowBg[c])
                        if (resolvedBg != defaultBgArgb) {
                            hasCellBg = true
                            cellBgColor = resolvedBg
                        } else {
                            hasCellBg = false
                            cellBgColor = 0
                        }
                    } else {
                        hasCellBg = false
                        cellBgColor = 0
                    }

                    if (hasCellBg) {
                        if (bgStartCol == -1) {
                            bgStartCol = c
                            currentBgColor = cellBgColor
                        } else if (cellBgColor != currentBgColor) {
                            bgPaint.color = currentBgColor
                            nativeCanvas.drawRect(
                                bgStartCol * cellWidth,
                                yTop,
                                c * cellWidth,
                                yTop + cellHeight,
                                bgPaint
                            )
                            bgStartCol = c
                            currentBgColor = cellBgColor
                        }
                    } else if (bgStartCol != -1) {
                        bgPaint.color = currentBgColor
                        nativeCanvas.drawRect(
                            bgStartCol * cellWidth,
                            yTop,
                            c * cellWidth,
                            yTop + cellHeight,
                            bgPaint
                        )
                        bgStartCol = -1
                    }

                    val ch = rowChars[c]
                    val isConcealed = (flags and TerminalBuffer.STYLE_CONCEAL) != 0
                    val isSpacer = (flags and TerminalBuffer.STYLE_WIDE_SPACER) != 0
                    chars[c] = if (ch == '\u0000' || isConcealed || isSpacer) ' ' else ch
                }
                if (bgStartCol != -1) {
                    bgPaint.color = currentBgColor
                    nativeCanvas.drawRect(
                        bgStartCol * cellWidth,
                        yTop,
                        maxCols * cellWidth,
                        yTop + cellHeight,
                        bgPaint
                    )
                }

                // Pass 2: Batch contiguous styled text runs into a single drawText(char[], start, len) call
                var runStart = -1
                var runLastNonSpace = -1
                var runFg = 0
                var runUlColor = 0
                var runStyleMask = 0

                val textStyleMask = TerminalBuffer.STYLE_BOLD or
                    TerminalBuffer.STYLE_DIM or
                    TerminalBuffer.STYLE_ITALIC or
                    TerminalBuffer.STYLE_UNDERLINE or
                    TerminalBuffer.STYLE_DOUBLE_UNDERLINE or
                    TerminalBuffer.STYLE_UNDERCURL or
                    TerminalBuffer.STYLE_DOTTED_UNDERLINE or
                    TerminalBuffer.STYLE_DASHED_UNDERLINE or
                    TerminalBuffer.STYLE_OVERLINE or
                    TerminalBuffer.STYLE_STRIKETHROUGH

                fun flushTextRun() {
                    if (runStart != -1 && runLastNonSpace >= runStart) {
                        val runLen = runLastNonSpace - runStart + 1
                        val runX = runStart * cellWidth
                        val runEndX = (runLastNonSpace + 1) * cellWidth
                        val isBold = (runStyleMask and TerminalBuffer.STYLE_BOLD) != 0
                        val isItalic = (runStyleMask and TerminalBuffer.STYLE_ITALIC) != 0
                        val isUnderline = (runStyleMask and TerminalBuffer.STYLE_UNDERLINE) != 0
                        val isDoubleUnderline = (runStyleMask and TerminalBuffer.STYLE_DOUBLE_UNDERLINE) != 0
                        val isUndercurl = (runStyleMask and TerminalBuffer.STYLE_UNDERCURL) != 0
                        val isDottedUnderline = (runStyleMask and TerminalBuffer.STYLE_DOTTED_UNDERLINE) != 0
                        val isDashedUnderline = (runStyleMask and TerminalBuffer.STYLE_DASHED_UNDERLINE) != 0
                        val isOverline = (runStyleMask and TerminalBuffer.STYLE_OVERLINE) != 0
                        val isStrike = (runStyleMask and TerminalBuffer.STYLE_STRIKETHROUGH) != 0
                        val hasCustomUlColor = runUlColor != 0 && runUlColor != runFg

                        textPaint.color = runFg
                        textPaint.isFakeBoldText = isBold
                        textPaint.textSkewX = if (isItalic) -0.25f else 0f
                        textPaint.isStrikeThruText = isStrike
                        textPaint.isUnderlineText = isUnderline && !isUndercurl && !hasCustomUlColor

                        nativeCanvas.drawText(chars, runStart, runLen, runX, yBaseline, textPaint)

                        val effectiveUlColor = if (runUlColor != 0) runUlColor else runFg
                        if (isUnderline && hasCustomUlColor && !isUndercurl) {
                            bgPaint.color = effectiveUlColor
                            val ulY = yBaseline + 2f
                            nativeCanvas.drawRect(runX, ulY, runEndX, ulY + 1.5f, bgPaint)
                        }
                        if (isDoubleUnderline) {
                            bgPaint.color = effectiveUlColor
                            val ulY1 = yBaseline + 1.5f
                            val ulY2 = yBaseline + 3.8f
                            nativeCanvas.drawRect(runX, ulY1, runEndX, ulY1 + 1.2f, bgPaint)
                            nativeCanvas.drawRect(runX, ulY2, runEndX, ulY2 + 1.2f, bgPaint)
                        }
                        if (isDottedUnderline || isDashedUnderline) {
                            bgPaint.color = effectiveUlColor
                            val ulY = yBaseline + 2f
                            val step = if (isDottedUnderline) 4f else 8f
                            val mark = if (isDottedUnderline) 2f else 5f
                            var xPos = runX
                            while (xPos < runEndX) {
                                nativeCanvas.drawRect(
                                    xPos,
                                    ulY,
                                    (xPos + mark).coerceAtMost(runEndX),
                                    ulY + 1.5f,
                                    bgPaint
                                )
                                xPos += step
                            }
                        }
                        if (isOverline) {
                            bgPaint.color = runFg
                            nativeCanvas.drawRect(runX, yTop + 1f, runEndX, yTop + 2.5f, bgPaint)
                        }
                        if (isUndercurl) {
                            undercurlPath.reset()
                            val curlY = yBaseline + 2f
                            val halfW = cellWidth / 2f
                            for (ucCol in runStart..runLastNonSpace) {
                                val xLeft = ucCol * cellWidth
                                undercurlPath.moveTo(xLeft, curlY)
                                undercurlPath.quadTo(xLeft + halfW / 2f, curlY - 2.5f, xLeft + halfW, curlY)
                                undercurlPath.quadTo(xLeft + halfW * 1.5f, curlY + 2.5f, xLeft + cellWidth, curlY)
                            }
                            bgPaint.color = effectiveUlColor
                            bgPaint.style = Paint.Style.STROKE
                            bgPaint.strokeWidth = 1.6f
                            nativeCanvas.drawPath(undercurlPath, bgPaint)
                            bgPaint.style = Paint.Style.FILL
                        }
                    }
                    runStart = -1
                    runLastNonSpace = -1
                }

                val decorationMask = TerminalBuffer.STYLE_UNDERLINE or
                    TerminalBuffer.STYLE_DOUBLE_UNDERLINE or
                    TerminalBuffer.STYLE_UNDERCURL or
                    TerminalBuffer.STYLE_DOTTED_UNDERLINE or
                    TerminalBuffer.STYLE_DASHED_UNDERLINE or
                    TerminalBuffer.STYLE_OVERLINE or
                    TerminalBuffer.STYLE_STRIKETHROUGH

                for (c in 0 until maxCols) {
                    val rawFlags = rowFlags[c]
                    val hasHyperlink = rowLinks[c] != 0
                    val flags = if (hasHyperlink && (rawFlags and decorationMask) == 0) {
                        rawFlags or TerminalBuffer.STYLE_DASHED_UNDERLINE
                    } else {
                        rawFlags
                    }
                    val ch = chars[c]
                    val hasDecoration = (flags and decorationMask) != 0

                    if (ch == ' ' && !hasDecoration) {
                        continue
                    }

                    val isInverse = (flags and TerminalBuffer.STYLE_INVERSE) != 0
                    val baseFg = if (isInverse) {
                        if ((flags and TerminalBuffer.STYLE_HAS_BG) != 0) {
                            themePalette.resolveCellBg(
                                rowBg[c]
                            )
                        } else {
                            defaultBgArgb
                        }
                    } else {
                        if ((flags and TerminalBuffer.STYLE_HAS_FG) != 0) {
                            themePalette.resolveCellFg(
                                rowFg[c]
                            )
                        } else {
                            defaultFgArgb
                        }
                    }
                    val cellFg = if ((flags and TerminalBuffer.STYLE_DIM) != 0) {
                        val rChan = (((baseFg ushr 16) and 0xFF) * 3) / 5
                        val gChan = (((baseFg ushr 8) and 0xFF) * 3) / 5
                        val bChan = ((baseFg and 0xFF) * 3) / 5
                        (baseFg and -0x1000000) or (rChan shl 16) or (gChan shl 8) or bChan
                    } else {
                        baseFg
                    }
                    val cellUl = if ((flags and TerminalBuffer.STYLE_HAS_UNDERLINE_COLOR) != 0) {
                        themePalette.resolveCellFg(rowUl[c])
                    } else {
                        0
                    }
                    val cellGrapheme = if ((flags and TerminalBuffer.STYLE_CONCEAL) == 0) rowGraphemes[c] else null

                    if (cellGrapheme != null) {
                        flushTextRun()
                        chars[c] = ' '
                        textPaint.color = cellFg
                        textPaint.isFakeBoldText = (flags and TerminalBuffer.STYLE_BOLD) != 0
                        textPaint.textSkewX = if ((flags and TerminalBuffer.STYLE_ITALIC) != 0) -0.25f else 0f
                        textPaint.isStrikeThruText = (flags and TerminalBuffer.STYLE_STRIKETHROUGH) != 0
                        textPaint.isUnderlineText = (flags and TerminalBuffer.STYLE_UNDERLINE) != 0 &&
                            (flags and TerminalBuffer.STYLE_UNDERCURL) == 0 &&
                            cellUl == 0
                        nativeCanvas.drawText(cellGrapheme, c * cellWidth, yBaseline, textPaint)
                        continue
                    }

                    if (NerdFontGlyphRenderer.isNerdFontGlyph(ch)) {
                        flushTextRun()
                        chars[c] = ' '
                        NerdFontGlyphRenderer.drawGlyph(
                            canvas = nativeCanvas,
                            ch = ch,
                            xLeft = c * cellWidth,
                            yTop = yTop,
                            cellWidth = cellWidth,
                            cellHeight = cellHeight,
                            fgArgb = cellFg
                        )
                        continue
                    }

                    val cellStyle = flags and textStyleMask

                    if (runStart == -1) {
                        runStart = c
                        runLastNonSpace = c
                        runFg = cellFg
                        runUlColor = cellUl
                        runStyleMask = cellStyle
                    } else if (cellFg == runFg && cellUl == runUlColor && cellStyle == runStyleMask) {
                        runLastNonSpace = c
                    } else {
                        flushTextRun()
                        runStart = c
                        runLastNonSpace = c
                        runFg = cellFg
                        runUlColor = cellUl
                        runStyleMask = cellStyle
                    }
                }
                flushTextRun()
            }

            // Render active Kitty Graphics images directly on the grid
            val activeImages = buffer.kittyGraphics.images()
            for (index in activeImages.indices) {
                val img = activeImages[index].image
                val imgX = (img.startCol * cellWidth).toInt()
                val imgY = (img.startRow * cellHeight).toInt()
                val targetW = (img.cols * cellWidth).toInt()
                val targetH = (img.rows * cellHeight).toInt()
                if (targetW > 0 && targetH > 0) {
                    composeCanvas.drawImageRect(
                        image = img.bitmap.asImageBitmap(),
                        dstOffset = IntOffset(imgX, imgY),
                        dstSize = IntSize(targetW, targetH),
                        paint = imagePaint
                    )
                }
            }

            // Render hardware cursor if visible and on active screen
            val recentlyTyped = (System.currentTimeMillis() - buffer.lastInputTimestamp) < 550L
            val showCursorNow = cursorBlinkOn || recentlyTyped
            if (showCursorNow && buffer.isCursorVisible && buffer.scrollOffset == 0 && totalRows > 0 && totalCols > 0) {
                val safeCursorRow = buffer.cursorRow.coerceIn(0, totalRows - 1)
                val safeCursorCol = buffer.cursorCol.coerceIn(0, totalCols - 1)
                val cursorX = safeCursorCol * cellWidth
                val cursorY = safeCursorRow * cellHeight

                bgPaint.color = cursorArgb

                when (buffer.cursorStyle) {
                    CursorStyle.BLOCK -> {
                        nativeCanvas.drawRect(cursorX, cursorY, cursorX + cellWidth, cursorY + cellHeight, bgPaint)
                        // Draw character inside block in inverse color for maximum readability
                        val cursorPrimRow = buffer.getVisiblePrimitiveRow(safeCursorRow)
                        if (safeCursorCol in 0 until cursorPrimRow.capacity) {
                            val activeChar = cursorPrimRow.chars[safeCursorCol]
                            if (activeChar != ' ' && activeChar != '\u0000') {
                                chars[0] = activeChar
                                textPaint.color = defaultBgArgb
                                textPaint.isFakeBoldText = true
                                textPaint.textSkewX = 0f
                                textPaint.isStrikeThruText = false
                                textPaint.isUnderlineText = false
                                val yBaseline = cursorY - fontMetrics.top + verticalCenterOffset
                                nativeCanvas.drawText(chars, 0, 1, cursorX, yBaseline, textPaint)
                            }
                        }
                    }
                    CursorStyle.UNDERLINE -> {
                        val lineH = 3f
                        nativeCanvas.drawRect(
                            cursorX,
                            cursorY + cellHeight - lineH,
                            cursorX + cellWidth,
                            cursorY + cellHeight,
                            bgPaint
                        )
                    }
                    CursorStyle.BAR -> {
                        val barW = 2.5f
                        nativeCanvas.drawRect(cursorX, cursorY, cursorX + barW, cursorY + cellHeight, bgPaint)
                    }
                }
            }

            // Render on-screen selection highlight and start/end handles (Phase 15)
            if (selectionRange != null && totalRows > 0 && totalCols > 0) {
                val s = selectionRange.orderedStart
                val e = selectionRange.orderedEnd
                val selColor = (cursorArgb and 0x00FFFFFF) or 0x55000000
                bgPaint.color = selColor
                for (r in s.row.coerceIn(0, totalRows - 1)..e.row.coerceIn(0, totalRows - 1)) {
                    val colStart = if (r == s.row) s.col.coerceIn(0, totalCols - 1) else 0
                    val colEnd = if (r == e.row) e.col.coerceIn(0, totalCols - 1) else totalCols - 1
                    nativeCanvas.drawRect(
                        colStart * cellWidth,
                        r * cellHeight,
                        (colEnd + 1) * cellWidth,
                        (r + 1) * cellHeight,
                        bgPaint
                    )
                }
                // Start & End selection handle teardrops
                bgPaint.color = cursorArgb
                val handleRadius = (cellHeight * 0.28f).coerceIn(6f, 14f)
                val startHandleX = s.col.coerceIn(0, totalCols - 1) * cellWidth
                val startHandleY = (s.row.coerceIn(0, totalRows - 1) + 1) * cellHeight
                val endHandleX = (e.col.coerceIn(0, totalCols - 1) + 1) * cellWidth
                val endHandleY = (e.row.coerceIn(0, totalRows - 1) + 1) * cellHeight
                nativeCanvas.drawCircle(startHandleX, startHandleY + handleRadius, handleRadius, bgPaint)
                nativeCanvas.drawCircle(endHandleX, endHandleY + handleRadius, handleRadius, bgPaint)
            }

            // Render right-edge scrollback thumb indicator when scrollback exists (Phase 15)
            val totalScrollback = buffer.getScrollbackLinesCount()
            if (totalScrollback > 0 && size.height > 0f && size.width > 0f) {
                val totalLines = (totalScrollback + totalRows).coerceAtLeast(1)
                val thumbFraction = (totalRows.toFloat() / totalLines.toFloat()).coerceIn(0.08f, 1f)
                val thumbHeight = (size.height * thumbFraction).coerceAtLeast(24f)
                val maxScrollOffset = totalScrollback.coerceAtLeast(1)
                val progressFromTop = 1f - (buffer.scrollOffset.toFloat() / maxScrollOffset.toFloat()).coerceIn(0f, 1f)
                val thumbTop = (size.height - thumbHeight) * progressFromTop
                bgPaint.color = if (buffer.scrollOffset > 0) cursorArgb else ((defaultFgArgb and 0x00FFFFFF) or 0x55000000)
                val barWidth = 4f
                nativeCanvas.drawRoundRect(
                    size.width - barWidth - 2f,
                    thumbTop,
                    size.width - 2f,
                    thumbTop + thumbHeight,
                    3f,
                    3f,
                    bgPaint
                )
            }
        }
    }
}
