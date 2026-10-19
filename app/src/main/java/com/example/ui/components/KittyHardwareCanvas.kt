package com.example.ui.components

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.kitty.CursorStyle
import com.example.kitty.KittyGraphics
import com.example.kitty.TerminalBuffer
import com.example.kitty.TerminalCell
import com.example.theme.RainglowTheme

@Composable
fun KittyHardwareCanvas(
    buffer: TerminalBuffer,
    theme: RainglowTheme,
    fontSizeSp: Float = 13.5f,
    typeface: Typeface = Typeface.MONOSPACE,
    lineSpacingMultiplier: Float = 1.0f,
    onFontSizeChanged: ((Float) -> Unit)? = null,
    onTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var currentFontSize by remember(fontSizeSp) { mutableFloatStateOf(fontSizeSp) }

    // Blinking cursor transition
    val infiniteTransition = rememberInfiniteTransition(label = "cursorBlink")
    val cursorAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cursorAlpha"
    )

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
    val cellWidth = textPaint.measureText("M")
    val rawCellHeight = fontMetrics.bottom - fontMetrics.top
    val cellHeight = rawCellHeight * lineSpacingMultiplier
    val verticalCenterOffset = (cellHeight - rawCellHeight) / 2f

    val bgPaint = remember { Paint().apply { style = Paint.Style.FILL } }
    val undercurlPath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    // Pinch-to-zoom font scaling
                    if (zoom !in 0.98f..1.02f) {
                        val newSize = (currentFontSize * zoom).coerceIn(8.5f, 24f)
                        currentFontSize = newSize
                        onFontSizeChanged?.invoke(newSize)
                    }
                    // Vertical drag for scrollback history
                    if (Math.abs(pan.y) > 4) {
                        val rowsScrolled = (-pan.y / cellHeight).toInt()
                        if (rowsScrolled != 0) {
                            val maxOffset = buffer.getScrollbackLinesCount()
                            buffer.scrollOffset = (buffer.scrollOffset + rowsScrolled).coerceIn(0, maxOffset)
                            buffer.markAllDirty()
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap?.invoke() }
                )
            }
    ) {
        val canvasWidth = size.width
        val canvasHeight = size.height

        // Auto-calculate available columns and rows
        val availableCols = (canvasWidth / cellWidth).toInt().coerceAtLeast(20)
        val availableRows = (canvasHeight / cellHeight).toInt().coerceAtLeast(10)

        if (buffer.cols != availableCols || buffer.rows != availableRows) {
            buffer.resize(availableCols, availableRows)
        }

        // Draw solid background with Rainglow theme color
        drawRect(
            color = theme.background,
            topLeft = Offset.Zero,
            size = size
        )

        drawIntoCanvas { composeCanvas ->
            val nativeCanvas = composeCanvas.nativeCanvas

            // Render each row of character cells
            for (r in 0 until buffer.rows) {
                val line = buffer.getVisibleRow(r)
                val yTop = r * cellHeight
                val yBaseline = yTop - fontMetrics.top + verticalCenterOffset

                for (c in 0 until Math.min(buffer.cols, line.size)) {
                    val cell = line[c]
                    val xLeft = c * cellWidth

                    // Draw custom background if set or inverted
                    val bg = if (cell.isInverse) {
                        (cell.fgColor ?: theme.foreground).toArgb()
                    } else {
                        cell.bgColor?.toArgb()
                    }

                    if (bg != null) {
                        bgPaint.color = bg
                        nativeCanvas.drawRect(xLeft, yTop, xLeft + cellWidth, yTop + cellHeight, bgPaint)
                    }

                    // Render char if not whitespace
                    val ch = cell.char
                    if (ch != ' ' && ch != '\u0000') {
                        val fg = if (cell.isInverse) {
                            (cell.bgColor ?: theme.background).toArgb()
                        } else {
                            (cell.fgColor ?: theme.foreground).toArgb()
                        }

                        textPaint.color = fg
                        textPaint.isFakeBoldText = cell.isBold
                        textPaint.textSkewX = if (cell.isItalic) -0.25f else 0f
                        textPaint.isStrikeThruText = cell.isStrikethrough
                        textPaint.isUnderlineText = cell.isUnderline && !cell.isUndercurl

                        nativeCanvas.drawText(ch.toString(), xLeft, yBaseline, textPaint)

                        // Render Kitty Undercurl (sinusoidal curly underline)
                        if (cell.isUndercurl) {
                            undercurlPath.reset()
                            val curlY = yBaseline + 2f
                            val halfW = cellWidth / 2f
                            undercurlPath.moveTo(xLeft, curlY)
                            undercurlPath.quadTo(xLeft + halfW / 2f, curlY - 2.5f, xLeft + halfW, curlY)
                            undercurlPath.quadTo(xLeft + halfW * 1.5f, curlY + 2.5f, xLeft + cellWidth, curlY)
                            bgPaint.color = fg
                            bgPaint.style = Paint.Style.STROKE
                            bgPaint.strokeWidth = 1.6f
                            nativeCanvas.drawPath(undercurlPath, bgPaint)
                            bgPaint.style = Paint.Style.FILL
                        }
                    }
                }
            }

            // Render active Kitty Graphics images directly on the grid
            val activeImages = KittyGraphics.getActiveImages()
            for (img in activeImages) {
                val imgX = (img.startCol * cellWidth).toInt()
                val imgY = (img.startRow * cellHeight).toInt()
                val targetW = (img.cols * cellWidth).toInt()
                val targetH = (img.rows * cellHeight).toInt()
                if (targetW > 0 && targetH > 0) {
                    composeCanvas.drawImageRect(
                        image = img.bitmap.asImageBitmap(),
                        dstOffset = IntOffset(imgX, imgY),
                        dstSize = IntSize(targetW, targetH),
                        paint = androidx.compose.ui.graphics.Paint()
                    )
                }
            }

            // Render hardware cursor if visible and on active screen
            if (buffer.isCursorVisible && buffer.scrollOffset == 0 && buffer.rows > 0 && buffer.cols > 0) {
                val safeCursorRow = buffer.cursorRow.coerceIn(0, buffer.rows - 1)
                val safeCursorCol = buffer.cursorCol.coerceIn(0, buffer.cols - 1)
                val cursorX = safeCursorCol * cellWidth
                val cursorY = safeCursorRow * cellHeight

                if (cursorAlpha > 0.15f) {
                    val cursorColor = theme.cursor.copy(alpha = cursorAlpha).toArgb()
                    bgPaint.color = cursorColor

                    when (buffer.cursorStyle) {
                        CursorStyle.BLOCK -> {
                            nativeCanvas.drawRect(cursorX, cursorY, cursorX + cellWidth, cursorY + cellHeight, bgPaint)
                            // Draw character inside block in inverse color for maximum readability
                            val cursorRowCells = buffer.getVisibleRow(safeCursorRow)
                            if (safeCursorCol in cursorRowCells.indices) {
                                val activeChar = cursorRowCells[safeCursorCol].char
                                if (activeChar != ' ' && activeChar != '\u0000') {
                                    textPaint.color = theme.background.toArgb()
                                    val yBaseline = cursorY - fontMetrics.top + verticalCenterOffset
                                    nativeCanvas.drawText(activeChar.toString(), cursorX, yBaseline, textPaint)
                                }
                            }
                        }
                        CursorStyle.UNDERLINE -> {
                            val lineH = 3f
                            nativeCanvas.drawRect(cursorX, cursorY + cellHeight - lineH, cursorX + cellWidth, cursorY + cellHeight, bgPaint)
                        }
                        CursorStyle.BAR -> {
                            val barW = 2.5f
                            nativeCanvas.drawRect(cursorX, cursorY, cursorX + barW, cursorY + cellHeight, bgPaint)
                        }
                    }
                }
            }
        }
    }
}
