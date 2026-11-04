package com.example.ui.components

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Hardware-accelerated vector renderer for Nerd Font v3 / v2 Private Use Area (PUA) codepoints
 * and Powerline / Powerline-Extra glyphs.
 *
 * Ensures that terminal prompts (Starship, Powerlevel10k, Oh-My-Posh, Tmux status lines) and
 * TUI applications (LazyVim, Neovim, Yazi, lsd, eza, btop) render crisp vector icons and
 * seamless Powerline separators even when the active monospace TTF does not embed every PUA range.
 */
object NerdFontGlyphRenderer {

    private val vectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val reusablePath = Path()
    private val reusableRect = RectF()

    /**
     * Returns true if [ch] falls inside any Nerd Font Private Use Area (PUA) range
     * or Powerline / Powerline-Extra range (`U+E000`..`U+F8FF`).
     */
    fun isNerdFontGlyph(ch: Char): Boolean {
        val code = ch.code
        return code in 0xE000..0xF8FF
    }

    /**
     * Draws the Nerd Font or Powerline glyph for [ch] inside the terminal cell
     * `[xLeft, yTop, xLeft + cellWidth, yTop + cellHeight]` with [fgArgb].
     */
    fun drawGlyph(
        canvas: Canvas,
        ch: Char,
        xLeft: Float,
        yTop: Float,
        cellWidth: Float,
        cellHeight: Float,
        fgArgb: Int
    ) {
        val code = ch.code
        val xRight = xLeft + cellWidth
        val yBottom = yTop + cellHeight
        val cx = xLeft + cellWidth * 0.5f
        val cy = yTop + cellHeight * 0.5f
        val minDim = minOf(cellWidth, cellHeight)
        val strokeW = (minDim * 0.12f).coerceAtLeast(1.4f)

        vectorPaint.color = fgArgb
        vectorPaint.strokeWidth = strokeW

        when (code) {
            // =========================================================================
            // Powerline Standard & Extra Symbols (E0A0 - E0D4)
            // =========================================================================
            0xE0A0 -> {
                // Git Branch Symbol ()
                drawGitBranchIcon(canvas, xLeft, yTop, cellWidth, cellHeight, strokeW)
            }
            0xE0A1, 0xE0A3 -> {
                // LN / CN Line/Col symbol ( / )
                vectorPaint.style = Paint.Style.STROKE
                canvas.drawLine(
                    xLeft + cellWidth * 0.25f,
                    yTop + cellHeight * 0.22f,
                    xLeft + cellWidth * 0.25f,
                    yTop + cellHeight * 0.78f,
                    vectorPaint
                )
                canvas.drawLine(
                    xLeft + cellWidth * 0.25f,
                    yTop + cellHeight * 0.78f,
                    xLeft + cellWidth * 0.75f,
                    yTop + cellHeight * 0.78f,
                    vectorPaint
                )
                canvas.drawLine(
                    xLeft + cellWidth * 0.52f,
                    yTop + cellHeight * 0.28f,
                    xLeft + cellWidth * 0.78f,
                    yTop + cellHeight * 0.55f,
                    vectorPaint
                )
            }
            0xE0A2 -> {
                // Padlock / Read-only ()
                drawLockIcon(canvas, cx, cy, minDim, strokeW)
            }
            0xE0B0 -> {
                // Solid Right Triangle ()
                vectorPaint.style = Paint.Style.FILL
                reusablePath.reset()
                reusablePath.moveTo(xLeft, yTop)
                reusablePath.lineTo(xRight, cy)
                reusablePath.lineTo(xLeft, yBottom)
                reusablePath.close()
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0B1 -> {
                // Thin Right Chevron ()
                vectorPaint.style = Paint.Style.STROKE
                reusablePath.reset()
                reusablePath.moveTo(xLeft + cellWidth * 0.2f, yTop + strokeW)
                reusablePath.lineTo(xRight - cellWidth * 0.15f, cy)
                reusablePath.lineTo(xLeft + cellWidth * 0.2f, yBottom - strokeW)
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0B2 -> {
                // Solid Left Triangle ()
                vectorPaint.style = Paint.Style.FILL
                reusablePath.reset()
                reusablePath.moveTo(xRight, yTop)
                reusablePath.lineTo(xLeft, cy)
                reusablePath.lineTo(xRight, yBottom)
                reusablePath.close()
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0B3 -> {
                // Thin Left Chevron ()
                vectorPaint.style = Paint.Style.STROKE
                reusablePath.reset()
                reusablePath.moveTo(xRight - cellWidth * 0.2f, yTop + strokeW)
                reusablePath.lineTo(xLeft + cellWidth * 0.15f, cy)
                reusablePath.lineTo(xRight - cellWidth * 0.2f, yBottom - strokeW)
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0B4 -> {
                // Solid Right Half-Circle / Rounded Cap ()
                vectorPaint.style = Paint.Style.FILL
                reusablePath.reset()
                reusableRect.set(xLeft - cellWidth, yTop, xRight, yBottom)
                reusablePath.arcTo(reusableRect, -90f, 180f, false)
                reusablePath.close()
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0B5 -> {
                // Thin Right Rounded Arc ()
                vectorPaint.style = Paint.Style.STROKE
                reusableRect.set(xLeft - cellWidth * 0.6f, yTop + strokeW, xRight - strokeW, yBottom - strokeW)
                canvas.drawArc(reusableRect, -90f, 180f, false, vectorPaint)
            }
            0xE0B6 -> {
                // Solid Left Half-Circle / Rounded Cap ()
                vectorPaint.style = Paint.Style.FILL
                reusablePath.reset()
                reusableRect.set(xLeft, yTop, xRight + cellWidth, yBottom)
                reusablePath.arcTo(reusableRect, 90f, 180f, false)
                reusablePath.close()
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0B7 -> {
                // Thin Left Rounded Arc ()
                vectorPaint.style = Paint.Style.STROKE
                reusableRect.set(xLeft + strokeW, yTop + strokeW, xRight + cellWidth * 0.6f, yBottom - strokeW)
                canvas.drawArc(reusableRect, 90f, 180f, false, vectorPaint)
            }
            0xE0B8 -> {
                // Lower-left triangle ()
                vectorPaint.style = Paint.Style.FILL
                reusablePath.reset()
                reusablePath.moveTo(xLeft, yTop)
                reusablePath.lineTo(xRight, yBottom)
                reusablePath.lineTo(xLeft, yBottom)
                reusablePath.close()
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0BA -> {
                // Lower-right triangle ()
                vectorPaint.style = Paint.Style.FILL
                reusablePath.reset()
                reusablePath.moveTo(xRight, yTop)
                reusablePath.lineTo(xRight, yBottom)
                reusablePath.lineTo(xLeft, yBottom)
                reusablePath.close()
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0BC -> {
                // Upper-left triangle ()
                vectorPaint.style = Paint.Style.FILL
                reusablePath.reset()
                reusablePath.moveTo(xLeft, yTop)
                reusablePath.lineTo(xRight, yTop)
                reusablePath.lineTo(xLeft, yBottom)
                reusablePath.close()
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0BE -> {
                // Upper-right triangle ()
                vectorPaint.style = Paint.Style.FILL
                reusablePath.reset()
                reusablePath.moveTo(xLeft, yTop)
                reusablePath.lineTo(xRight, yTop)
                reusablePath.lineTo(xRight, yBottom)
                reusablePath.close()
                canvas.drawPath(reusablePath, vectorPaint)
            }
            0xE0B9, 0xE0BF -> {
                // Diagonal slash \
                vectorPaint.style = Paint.Style.STROKE
                canvas.drawLine(xLeft, yTop, xRight, yBottom, vectorPaint)
            }
            0xE0BB, 0xE0BD -> {
                // Diagonal slash /
                vectorPaint.style = Paint.Style.STROKE
                canvas.drawLine(xLeft, yBottom, xRight, yTop, vectorPaint)
            }

            // =========================================================================
            // Common Folder, File, Git, Language, Status & OS Nerd Font Icons
            // =========================================================================
            in 0xE5FA..0xE605, 0xF07B, 0xF07C, 0xF114, 0xF115, 0xF413, 0xEA83 -> {
                // Folder Icon
                drawFolderIcon(canvas, cx, cy, minDim)
            }
            0xF15B, 0xF15C, 0xF016, 0xF0F6, 0xF4A5, 0xEA7B -> {
                // File / Document Icon
                drawFileIcon(canvas, cx, cy, minDim, strokeW)
            }
            0xF00C, 0xF058, 0xF42E, 0xEAB2 -> {
                // Checkmark / Success Icon
                drawCheckIcon(canvas, cx, cy, minDim, strokeW)
            }
            0xF00D, 0xF057, 0xF467, 0xEA87 -> {
                // Cross / Error Icon
                drawCrossIcon(canvas, cx, cy, minDim, strokeW)
            }
            0xF071, 0xF06A, 0xF421, 0xEA6C -> {
                // Warning Triangle Icon
                drawWarningIcon(canvas, cx, cy, minDim, strokeW)
            }
            0xF120, 0xF489, 0xE795, 0xEA85 -> {
                // Terminal Prompt Icon (>_)
                drawTerminalIcon(canvas, cx, cy, minDim, strokeW)
            }
            0xF023, 0xF084, 0xF43D -> {
                // Lock / Key Icon
                drawLockIcon(canvas, cx, cy, minDim, strokeW)
            }
            0xF126, 0xE702, 0xE725, 0xF418 -> {
                // Git Branch / Fork Icon
                drawGitBranchIcon(canvas, xLeft, yTop, cellWidth, cellHeight, strokeW)
            }
            0xF013, 0xF085, 0xEB51 -> {
                // Gear / Settings Icon
                drawGearIcon(canvas, cx, cy, minDim, strokeW)
            }
            0xF017, 0xF43A, 0xE641 -> {
                // Clock / Duration Icon
                drawClockIcon(canvas, cx, cy, minDim, strokeW)
            }
            else -> {
                // Category-aware vector icon for all remaining Nerd Font PUA codepoints
                when {
                    code in 0xE0C0..0xE0D4 -> {
                        // Powerline extra decorative separator
                        vectorPaint.style = Paint.Style.FILL
                        reusablePath.reset()
                        reusablePath.moveTo(xLeft, yTop)
                        reusablePath.lineTo(xRight, cy)
                        reusablePath.lineTo(xLeft, yBottom)
                        reusablePath.close()
                        canvas.drawPath(reusablePath, vectorPaint)
                    }
                    code in 0xF300..0xF372 || code == 0xF17C || code == 0xE712 -> {
                        // Linux / Distro / OS Emblem (Hexagon shield + core)
                        drawHexBadgeIcon(canvas, cx, cy, minDim, strokeW)
                    }
                    code in 0xE700..0xE7C5 || code in 0xE5FA..0xE6B5 -> {
                        // Devicon / Seti Language & Tool Badge (Code brackets <>)
                        drawCodeBracketsIcon(canvas, cx, cy, minDim, strokeW)
                    }
                    else -> {
                        // Crisp diamond/circle glyph badge so no PUA codepoint ever shows a missing box
                        drawDiamondBadgeIcon(canvas, cx, cy, minDim, strokeW)
                    }
                }
            }
        }
    }

    private fun drawGitBranchIcon(
        canvas: Canvas,
        xLeft: Float,
        yTop: Float,
        cellWidth: Float,
        cellHeight: Float,
        strokeW: Float
    ) {
        val xMain = xLeft + cellWidth * 0.30f
        val xBranch = xLeft + cellWidth * 0.72f
        val yTopNode = yTop + cellHeight * 0.24f
        val yBotNode = yTop + cellHeight * 0.76f
        val yMidNode = yTop + cellHeight * 0.36f
        val r = (minOf(cellWidth, cellHeight) * 0.11f).coerceAtLeast(1.6f)

        vectorPaint.style = Paint.Style.STROKE
        canvas.drawLine(xMain, yTopNode, xMain, yBotNode, vectorPaint)
        reusablePath.reset()
        reusablePath.moveTo(xMain, yTop + cellHeight * 0.58f)
        reusablePath.quadTo(xBranch, yTop + cellHeight * 0.58f, xBranch, yMidNode)
        canvas.drawPath(reusablePath, vectorPaint)

        vectorPaint.style = Paint.Style.FILL
        canvas.drawCircle(xMain, yTopNode, r, vectorPaint)
        canvas.drawCircle(xMain, yBotNode, r, vectorPaint)
        canvas.drawCircle(xBranch, yMidNode, r, vectorPaint)
    }

    private fun drawFolderIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float) {
        val w = minDim * 0.78f
        val h = minDim * 0.58f
        val left = cx - w * 0.5f
        val top = cy - h * 0.45f
        val right = cx + w * 0.5f
        val bottom = cy + h * 0.55f

        vectorPaint.style = Paint.Style.FILL
        reusablePath.reset()
        reusablePath.moveTo(left, top)
        reusablePath.lineTo(left + w * 0.38f, top)
        reusablePath.lineTo(left + w * 0.48f, top + h * 0.18f)
        reusablePath.lineTo(right, top + h * 0.18f)
        reusablePath.lineTo(right, bottom)
        reusablePath.lineTo(left, bottom)
        reusablePath.close()
        canvas.drawPath(reusablePath, vectorPaint)
    }

    private fun drawFileIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val w = minDim * 0.62f
        val h = minDim * 0.76f
        val left = cx - w * 0.5f
        val top = cy - h * 0.5f
        val right = cx + w * 0.5f
        val bottom = cy + h * 0.5f
        val fold = w * 0.32f

        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW
        reusablePath.reset()
        reusablePath.moveTo(left, top)
        reusablePath.lineTo(right - fold, top)
        reusablePath.lineTo(right, top + fold)
        reusablePath.lineTo(right, bottom)
        reusablePath.lineTo(left, bottom)
        reusablePath.close()
        canvas.drawPath(reusablePath, vectorPaint)
    }

    private fun drawCheckIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.34f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW * 1.15f
        reusablePath.reset()
        reusablePath.moveTo(cx - r, cy + r * 0.05f)
        reusablePath.lineTo(cx - r * 0.2f, cy + r * 0.75f)
        reusablePath.lineTo(cx + r, cy - r * 0.65f)
        canvas.drawPath(reusablePath, vectorPaint)
    }

    private fun drawCrossIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.28f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW * 1.15f
        canvas.drawLine(cx - r, cy - r, cx + r, cy + r, vectorPaint)
        canvas.drawLine(cx + r, cy - r, cx - r, cy + r, vectorPaint)
    }

    private fun drawWarningIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.36f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW
        reusablePath.reset()
        reusablePath.moveTo(cx, cy - r)
        reusablePath.lineTo(cx + r, cy + r * 0.85f)
        reusablePath.lineTo(cx - r, cy + r * 0.85f)
        reusablePath.close()
        canvas.drawPath(reusablePath, vectorPaint)
        canvas.drawLine(cx, cy - r * 0.25f, cx, cy + r * 0.35f, vectorPaint)
    }

    private fun drawTerminalIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.32f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW
        reusablePath.reset()
        reusablePath.moveTo(cx - r, cy - r * 0.65f)
        reusablePath.lineTo(cx - r * 0.15f, cy)
        reusablePath.lineTo(cx - r, cy + r * 0.65f)
        canvas.drawPath(reusablePath, vectorPaint)
        canvas.drawLine(cx + r * 0.05f, cy + r * 0.65f, cx + r, cy + r * 0.65f, vectorPaint)
    }

    private fun drawLockIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val w = minDim * 0.56f
        val h = minDim * 0.42f
        vectorPaint.style = Paint.Style.FILL
        reusableRect.set(cx - w * 0.5f, cy - h * 0.1f, cx + w * 0.5f, cy + h * 0.9f)
        canvas.drawRoundRect(reusableRect, 2f, 2f, vectorPaint)

        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW
        reusableRect.set(cx - w * 0.32f, cy - h * 0.8f, cx + w * 0.32f, cy + h * 0.1f)
        canvas.drawArc(reusableRect, 180f, 180f, false, vectorPaint)
    }

    private fun drawGearIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.28f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW * 1.2f
        canvas.drawCircle(cx, cy, r, vectorPaint)
        canvas.drawLine(cx - r * 1.35f, cy, cx + r * 1.35f, cy, vectorPaint)
        canvas.drawLine(cx, cy - r * 1.35f, cx, cy + r * 1.35f, vectorPaint)
    }

    private fun drawClockIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.35f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW
        canvas.drawCircle(cx, cy, r, vectorPaint)
        canvas.drawLine(cx, cy, cx, cy - r * 0.55f, vectorPaint)
        canvas.drawLine(cx, cy, cx + r * 0.45f, cy + r * 0.2f, vectorPaint)
    }

