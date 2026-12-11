package com.example.feature.terminal

import com.example.kitty.Osc21337Status
import com.example.kitty.Osc3008ContextEntry
import com.example.kitty.Osc7501State
import com.example.kitty.Osc7501TaskStatus
import com.example.kitty.OscSessionSnapshot

private const val OSC_PILL_MAX_CHARS = 38

internal enum class OscPillTone { BLOCKED, ERROR, WORKING, DONE, CUSTOM, DEFAULT }

/** Header status pill: [text] already capped, [indicatorHex] only meaningful for [OscPillTone.CUSTOM]. */
internal data class OscPillModel(val text: String, val tone: OscPillTone, val indicatorHex: String?)

internal fun OscSessionSnapshot.toPillModel(): OscPillModel? =
    oscPillModel(primaryTask7501, status21337, currentContext3008, prompt133.lastExitCode, resolvedBadge1337)

/** Null when no OSC source has anything to show. */
internal fun oscPillModel(
    task: Osc7501TaskStatus?,
    status: Osc21337Status,
    ctx: Osc3008ContextEntry?,
    lastExit: Int?,
    badge: String?,
): OscPillModel? {
    val summary = oscSummary(task, status, ctx, badge)
    val exit = lastExit?.let { if (it == 0) "✓0" else "✗$it" }
    if (summary == null && exit == null) return null
    val text = listOfNotNull(summary?.takeIf { it.isNotEmpty() }, exit).joinToString(" • ")
    return OscPillModel(text.take(OSC_PILL_MAX_CHARS), oscPillTone(task, status, lastExit), status.indicatorColorHex)
}

private fun oscPillTone(task: Osc7501TaskStatus?, status: Osc21337Status, lastExit: Int?): OscPillTone {
    val state = task?.state
    return when {
        state == Osc7501State.BLOCKED -> OscPillTone.BLOCKED
        state == Osc7501State.ERROR || (lastExit != null && lastExit != 0) -> OscPillTone.ERROR
        state == Osc7501State.WORKING -> OscPillTone.WORKING
        state == Osc7501State.DONE -> OscPillTone.DONE
        status.indicatorColorHex != null -> OscPillTone.CUSTOM
        else -> OscPillTone.DEFAULT
    }
}

private fun oscSummary(
    task: Osc7501TaskStatus?,
    status: Osc21337Status,
    ctx: Osc3008ContextEntry?,
    badge: String?,
): String? = when {
    task != null -> buildString {
        append(task.app ?: task.id)
        append(": ")
        append(task.title ?: task.state.wireName)
        if (task.progress != null) append(" (${task.progress}%)")
    }
    status.isActive -> status.status ?: status.detail ?: "Status"
    ctx != null -> "[${ctx.type}] " +
        listOfNotNull(ctx.user, ctx.hostname).joinToString("@").ifEmpty { ctx.cwd ?: ctx.id }
    !badge.isNullOrBlank() -> badge
    else -> null
}
