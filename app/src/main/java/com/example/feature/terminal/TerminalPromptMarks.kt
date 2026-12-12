package com.example.feature.terminal

/** Nearest OSC 133 prompt row above the viewport top, falling back to the first mark; null without marks. */
internal fun previousPromptMark(marks: List<Long>, currentTopAbs: Long): Long? =
    marks.filter { it < currentTopAbs }.maxOrNull() ?: marks.firstOrNull()

/** Nearest OSC 133 prompt row below the viewport top; null when the viewport is past the last mark. */
internal fun nextPromptMark(marks: List<Long>, currentTopAbs: Long): Long? =
    marks.filter { it > currentTopAbs }.minOrNull()