    private fun drawCodeBracketsIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.34f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW
        // Left '<'
        canvas.drawLine(cx - r * 0.25f, cy - r * 0.65f, cx - r, cy, vectorPaint)
        canvas.drawLine(cx - r, cy, cx - r * 0.25f, cy + r * 0.65f, vectorPaint)
        // Right '>'
        canvas.drawLine(cx + r * 0.25f, cy - r * 0.65f, cx + r, cy, vectorPaint)
        canvas.drawLine(cx + r, cy, cx + r * 0.25f, cy + r * 0.65f, vectorPaint)
    }

    private fun drawHexBadgeIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.35f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW
        reusablePath.reset()
        for (i in 0 until 6) {
            val angle = Math.toRadians((60 * i - 30).toDouble())
            val px = cx + (r * kotlin.math.cos(angle)).toFloat()
            val py = cy + (r * kotlin.math.sin(angle)).toFloat()
            if (i == 0) reusablePath.moveTo(px, py) else reusablePath.lineTo(px, py)
        }
        reusablePath.close()
        canvas.drawPath(reusablePath, vectorPaint)
        vectorPaint.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, r * 0.32f, vectorPaint)
    }

    private fun drawDiamondBadgeIcon(canvas: Canvas, cx: Float, cy: Float, minDim: Float, strokeW: Float) {
        val r = minDim * 0.32f
        vectorPaint.style = Paint.Style.STROKE
        vectorPaint.strokeWidth = strokeW
        reusablePath.reset()
        reusablePath.moveTo(cx, cy - r)
        reusablePath.lineTo(cx + r, cy)
        reusablePath.lineTo(cx, cy + r)
        reusablePath.lineTo(cx - r, cy)
        reusablePath.close()
        canvas.drawPath(reusablePath, vectorPaint)
    }
}
